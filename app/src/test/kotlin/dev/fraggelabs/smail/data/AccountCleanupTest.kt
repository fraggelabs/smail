package dev.fraggelabs.smail.data

import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import com.google.crypto.tink.Aead
import com.google.crypto.tink.KeyTemplates
import com.google.crypto.tink.KeysetHandle
import com.google.crypto.tink.RegistryConfiguration
import com.google.crypto.tink.aead.AeadConfig
import dev.fraggelabs.smail.core.database.dao.AccountDao
import dev.fraggelabs.smail.core.database.dao.MessageDao
import dev.fraggelabs.smail.core.database.dao.PendingActionDao
import dev.fraggelabs.smail.core.database.entity.AccountEntity
import dev.fraggelabs.smail.core.database.entity.AliasEntity
import dev.fraggelabs.smail.core.database.entity.AttachmentEntity
import dev.fraggelabs.smail.core.database.entity.MessageBodyEntity
import dev.fraggelabs.smail.core.database.entity.MessageEntity
import dev.fraggelabs.smail.core.database.entity.MessageFtsEntity
import dev.fraggelabs.smail.core.database.entity.PendingActionEntity
import dev.fraggelabs.smail.core.mail.MailSessionFactory
import dev.fraggelabs.smail.core.mail.autoconfig.AutoconfigResolver
import dev.fraggelabs.smail.core.mail.imap.ImapClient
import dev.fraggelabs.smail.core.mail.smtp.SmtpClient
import dev.fraggelabs.smail.core.security.crypto.AccountCredentials
import dev.fraggelabs.smail.core.security.crypto.CredentialVault
import dev.fraggelabs.smail.core.security.crypto.TinkAeadProvider
import dev.fraggelabs.smail.domain.model.MailTlsMode
import dev.fraggelabs.smail.domain.model.SyncInterval
import dev.fraggelabs.smail.sync.SyncScheduleController
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

class AccountCleanupTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    @Test
    fun `deleteAccount clears FTS4 rows and wipes account attachments, inline CIDs, and outbox files`() = runTest {
        val cacheDir = tempFolder.newFolder("cache")
        val filesDir = tempFolder.newFolder("files")
        val attachmentsDir = File(cacheDir, "attachments").apply { mkdirs() }
        val inlineCidDir = File(cacheDir, "inline_cid").apply { mkdirs() }
        val outboxDir = File(filesDir, "outbox").apply { mkdirs() }
        val outsideFile = File(tempFolder.root, "do_not_delete.txt").apply { writeText("keep") }

        val acct1Attachment = File(attachmentsDir, "acct1_secret.pdf").apply { writeText("secret pdf") }
        val acct2Attachment = File(attachmentsDir, "acct2_keep.pdf").apply { writeText("keep pdf") }

        val acct1CidDir = File(inlineCidDir, "msg-acct-1".hashCode().toString()).apply { mkdirs() }
        val acct1CidFile = File(acct1CidDir, "logo.bin").apply { writeBytes(byteArrayOf(1, 2, 3)) }
        val acct2CidDir = File(inlineCidDir, "msg-acct-2".hashCode().toString()).apply { mkdirs() }
        val acct2CidFile = File(acct2CidDir, "logo.bin").apply { writeBytes(byteArrayOf(4, 5, 6)) }

        val acct1Outbox = File(outboxDir, "pending1.eml").apply { writeText("eml1") }
        val acct2Outbox = File(outboxDir, "pending2.eml").apply { writeText("eml2") }

        val accountDao = FakeAccountDao()
        val messageDao = FakeMessageDao()
        val pendingDao = FakePendingDao()
        val scheduler = FakeScheduler()
        val vault = CredentialVault(
            storageFileProvider = { File(tempFolder.root, "vault.enc") },
            aeadProvider = FakeAeadProvider(),
            ioDispatcher = Dispatchers.IO,
        )
        val dsScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
        val settingsRepo = SettingsRepository(
            preferencesDataStore = PreferenceDataStoreFactory.create(scope = dsScope) {
                File(tempFolder.root, "settings.preferences_pb")
            },
            syncScheduler = scheduler,
        )

        val repo = AccountRepository(
            accountDao = accountDao,
            messageDao = messageDao,
            pendingActionDao = pendingDao,
            credentialVault = vault,
            autoconfigResolver = AutoconfigResolver(),
            imapClient = ImapClient(MailSessionFactory()),
            smtpClient = SmtpClient(MailSessionFactory()),
            settingsRepository = settingsRepo,
            syncScheduler = scheduler,
            localStorageCleaner = AccountLocalStorageCleaner(cacheDir = cacheDir, filesDir = filesDir),
        )

        try {
            seedTwoAccounts(
                accountDao,
                messageDao,
                pendingDao,
                vault,
                acct1Attachment,
                acct2Attachment,
                outsideFile,
                acct1Outbox,
                acct2Outbox,
            )

            // Delete account 1 while account 2 remains active
            repo.deleteAccount("acct-1")

            assertFalse("acct-1 FTS rows must be deleted", messageDao.hasFtsForAccount("acct-1"))
            assertTrue("acct-2 FTS rows must remain intact", messageDao.hasFtsForAccount("acct-2"))
            assertFalse("acct-1 credentials must be removed", vault.hasCredentials("acct-1"))
            assertTrue("acct-2 credentials must remain intact", vault.hasCredentials("acct-2"))
            assertFalse("acct-1 cached attachment must be deleted", acct1Attachment.exists())
            assertFalse("acct-1 inline CID file must be deleted", acct1CidFile.exists())
            assertFalse("acct-1 outbox .eml must be deleted", acct1Outbox.exists())
            assertTrue("acct-2 cached attachment must stay intact", acct2Attachment.exists())
            assertTrue("acct-2 inline CID file must stay intact", acct2CidFile.exists())
            assertTrue("acct-2 outbox .eml must stay intact", acct2Outbox.exists())
            assertTrue("File outside sandbox must NEVER be deleted", outsideFile.exists())
            assertEquals(0, scheduler.cancelCount)

            // Delete final account (acct-2) -> cancels periodic schedule and sweeps any orphan files
            val orphanFile = File(attachmentsDir, "orphan.bin").apply { writeText("orphan") }
            repo.deleteAccount("acct-2")

            assertFalse(messageDao.hasFtsForAccount("acct-2"))
            assertFalse(acct2Attachment.exists())
            assertFalse(acct2CidFile.exists())
            assertFalse(acct2Outbox.exists())
            assertFalse("Orphaned cache files must be swept when last account is removed", orphanFile.exists())
            assertEquals(1, scheduler.cancelCount)
        } finally {
            dsScope.cancel()
        }
    }

    @Suppress("LongParameterList")
    private suspend fun seedTwoAccounts(
        accountDao: FakeAccountDao,
        messageDao: FakeMessageDao,
        pendingDao: FakePendingDao,
        vault: CredentialVault,
        acct1Attachment: File,
        acct2Attachment: File,
        outsideFile: File,
        acct1Outbox: File,
        acct2Outbox: File,
    ) {
        accountDao.upsertAccount(testAccount("acct-1", "a@example.org"))
        accountDao.upsertAccount(testAccount("acct-2", "b@example.org"))
        vault.saveCredentials("acct-1", AccountCredentials("a@example.org", "pass1"))
        vault.saveCredentials("acct-2", AccountCredentials("b@example.org", "pass2"))
        messageDao.seedMessage("msg-acct-1", "acct-1", "Confidential A", acct1Attachment.absolutePath)
        messageDao.seedAttachmentPath("msg-acct-1", outsideFile.absolutePath)
        messageDao.seedMessage("msg-acct-2", "acct-2", "Confidential B", acct2Attachment.absolutePath)
        pendingDao.insert(
            PendingActionEntity(
                accountId = "acct-1",
                actionType = PendingActionEntity.ACTION_SEND_MESSAGE,
                rawMimeCachePath = acct1Outbox.absolutePath,
                createdAtEpochMs = 1L,
                updatedAtEpochMs = 1L,
            ),
        )
        pendingDao.insert(
            PendingActionEntity(
                accountId = "acct-2",
                actionType = PendingActionEntity.ACTION_SEND_MESSAGE,
                rawMimeCachePath = acct2Outbox.absolutePath,
                createdAtEpochMs = 1L,
                updatedAtEpochMs = 1L,
            ),
        )
    }

    private fun testAccount(id: String, email: String) = AccountEntity(
        id = id,
        emailAddress = email,
        displayName = email,
        imapHost = "imap.example.org",
        imapPort = 993,
        imapTlsMode = MailTlsMode.IMPLICIT_TLS.name,
        imapUsername = email,
        smtpHost = "smtp.example.org",
        smtpPort = 465,
        smtpTlsMode = MailTlsMode.IMPLICIT_TLS.name,
        smtpUsername = email,
        createdAtEpochMs = 1L,
    )

    private class FakeScheduler : SyncScheduleController {
        var cancelCount = 0
        override fun applyPeriodicSchedule(interval: SyncInterval) = Unit
        override fun cancelPeriodicSchedule() {
            cancelCount++
        }

        override fun enqueueImmediateSync(accountId: String?) = Unit
        override fun enqueueOutboxFlush() = Unit
    }

    private class FakeAeadProvider : TinkAeadProvider {
        private var current: Aead = create()
        override fun getOrCreateAead(): Aead = current
        override fun clearKeyset() {
            current = create()
        }

        private fun create(): Aead {
            AeadConfig.register()
            return KeysetHandle.generateNew(KeyTemplates.get("AES256_GCM"))
                .getPrimitive(RegistryConfiguration.get(), Aead::class.java)
        }
    }

    private class FakeAccountDao : AccountDao {
        private val accounts = linkedMapOf<String, AccountEntity>()
        private val aliases = linkedMapOf<String, AliasEntity>()
        override fun observeAllAccounts(): Flow<List<AccountEntity>> = flowOf(accounts.values.toList())
        override suspend fun getAllAccounts(): List<AccountEntity> = accounts.values.toList()
        override suspend fun getAccountById(accountId: String): AccountEntity? = accounts[accountId]
        override fun observeAccount(accountId: String): Flow<AccountEntity?> = flowOf(accounts[accountId])
        override suspend fun upsertAccount(account: AccountEntity) {
            accounts[account.id] = account
        }

        override suspend fun setNeedsReauth(accountId: String, needsReauth: Boolean) = Unit
        override suspend fun markAllAccountsNeedReauth() = Unit
        override suspend fun setSaveSentToImap(accountId: String, enabled: Boolean) = Unit
        override suspend fun updateLastSyncedAt(accountId: String, syncedAtMs: Long) = Unit
        override suspend fun deleteAccount(accountId: String) {
            accounts.remove(accountId)
        }

        override fun observeAliases(accountId: String): Flow<List<AliasEntity>> = flowOf(emptyList())
        override suspend fun getAliases(accountId: String): List<AliasEntity> = emptyList()
        override suspend fun upsertAlias(alias: AliasEntity) {
            aliases[alias.id] = alias
        }

        override suspend fun deleteAlias(aliasId: String) {
            aliases.remove(aliasId)
        }
    }

    private class FakeMessageDao : MessageDao {
        private val messages = linkedMapOf<String, MessageEntity>()
        private val attachments = mutableListOf<AttachmentEntity>()
        private val fts = mutableListOf<MessageFtsEntity>()

        fun seedMessage(id: String, accountId: String, subject: String, attachmentPath: String) {
            messages[id] = MessageEntity(
                id = id,
                accountId = accountId,
                folderId = "$accountId:INBOX",
                uid = 1L,
                threadKey = "thread-$id",
                subject = subject,
                fromName = "Sender",
                fromAddress = "sender@example.org",
                snippet = subject,
                sentAtEpochMs = 1L,
                receivedAtEpochMs = 1L,
                sizeBytes = 10L,
                isRead = true,
                isFlagged = false,
                isDraft = false,
                hasAttachments = true,
                isBodyFetched = true,
            )
            seedAttachmentPath(id, attachmentPath)
            fts += MessageFtsEntity(id, accountId, subject, "Sender", "to", subject)
        }

        fun seedAttachmentPath(messageId: String, path: String) {
            attachments += AttachmentEntity(
                id = "$messageId:${attachments.size}",
                messageId = messageId,
                partIndex = attachments.size,
                contentId = null,
                filename = File(path).name,
                mimeType = "application/pdf",
                sizeBytes = 10L,
                isInline = false,
                localCachePath = path,
            )
        }

        fun hasFtsForAccount(accountId: String): Boolean = fts.any { it.accountId == accountId }

        override fun observeMessagesInFolder(folderId: String): Flow<List<MessageEntity>> = flowOf(emptyList())
        override fun observeStarredMessages(accountId: String): Flow<List<MessageEntity>> = flowOf(emptyList())
        override fun observeStarredCount(accountId: String): Flow<Int> = flowOf(0)
        override fun observeThreadMessages(accountId: String, threadKey: String): Flow<List<MessageEntity>> =
            flowOf(emptyList())

        override suspend fun getMessageById(messageId: String): MessageEntity? = messages[messageId]
        override fun observeMessage(messageId: String): Flow<MessageEntity?> = flowOf(messages[messageId])
        override suspend fun getMessageBody(messageId: String): MessageBodyEntity? = null
        override fun observeMessageBody(messageId: String): Flow<MessageBodyEntity?> = flowOf(null)
        override fun observeAttachments(messageId: String): Flow<List<AttachmentEntity>> = flowOf(emptyList())
        override suspend fun getAttachments(messageId: String): List<AttachmentEntity> =
            attachments.filter { it.messageId == messageId }

        override suspend fun getMessageIdsForAccount(accountId: String): List<String> =
            messages.values.filter { it.accountId == accountId }.map { it.id }

        override suspend fun getMessageIdsInFolder(folderId: String): List<String> =
            messages.values.filter { it.folderId == folderId }.map { it.id }

        override suspend fun getMessageIdsByUids(folderId: String, uids: List<Long>): List<String> =
            messages.values.filter { it.folderId == folderId && it.uid in uids }.map { it.id }

        override suspend fun getAttachmentCachePathsForAccount(accountId: String): List<String> {
            val ids = getMessageIdsForAccount(accountId).toSet()
            return attachments.filter { it.messageId in ids }.mapNotNull { it.localCachePath }
        }

        override suspend fun getUidsInFolder(folderId: String): List<Long> = emptyList()
        override suspend fun getUnfetchedSmallMessages(
            folderId: String,
            maxSizeBytes: Long,
            limit: Int,
        ): List<MessageEntity> = emptyList()

        override suspend fun countUnreadInFolder(folderId: String): Int = 0
        override suspend fun upsertMessages(messages: List<MessageEntity>) = Unit
        override suspend fun upsertMessage(message: MessageEntity) = Unit
        override suspend fun upsertBody(body: MessageBodyEntity) = Unit
        override suspend fun upsertAttachments(attachments: List<AttachmentEntity>) = Unit
        override suspend fun updateAttachmentCachePath(attachmentId: String, localPath: String?) = Unit
        override suspend fun markBodyFetched(messageId: String) = Unit
        override suspend fun markBodyFetchedWithSnippet(messageId: String, snippet: String) = Unit
        override suspend fun setReadStatus(messageId: String, isRead: Boolean) = Unit
        override suspend fun setFlaggedStatus(messageId: String, isFlagged: Boolean) = Unit
        override suspend fun updateFlagsByUid(folderId: String, uid: Long, isRead: Boolean, isFlagged: Boolean) = Unit
        override suspend fun deleteMessage(messageId: String) {
            messages.remove(messageId)
        }

        override suspend fun deleteByUids(folderId: String, uids: List<Long>) = Unit
        override suspend fun clearFolderMessages(folderId: String) = Unit
        override suspend fun insertFtsEntries(entries: List<MessageFtsEntity>) {
            fts += entries
        }

        override suspend fun deleteFtsByMessageId(messageId: String) {
            fts.removeIf { it.messageId == messageId }
        }

        override suspend fun deleteFtsByMessageIds(messageIds: List<String>) {
            fts.removeIf { it.messageId in messageIds }
        }

        override suspend fun clearFtsForAccount(accountId: String) {
            fts.removeIf { it.accountId == accountId }
        }

        override suspend fun searchMessages(
            accountId: String,
            ftsQuery: String,
            likePattern: String,
            limit: Int,
        ): List<MessageEntity> = emptyList()
    }

    private class FakePendingDao : PendingActionDao {
        private var nextId = 1L
        private val items = mutableListOf<PendingActionEntity>()
        override suspend fun getActionablePendingActions(): List<PendingActionEntity> = items.toList()
        override suspend fun getActionableForAccount(accountId: String): List<PendingActionEntity> =
            items.filter { it.accountId == accountId }

        override suspend fun getOutboxMimePathsForAccount(accountId: String): List<String> =
            items.filter { it.accountId == accountId }.mapNotNull { it.rawMimeCachePath }

        override suspend fun insert(action: PendingActionEntity): Long {
            val id = nextId++
            items += action.copy(id = id)
            return id
        }

        override suspend fun updateState(
            id: Long,
            state: String,
            retryCount: Int,
            lastError: String?,
            updatedAtMs: Long,
        ) = Unit

        override suspend fun delete(id: Long) {
            items.removeIf { it.id == id }
        }
    }
}
