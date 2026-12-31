package dev.fraggelabs.smail.data

import dev.fraggelabs.smail.core.database.entity.AccountEntity
import dev.fraggelabs.smail.core.database.entity.AliasEntity
import dev.fraggelabs.smail.core.database.entity.AttachmentEntity
import dev.fraggelabs.smail.core.database.entity.FolderEntity
import dev.fraggelabs.smail.core.database.entity.LabelEntity
import dev.fraggelabs.smail.core.database.entity.MessageBodyEntity
import dev.fraggelabs.smail.core.database.entity.MessageEntity
import dev.fraggelabs.smail.core.mail.FolderRole
import dev.fraggelabs.smail.core.mail.ImapServerConfig
import dev.fraggelabs.smail.core.mail.MailAddress
import dev.fraggelabs.smail.core.mail.SmtpServerConfig
import dev.fraggelabs.smail.core.mail.autoconfig.AutoconfigStage
import dev.fraggelabs.smail.core.mail.autoconfig.DiscoveredMailConfig
import dev.fraggelabs.smail.core.mail.autoconfig.DiscoverySource
import dev.fraggelabs.smail.core.mail.autoconfig.TlsMode
import dev.fraggelabs.smail.core.security.crypto.AccountCredentials
import dev.fraggelabs.smail.core.security.crypto.VaultState
import dev.fraggelabs.smail.core.security.phishing.SanitizedLink
import dev.fraggelabs.smail.domain.model.Account
import dev.fraggelabs.smail.domain.model.AttachmentItem
import dev.fraggelabs.smail.domain.model.AutoconfigDiscoverySource
import dev.fraggelabs.smail.domain.model.AutoconfigProgressStep
import dev.fraggelabs.smail.domain.model.DiscoveredServerPreview
import dev.fraggelabs.smail.domain.model.EmailParticipant
import dev.fraggelabs.smail.domain.model.MailFolder
import dev.fraggelabs.smail.domain.model.MailFolderRole
import dev.fraggelabs.smail.domain.model.MailLabel
import dev.fraggelabs.smail.domain.model.MailTlsMode
import dev.fraggelabs.smail.domain.model.MessageBodyContent
import dev.fraggelabs.smail.domain.model.MessageDetail
import dev.fraggelabs.smail.domain.model.MessageSummary
import dev.fraggelabs.smail.domain.model.SenderAlias
import dev.fraggelabs.smail.domain.model.ServerEndpointPreview
import dev.fraggelabs.smail.domain.model.VaultHealthState
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.builtins.MapSerializer
import kotlinx.serialization.builtins.SetSerializer
import kotlinx.serialization.builtins.serializer
import kotlinx.serialization.json.Json

internal object DomainMappers {

    val json = Json {
        ignoreUnknownKeys = true
        encodeDefaults = true
    }

    private val mailAddressListSerializer = ListSerializer(MailAddress.serializer())
    private val stringListSerializer = ListSerializer(String.serializer())
    private val stringSetSerializer = SetSerializer(String.serializer())
    private val linksMapSerializer = MapSerializer(String.serializer(), SanitizedLink.serializer())
    private val stringMapSerializer = MapSerializer(String.serializer(), String.serializer())

    fun MailTlsMode.toCoreTlsMode(): TlsMode = when (this) {
        MailTlsMode.IMPLICIT_TLS -> TlsMode.IMPLICIT_TLS
        MailTlsMode.STARTTLS -> TlsMode.STARTTLS
    }

    fun TlsMode.toDomainTlsMode(): MailTlsMode = when (this) {
        TlsMode.IMPLICIT_TLS -> MailTlsMode.IMPLICIT_TLS
        TlsMode.STARTTLS -> MailTlsMode.STARTTLS
    }

    fun FolderRole.toDomainRole(): MailFolderRole = when (this) {
        FolderRole.INBOX -> MailFolderRole.INBOX
        FolderRole.SENT -> MailFolderRole.SENT
        FolderRole.DRAFTS -> MailFolderRole.DRAFTS
        FolderRole.ARCHIVE -> MailFolderRole.ARCHIVE
        FolderRole.TRASH -> MailFolderRole.TRASH
        FolderRole.JUNK -> MailFolderRole.JUNK
        FolderRole.CUSTOM -> MailFolderRole.CUSTOM
    }

