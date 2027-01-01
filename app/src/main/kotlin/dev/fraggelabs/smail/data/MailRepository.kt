package dev.fraggelabs.smail.data

import android.content.Context
import dagger.hilt.android.qualifiers.ApplicationContext
import dev.fraggelabs.smail.core.database.dao.AccountDao
import dev.fraggelabs.smail.core.database.dao.FolderDao
import dev.fraggelabs.smail.core.database.dao.LabelDao
import dev.fraggelabs.smail.core.database.dao.MessageDao
import dev.fraggelabs.smail.core.database.dao.PendingActionDao
import dev.fraggelabs.smail.core.database.entity.AttachmentEntity
import dev.fraggelabs.smail.core.database.entity.FolderEntity
import dev.fraggelabs.smail.core.database.entity.LabelEntity
import dev.fraggelabs.smail.core.database.entity.MessageBodyEntity
import dev.fraggelabs.smail.core.database.entity.MessageFtsEntity
import dev.fraggelabs.smail.core.database.entity.MessageLabelEntity
import dev.fraggelabs.smail.core.database.entity.PendingActionEntity
import dev.fraggelabs.smail.core.mail.MailAddress
import dev.fraggelabs.smail.core.mail.OutgoingAttachment
import dev.fraggelabs.smail.core.mail.OutgoingMailDraft
import dev.fraggelabs.smail.core.mail.imap.ImapClient
import dev.fraggelabs.smail.core.mail.imap.ImapKeywordSanitizer
import dev.fraggelabs.smail.core.mail.smtp.MimeMessageBuilder
import dev.fraggelabs.smail.core.security.SecurityConstants
import dev.fraggelabs.smail.core.security.crypto.CredentialVault
import dev.fraggelabs.smail.core.security.files.SafeTempFileManager
import dev.fraggelabs.smail.data.DomainMappers.toDomain
import dev.fraggelabs.smail.data.DomainMappers.toDomainRole
import dev.fraggelabs.smail.data.DomainMappers.toImapConfig
import dev.fraggelabs.smail.data.DomainMappers.toSummary
import dev.fraggelabs.smail.domain.model.ComposeDraftInput
import dev.fraggelabs.smail.domain.model.FtsQuerySanitizer
import dev.fraggelabs.smail.domain.model.MailFolder
import dev.fraggelabs.smail.domain.model.MailFolderRole
import dev.fraggelabs.smail.domain.model.MailLabel
import dev.fraggelabs.smail.domain.model.MessageDetail
import dev.fraggelabs.smail.domain.model.MessageSummary
import dev.fraggelabs.smail.domain.model.SyncOutcome
import dev.fraggelabs.smail.sync.SyncCoordinator
import dev.fraggelabs.smail.sync.SyncScheduler
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileOutputStream
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class MailRepository @Inject constructor(
    @param:ApplicationContext private val context: Context,
    private val accountDao: AccountDao,
    private val folderDao: FolderDao,
    private val messageDao: MessageDao,
    private val labelDao: LabelDao,
    private val pendingActionDao: PendingActionDao,
    private val credentialVault: CredentialVault,
    private val imapClient: ImapClient,
    private val tempFileManager: SafeTempFileManager,
    private val syncCoordinator: SyncCoordinator,
    private val syncScheduler: SyncScheduler,
    private val optimisticMoveManager: OptimisticMoveManager,
) {

    private val prefetchingFolders = ConcurrentHashMap.newKeySet<String>()

    suspend fun refreshAccountNow(
        accountId: String,
        priorityFolderId: String? = null,
    ): SyncOutcome = syncCoordinator.syncAccounts(
        targetAccountId = accountId,
        priorityFolderId = priorityFolderId,
        isScheduledSync = false,
    )

    fun observeFolders(accountId: String): Flow<List<MailFolder>> =
        folderDao.observeFolders(accountId).map { list ->
            list.map { it.toDomain() }
                .sortedWith(
                    compareBy<MailFolder> { folderSortOrder(it.role) }
                        .thenBy { it.displayName.lowercase() },
                )
        }

    fun observeLabels(accountId: String): Flow<List<MailLabel>> = combine(
        labelDao.observeLabels(accountId),
        labelDao.observeMessageLabelsForAccount(accountId),
    ) { labels, refs ->
        val countsByLabelId = refs.groupingBy { it.labelId }.eachCount()
        labels.map { it.toDomain(messageCount = countsByLabelId[it.id] ?: 0) }
    }

    fun observeMessages(accountId: String, folderId: String): Flow<List<MessageSummary>> =
        enrichMessagesWithLabels(accountId, messageDao.observeMessagesInFolder(folderId))

    fun observeStarredMessages(accountId: String): Flow<List<MessageSummary>> =
        enrichMessagesWithLabels(accountId, messageDao.observeStarredMessages(accountId))

    fun observeMessagesWithLabel(accountId: String, labelId: String): Flow<List<MessageSummary>> =
        enrichMessagesWithLabels(accountId, labelDao.observeMessagesWithLabel(accountId, labelId))

    fun observeStarredCount(accountId: String): Flow<Int> =
        messageDao.observeStarredCount(accountId)

    fun observeThread(accountId: String, threadKey: String): Flow<List<MessageSummary>> =
        messageDao.observeThreadMessages(accountId, threadKey).map { list -> list.map { it.toSummary() } }

    fun observeMessageDetail(messageId: String): Flow<MessageDetail?> = combine(
        messageDao.observeMessage(messageId),
        messageDao.observeMessageBody(messageId),
        messageDao.observeAttachments(messageId),
        labelDao.observeLabelsForMessage(messageId),
    ) { msg, body, attachments, labels ->
        msg?.let {
            DomainMappers.toMessageDetail(
                message = it,
                body = body,
                attachments = attachments,
                labels = labels.map { label -> label.toDomain() },
            )
        }
    }

    private fun enrichMessagesWithLabels(
        accountId: String,
        messagesFlow: Flow<List<dev.fraggelabs.smail.core.database.entity.MessageEntity>>,
    ): Flow<List<MessageSummary>> = combine(
        messagesFlow,
        labelDao.observeLabels(accountId),
        labelDao.observeMessageLabelsForAccount(accountId),
    ) { messages, labels, refs ->
        if (messages.isEmpty()) return@combine emptyList()
        val labelById = labels.associate { it.id to it.toDomain() }
        val labelsByMessage = refs.groupBy({ it.messageId }) { ref -> labelById[ref.labelId] }
        messages.map { msg ->
            val msgLabels = labelsByMessage[msg.id].orEmpty().filterNotNull()
            msg.toSummary(labels = msgLabels)
        }
    }

    suspend fun createLabel(accountId: String, displayName: String, colorArgb: Long): MailLabel {
        val cleanName = displayName.trim().take(32)
        require(cleanName.isNotEmpty()) { "Label name cannot be empty." }
        val keyword = ImapKeywordSanitizer.toImapKeyword(cleanName)
        val id = "$accountId:$keyword"
        val entity = LabelEntity(
            id = id,
            accountId = accountId,
            imapKeyword = keyword,
            displayName = cleanName,
            colorArgb = colorArgb,
            createdAtEpochMs = System.currentTimeMillis(),
        )
        labelDao.upsertLabel(entity)
        return entity.toDomain()
    }

    suspend fun updateLabel(labelId: String, displayName: String, colorArgb: Long) {
        val cleanName = displayName.trim().take(32)
        require(cleanName.isNotEmpty()) { "Label name cannot be empty." }
        labelDao.updateLabelAppearance(labelId, cleanName, colorArgb)
    }

    suspend fun deleteLabel(labelId: String) {
        labelDao.deleteLabel(labelId)
    }

    suspend fun setMessageLabel(messageId: String, labelId: String, assigned: Boolean) {
        val message = messageDao.getMessageById(messageId) ?: return
        val label = labelDao.getLabelById(labelId) ?: return
        if (assigned) {
            labelDao.addMessageLabel(MessageLabelEntity(messageId = messageId, labelId = labelId))
        } else {
            labelDao.removeMessageLabel(messageId = messageId, labelId = labelId)
        }
        val now = System.currentTimeMillis()
        pendingActionDao.insert(
            PendingActionEntity(
                accountId = message.accountId,
                actionType = if (assigned) {
                    PendingActionEntity.ACTION_ADD_LABEL
                } else {
                    PendingActionEntity.ACTION_REMOVE_LABEL
                },
                folderId = message.folderId,
                messageId = message.id,
                payloadJson = label.imapKeyword,
                createdAtEpochMs = now,
                updatedAtEpochMs = now,
            ),
        )
        syncScheduler.enqueueOutboxFlush()
    }

    suspend fun searchOffline(accountId: String, rawQuery: String): List<MessageSummary> {
        val safeFtsQuery = FtsQuerySanitizer.toSafeMatchQuery(rawQuery) ?: return emptyList()
        val likePattern = FtsQuerySanitizer.toLikePattern(rawQuery)
        return messageDao.searchMessages(accountId, safeFtsQuery, likePattern).map { it.toSummary() }
    }

    suspend fun createFolder(accountId: String, rawName: String): MailFolder {
        val account = accountDao.getAccountById(accountId) ?: error("Account not found.")
        val creds = credentialVault.getCredentials(account.id) ?: error("Credentials unavailable.")
        val cleaned = rawName.trim().filter { it >= ' ' && it != '\u007F' }
        require(cleaned.isNotEmpty() && !cleaned.contains("..")) { "Invalid folder name." }

        val delimiter = folderDao.getFolders(accountId).firstOrNull()?.delimiter?.ifBlank { "/" } ?: "/"
        val optimisticFullName = cleaned.replace("/", delimiter).replace("\\", delimiter).trim(delimiter.first())
        require(optimisticFullName.isNotEmpty()) { "Invalid folder name." }

        val optimisticId = "${account.id}:$optimisticFullName"
        val optimisticEntity = FolderEntity(
            id = optimisticId,
            accountId = account.id,
            fullName = optimisticFullName,
            displayName = optimisticFullName.substringAfterLast(delimiter),
            role = MailFolderRole.CUSTOM.name,
            delimiter = delimiter,
            lastSyncedAtEpochMs = System.currentTimeMillis(),
        )
        val alreadyExisted = folderDao.getFolderById(optimisticId) != null
        if (!alreadyExisted) {
            folderDao.upsertFolder(optimisticEntity)
        }

        return runCatching {
            val remote = imapClient.createFolder(account.toImapConfig(creds), cleaned)
            val canonicalId = "${account.id}:${remote.fullName}"
            val canonicalEntity = FolderEntity(
                id = canonicalId,
                accountId = account.id,
                fullName = remote.fullName,
                displayName = remote.displayName,
                role = remote.role.toDomainRole().name,
                delimiter = remote.delimiter,
                lastSyncedAtEpochMs = System.currentTimeMillis(),
            )
            if (canonicalId != optimisticId && !alreadyExisted) {
                folderDao.deleteFolder(optimisticId)
            }
            folderDao.upsertFolder(canonicalEntity)
            canonicalEntity.toDomain()
        }.onFailure {
            if (!alreadyExisted) {
                folderDao.deleteFolder(optimisticId)
            }
        }.getOrThrow()
    }

    suspend fun renameFolder(accountId: String, folderId: String, newRawName: String): MailFolder {
        val folder = folderDao.getFolderById(folderId) ?: error("Folder not found.")
        require(folder.role == MailFolderRole.CUSTOM.name) { "System folders cannot be renamed." }
        val account = accountDao.getAccountById(accountId) ?: error("Account not found.")
        val creds = credentialVault.getCredentials(account.id) ?: error("Credentials unavailable.")
        runCatching { syncCoordinator.flushAllPendingActions() }

        val remote = imapClient.renameFolder(account.toImapConfig(creds), folder.fullName, newRawName)
        val newId = "${account.id}:${remote.fullName}"
        val updated = FolderEntity(
            id = newId,
            accountId = account.id,
            fullName = remote.fullName,
            displayName = remote.displayName,
            role = remote.role.toDomainRole().name,
            delimiter = remote.delimiter,
            lastSyncedAtEpochMs = System.currentTimeMillis(),
        )
        folderDao.upsertFolder(updated)
        if (newId != folderId) {
            messageDao.clearFolderMessagesWithFts(folderId)
            folderDao.deleteFolder(folderId)
        }
        runCatching { refreshAccountNow(accountId, priorityFolderId = newId) }
        return updated.toDomain()
    }

    suspend fun deleteFolder(accountId: String, folderId: String) {
        val folder = folderDao.getFolderById(folderId) ?: error("Folder not found.")
        require(folder.role == MailFolderRole.CUSTOM.name) { "System folders cannot be deleted." }
        val account = accountDao.getAccountById(accountId) ?: error("Account not found.")
        val creds = credentialVault.getCredentials(account.id) ?: error("Credentials unavailable.")
        runCatching { syncCoordinator.flushAllPendingActions() }

        imapClient.deleteFolder(account.toImapConfig(creds), folder.fullName)
        messageDao.clearFolderMessagesWithFts(folderId)
        folderDao.deleteFolder(folderId)
    }

    suspend fun isMessageBodyCached(messageId: String): Boolean {
        val existingBody = messageDao.getMessageBody(messageId)
        return existingBody != null && existingBody.sanitizerVersion >= SecurityConstants.HTML_SANITIZER_VERSION
    }

    /**
     * Loads a message body from Room cache, or fetches and sanitizes it on demand via IMAP.
     *
     * Automatically re-fetches and re-sanitizes if the cached `sanitizerVersion` is older than
     * [SecurityConstants.HTML_SANITIZER_VERSION]. Persists serialized `links` and `remoteImages`
     * maps in Room so offline reading keeps full phishing & opt-in image capabilities.
     */
    suspend fun ensureMessageBodyLoaded(messageId: String): Boolean {
        val message = messageDao.getMessageById(messageId) ?: return false
        if (isMessageBodyCached(messageId)) {
            return true
        }

        val account = accountDao.getAccountById(message.accountId) ?: return false
        val folder = folderDao.getFolderById(message.folderId) ?: return false
        val creds = credentialVault.getCredentials(account.id) ?: return false

        val parsed = imapClient.fetchMessageBody(
            config = account.toImapConfig(creds),
            folderName = folder.fullName,
            uid = message.uid,
            expectedSizeBytes = message.sizeBytes,
        ) ?: return false

        cacheInlineParts(message.id, parsed.inlineParts)
        persistParsedMessageBody(message, parsed)
        return true
    }

    /**
     * Silently prefetches the newest small unfetched messages in [folderId] over a single
     * IMAP session so tapping recent emails opens instantaneously from Room cache.
     */
    suspend fun prefetchRecentBodies(
        folderId: String,
        limit: Int = PREFETCH_RECENT_LIMIT,
    ) {
        if (!prefetchingFolders.add(folderId)) return
        try {
            val candidates = messageDao.getUnfetchedSmallMessages(
                folderId = folderId,
                maxSizeBytes = PREFETCH_MAX_MESSAGE_BYTES,
                limit = limit,
            )
            if (candidates.isEmpty()) return

            val folder = folderDao.getFolderById(folderId) ?: return
            val account = accountDao.getAccountById(folder.accountId) ?: return
            if (account.needsReauth) return
            val creds = runCatching { credentialVault.getCredentials(account.id) }.getOrNull() ?: return

            val uidsWithSizes = candidates.map { it.uid to it.sizeBytes }
            val fetchedByUid = runCatching {
                imapClient.fetchMessageBodies(
                    config = account.toImapConfig(creds),
                    folderName = folder.fullName,
                    uidsWithSizes = uidsWithSizes,
                )
            }.getOrDefault(emptyMap())

            val byUid = candidates.associateBy { it.uid }
            fetchedByUid.forEach { (uid, parsed) ->
                val entity = byUid[uid] ?: return@forEach
                cacheInlineParts(entity.id, parsed.inlineParts)
                persistParsedMessageBody(entity, parsed)
            }
        } finally {
            prefetchingFolders.remove(folderId)
        }
    }

    private suspend fun cacheInlineParts(
        messageId: String,
        inlineParts: Map<String, dev.fraggelabs.smail.core.mail.ParsedInlinePart>,
    ) {
        if (inlineParts.isEmpty()) return
        withContext(Dispatchers.IO) {
            val cidDir = File(context.cacheDir, "inline_cid/${messageId.hashCode()}")
            cidDir.mkdirs()
            inlineParts.forEach { (cid, part) ->
                File(cidDir, "${cid.hashCode()}.bin").writeBytes(part.bytes)
            }
        }
    }

    private suspend fun persistParsedMessageBody(
        message: dev.fraggelabs.smail.core.database.entity.MessageEntity,
        parsed: dev.fraggelabs.smail.core.mail.ParsedMessageBody,
    ) {
        val sanitized = parsed.sanitizedHtmlResult
        val bodyEntity = MessageBodyEntity(
            messageId = message.id,
            plainText = parsed.plainText,
            sanitizedHtml = sanitized?.sanitizedHtml,
            linksJson = sanitized?.let { DomainMappers.encodeLinksMap(it.links) } ?: "{}",
            remoteImagesJson = sanitized?.let { DomainMappers.encodeStringMap(it.remoteImages) } ?: "{}",
            inlineCidReferencesJson = sanitized?.let {
                DomainMappers.encodeStringSet(it.inlineCidReferences)
            } ?: "[]",
            hasRemoteImages = sanitized?.hasRemoteImages ?: false,
            hasBlockedHttpImages = sanitized?.hasBlockedHttpImages ?: false,
            hasComplexInlineStyling = sanitized?.hasComplexInlineStyling ?: false,
            sanitizerVersion = sanitized?.sanitizerVersion ?: SecurityConstants.HTML_SANITIZER_VERSION,
            fetchedAtEpochMs = System.currentTimeMillis(),
        )

        val attachmentEntities = parsed.attachments.map { att ->
            AttachmentEntity(
                id = "${message.id}:${att.partIndex}",
                messageId = message.id,
                partIndex = att.partIndex,
                contentId = att.contentId,
                filename = att.filename,
                mimeType = att.mimeType,
                sizeBytes = att.sizeBytes,
                isInline = att.isInline,
            )
        }

        val ftsEntry = MessageFtsEntity(
            messageId = message.id,
            accountId = message.accountId,
            subject = message.subject,
            fromDisplay = listOfNotNull(message.fromName, message.fromAddress).joinToString(" "),
            recipients = "${message.toAddressesJson} ${message.ccAddressesJson}",
            bodyText = parsed.plainText ?: parsed.snippet,
        )

        messageDao.saveMessageBodyAndIndex(
            message = message,
            body = bodyEntity,
            attachments = attachmentEntities,
            ftsEntry = ftsEntry,
            snippet = parsed.snippet.takeIf { it.isNotBlank() },
        )
    }

    fun resolveInlineCidFile(messageId: String, cid: String): File? {
        val file = File(context.cacheDir, "inline_cid/${messageId.hashCode()}/${cid.hashCode()}.bin")
        return file.takeIf { it.exists() && it.isFile }
    }

    suspend fun downloadAttachment(messageId: String, attachmentId: String): File? {
        val message = messageDao.getMessageById(messageId) ?: return null
        val attachment = messageDao.getAttachments(messageId).firstOrNull { it.id == attachmentId } ?: return null
        attachment.localCachePath?.let { existingPath ->
            val existing = File(existingPath)
            if (existing.exists() && existing.isFile) return existing
        }

        val account = accountDao.getAccountById(message.accountId) ?: return null
        val folder = folderDao.getFolderById(message.folderId) ?: return null
        val creds = credentialVault.getCredentials(account.id) ?: return null

        val targetFile = tempFileManager.createAttachmentFile(attachment.filename)
        val success = withContext(Dispatchers.IO) {
            FileOutputStream(targetFile).use { output ->
                imapClient.streamAttachment(
                    config = account.toImapConfig(creds),
                    folderName = folder.fullName,
                    uid = message.uid,
                    partIndex = attachment.partIndex,
                    outputStream = output,
                    maxBytes = MAX_ATTACHMENT_DOWNLOAD_BYTES,
                )
            }
        }
        if (!success) {
            targetFile.delete()
            return null
        }
        messageDao.updateAttachmentCachePath(attachment.id, targetFile.absolutePath)
        return targetFile
    }

    suspend fun markReadIfUnread(messageId: String) {
        val message = messageDao.getMessageById(messageId) ?: return
        if (!message.isRead) {
            setReadStatus(messageId, isRead = true)
        }
    }

    suspend fun setReadStatus(messageId: String, isRead: Boolean) {
        val message = messageDao.getMessageById(messageId) ?: return
        messageDao.setReadStatus(messageId, isRead)
        folderDao.getFolderById(message.folderId)?.let { folder ->
            val unread = messageDao.countUnreadInFolder(folder.id)
            folderDao.updateSyncState(
                folderId = folder.id,
                uidValidity = folder.uidValidity,
                highestModSeq = folder.highestModSeq,
                highestSyncedUid = folder.highestSyncedUid,
                unreadCount = unread,
                totalCount = folder.totalCount,
                syncedAtMs = folder.lastSyncedAtEpochMs ?: System.currentTimeMillis(),
            )
        }
        val now = System.currentTimeMillis()
        pendingActionDao.insert(
            PendingActionEntity(
                accountId = message.accountId,
                actionType = if (isRead) {
                    PendingActionEntity.ACTION_MARK_READ
                } else {
                    PendingActionEntity.ACTION_MARK_UNREAD
                },
                folderId = message.folderId,
                messageId = message.id,
                createdAtEpochMs = now,
                updatedAtEpochMs = now,
            ),
        )
        syncScheduler.enqueueOutboxFlush()
    }

    suspend fun setStarredStatus(messageId: String, isStarred: Boolean) {
        val message = messageDao.getMessageById(messageId) ?: return
        messageDao.setFlaggedStatus(messageId, isStarred)
        val now = System.currentTimeMillis()
        pendingActionDao.insert(
            PendingActionEntity(
                accountId = message.accountId,
                actionType = if (isStarred) {
                    PendingActionEntity.ACTION_STAR
                } else {
                    PendingActionEntity.ACTION_UNSTAR
                },
                folderId = message.folderId,
                messageId = message.id,
                createdAtEpochMs = now,
                updatedAtEpochMs = now,
            ),
        )
        syncScheduler.enqueueOutboxFlush()
    }

    suspend fun moveMessageToFolder(messageId: String, targetFolderId: String): Boolean {
        val message = messageDao.getMessageById(messageId) ?: return false
        if (message.folderId == targetFolderId) return false
        val targetFolder = folderDao.getFolderById(targetFolderId) ?: return false
        optimisticMoveManager.moveMessageOptimistic(message.accountId, message.id, message.folderId, targetFolder.id)
        return true
    }

    suspend fun isMessageInTrash(messageId: String): Boolean {
        val message = messageDao.getMessageById(messageId) ?: return false
        val trashFolder = folderDao.getFolderByRole(message.accountId, MailFolderRole.TRASH.name) ?: return false
        return message.folderId == trashFolder.id
    }

    suspend fun emptyTrash(accountId: String): Int {
        val trashFolder = folderDao.getFolderByRole(accountId, MailFolderRole.TRASH.name) ?: return 0
        val account = accountDao.getAccountById(accountId) ?: return 0
        val creds = credentialVault.getCredentials(account.id) ?: error("Credentials unavailable.")
        // Ensure any recently deleted messages still in the local outbox reach IMAP Trash first.
        runCatching { syncCoordinator.flushAllPendingActions() }
        val expunged = imapClient.emptyFolder(account.toImapConfig(creds), trashFolder.fullName)
        messageDao.clearFolderMessagesWithFts(trashFolder.id)
        folderDao.updateSyncState(
            folderId = trashFolder.id,
            uidValidity = trashFolder.uidValidity,
            highestModSeq = -1L,
            highestSyncedUid = trashFolder.highestSyncedUid,
            unreadCount = 0,
            totalCount = 0,
            syncedAtMs = System.currentTimeMillis(),
        )
        return expunged
    }

    suspend fun deleteMessage(messageId: String) {
        val message = messageDao.getMessageById(messageId) ?: return
        val trashFolder = folderDao.getFolderByRole(message.accountId, MailFolderRole.TRASH.name)
        if (trashFolder != null && trashFolder.id != message.folderId) {
            optimisticMoveManager.moveMessageOptimistic(message.accountId, message.id, message.folderId, trashFolder.id)
        } else {
            val now = System.currentTimeMillis()
            messageDao.deleteMessage(messageId)
            messageDao.deleteFtsByMessageId(messageId)
            if (message.uid > 0L) {
                pendingActionDao.insert(
                    PendingActionEntity(
                        accountId = message.accountId,
                        actionType = PendingActionEntity.ACTION_DELETE,
                        folderId = message.folderId,
                        messageId = message.id,
                        payloadJson = message.uid.toString(),
                        createdAtEpochMs = now,
                        updatedAtEpochMs = now,
                    ),
                )
                syncScheduler.enqueueOutboxFlush()
            } else {
                optimisticMoveManager.rewritePendingMoveToDelete(message.accountId, messageId, now)
            }
        }
    }

    suspend fun enqueueSendMessage(accountId: String, draft: ComposeDraftInput): String {
        val built = buildHardenedMime(draft)
        val mimeFile = writeOutboxMimeFile(built.rawMimeBytes)
        val now = System.currentTimeMillis()
        pendingActionDao.insert(
            PendingActionEntity(
                accountId = accountId,
                actionType = PendingActionEntity.ACTION_SEND_MESSAGE,
                state = PendingActionEntity.STATE_QUEUED,
                generatedMessageIdHeader = built.messageIdHeader,
                rawMimeCachePath = mimeFile.absolutePath,
                createdAtEpochMs = now,
                updatedAtEpochMs = now,
            ),
        )
        syncScheduler.enqueueOutboxFlush()
        return built.messageIdHeader
    }

    suspend fun enqueueSaveDraft(accountId: String, draft: ComposeDraftInput): String {
        val built = buildHardenedMime(draft)
        val mimeFile = writeOutboxMimeFile(built.rawMimeBytes)
        val now = System.currentTimeMillis()
        pendingActionDao.insert(
            PendingActionEntity(
                accountId = accountId,
                actionType = PendingActionEntity.ACTION_SAVE_DRAFT,
                state = PendingActionEntity.STATE_QUEUED,
                generatedMessageIdHeader = built.messageIdHeader,
                rawMimeCachePath = mimeFile.absolutePath,
                createdAtEpochMs = now,
                updatedAtEpochMs = now,
            ),
        )
        syncScheduler.enqueueOutboxFlush()
        return built.messageIdHeader
    }

    private fun buildHardenedMime(draft: ComposeDraftInput) = MimeMessageBuilder.build(
        OutgoingMailDraft(
            from = MailAddress(draft.fromAddress, draft.fromDisplayName),
            to = draft.toAddresses.map { MailAddress(it) },
            cc = draft.ccAddresses.map { MailAddress(it) },
            bcc = draft.bccAddresses.map { MailAddress(it) },
            subject = draft.subject,
            plainTextBody = draft.plainTextBody,
            inReplyTo = draft.inReplyTo,
            references = draft.references,
            attachments = draft.attachments.map {
                OutgoingAttachment(it.filename, it.mimeType, it.bytes)
            },
        ),
    )

    private suspend fun writeOutboxMimeFile(rawMimeBytes: ByteArray): File = withContext(Dispatchers.IO) {
        val dir = File(context.filesDir, "outbox")
        dir.mkdirs()
        val file = File(dir, "${UUID.randomUUID()}.eml")
        file.writeBytes(rawMimeBytes)
        file
    }

    private fun folderSortOrder(role: MailFolderRole): Int = when (role) {
        MailFolderRole.INBOX -> 0
        MailFolderRole.SENT -> 1
        MailFolderRole.DRAFTS -> 2
        MailFolderRole.ARCHIVE -> 3
        MailFolderRole.JUNK -> 4
        MailFolderRole.TRASH -> 5
        MailFolderRole.CUSTOM -> 6
    }

    companion object {
        private const val MAX_ATTACHMENT_DOWNLOAD_BYTES: Long = 50L * 1024L * 1024L
        private const val PREFETCH_RECENT_LIMIT: Int = 8
        private const val PREFETCH_MAX_MESSAGE_BYTES: Long = 256L * 1024L
    }
}
