package dev.fraggelabs.smail.data

import dev.fraggelabs.smail.core.database.dao.AccountDao
import dev.fraggelabs.smail.core.database.dao.MessageDao
import dev.fraggelabs.smail.core.database.dao.PendingActionDao
import dev.fraggelabs.smail.core.database.entity.AccountEntity
import dev.fraggelabs.smail.core.database.entity.AliasEntity
import dev.fraggelabs.smail.core.mail.ImapServerConfig
import dev.fraggelabs.smail.core.mail.SmtpServerConfig
import dev.fraggelabs.smail.core.mail.autoconfig.AutoconfigResolver
import dev.fraggelabs.smail.core.mail.imap.ImapClient
import dev.fraggelabs.smail.core.mail.smtp.SmtpClient
import dev.fraggelabs.smail.core.security.crypto.AccountCredentials
import dev.fraggelabs.smail.core.security.crypto.CredentialVault
import dev.fraggelabs.smail.core.security.headers.HeaderSanitizer
import dev.fraggelabs.smail.data.DomainMappers.toCoreTlsMode
import dev.fraggelabs.smail.data.DomainMappers.toDomain
import dev.fraggelabs.smail.data.DomainMappers.toDomainHealth
import dev.fraggelabs.smail.data.DomainMappers.toDomainPreview
import dev.fraggelabs.smail.data.DomainMappers.toDomainStep
import dev.fraggelabs.smail.data.DomainMappers.toImapConfig
import dev.fraggelabs.smail.data.DomainMappers.toSmtpConfig
import dev.fraggelabs.smail.domain.model.Account
import dev.fraggelabs.smail.domain.model.AccountSetupInput
import dev.fraggelabs.smail.domain.model.AutoconfigProgressStep
import dev.fraggelabs.smail.domain.model.DiscoveredServerPreview
import dev.fraggelabs.smail.domain.model.SenderAlias
import dev.fraggelabs.smail.domain.model.VaultHealthState
import dev.fraggelabs.smail.sync.SyncScheduleController
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.withContext
import java.util.UUID
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class AccountRepository @Inject constructor(
    private val accountDao: AccountDao,
    private val messageDao: MessageDao,
    private val pendingActionDao: PendingActionDao,
    private val credentialVault: CredentialVault,
    private val autoconfigResolver: AutoconfigResolver,
    private val imapClient: ImapClient,
    private val smtpClient: SmtpClient,
    private val settingsRepository: SettingsRepository,
    private val syncScheduler: SyncScheduleController,
    private val localStorageCleaner: AccountLocalStorageCleaner,
) {

    val accounts: Flow<List<Account>> = accountDao.observeAllAccounts()
        .map { list -> list.map { it.toDomain() } }

    val vaultHealth: Flow<VaultHealthState> = credentialVault.vaultState
        .map { it.toDomainHealth() }

    fun observeAccount(accountId: String): Flow<Account?> =
        accountDao.observeAccount(accountId).map { it?.toDomain() }

    fun observeAliases(accountId: String): Flow<List<SenderAlias>> =
        accountDao.observeAliases(accountId).map { list -> list.map { it.toDomain() } }

    suspend fun getAliases(accountId: String): List<SenderAlias> =
        accountDao.getAliases(accountId).map { it.toDomain() }

    suspend fun discoverMailConfig(
        emailAddress: String,
        onStepChanged: (AutoconfigProgressStep) -> Unit = {},
    ): DiscoveredServerPreview? = autoconfigResolver
        .discover(emailAddress) { stage -> onStepChanged(stage.toDomainStep()) }
        ?.toDomainPreview()

    suspend fun verifyAndAddAccount(input: AccountSetupInput): Account {
        val validEmail = HeaderSanitizer.requireValidEmailAddress(input.emailAddress)
        val safeDisplayName = HeaderSanitizer.sanitizeDisplayName(
            input.displayName.ifBlank { validEmail.substringBefore('@') },
        )
        val imapConfig = ImapServerConfig(
            host = input.imapHost.trim(),
            port = input.imapPort,
            tlsMode = input.imapTlsMode.toCoreTlsMode(),
            username = input.imapUsername.trim(),
            password = input.password,
        )
        val smtpConfig = SmtpServerConfig(
            host = input.smtpHost.trim(),
            port = input.smtpPort,
            tlsMode = input.smtpTlsMode.toCoreTlsMode(),
            username = input.smtpUsername.trim(),
            password = input.password,
        )

        // Verify both IMAP and SMTP TLS connections & auth before storing anything.
        imapClient.verifyConnection(imapConfig)
        smtpClient.verifyConnection(smtpConfig)

        val accountId = UUID.randomUUID().toString()
        val now = System.currentTimeMillis()
        val entity = AccountEntity(
            id = accountId,
            emailAddress = validEmail,
            displayName = safeDisplayName,
            imapHost = imapConfig.host,
            imapPort = imapConfig.port,
            imapTlsMode = input.imapTlsMode.name,
            imapUsername = imapConfig.username,
            smtpHost = smtpConfig.host,
            smtpPort = smtpConfig.port,
            smtpTlsMode = input.smtpTlsMode.name,
            smtpUsername = smtpConfig.username,
            saveSentToImap = input.saveSentToImap,
            needsReauth = false,
            createdAtEpochMs = now,
        )

        credentialVault.saveCredentials(
            accountId = accountId,
            credentials = AccountCredentials(
                imapUsername = imapConfig.username,
                imapPassword = input.password,
                smtpUsername = smtpConfig.username,
                smtpPassword = input.password,
            ),
        )
        accountDao.upsertAccount(entity)
        accountDao.upsertAlias(
            AliasEntity(
                id = UUID.randomUUID().toString(),
                accountId = accountId,
                emailAddress = validEmail,
                displayName = safeDisplayName,
                isDefault = true,
            ),
        )

        val settings = settingsRepository.getCurrentSettings()
        syncScheduler.applyPeriodicSchedule(settings.syncInterval, settings.wifiOnlySync)
        syncScheduler.enqueueImmediateSync(accountId)

        return entity.toDomain()
    }

    suspend fun addAlias(accountId: String, emailAddress: String, displayName: String) {
        val validEmail = HeaderSanitizer.requireValidEmailAddress(emailAddress)
        val safeName = HeaderSanitizer.sanitizeDisplayName(displayName)
        accountDao.upsertAlias(
            AliasEntity(
                id = UUID.randomUUID().toString(),
                accountId = accountId,
                emailAddress = validEmail,
                displayName = safeName,
                isDefault = false,
            ),
        )
    }

    suspend fun deleteAlias(aliasId: String) {
        accountDao.deleteAlias(aliasId)
    }

    suspend fun setSaveSentToImap(accountId: String, enabled: Boolean) {
        accountDao.setSaveSentToImap(accountId, enabled)
    }

    /**
     * Clean Keystore recovery flow:
     * 1. Resets both the corrupted Tink keyset preference entry and encrypted DataStore file.
     * 2. Verifies the user's re-entered password against IMAP and SMTP.
     * 3. Stores fresh encrypted credentials and clears `needsReauth`.
     */
    suspend fun recoverCorruptedVaultAndReauthenticate(accountId: String, newPassword: String) {
        val account = accountDao.getAccountById(accountId)
            ?: error("Account not found: $accountId")
        val freshCreds = AccountCredentials(
            imapUsername = account.imapUsername,
            imapPassword = newPassword,
            smtpUsername = account.smtpUsername,
            smtpPassword = newPassword,
        )
        imapClient.verifyConnection(account.toImapConfig(freshCreds))
        smtpClient.verifyConnection(account.toSmtpConfig(freshCreds))

        credentialVault.resetCorruptedVault()
        credentialVault.saveCredentials(accountId, freshCreds)
        accountDao.setNeedsReauth(accountId, needsReauth = false)
        syncScheduler.enqueueImmediateSync(accountId)
    }

    suspend fun deleteAccount(accountId: String) {
        val messageIds = messageDao.getMessageIdsForAccount(accountId)
        val attachmentPaths = messageDao.getAttachmentCachePathsForAccount(accountId)
        val outboxPaths = pendingActionDao.getOutboxMimePathsForAccount(accountId)

        // SQLite FTS4 virtual tables do not support FK ON DELETE CASCADE; clear explicitly.
        messageDao.clearFtsForAccount(accountId)
        accountDao.deleteAccount(accountId)
        runCatching { credentialVault.removeCredentials(accountId) }

        val remainingAccounts = accountDao.getAllAccounts()
        withContext(Dispatchers.IO) {
            localStorageCleaner.cleanAccountFiles(
                messageIds = messageIds,
                attachmentCachePaths = attachmentPaths,
                outboxMimePaths = outboxPaths,
            )
            if (remainingAccounts.isEmpty()) {
                localStorageCleaner.wipeAllMailCaches()
            }
        }
        if (remainingAccounts.isEmpty()) {
            syncScheduler.cancelPeriodicSchedule()
        }
    }
}