    fun AutoconfigStage.toDomainStep(): AutoconfigProgressStep = when (this) {
        AutoconfigStage.CHECKING_DOMAIN -> AutoconfigProgressStep.CHECKING_DOMAIN
        AutoconfigStage.CHECKING_DNS_SRV -> AutoconfigProgressStep.CHECKING_DNS_SRV
        AutoconfigStage.CHECKING_MX_RECORDS -> AutoconfigProgressStep.CHECKING_MX_RECORDS
        AutoconfigStage.CHECKING_PROVIDER -> AutoconfigProgressStep.CHECKING_PROVIDER
        AutoconfigStage.CHECKING_ISPDB -> AutoconfigProgressStep.CHECKING_ISPDB
    }

    fun DiscoverySource.toDomainSource(): AutoconfigDiscoverySource = when (this) {
        DiscoverySource.DOMAIN_AUTOCONFIG -> AutoconfigDiscoverySource.DOMAIN_AUTOCONFIG
        DiscoverySource.DOMAIN_WELL_KNOWN -> AutoconfigDiscoverySource.DOMAIN_WELL_KNOWN
        DiscoverySource.DNS_SRV -> AutoconfigDiscoverySource.DNS_SRV
        DiscoverySource.MX_PROVIDER_AUTOCONFIG -> AutoconfigDiscoverySource.MX_PROVIDER_AUTOCONFIG
        DiscoverySource.MOZILLA_ISPDB -> AutoconfigDiscoverySource.MOZILLA_ISPDB
    }

    fun DiscoveredMailConfig.toDomainPreview(): DiscoveredServerPreview = DiscoveredServerPreview(
        imap = ServerEndpointPreview(imap.host, imap.port, imap.tlsMode.toDomainTlsMode(), imap.username),
        smtp = ServerEndpointPreview(smtp.host, smtp.port, smtp.tlsMode.toDomainTlsMode(), smtp.username),
        source = source.toDomainSource(),
        providerDisplayName = providerDisplayName,
        resolvedDomain = resolvedDomain,
    )

    fun VaultState.toDomainHealth(): VaultHealthState = when (this) {
        VaultState.Ready -> VaultHealthState.Ready
        is VaultState.RecoveryRequired -> VaultHealthState.RecoveryRequired(reason)
    }

    fun AccountEntity.toDomain(): Account = Account(
        id = id,
        emailAddress = emailAddress,
        displayName = displayName,
        imapHost = imapHost,
        imapPort = imapPort,
        imapTlsMode = MailTlsMode.valueOf(imapTlsMode),
        imapUsername = imapUsername,
        smtpHost = smtpHost,
        smtpPort = smtpPort,
        smtpTlsMode = MailTlsMode.valueOf(smtpTlsMode),
        smtpUsername = smtpUsername,
        saveSentToImap = saveSentToImap,
        needsReauth = needsReauth,
        lastSyncedAtEpochMs = lastSyncedAtEpochMs,
    )

    fun AccountEntity.toImapConfig(credentials: AccountCredentials): ImapServerConfig = ImapServerConfig(
        host = imapHost,
        port = imapPort,
        tlsMode = TlsMode.valueOf(imapTlsMode),
        username = credentials.imapUsername,
        password = credentials.imapPassword,
    )

    fun AccountEntity.toSmtpConfig(credentials: AccountCredentials): SmtpServerConfig = SmtpServerConfig(
        host = smtpHost,
        port = smtpPort,
        tlsMode = TlsMode.valueOf(smtpTlsMode),
        username = credentials.smtpUsername,
        password = credentials.smtpPassword,
    )

    fun AliasEntity.toDomain(): SenderAlias = SenderAlias(
        id = id,
        accountId = accountId,
        emailAddress = emailAddress,
        displayName = displayName,
        isDefault = isDefault,
    )

    fun FolderEntity.toDomain(): MailFolder {
        val resolvedRole = runCatching { MailFolderRole.valueOf(role) }.getOrDefault(MailFolderRole.CUSTOM)
        val normalizedDisplayName = if (resolvedRole == MailFolderRole.INBOX) "Inbox" else displayName
        return MailFolder(
            id = id,
            accountId = accountId,
            fullName = fullName,
            displayName = normalizedDisplayName,
            role = resolvedRole,
            unreadCount = unreadCount,
            totalCount = totalCount,
            lastSyncedAtEpochMs = lastSyncedAtEpochMs,
        )
    }

