package dev.fraggelabs.smail.sync

import com.google.crypto.tink.Aead
import com.google.crypto.tink.KeyTemplates
import com.google.crypto.tink.KeysetHandle
import com.google.crypto.tink.RegistryConfiguration
import com.google.crypto.tink.aead.AeadConfig
import com.icegreen.greenmail.util.GreenMail
import com.icegreen.greenmail.util.ServerSetup
import dev.fraggelabs.smail.core.database.dao.AccountDao
import dev.fraggelabs.smail.core.database.dao.FolderDao
import dev.fraggelabs.smail.core.database.dao.LabelDao
import dev.fraggelabs.smail.core.database.dao.MessageDao
import dev.fraggelabs.smail.core.database.dao.PendingActionDao
import dev.fraggelabs.smail.core.database.entity.AccountEntity
import dev.fraggelabs.smail.core.database.entity.AliasEntity
import dev.fraggelabs.smail.core.database.entity.AttachmentEntity
import dev.fraggelabs.smail.core.database.entity.FolderEntity
import dev.fraggelabs.smail.core.database.entity.LabelEntity
import dev.fraggelabs.smail.core.database.entity.MessageBodyEntity
import dev.fraggelabs.smail.core.database.entity.MessageEntity
import dev.fraggelabs.smail.core.database.entity.MessageFtsEntity
import dev.fraggelabs.smail.core.database.entity.MessageLabelEntity
import dev.fraggelabs.smail.core.database.entity.PendingActionEntity
import dev.fraggelabs.smail.core.mail.MailAddress
import dev.fraggelabs.smail.core.mail.MailSessionFactory
import dev.fraggelabs.smail.core.mail.OutgoingMailDraft
import dev.fraggelabs.smail.core.mail.SmtpServerConfig
import dev.fraggelabs.smail.core.mail.autoconfig.TlsMode
import dev.fraggelabs.smail.core.mail.imap.ImapClient
import dev.fraggelabs.smail.core.mail.smtp.MimeMessageBuilder
import dev.fraggelabs.smail.core.mail.smtp.SmtpClient
import dev.fraggelabs.smail.core.security.crypto.AccountCredentials
import dev.fraggelabs.smail.core.security.crypto.CredentialVault
import dev.fraggelabs.smail.core.security.crypto.TinkAeadProvider
import dev.fraggelabs.smail.core.security.files.SafeTempFileManager
import dev.fraggelabs.smail.domain.model.MailTlsMode
import dev.fraggelabs.smail.domain.model.NewMessageNotificationItem
import dev.fraggelabs.smail.domain.model.SyncOutcome
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.net.Socket
import java.security.cert.X509Certificate
import javax.net.ssl.SSLEngine
import javax.net.ssl.X509ExtendedTrustManager

class SyncCoordinatorTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    private lateinit var greenMail: GreenMail
    private lateinit var sessionFactory: MailSessionFactory

    @Before
    fun setUp() {
        val imaps = ServerSetup(0, "localhost", ServerSetup.PROTOCOL_IMAPS)
        val smtps = ServerSetup(0, "localhost", ServerSetup.PROTOCOL_SMTPS)
        greenMail = GreenMail(arrayOf(imaps, smtps))
        greenMail.start()
        greenMail.setUser("alice@example.org", "alice@example.org", "secret-pass")
        greenMail.setUser("bob@example.org", "bob@example.org", "bob-pass")
        sessionFactory = MailSessionFactory(trustManager = TrustLocalGreenMailManager())
    }

    @After
    fun tearDown() {
        greenMail.stop()
    }

    @Test
    fun `scheduled sync notifies only newly arrived unread inbox messages and replays two-phase send`() = runTest {
        val accountDao = InMemoryAccountDao()
        val folderDao = InMemoryFolderDao()
        val messageDao = InMemoryMessageDao()
        val labelDao = InMemoryLabelDao()
        val pendingDao = InMemoryPendingActionDao()
        val aeadProvider = FakeAeadProvider()
        val vault = CredentialVault(
            storageFileProvider = { File(tempFolder.root, "vault.enc") },
            aeadProvider = aeadProvider,
            ioDispatcher = Dispatchers.IO,
        )
        val notifications = mutableListOf<List<NewMessageNotificationItem>>()
        val notifier = SyncNotifier { items -> notifications += items }

        val aliceAccount = AccountEntity(
            id = "acct-alice",
            emailAddress = "alice@example.org",
            displayName = "Alice",
            imapHost = "localhost",
            imapPort = greenMail.imaps.port,
            imapTlsMode = MailTlsMode.IMPLICIT_TLS.name,
            imapUsername = "alice@example.org",
            smtpHost = "localhost",
            smtpPort = greenMail.smtps.port,
            smtpTlsMode = MailTlsMode.IMPLICIT_TLS.name,
            smtpUsername = "alice@example.org",
            saveSentToImap = true,
            createdAtEpochMs = 1L,
        )
        accountDao.upsertAccount(aliceAccount)
        vault.saveCredentials("acct-alice", AccountCredentials("alice@example.org", "secret-pass"))

        val imapClient = ImapClient(sessionFactory = sessionFactory, ioDispatcher = Dispatchers.IO)
        val smtpClient = SmtpClient(sessionFactory = sessionFactory, ioDispatcher = Dispatchers.IO)
        val coordinator = SyncCoordinator(
            accountDao = accountDao,
            folderDao = folderDao,
            messageDao = messageDao,
            labelDao = labelDao,
            pendingActionDao = pendingDao,
            credentialVault = vault,
            imapClient = imapClient,
            smtpClient = smtpClient,
            syncNotifier = notifier,
            tempFileManager = SafeTempFileManager(tempFolder.root),
        )

        // Deliver baseline message BEFORE initial sync -> initial sync must NOT spam notifications!
        sendFromBob(smtpClient, "Old baseline message", "Already in mailbox")

        val firstOutcome = coordinator.syncAccounts(isScheduledSync = true)
        assertTrue(firstOutcome is SyncOutcome.Success)
        assertTrue("Initial sync should not fire notification spam", notifications.isEmpty())
        assertEquals(1, messageDao.allMessages().size)

        // Deliver a NEW unread message after baseline -> scheduled sync MUST notify exactly once!
        sendFromBob(smtpClient, "Brand new alert", "Just arrived")

        val secondOutcome = coordinator.syncAccounts(isScheduledSync = true)
        assertTrue(secondOutcome is SyncOutcome.Success)
        assertEquals(1, notifications.size)
        assertEquals("Brand new alert", notifications.first().first().subject)

        // Third sync with no new mail -> zero duplicate notifications!
        coordinator.syncAccounts(isScheduledSync = true)
        assertEquals(1, notifications.size)

        // Queue a two-phase SEND_MESSAGE outbox item and verify SMTP send + cleanup.
        val outgoing = MimeMessageBuilder.build(
            OutgoingMailDraft(
                from = MailAddress("alice@example.org", "Alice"),
                to = listOf(MailAddress("bob@example.org")),
                subject = "From outbox",
                plainTextBody = "Queued offline",
            ),
        )
        val mimeFile = File(tempFolder.root, "outbox_msg.eml").apply { writeBytes(outgoing.rawMimeBytes) }
        pendingDao.insert(
            PendingActionEntity(
                accountId = "acct-alice",
                actionType = PendingActionEntity.ACTION_SEND_MESSAGE,
                state = PendingActionEntity.STATE_QUEUED,
                generatedMessageIdHeader = outgoing.messageIdHeader,
                rawMimeCachePath = mimeFile.absolutePath,
                createdAtEpochMs = 10L,
                updatedAtEpochMs = 10L,
            ),
        )

        val flushOutcome = coordinator.flushAllPendingActions()
        assertTrue(flushOutcome is SyncOutcome.Success)
        assertTrue(pendingDao.getActionablePendingActions().isEmpty())
        assertTrue("Temp outbox file should be cleaned up", !mimeFile.exists())
        assertEquals(3, greenMail.receivedMessages.size)
    }

    private suspend fun sendFromBob(smtpClient: SmtpClient, subject: String, body: String) {
        val built = MimeMessageBuilder.build(
            OutgoingMailDraft(
                from = MailAddress("bob@example.org", "Bob"),
                to = listOf(MailAddress("alice@example.org")),
                subject = subject,
                plainTextBody = body,
            ),
        )
        smtpClient.send(
            SmtpServerConfig("localhost", greenMail.smtps.port, TlsMode.IMPLICIT_TLS, "bob@example.org", "bob-pass"),
            built.rawMimeBytes,
        )
    }

    @Test
    fun `marks accounts needing reauth when keystore decryption fails during sync`() = runTest {
        val accountDao = InMemoryAccountDao()
        val folderDao = InMemoryFolderDao()
        val messageDao = InMemoryMessageDao()
        val labelDao = InMemoryLabelDao()
        val pendingDao = InMemoryPendingActionDao()
        val aeadProvider = FakeAeadProvider()
        val vaultFile = File(tempFolder.root, "vault_fail.enc")

        val initialVault = CredentialVault({ vaultFile }, aeadProvider, Dispatchers.IO)
        initialVault.saveCredentials("acct-1", AccountCredentials("alice@example.org", "secret"))

        // Rotate key to simulate Android Keystore invalidation.
        aeadProvider.rotateKey()
        val restartFile = File(tempFolder.root, "vault_fail_restart.enc")
        vaultFile.copyTo(restartFile, overwrite = true)
        val brokenVault = CredentialVault({ restartFile }, aeadProvider, Dispatchers.IO)

        accountDao.upsertAccount(
            AccountEntity(
                id = "acct-1",
                emailAddress = "alice@example.org",
                displayName = "Alice",
                imapHost = "localhost",
                imapPort = greenMail.imaps.port,
                imapTlsMode = MailTlsMode.IMPLICIT_TLS.name,
                imapUsername = "alice@example.org",
                smtpHost = "localhost",
                smtpPort = greenMail.smtps.port,
                smtpTlsMode = MailTlsMode.IMPLICIT_TLS.name,
                smtpUsername = "alice@example.org",
                createdAtEpochMs = 1L,
            ),
        )

        val coordinator = SyncCoordinator(
            accountDao = accountDao,
            folderDao = folderDao,
            messageDao = messageDao,
            labelDao = labelDao,
            pendingActionDao = pendingDao,
            credentialVault = brokenVault,
            imapClient = ImapClient(sessionFactory = sessionFactory, ioDispatcher = Dispatchers.IO),
            smtpClient = SmtpClient(sessionFactory = sessionFactory, ioDispatcher = Dispatchers.IO),
            syncNotifier = SyncNotifier {},
            tempFileManager = SafeTempFileManager(tempFolder.root),
        )

        val outcome = coordinator.syncAccounts(isScheduledSync = true)
        assertTrue(outcome is SyncOutcome.VaultRecoveryRequired)
        assertTrue(accountDao.getAccountById("acct-1")!!.needsReauth)
    }

    @Test
    fun `folder pruning clears FTS rows and permanent outbox failure deletes temporary eml file`() = runTest {
        val accountDao = InMemoryAccountDao()
        val folderDao = InMemoryFolderDao()
        val messageDao = InMemoryMessageDao()
        val labelDao = InMemoryLabelDao()
        val pendingDao = InMemoryPendingActionDao()
        val vault = CredentialVault(
            storageFileProvider = { File(tempFolder.root, "vault_prune.enc") },
            aeadProvider = FakeAeadProvider(),
            ioDispatcher = Dispatchers.IO,
        )

        accountDao.upsertAccount(
            AccountEntity(
                id = "acct-prune",
                emailAddress = "alice@example.org",
                displayName = "Alice",
                imapHost = "localhost",
                imapPort = greenMail.imaps.port,
                imapTlsMode = MailTlsMode.IMPLICIT_TLS.name,
                imapUsername = "alice@example.org",
                smtpHost = "localhost",
                smtpPort = 1,
                smtpTlsMode = MailTlsMode.IMPLICIT_TLS.name,
                smtpUsername = "alice@example.org",
                createdAtEpochMs = 1L,
            ),
        )
        vault.saveCredentials("acct-prune", AccountCredentials("alice@example.org", "secret-pass"))
        seedStaleInboxMessage(folderDao, messageDao, "acct-prune")
        assertEquals(1, messageDao.allFtsEntries().size)

        val failedOutgoing = MimeMessageBuilder.build(
            OutgoingMailDraft(
                from = MailAddress("alice@example.org", "Alice"),
                to = listOf(MailAddress("bob@example.org")),
                subject = "Fail",
                plainTextBody = "Body",
            ),
        )
        val failedEml = File(tempFolder.root, "failed_outbox.eml").apply {
            writeBytes(failedOutgoing.rawMimeBytes)
        }
        pendingDao.insert(
            PendingActionEntity(
                accountId = "acct-prune",
                actionType = PendingActionEntity.ACTION_SEND_MESSAGE,
                state = PendingActionEntity.STATE_QUEUED,
                generatedMessageIdHeader = failedOutgoing.messageIdHeader,
                rawMimeCachePath = failedEml.absolutePath,
                retryCount = 4,
                createdAtEpochMs = 1L,
                updatedAtEpochMs = 1L,
            ),
        )

        val coordinator = SyncCoordinator(
            accountDao = accountDao,
            folderDao = folderDao,
            messageDao = messageDao,
            labelDao = labelDao,
            pendingActionDao = pendingDao,
            credentialVault = vault,
            imapClient = ImapClient(sessionFactory = sessionFactory, ioDispatcher = Dispatchers.IO),
            smtpClient = SmtpClient(sessionFactory = sessionFactory, ioDispatcher = Dispatchers.IO),
            syncNotifier = SyncNotifier {},
            tempFileManager = SafeTempFileManager(tempFolder.root),
        )

        coordinator.syncAccounts(targetAccountId = "acct-prune", isScheduledSync = false)

        assertTrue(messageDao.allMessages().isEmpty())
        assertTrue("FTS4 rows must be pruned with folder messages", messageDao.allFtsEntries().isEmpty())
        assertTrue("Failed outbox .eml must be deleted on permanent failure", !failedEml.exists())
        assertTrue(pendingDao.getActionablePendingActions().isEmpty())
    }

    @Test
    fun `replays label outbox actions and auto-discovers server IMAP keywords`() = runTest {
        val accountDao = InMemoryAccountDao()
        val folderDao = InMemoryFolderDao()
        val messageDao = InMemoryMessageDao()
        val labelDao = InMemoryLabelDao()
        val pendingDao = InMemoryPendingActionDao()
        val vault = CredentialVault(
            storageFileProvider = { File(tempFolder.root, "vault_labels.enc") },
            aeadProvider = FakeAeadProvider(),
            ioDispatcher = Dispatchers.IO,
        )
        accountDao.upsertAccount(
            AccountEntity(
                id = "acct-labels",
                emailAddress = "alice@example.org",
                displayName = "Alice",
                imapHost = "localhost",
                imapPort = greenMail.imaps.port,
                imapTlsMode = MailTlsMode.IMPLICIT_TLS.name,
                imapUsername = "alice@example.org",
                smtpHost = "localhost",
                smtpPort = greenMail.smtps.port,
                smtpTlsMode = MailTlsMode.IMPLICIT_TLS.name,
                smtpUsername = "alice@example.org",
                createdAtEpochMs = 1L,
            ),
        )
        vault.saveCredentials("acct-labels", AccountCredentials("alice@example.org", "secret-pass"))

        val imapClient = ImapClient(sessionFactory = sessionFactory, ioDispatcher = Dispatchers.IO)
        val smtpClient = SmtpClient(sessionFactory = sessionFactory, ioDispatcher = Dispatchers.IO)
        val coordinator = SyncCoordinator(
            accountDao = accountDao,
            folderDao = folderDao,
            messageDao = messageDao,
            labelDao = labelDao,
            pendingActionDao = pendingDao,
            credentialVault = vault,
            imapClient = imapClient,
            smtpClient = smtpClient,
            syncNotifier = SyncNotifier {},
            tempFileManager = SafeTempFileManager(tempFolder.root),
        )

        sendFromBob(smtpClient, "Invoice #42", "Attached receipt")
        coordinator.syncAccounts(targetAccountId = "acct-labels", isScheduledSync = false)
        val syncedMsg = messageDao.allMessages().single()

        // Queue ACTION_ADD_LABEL for keyword "receipts" and flush to IMAPS server.
        pendingDao.insert(
            PendingActionEntity(
                accountId = "acct-labels",
                actionType = PendingActionEntity.ACTION_ADD_LABEL,
                state = PendingActionEntity.STATE_QUEUED,
                folderId = syncedMsg.folderId,
                messageId = syncedMsg.id,
                payloadJson = "receipts",
                createdAtEpochMs = 10L,
                updatedAtEpochMs = 10L,
            ),
        )
        assertTrue(coordinator.flushAllPendingActions() is SyncOutcome.Success)
        assertTrue(pendingDao.getActionablePendingActions().isEmpty())

        // Simulate a fresh client syncing from server -> must auto-discover "receipts" label & link it!
        val freshLabelDao = InMemoryLabelDao()
        val freshCoordinator = SyncCoordinator(
            accountDao = accountDao,
            folderDao = InMemoryFolderDao(),
            messageDao = InMemoryMessageDao(),
            labelDao = freshLabelDao,
            pendingActionDao = InMemoryPendingActionDao(),
            credentialVault = vault,
            imapClient = imapClient,
            smtpClient = smtpClient,
            syncNotifier = SyncNotifier {},
            tempFileManager = SafeTempFileManager(tempFolder.root),
        )
        freshCoordinator.syncAccounts(targetAccountId = "acct-labels", isScheduledSync = false)
        val discoveredLabels = freshLabelDao.getLabels("acct-labels")
        assertEquals(1, discoveredLabels.size)
        assertEquals("receipts", discoveredLabels.first().imapKeyword)
        assertEquals("Receipts", discoveredLabels.first().displayName)
        assertEquals(1, freshLabelDao.allRefs().size)
    }

    @Test
    fun `prunes orphaned negative-UID optimistic rows so restored messages never duplicate`() = runTest {
        val accountDao = InMemoryAccountDao()
        val folderDao = InMemoryFolderDao()
        val messageDao = InMemoryMessageDao()
        val labelDao = InMemoryLabelDao()
        val pendingDao = InMemoryPendingActionDao()
        val vault = CredentialVault(
            storageFileProvider = { File(tempFolder.root, "vault_opt.enc") },
            aeadProvider = FakeAeadProvider(),
            ioDispatcher = Dispatchers.IO,
        )
        accountDao.upsertAccount(
            AccountEntity(
                id = "acct-opt",
                emailAddress = "alice@example.org",
                displayName = "Alice",
                imapHost = "localhost",
                imapPort = greenMail.imaps.port,
                imapTlsMode = MailTlsMode.IMPLICIT_TLS.name,
                imapUsername = "alice@example.org",
                smtpHost = "localhost",
                smtpPort = greenMail.smtps.port,
                smtpTlsMode = MailTlsMode.IMPLICIT_TLS.name,
                smtpUsername = "alice@example.org",
                createdAtEpochMs = 1L,
            ),
        )
        vault.saveCredentials("acct-opt", AccountCredentials("alice@example.org", "secret-pass"))

        val imapClient = ImapClient(sessionFactory = sessionFactory, ioDispatcher = Dispatchers.IO)
        val smtpClient = SmtpClient(sessionFactory = sessionFactory, ioDispatcher = Dispatchers.IO)
        val coordinator = SyncCoordinator(
            accountDao = accountDao,
            folderDao = folderDao,
            messageDao = messageDao,
            labelDao = labelDao,
            pendingActionDao = pendingDao,
            credentialVault = vault,
            imapClient = imapClient,
            smtpClient = smtpClient,
            syncNotifier = SyncNotifier {},
            tempFileManager = SafeTempFileManager(tempFolder.root),
        )

        sendFromBob(smtpClient, "Restored email", "Body")
        coordinator.syncAccounts(targetAccountId = "acct-opt", isScheduledSync = false)
        val realMsg = messageDao.allMessages().single()

        // Seed an orphaned negative-UID optimistic duplicate in INBOX (no matching pending move).
        val orphan = realMsg.copy(id = "${realMsg.folderId}:-9999", uid = -9999L)
        messageDao.upsertMessage(orphan)
        assertEquals(2, messageDao.allMessages().size)

        // Next sync must self-heal and prune the orphaned negative-UID duplicate even when unchanged!
        coordinator.syncAccounts(targetAccountId = "acct-opt", isScheduledSync = false)
        assertEquals(1, messageDao.allMessages().size)
        assertEquals(realMsg.id, messageDao.allMessages().single().id)
    }

    private suspend fun seedStaleInboxMessage(
        folderDao: InMemoryFolderDao,
        messageDao: InMemoryMessageDao,
        accountId: String,
    ) {
        val inboxId = "$accountId:INBOX"
        folderDao.upsertFolder(
            FolderEntity(
                id = inboxId,
                accountId = accountId,
                fullName = "INBOX",
                displayName = "Inbox",
                role = "INBOX",
                delimiter = "/",
                uidValidity = 1L,
                highestModSeq = 1L,
                highestSyncedUid = 10L,
                unreadCount = 1,
                totalCount = 1,
            ),
        )
        val staleMsg = MessageEntity(
            id = "$inboxId:99",
            accountId = accountId,
            folderId = inboxId,
            uid = 99L,
            threadKey = "thread-stale-99",
            subject = "Stale message",
            fromName = "Bob",
            fromAddress = "bob@example.org",
            snippet = "Should vanish from FTS",
            sentAtEpochMs = 1L,
            receivedAtEpochMs = 1L,
            sizeBytes = 10L,
            isRead = false,
            isFlagged = false,
            isDraft = false,
            hasAttachments = false,
            isBodyFetched = false,
        )
        messageDao.upsertMessagesWithFts(
            listOf(staleMsg),
            listOf(
                MessageFtsEntity(
                    messageId = staleMsg.id,
                    accountId = accountId,
                    subject = staleMsg.subject,
                    fromDisplay = "Bob",
                    recipients = "alice@example.org",
                    bodyText = staleMsg.snippet,
                ),
            ),
        )
    }

    private class FakeAeadProvider : TinkAeadProvider {
        private var current: Aead = newAead()
        override fun getOrCreateAead(): Aead = current
        override fun clearKeyset() {
            current = newAead()
        }

        fun rotateKey() {
            current = newAead()
        }

        private fun newAead(): Aead {
            AeadConfig.register()
            return KeysetHandle.generateNew(KeyTemplates.get("AES256_GCM"))
                .getPrimitive(RegistryConfiguration.get(), Aead::class.java)
        }
    }

    private class TrustLocalGreenMailManager : X509ExtendedTrustManager() {
        override fun checkClientTrusted(chain: Array<out X509Certificate>?, authType: String?) = Unit
        override fun checkServerTrusted(chain: Array<out X509Certificate>?, authType: String?) = Unit
        override fun checkClientTrusted(chain: Array<out X509Certificate>?, authType: String?, socket: Socket?) = Unit
        override fun checkServerTrusted(chain: Array<out X509Certificate>?, authType: String?, socket: Socket?) = Unit
        override fun checkClientTrusted(
            chain: Array<out X509Certificate>?,
            authType: String?,
            engine: SSLEngine?,
        ) = Unit

        override fun checkServerTrusted(
            chain: Array<out X509Certificate>?,
            authType: String?,
            engine: SSLEngine?,
        ) = Unit

        override fun getAcceptedIssuers(): Array<X509Certificate> = emptyArray()
    }

    private class InMemoryAccountDao : AccountDao {
        private val accounts = linkedMapOf<String, AccountEntity>()
        private val aliases = linkedMapOf<String, AliasEntity>()
        override fun observeAllAccounts(): Flow<List<AccountEntity>> = flowOf(accounts.values.toList())
        override suspend fun getAllAccounts(): List<AccountEntity> = accounts.values.toList()
        override suspend fun getAccountById(accountId: String): AccountEntity? = accounts[accountId]
        override fun observeAccount(accountId: String): Flow<AccountEntity?> = flowOf(accounts[accountId])
        override suspend fun upsertAccount(account: AccountEntity) {
            accounts[account.id] = account
        }

        override suspend fun setNeedsReauth(accountId: String, needsReauth: Boolean) {
            accounts[accountId]?.let { accounts[accountId] = it.copy(needsReauth = needsReauth) }
        }

        override suspend fun markAllAccountsNeedReauth() {
            accounts.keys.forEach { id -> accounts[id] = accounts[id]!!.copy(needsReauth = true) }
        }

        override suspend fun setSaveSentToImap(accountId: String, enabled: Boolean) {
            accounts[accountId]?.let { accounts[accountId] = it.copy(saveSentToImap = enabled) }
        }

        override suspend fun updateLastSyncedAt(accountId: String, syncedAtMs: Long) {
            accounts[accountId]?.let { accounts[accountId] = it.copy(lastSyncedAtEpochMs = syncedAtMs) }
        }

        override suspend fun deleteAccount(accountId: String) {
            accounts.remove(accountId)
        }

        override fun observeAliases(accountId: String): Flow<List<AliasEntity>> =
            flowOf(aliases.values.filter { it.accountId == accountId })

        override suspend fun getAliases(accountId: String): List<AliasEntity> =
            aliases.values.filter { it.accountId == accountId }

        override suspend fun upsertAlias(alias: AliasEntity) {
            aliases[alias.id] = alias
        }

        override suspend fun deleteAlias(aliasId: String) {
            aliases.remove(aliasId)
        }
    }

    private class InMemoryFolderDao : FolderDao {
        private val folders = linkedMapOf<String, FolderEntity>()
        override fun observeFolders(accountId: String): Flow<List<FolderEntity>> =
            flowOf(folders.values.filter { it.accountId == accountId })

        override suspend fun getFolders(accountId: String): List<FolderEntity> =
            folders.values.filter { it.accountId == accountId }

        override suspend fun getFolderById(folderId: String): FolderEntity? = folders[folderId]
        override suspend fun getFolderByRole(accountId: String, role: String): FolderEntity? =
            folders.values.firstOrNull { it.accountId == accountId && it.role == role }

        override suspend fun upsertFolders(folders: List<FolderEntity>) {
            folders.forEach { this.folders[it.id] = it }
        }

        override suspend fun upsertFolder(folder: FolderEntity) {
            folders[folder.id] = folder
        }

        override suspend fun updateSyncState(
            folderId: String,
            uidValidity: Long,
            highestModSeq: Long,
            highestSyncedUid: Long,
            unreadCount: Int,
            totalCount: Int,
            syncedAtMs: Long,
        ) {
            folders[folderId]?.let {
                folders[folderId] = it.copy(
                    uidValidity = uidValidity,
                    highestModSeq = highestModSeq,
                    highestSyncedUid = highestSyncedUid,
                    unreadCount = unreadCount,
                    totalCount = totalCount,
                    lastSyncedAtEpochMs = syncedAtMs,
                )
            }
        }

        override suspend fun deleteFolder(folderId: String) {
            folders.remove(folderId)
        }

        override suspend fun getRemovedFolderIds(accountId: String, activeFolderIds: List<String>): List<String> =
            folders.values.filter { it.accountId == accountId && it.id !in activeFolderIds }.map { it.id }

        override suspend fun pruneRemovedFolders(accountId: String, activeFolderIds: List<String>) {
            folders.entries.removeIf { it.value.accountId == accountId && it.key !in activeFolderIds }
        }
    }

    private class InMemoryMessageDao : MessageDao {
        private val messages = linkedMapOf<String, MessageEntity>()
        private val bodies = linkedMapOf<String, MessageBodyEntity>()
        private val attachments = linkedMapOf<String, AttachmentEntity>()
        private val ftsEntries = linkedMapOf<String, MessageFtsEntity>()

        fun allMessages(): List<MessageEntity> = messages.values.toList()
        fun allFtsEntries(): List<MessageFtsEntity> = ftsEntries.values.toList()
        override fun observeMessagesInFolder(folderId: String): Flow<List<MessageEntity>> =
            flowOf(messages.values.filter { it.folderId == folderId })

        override fun observeStarredMessages(accountId: String): Flow<List<MessageEntity>> =
            flowOf(messages.values.filter { it.accountId == accountId && it.isFlagged })

        override fun observeStarredCount(accountId: String): Flow<Int> =
            flowOf(messages.values.count { it.accountId == accountId && it.isFlagged })

        override fun observeThreadMessages(accountId: String, threadKey: String): Flow<List<MessageEntity>> =
            flowOf(messages.values.filter { it.accountId == accountId && it.threadKey == threadKey })

        override suspend fun getMessageById(messageId: String): MessageEntity? = messages[messageId]
        override fun observeMessage(messageId: String): Flow<MessageEntity?> = flowOf(messages[messageId])
        override suspend fun getMessageBody(messageId: String): MessageBodyEntity? = bodies[messageId]
        override fun observeMessageBody(messageId: String): Flow<MessageBodyEntity?> = flowOf(bodies[messageId])
        override fun observeAttachments(messageId: String): Flow<List<AttachmentEntity>> =
            flowOf(attachments.values.filter { it.messageId == messageId })

        override suspend fun getAttachments(messageId: String): List<AttachmentEntity> =
            attachments.values.filter { it.messageId == messageId }

        override suspend fun getMessageIdsForAccount(accountId: String): List<String> =
            messages.values.filter { it.accountId == accountId }.map { it.id }

        override suspend fun getMessageIdsInFolder(folderId: String): List<String> =
            messages.values.filter { it.folderId == folderId }.map { it.id }

        override suspend fun getMessageIdsByUids(folderId: String, uids: List<Long>): List<String> =
            messages.values.filter { it.folderId == folderId && it.uid in uids }.map { it.id }

        override suspend fun getAttachmentCachePathsForAccount(accountId: String): List<String> {
            val msgIds = getMessageIdsForAccount(accountId).toSet()
            return attachments.values.filter { it.messageId in msgIds }.mapNotNull { it.localCachePath }
        }

        override suspend fun getUidsInFolder(folderId: String): List<Long> =
            messages.values.filter { it.folderId == folderId }.map { it.uid }

        override suspend fun getUnfetchedSmallMessages(
            folderId: String,
            maxSizeBytes: Long,
            limit: Int,
        ): List<MessageEntity> = messages.values
            .filter { it.folderId == folderId && !it.isBodyFetched && it.sizeBytes <= maxSizeBytes }
            .sortedWith(compareByDescending<MessageEntity> { it.receivedAtEpochMs }.thenByDescending { it.uid })
            .take(limit)

        override suspend fun countUnreadInFolder(folderId: String): Int =
            messages.values.count { it.folderId == folderId && !it.isRead }

        override suspend fun upsertMessages(messages: List<MessageEntity>) {
            messages.forEach { this.messages[it.id] = it }
        }

        override suspend fun upsertMessage(message: MessageEntity) {
            messages[message.id] = message
        }

        override suspend fun upsertBody(body: MessageBodyEntity) {
            bodies[body.messageId] = body
        }

        override suspend fun upsertAttachments(attachments: List<AttachmentEntity>) {
            attachments.forEach { this.attachments[it.id] = it }
        }

        override suspend fun updateAttachmentCachePath(attachmentId: String, localPath: String?) {
            attachments[attachmentId]?.let { attachments[attachmentId] = it.copy(localCachePath = localPath) }
        }

        override suspend fun markBodyFetched(messageId: String) {
            messages[messageId]?.let { messages[messageId] = it.copy(isBodyFetched = true) }
        }

        override suspend fun markBodyFetchedWithSnippet(messageId: String, snippet: String) {
            messages[messageId]?.let { messages[messageId] = it.copy(isBodyFetched = true, snippet = snippet) }
        }

        override suspend fun setReadStatus(messageId: String, isRead: Boolean) {
            messages[messageId]?.let { messages[messageId] = it.copy(isRead = isRead) }
        }

        override suspend fun setFlaggedStatus(messageId: String, isFlagged: Boolean) {
            messages[messageId]?.let { messages[messageId] = it.copy(isFlagged = isFlagged) }
        }

        override suspend fun updateFlagsByUid(folderId: String, uid: Long, isRead: Boolean, isFlagged: Boolean) {
            messages.values.firstOrNull { it.folderId == folderId && it.uid == uid }?.let {
                messages[it.id] = it.copy(isRead = isRead, isFlagged = isFlagged)
            }
        }

        override suspend fun deleteMessage(messageId: String) {
            messages.remove(messageId)
        }

        override suspend fun deleteByUids(folderId: String, uids: List<Long>) {
            messages.entries.removeIf { it.value.folderId == folderId && it.value.uid in uids }
        }

        override suspend fun clearFolderMessages(folderId: String) {
            messages.entries.removeIf { it.value.folderId == folderId }
        }

        override suspend fun insertFtsEntries(entries: List<MessageFtsEntity>) {
            entries.forEach { ftsEntries[it.messageId] = it }
        }

        override suspend fun deleteFtsByMessageId(messageId: String) {
            ftsEntries.remove(messageId)
        }

        override suspend fun deleteFtsByMessageIds(messageIds: List<String>) {
            messageIds.forEach { ftsEntries.remove(it) }
        }

        override suspend fun clearFtsForAccount(accountId: String) {
            ftsEntries.entries.removeIf { it.value.accountId == accountId }
        }

        override suspend fun searchMessages(
            accountId: String,
            ftsQuery: String,
            likePattern: String,
            limit: Int,
        ): List<MessageEntity> = emptyList()
    }

    private class InMemoryLabelDao : LabelDao {
        private val labels = linkedMapOf<String, LabelEntity>()
        private val refs = linkedSetOf<MessageLabelEntity>()

        fun allRefs(): Set<MessageLabelEntity> = refs.toSet()

        override fun observeLabels(accountId: String): Flow<List<LabelEntity>> =
            flowOf(labels.values.filter { it.accountId == accountId })

        override suspend fun getLabels(accountId: String): List<LabelEntity> =
            labels.values.filter { it.accountId == accountId }

        override suspend fun getLabelById(labelId: String): LabelEntity? = labels[labelId]

        override suspend fun upsertLabel(label: LabelEntity) {
            labels[label.id] = label
        }

        override suspend fun upsertLabels(labels: List<LabelEntity>) {
            labels.forEach { this.labels[it.id] = it }
        }

        override suspend fun updateLabelAppearance(labelId: String, displayName: String, colorArgb: Long) {
            labels[labelId]?.let {
                labels[labelId] = it.copy(displayName = displayName, colorArgb = colorArgb)
            }
        }

        override suspend fun deleteLabel(labelId: String) {
            labels.remove(labelId)
            refs.removeIf { it.labelId == labelId }
        }

        override fun observeMessageLabelsForAccount(accountId: String): Flow<List<MessageLabelEntity>> {
            val accountLabelIds = labels.values.filter { it.accountId == accountId }.map { it.id }.toSet()
            return flowOf(refs.filter { it.labelId in accountLabelIds })
        }

        override fun observeLabelsForMessage(messageId: String): Flow<List<LabelEntity>> {
            val ids = refs.filter { it.messageId == messageId }.map { it.labelId }.toSet()
            return flowOf(labels.values.filter { it.id in ids })
        }

        override fun observeMessagesWithLabel(accountId: String, labelId: String): Flow<List<MessageEntity>> =
            flowOf(emptyList())

        override suspend fun getLabelIdsForMessage(messageId: String): List<String> =
            refs.filter { it.messageId == messageId }.map { it.labelId }

        override suspend fun addMessageLabel(ref: MessageLabelEntity) {
            refs.add(ref)
        }

        override suspend fun addMessageLabels(refs: List<MessageLabelEntity>) {
            this.refs.addAll(refs)
        }

        override suspend fun removeMessageLabel(messageId: String, labelId: String) {
            refs.removeIf { it.messageId == messageId && it.labelId == labelId }
        }

        override suspend fun clearLabelsForMessage(messageId: String) {
            refs.removeIf { it.messageId == messageId }
        }
    }

    private class InMemoryPendingActionDao : PendingActionDao {
        private var nextId = 1L
        private val actions = linkedMapOf<Long, PendingActionEntity>()
        override suspend fun getActionablePendingActions(): List<PendingActionEntity> =
            actions.values.filter { it.state != PendingActionEntity.STATE_FAILED_PERMANENT }

        override suspend fun getActionableForAccount(accountId: String): List<PendingActionEntity> =
            actions.values.filter {
                it.accountId == accountId && it.state != PendingActionEntity.STATE_FAILED_PERMANENT
            }

        override suspend fun getOutboxMimePathsForAccount(accountId: String): List<String> =
            actions.values.filter { it.accountId == accountId }.mapNotNull { it.rawMimeCachePath }

        override suspend fun insert(action: PendingActionEntity): Long {
            val id = nextId++
            actions[id] = action.copy(id = id)
            return id
        }

        override suspend fun updateState(
            id: Long,
            state: String,
            retryCount: Int,
            lastError: String?,
            updatedAtMs: Long,
        ) {
            actions[id]?.let {
                actions[id] = it.copy(
                    state = state,
                    retryCount = retryCount,
                    lastError = lastError,
                    updatedAtEpochMs = updatedAtMs,
                )
            }
        }

        override suspend fun delete(id: Long) {
            actions.remove(id)
        }
    }
}
