package dev.fraggelabs.smail.sync

import dev.fraggelabs.smail.core.database.dao.AccountDao
import dev.fraggelabs.smail.core.database.dao.FolderDao
import dev.fraggelabs.smail.core.database.dao.LabelDao
import dev.fraggelabs.smail.core.database.dao.MessageDao
import dev.fraggelabs.smail.core.database.dao.PendingActionDao
import dev.fraggelabs.smail.core.database.entity.AccountEntity
import dev.fraggelabs.smail.core.database.entity.FolderEntity
import dev.fraggelabs.smail.core.database.entity.LabelEntity
import dev.fraggelabs.smail.core.database.entity.MessageEntity
import dev.fraggelabs.smail.core.database.entity.MessageFtsEntity
import dev.fraggelabs.smail.core.database.entity.PendingActionEntity
import dev.fraggelabs.smail.core.mail.ImapServerConfig
import dev.fraggelabs.smail.core.mail.RemoteEnvelope
import dev.fraggelabs.smail.core.mail.SmtpServerConfig
import dev.fraggelabs.smail.core.mail.imap.FolderSyncSnapshot
import dev.fraggelabs.smail.core.mail.imap.ImapClient
import dev.fraggelabs.smail.core.mail.imap.ImapKeywordSanitizer
import dev.fraggelabs.smail.core.mail.smtp.SmtpClient
import dev.fraggelabs.smail.core.security.SmailLogger
import dev.fraggelabs.smail.core.security.crypto.CredentialVault
import dev.fraggelabs.smail.core.security.crypto.KeystoreRecoveryRequiredException
import dev.fraggelabs.smail.core.security.files.SafeTempFileManager
import dev.fraggelabs.smail.data.DomainMappers
import dev.fraggelabs.smail.data.DomainMappers.toDomainRole
import dev.fraggelabs.smail.data.DomainMappers.toImapConfig
import dev.fraggelabs.smail.data.DomainMappers.toSmtpConfig
import dev.fraggelabs.smail.domain.model.MailFolderRole
import dev.fraggelabs.smail.domain.model.NewMessageNotificationItem
import dev.fraggelabs.smail.domain.model.SyncOutcome
import jakarta.mail.MessagingException
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.io.File
import java.io.IOException
import java.util.concurrent.TimeUnit
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Core sync state machine executing strictly on scheduled WorkManager runs or manual refresh:
 * 1. Read encrypted credentials (catching Keystore invalidation cleanly without crashing).
 * 2. Flush durable offline outbox (including two-phase idempotent SMTP send -> IMAP `\Sent` APPEND).
 * 3. Discover IMAP folders (RFC 6154 SPECIAL-USE).
 * 4. Perform `UIDVALIDITY` + `CONDSTORE` delta sync on Inbox and core folders.
 * 5. Publish local notification for newly arrived unread Inbox messages (on scheduled sync only).
 */