    fun LabelEntity.toDomain(messageCount: Int = 0): MailLabel = MailLabel(
        id = id,
        accountId = accountId,
        imapKeyword = imapKeyword,
        displayName = displayName,
        colorArgb = colorArgb,
        messageCount = messageCount,
    )

    fun MessageEntity.toSummary(labels: List<MailLabel> = emptyList()): MessageSummary = MessageSummary(
        id = id,
        accountId = accountId,
        folderId = folderId,
        uid = uid,
        threadKey = threadKey,
        subject = subject,
        from = EmailParticipant(address = fromAddress, displayName = fromName),
        snippet = snippet,
        receivedAtEpochMs = receivedAtEpochMs,
        isRead = isRead,
        isFlagged = isFlagged,
        isDraft = isDraft,
        hasAttachments = hasAttachments,
        labels = labels,
    )

    fun MessageBodyEntity.toDomain(): MessageBodyContent = MessageBodyContent(
        plainText = plainText,
        sanitizedHtml = sanitizedHtml,
        links = decodeLinksMap(linksJson),
        remoteImages = decodeStringMap(remoteImagesJson),
        inlineCidReferences = decodeStringSet(inlineCidReferencesJson),
        hasRemoteImages = hasRemoteImages,
        hasBlockedHttpImages = hasBlockedHttpImages,
        hasComplexInlineStyling = hasComplexInlineStyling,
        sanitizerVersion = sanitizerVersion,
    )

    fun AttachmentEntity.toDomain(): AttachmentItem = AttachmentItem(
        id = id,
        messageId = messageId,
        partIndex = partIndex,
        filename = filename,
        mimeType = mimeType,
        sizeBytes = sizeBytes,
        isInline = isInline,
        localCachePath = localCachePath,
    )

    fun toMessageDetail(
        message: MessageEntity,
        body: MessageBodyEntity?,
        attachments: List<AttachmentEntity>,
        labels: List<MailLabel> = emptyList(),
    ): MessageDetail = MessageDetail(
        id = message.id,
        accountId = message.accountId,
        folderId = message.folderId,
        uid = message.uid,
        messageIdHeader = message.messageIdHeader,
        inReplyToHeader = message.inReplyToHeader,
        references = decodeStringList(message.referencesJson),
        threadKey = message.threadKey,
        subject = message.subject,
        from = EmailParticipant(message.fromAddress, message.fromName),
        replyToAddress = message.replyToAddress,
        to = decodeMailAddresses(message.toAddressesJson),
        cc = decodeMailAddresses(message.ccAddressesJson),
        deliveredTo = decodeStringList(message.deliveredToAddressesJson),
        sentAtEpochMs = message.sentAtEpochMs,
        receivedAtEpochMs = message.receivedAtEpochMs,
        isRead = message.isRead,
        isFlagged = message.isFlagged,
        isBodyFetched = message.isBodyFetched,
        body = body?.toDomain(),
        attachments = attachments.map { it.toDomain() },
        labels = labels,
    )

    fun encodeMailAddresses(list: List<MailAddress>): String =
        json.encodeToString(mailAddressListSerializer, list)

    fun decodeMailAddresses(raw: String): List<EmailParticipant> =
        runCatching { json.decodeFromString(mailAddressListSerializer, raw) }
            .getOrDefault(emptyList())
            .map { EmailParticipant(address = it.address, displayName = it.displayName) }

    fun encodeStringList(list: List<String>): String =
        json.encodeToString(stringListSerializer, list)

    fun decodeStringList(raw: String): List<String> =
        runCatching { json.decodeFromString(stringListSerializer, raw) }.getOrDefault(emptyList())

    fun encodeStringSet(set: Set<String>): String =
        json.encodeToString(stringSetSerializer, set)

    fun decodeStringSet(raw: String): Set<String> =
        runCatching { json.decodeFromString(stringSetSerializer, raw) }.getOrDefault(emptySet())

    fun encodeLinksMap(map: Map<String, SanitizedLink>): String =
        json.encodeToString(linksMapSerializer, map)

    fun decodeLinksMap(raw: String): Map<String, SanitizedLink> =
        runCatching { json.decodeFromString(linksMapSerializer, raw) }.getOrDefault(emptyMap())

    fun encodeStringMap(map: Map<String, String>): String =
        json.encodeToString(stringMapSerializer, map)

    fun decodeStringMap(raw: String): Map<String, String> =
        runCatching { json.decodeFromString(stringMapSerializer, raw) }.getOrDefault(emptyMap())
}