@Singleton
class SyncCoordinator @Inject constructor(
    private val accountDao: AccountDao,
    private val folderDao: FolderDao,
    private val messageDao: MessageDao,
    private val labelDao: LabelDao,
    private val pendingActionDao: PendingActionDao,
    private val credentialVault: CredentialVault,
    private val imapClient: ImapClient,
    private val smtpClient: SmtpClient,
    private val syncNotifier: SyncNotifier,
    private val tempFileManager: SafeTempFileManager,
) {
    private val outboxMutex = Mutex()

    suspend fun syncAccounts(
        targetAccountId: String? = null,
        priorityFolderId: String? = null,
        isScheduledSync: Boolean = false,
    ): SyncOutcome {
        val accounts = if (targetAccountId != null) {
            listOfNotNull(accountDao.getAccountById(targetAccountId))
        } else {
            accountDao.getAllAccounts()
        }.filterNot { it.needsReauth }

        if (accounts.isEmpty()) {
            return SyncOutcome.Success(accountsSynced = 0, newUnreadMessages = emptyList())
        }

        val discoveredNotifications = mutableListOf<NewMessageNotificationItem>()
        var syncedCount = 0

        for (account in accounts) {
            when (val singleResult = syncSingleAccount(account, priorityFolderId)) {
                is SingleAccountSyncResult.Synced -> {
                    discoveredNotifications += singleResult.newUnreadMessages
                    syncedCount++
                }
                is SingleAccountSyncResult.VaultRecovery -> {
                    return SyncOutcome.VaultRecoveryRequired(singleResult.reason)
                }
                is SingleAccountSyncResult.Failed -> {
                    if (accounts.size == 1) {
                        return SyncOutcome.TransientFailure(singleResult.message)
                    }
                }
                SingleAccountSyncResult.Skipped -> Unit
            }
        }

        if (isScheduledSync && discoveredNotifications.isNotEmpty()) {
            syncNotifier.notifyNewMessages(discoveredNotifications)
        }

        tempFileManager.pruneOlderThan(ATTACHMENT_CACHE_TTL_MS)
        return SyncOutcome.Success(
            accountsSynced = syncedCount,
            newUnreadMessages = discoveredNotifications,
        )
    }

    private sealed interface SingleAccountSyncResult {
        data class Synced(val newUnreadMessages: List<NewMessageNotificationItem>) : SingleAccountSyncResult
        data class VaultRecovery(val reason: String) : SingleAccountSyncResult
        data class Failed(val message: String) : SingleAccountSyncResult
        data object Skipped : SingleAccountSyncResult
    }

    private suspend fun syncSingleAccount(
        account: AccountEntity,
        priorityFolderId: String?,
    ): SingleAccountSyncResult {
        val creds = try {
            credentialVault.getCredentials(account.id)
        } catch (e: KeystoreRecoveryRequiredException) {
            accountDao.markAllAccountsNeedReauth()
            return SingleAccountSyncResult.VaultRecovery(e.message ?: "Keystore recovery required.")
        } ?: return SingleAccountSyncResult.Skipped

        val imapConfig = account.toImapConfig(creds)
        val smtpConfig = account.toSmtpConfig(creds)
        return try {
            flushOutboxInternal(account, imapConfig, smtpConfig)
            val newInboxItems = imapClient.withSession(imapConfig) { session ->
                if (priorityFolderId != null) {
                    syncPriorityFolderOnly(account, session, priorityFolderId)
                } else {
                    val folders = syncFolders(account, session)
                    syncEssentialFolders(account, session, folders)
                }
            }
            accountDao.updateLastSyncedAt(account.id, System.currentTimeMillis())
            SingleAccountSyncResult.Synced(newInboxItems)
        } catch (e: MessagingException) {
            SmailLogger.w(TAG, "IMAP/SMTP sync failed for ${account.id}", e)
            SingleAccountSyncResult.Failed(e.message ?: "Mail sync failed.")
        } catch (e: IOException) {
            SmailLogger.w(TAG, "Network/IO sync failed for ${account.id}", e)
            SingleAccountSyncResult.Failed(e.message ?: "Network error during sync.")
        }
    }

    suspend fun flushAllPendingActions(): SyncOutcome {
        val accountsById = accountDao.getAllAccounts().associateBy { it.id }
        val pending = pendingActionDao.getActionablePendingActions()
        if (pending.isEmpty()) {
            return SyncOutcome.Success(accountsSynced = 0, newUnreadMessages = emptyList())
        }

        val activeAccounts = pending.map { it.accountId }.distinct()
            .mapNotNull { accountsById[it] }
            .filterNot { it.needsReauth }

        for (account in activeAccounts) {
            val creds = try {
                credentialVault.getCredentials(account.id)
            } catch (e: KeystoreRecoveryRequiredException) {
                accountDao.markAllAccountsNeedReauth()
                return SyncOutcome.VaultRecoveryRequired(e.message ?: "Keystore recovery required.")
            }
            if (creds != null) {
                flushOutboxInternal(account, account.toImapConfig(creds), account.toSmtpConfig(creds))
            }
        }
        return SyncOutcome.Success(accountsSynced = activeAccounts.size, newUnreadMessages = emptyList())
    }

    internal suspend fun flushOutboxInternal(
        account: AccountEntity,
        imapConfig: ImapServerConfig,
        smtpConfig: SmtpServerConfig,
    ) = outboxMutex.withLock {
        val actions = pendingActionDao.getActionableForAccount(account.id)
        for (action in actions) {
            try {
                executeOutboxAction(account, action, imapConfig, smtpConfig)
                pendingActionDao.delete(action.id)
            } catch (e: MessagingException) {
                recordActionRetry(action, e)
            } catch (e: IOException) {
                recordActionRetry(action, e)
            }
        }
    }

    private suspend fun recordActionRetry(action: PendingActionEntity, error: Exception) {
        val nextRetries = action.retryCount + 1
        val nextState = if (nextRetries >= MAX_ACTION_RETRIES) {
            PendingActionEntity.STATE_FAILED_PERMANENT
        } else {
            action.state
        }
        if (nextState == PendingActionEntity.STATE_FAILED_PERMANENT) {
            action.rawMimeCachePath?.let(::File)?.takeIf { it.exists() }?.delete()
        }
        pendingActionDao.updateState(
            id = action.id,
            state = nextState,
            retryCount = nextRetries,
            lastError = error.message?.take(200),
            updatedAtMs = System.currentTimeMillis(),
        )
        SmailLogger.w(TAG, "Outbox action ${action.actionType} deferred (retry $nextRetries)", error)
    }

    private suspend fun executeOutboxAction(
        account: AccountEntity,
        action: PendingActionEntity,
        imapConfig: ImapServerConfig,
        smtpConfig: SmtpServerConfig,
    ) {
        when (action.actionType) {
            PendingActionEntity.ACTION_MARK_READ ->
                replayFlagChange(action, imapConfig, seen = true)
            PendingActionEntity.ACTION_MARK_UNREAD ->
                replayFlagChange(action, imapConfig, seen = false)
            PendingActionEntity.ACTION_STAR ->
                replayFlagChange(action, imapConfig, flagged = true)
            PendingActionEntity.ACTION_UNSTAR ->
                replayFlagChange(action, imapConfig, flagged = false)
            PendingActionEntity.ACTION_ADD_LABEL ->
                replayLabelChange(action, imapConfig, add = true)
            PendingActionEntity.ACTION_REMOVE_LABEL ->
                replayLabelChange(action, imapConfig, add = false)
            PendingActionEntity.ACTION_MOVE_FOLDER ->
                replayMove(account, action, imapConfig)
            PendingActionEntity.ACTION_DELETE ->
                replayDelete(action, imapConfig)
            PendingActionEntity.ACTION_SAVE_DRAFT ->
                replayDraftAppend(account, action, imapConfig)
            PendingActionEntity.ACTION_SEND_MESSAGE ->
                replayTwoPhaseSend(account, action, imapConfig, smtpConfig)
        }
    }

    private suspend fun replayFlagChange(
        action: PendingActionEntity,
        imapConfig: ImapServerConfig,
        seen: Boolean? = null,
        flagged: Boolean? = null,
    ) {
        val msg = action.messageId?.let { messageDao.getMessageById(it) } ?: return
        val folder = folderDao.getFolderById(msg.folderId) ?: return
        imapClient.setFlags(imapConfig, folder.fullName, listOf(msg.uid), seen = seen, flagged = flagged)
    }

    private suspend fun replayLabelChange(
        action: PendingActionEntity,
        imapConfig: ImapServerConfig,
        add: Boolean,
    ) {
        val keyword = action.payloadJson.trim()
        if (!ImapKeywordSanitizer.isValidKeyword(keyword)) return
        val msg = action.messageId?.let { messageDao.getMessageById(it) } ?: return
        val folder = folderDao.getFolderById(msg.folderId) ?: return
        imapClient.updateKeyword(imapConfig, folder.fullName, listOf(msg.uid), keyword, add)
    }

    private suspend fun replayMove(
        account: AccountEntity,
        action: PendingActionEntity,
        imapConfig: ImapServerConfig,
    ) {
        val sourceFolder = action.folderId?.let { folderDao.getFolderById(it) } ?: return
        val targetFolder = action.targetFolderId?.let { folderDao.getFolderById(it) } ?: return
        val uid = action.payloadJson.substringBefore('|').toLongOrNull() ?: return
        if (uid <= 0L) return
        val optimisticId = action.payloadJson.substringAfter('|', "").ifBlank { null }
        imapClient.moveMessages(imapConfig, sourceFolder.fullName, targetFolder.fullName, listOf(uid))
        try {
            runCatching {
                imapClient.withSession(imapConfig) { session ->
                    syncSingleFolder(account, session, targetFolder)
                }
            }
        } finally {
            if (optimisticId != null) {
                messageDao.deleteMessage(optimisticId)
                messageDao.deleteFtsByMessageId(optimisticId)
            }
        }
    }

    private suspend fun replayDelete(action: PendingActionEntity, imapConfig: ImapServerConfig) {
        val folder = action.folderId?.let { folderDao.getFolderById(it) } ?: return
        val uid = action.payloadJson.toLongOrNull() ?: return
        if (uid <= 0L) return
        imapClient.deleteMessages(imapConfig, folder.fullName, listOf(uid))
    }

    private suspend fun replayDraftAppend(
        account: AccountEntity,
        action: PendingActionEntity,
        imapConfig: ImapServerConfig,
    ) {
        val mimeFile = action.rawMimeCachePath?.let(::File) ?: return
        if (!mimeFile.exists()) return
        val messageId = action.generatedMessageIdHeader ?: return
        val draftsFolder = folderDao.getFolderByRole(account.id, MailFolderRole.DRAFTS.name) ?: return

        imapClient.appendMessageIfAbsent(
            config = imapConfig,
            folderName = draftsFolder.fullName,
            rawMimeBytes = mimeFile.readBytes(),
            messageIdHeader = messageId,
            markSeen = true,
            markDraft = true,
        )
        mimeFile.delete()
    }

    /**
     * Two-phase idempotent send:
     * - Phase 1 (`STATE_QUEUED`): transmit via SMTP and immediately persist `STATE_SMTP_SENT_PENDING_APPEND`
     *   so transient IMAP failures on Phase 2 never cause duplicate emails to be sent.
     * - Phase 2 (`STATE_SMTP_SENT_PENDING_APPEND`): if `saveSentToImap` is enabled, append the exact
     *   same MIME bytes to IMAP `\Sent` with `Message-ID` deduplication, then clean up the temp file.
     */
    private suspend fun replayTwoPhaseSend(
        account: AccountEntity,
        action: PendingActionEntity,
        imapConfig: ImapServerConfig,
        smtpConfig: SmtpServerConfig,
    ) {
        val mimeFile = action.rawMimeCachePath?.let(::File)
            ?: error("Missing outbox MIME cache path")
        if (!mimeFile.exists()) return
        val rawMimeBytes = mimeFile.readBytes()
        val messageIdHeader = action.generatedMessageIdHeader
            ?: error("Missing generated Message-ID header")

        if (action.state == PendingActionEntity.STATE_QUEUED) {
            smtpClient.send(smtpConfig, rawMimeBytes)
            pendingActionDao.updateState(
                id = action.id,
                state = PendingActionEntity.STATE_SMTP_SENT_PENDING_APPEND,
                retryCount = action.retryCount,
                lastError = null,
                updatedAtMs = System.currentTimeMillis(),
            )
        }

        if (account.saveSentToImap) {
            val sentFolder = folderDao.getFolderByRole(account.id, MailFolderRole.SENT.name)
            if (sentFolder != null) {
                imapClient.appendMessageIfAbsent(
                    config = imapConfig,
                    folderName = sentFolder.fullName,
                    rawMimeBytes = rawMimeBytes,
                    messageIdHeader = messageIdHeader,
                    markSeen = true,
                    markDraft = false,
                )
            }
        }

        mimeFile.delete()
    }

    private suspend fun syncPriorityFolderOnly(
        account: AccountEntity,
        session: ImapClient.ImapSession,
        priorityFolderId: String,
    ): List<NewMessageNotificationItem> {
        val existingFolder = folderDao.getFolderById(priorityFolderId)
        val targetFolder = existingFolder ?: syncFolders(account, session).firstOrNull { it.id == priorityFolderId }
            ?: return emptyList()
        return syncSingleFolder(account, session, targetFolder)
    }

    private suspend fun syncFolders(
        account: AccountEntity,
        session: ImapClient.ImapSession,
    ): List<FolderEntity> {
        val remoteFolders = session.listFolders()
        val existingById = folderDao.getFolders(account.id).associateBy { it.id }

        val merged = remoteFolders.map { remote ->
            val folderId = "${account.id}:${remote.fullName}"
            val existing = existingById[folderId]
            FolderEntity(
                id = folderId,
                accountId = account.id,
                fullName = remote.fullName,
                displayName = remote.displayName,
                role = remote.role.toDomainRole().name,
                delimiter = remote.delimiter,
                uidValidity = existing?.uidValidity ?: -1L,
                highestModSeq = existing?.highestModSeq ?: -1L,
                highestSyncedUid = existing?.highestSyncedUid ?: 0L,
                unreadCount = existing?.unreadCount ?: remote.unreadCount,
                totalCount = existing?.totalCount ?: remote.totalCount,
                lastSyncedAtEpochMs = existing?.lastSyncedAtEpochMs,
            )
        }
        if (merged.isNotEmpty()) {
            val activeIds = merged.map { it.id }
            folderDao.upsertFolders(merged)
            val removedFolderIds = folderDao.getRemovedFolderIds(account.id, activeIds)
            removedFolderIds.forEach { folderId ->
                messageDao.clearFolderMessagesWithFts(folderId)
            }
            folderDao.pruneRemovedFolders(account.id, activeIds)
        }
        return merged
    }

    private suspend fun syncEssentialFolders(
        account: AccountEntity,
        session: ImapClient.ImapSession,
        folders: List<FolderEntity>,
    ): List<NewMessageNotificationItem> {
        val targetRoles = setOf(
            MailFolderRole.INBOX.name,
            MailFolderRole.SENT.name,
            MailFolderRole.DRAFTS.name,
            MailFolderRole.ARCHIVE.name,
            MailFolderRole.TRASH.name,
            MailFolderRole.CUSTOM.name,
        )
        val toSync = folders.filter { it.role in targetRoles }
        return toSync.flatMap { folder -> syncSingleFolder(account, session, folder) }
    }

    private suspend fun syncSingleFolder(
        account: AccountEntity,
        session: ImapClient.ImapSession,
        folder: FolderEntity,
    ): List<NewMessageNotificationItem> {
        val previousHighestUid = folder.highestSyncedUid
        val snapshot = session.fetchFolderSnapshot(
            folderName = folder.fullName,
            lastSyncedUid = previousHighestUid,
            knownUidValidity = folder.uidValidity,
            knownHighestModSeq = folder.highestModSeq,
            knownTotalCount = folder.totalCount,
        )

        if (snapshot.unchanged) {
            pruneStaleOptimisticMessages(account.id, folder.id)
            folderDao.updateSyncState(
                folderId = folder.id,
                uidValidity = snapshot.uidValidity,
                highestModSeq = snapshot.highestModSeq,
                highestSyncedUid = previousHighestUid,
                unreadCount = messageDao.countUnreadInFolder(folder.id),
                totalCount = snapshot.totalCount,
                syncedAtMs = System.currentTimeMillis(),
            )
            return emptyList()
        }

        if (snapshot.uidValidityChanged) {
            messageDao.clearFolderMessagesWithFts(folder.id)
        }

        val newEntities = snapshot.newEnvelopes.map { env -> toMessageEntity(account.id, folder.id, env) }
        val ftsEntries = newEntities.map(::toFtsEntity)
        messageDao.upsertMessagesWithFts(newEntities, ftsEntries)

        snapshot.flagUpdates.forEach { flag ->
            messageDao.updateFlagsByUid(folder.id, flag.uid, flag.isRead, flag.isFlagged)
        }

        syncMessageKeywords(account.id, folder.id, snapshot)

        pruneExpungedMessages(folder.id, snapshot.activeServerUids, snapshot.totalCount)
        pruneStaleOptimisticMessages(account.id, folder.id)

        val unreadCount = messageDao.countUnreadInFolder(folder.id)
        folderDao.updateSyncState(
            folderId = folder.id,
            uidValidity = snapshot.uidValidity,
            highestModSeq = snapshot.highestModSeq,
            highestSyncedUid = snapshot.highestUid,
            unreadCount = unreadCount,
            totalCount = snapshot.totalCount,
            syncedAtMs = System.currentTimeMillis(),
        )

        if (folder.role != MailFolderRole.INBOX.name || previousHighestUid <= 0L) {
            return emptyList()
        }
        return newEntities
            .filter { !it.isRead && it.uid > previousHighestUid }
            .map { msg ->
                NewMessageNotificationItem(
                    accountId = account.id,
                    messageId = msg.id,
                    senderLabel = msg.fromName?.takeIf { it.isNotBlank() } ?: msg.fromAddress,
                    subject = msg.subject,
                )
            }
    }

    private suspend fun syncMessageKeywords(
        accountId: String,
        folderId: String,
        snapshot: FolderSyncSnapshot,
    ) {
        val uidKeywords = linkedMapOf<Long, List<String>>()
        snapshot.newEnvelopes.forEach { env -> uidKeywords[env.uid] = env.keywords }
        snapshot.flagUpdates.forEach { upd -> uidKeywords[upd.uid] = upd.keywords }
        if (uidKeywords.isEmpty()) return

        val existingByLower = labelDao.getLabels(accountId)
            .associateBy { it.imapKeyword.lowercase() }
            .toMutableMap()

        val allServerKeywords = uidKeywords.values.flatten().distinctBy { it.lowercase() }
        val now = System.currentTimeMillis()
        val newlyDiscovered = allServerKeywords.mapNotNull { keyword ->
            val key = keyword.lowercase()
            if (key in existingByLower) {
                null
            } else {
                LabelEntity(
                    id = "$accountId:$key",
                    accountId = accountId,
                    imapKeyword = keyword,
                    displayName = ImapKeywordSanitizer.defaultDisplayName(keyword),
                    colorArgb = ImapKeywordSanitizer.defaultColorArgb(keyword),
                    createdAtEpochMs = now,
                ).also { existingByLower[key] = it }
            }
        }
        if (newlyDiscovered.isNotEmpty()) {
            labelDao.upsertLabels(newlyDiscovered)
        }

        uidKeywords.forEach { (uid, keywords) ->
            val messageId = "$folderId:$uid"
            val labelIds = keywords.mapNotNull { kw -> existingByLower[kw.lowercase()]?.id }
            labelDao.replaceMessageLabels(messageId, labelIds)
        }
    }

    private suspend fun pruneStaleOptimisticMessages(accountId: String, folderId: String) {
        val localNegativeUids = messageDao.getUidsInFolder(folderId).filter { it < 0L }
        if (localNegativeUids.isEmpty()) return
        val activeOptimisticIds = pendingActionDao.getActionableForAccount(accountId)
            .filter {
                it.actionType == PendingActionEntity.ACTION_MOVE_FOLDER && it.targetFolderId == folderId
            }
            .mapNotNull { it.payloadJson.substringAfter('|', "").ifBlank { null } }
            .toSet()
        val staleUids = localNegativeUids.filter { uid -> "$folderId:$uid" !in activeOptimisticIds }
        if (staleUids.isNotEmpty()) {
            messageDao.deleteByUidsWithFts(folderId, staleUids)
        }
    }

    private suspend fun pruneExpungedMessages(
        folderId: String,
        activeServerUids: Set<Long>,
        totalCount: Int,
    ) {
        val minWindowUid = activeServerUids.minOrNull()
        if (minWindowUid != null) {
            val localUids = messageDao.getUidsInFolder(folderId)
            val expunged = localUids.filter { it >= minWindowUid && it !in activeServerUids }
            if (expunged.isNotEmpty()) {
                messageDao.deleteByUidsWithFts(folderId, expunged)
            }
        } else if (totalCount == 0) {
            messageDao.clearFolderMessagesWithFts(folderId)
        }
    }

    private fun toMessageEntity(accountId: String, folderId: String, env: RemoteEnvelope): MessageEntity =
        MessageEntity(
            id = "$folderId:${env.uid}",
            accountId = accountId,
            folderId = folderId,
            uid = env.uid,
            messageIdHeader = env.messageIdHeader,
            inReplyToHeader = env.inReplyToHeader,
            referencesJson = DomainMappers.encodeStringList(env.references),
            threadKey = env.threadKey,
            subject = env.subject,
            fromName = env.from.displayName,
            fromAddress = env.from.address,
            replyToAddress = env.replyTo,
            toAddressesJson = DomainMappers.encodeMailAddresses(env.to),
            ccAddressesJson = DomainMappers.encodeMailAddresses(env.cc),
            deliveredToAddressesJson = DomainMappers.encodeStringList(env.deliveredTo),
            snippet = env.snippet,
            sentAtEpochMs = env.sentAtEpochMs,
            receivedAtEpochMs = env.receivedAtEpochMs,
            sizeBytes = env.sizeBytes,
            isRead = env.isRead,
            isFlagged = env.isFlagged,
            isDraft = env.isDraft,
            hasAttachments = env.hasAttachments,
            isBodyFetched = false,
        )

    private fun toFtsEntity(msg: MessageEntity): MessageFtsEntity = MessageFtsEntity(
        messageId = msg.id,
        accountId = msg.accountId,
        subject = msg.subject,
        fromDisplay = listOfNotNull(msg.fromName, msg.fromAddress).joinToString(" "),
        recipients = "${msg.toAddressesJson} ${msg.ccAddressesJson}",
        bodyText = msg.snippet,
    )

    companion object {
        private const val TAG = "SyncCoordinator"
        private const val MAX_ACTION_RETRIES = 5
        private val ATTACHMENT_CACHE_TTL_MS = TimeUnit.DAYS.toMillis(7)
    }
}
