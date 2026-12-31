package dev.fraggelabs.smail.domain.model

import dev.fraggelabs.smail.core.security.phishing.SanitizedLink

enum class SyncInterval(val minutes: Long?) {
    MANUAL(null),
    MINUTES_15(15L),
    MINUTES_30(30L),
    HOURS_1(60L),
    HOURS_4(240L),
}

enum class ThemeMode {
    SYSTEM,
    LIGHT,
    DARK,
}

enum class ThemeAccent {
    OCEAN,
    FOREST,
    INDIGO,
    TERRACOTTA,
    GRAPHITE,
    SOLAR,
    NEON,
    SUNSET,
    AURORA,
    HYPER,
}

enum class MailTlsMode {
    IMPLICIT_TLS,
    STARTTLS,
}

enum class MailFolderRole {
    INBOX,
    SENT,
    DRAFTS,
    ARCHIVE,
    TRASH,
    JUNK,
    CUSTOM,
}

enum class AutoconfigDiscoverySource {
    DOMAIN_AUTOCONFIG,
    DOMAIN_WELL_KNOWN,
    DNS_SRV,
    MX_PROVIDER_AUTOCONFIG,
    MOZILLA_ISPDB,
}

enum class AutoconfigProgressStep {
    CHECKING_DOMAIN,
    CHECKING_DNS_SRV,
    CHECKING_MX_RECORDS,
    CHECKING_PROVIDER,
    CHECKING_ISPDB,
}

data class AppSettings(
    val syncInterval: SyncInterval = SyncInterval.MINUTES_30,
    val themeMode: ThemeMode = ThemeMode.SYSTEM,
    val dynamicColor: Boolean = true,
    val themeAccent: ThemeAccent = ThemeAccent.OCEAN,
    val blockRemoteImagesByDefault: Boolean = true,
    val confirmSuspiciousLinks: Boolean = true,
    val blockScreenshots: Boolean = false,
)

data class Account(
    val id: String,
    val emailAddress: String,
    val displayName: String,
    val imapHost: String,
    val imapPort: Int,
    val imapTlsMode: MailTlsMode,
    val imapUsername: String,
    val smtpHost: String,
    val smtpPort: Int,
    val smtpTlsMode: MailTlsMode,
    val smtpUsername: String,
    val saveSentToImap: Boolean = true,
    val needsReauth: Boolean = false,
    val lastSyncedAtEpochMs: Long? = null,
)

data class SenderAlias(
    val id: String,
    val accountId: String,
    val emailAddress: String,
    val displayName: String,
    val isDefault: Boolean = false,
)

data class MailFolder(
    val id: String,
    val accountId: String,
    val fullName: String,
    val displayName: String,
    val role: MailFolderRole,
    val unreadCount: Int,
    val totalCount: Int,
    val lastSyncedAtEpochMs: Long? = null,
)

data class MailLabel(
    val id: String,
    val accountId: String,
    val imapKeyword: String,
    val displayName: String,
    val colorArgb: Long,
    val messageCount: Int = 0,
)

data class EmailParticipant(
    val address: String,
    val displayName: String? = null,
) {
    val label: String
        get() = displayName?.takeIf { it.isNotBlank() } ?: address
}

data class MessageSummary(
    val id: String,
    val accountId: String,
    val folderId: String,
    val uid: Long,
    val threadKey: String,
    val subject: String,
    val from: EmailParticipant,
    val snippet: String,
    val receivedAtEpochMs: Long,
    val isRead: Boolean,
    val isFlagged: Boolean,
    val isDraft: Boolean,
    val hasAttachments: Boolean,
    val labels: List<MailLabel> = emptyList(),
)

data class MessageBodyContent(
    val plainText: String?,
    val sanitizedHtml: String?,
    val links: Map<String, SanitizedLink>,
    val remoteImages: Map<String, String>,
    val inlineCidReferences: Set<String>,
    val hasRemoteImages: Boolean,
    val hasBlockedHttpImages: Boolean,
    val hasComplexInlineStyling: Boolean,
    val sanitizerVersion: Int,
)

data class AttachmentItem(
    val id: String,
    val messageId: String,
    val partIndex: Int,
    val filename: String,
    val mimeType: String,
    val sizeBytes: Long,
    val isInline: Boolean,
    val localCachePath: String?,
)

data class MessageDetail(
    val id: String,
    val accountId: String,
    val folderId: String,
    val uid: Long,
    val messageIdHeader: String?,
    val inReplyToHeader: String?,
    val references: List<String>,
    val threadKey: String,
    val subject: String,
    val from: EmailParticipant,
    val replyToAddress: String?,
    val to: List<EmailParticipant>,
    val cc: List<EmailParticipant>,
    val deliveredTo: List<String>,
    val sentAtEpochMs: Long,
    val receivedAtEpochMs: Long,
    val isRead: Boolean,
    val isFlagged: Boolean,
    val isBodyFetched: Boolean,
    val body: MessageBodyContent?,
    val attachments: List<AttachmentItem>,
    val labels: List<MailLabel> = emptyList(),
)

data class ServerEndpointPreview(
    val host: String,
    val port: Int,
    val tlsMode: MailTlsMode,
    val username: String,
)

data class DiscoveredServerPreview(
    val imap: ServerEndpointPreview,
    val smtp: ServerEndpointPreview,
    val source: AutoconfigDiscoverySource,
    val providerDisplayName: String?,
    val resolvedDomain: String,
)

data class AccountSetupInput(
    val emailAddress: String,
    val displayName: String,
    val imapHost: String,
    val imapPort: Int,
    val imapTlsMode: MailTlsMode,
    val imapUsername: String,
    val smtpHost: String,
    val smtpPort: Int,
    val smtpTlsMode: MailTlsMode,
    val smtpUsername: String,
    val password: String,
    val saveSentToImap: Boolean = true,
)

data class OutgoingAttachmentInput(
    val filename: String,
    val mimeType: String,
    val bytes: ByteArray,
) {
    override fun equals(other: Any?): Boolean {
        if (this === other) return true
        if (other !is OutgoingAttachmentInput) return false
        return filename == other.filename && mimeType == other.mimeType && bytes.contentEquals(other.bytes)
    }

    override fun hashCode(): Int = 31 * (31 * filename.hashCode() + mimeType.hashCode()) + bytes.contentHashCode()
}

data class ComposeDraftInput(
    val fromAddress: String,
    val fromDisplayName: String,
    val toAddresses: List<String>,
    val ccAddresses: List<String> = emptyList(),
    val bccAddresses: List<String> = emptyList(),
    val subject: String,
    val plainTextBody: String,
    val inReplyTo: String? = null,
    val references: List<String> = emptyList(),
    val attachments: List<OutgoingAttachmentInput> = emptyList(),
)

sealed interface VaultHealthState {
    data object Ready : VaultHealthState
    data class RecoveryRequired(val reason: String) : VaultHealthState
}

data class NewMessageNotificationItem(
    val accountId: String,
    val messageId: String,
    val senderLabel: String,
    val subject: String,
)

sealed interface SyncOutcome {
    data class Success(
        val accountsSynced: Int,
        val newUnreadMessages: List<NewMessageNotificationItem>,
    ) : SyncOutcome

    data class VaultRecoveryRequired(val reason: String) : SyncOutcome
    data class TransientFailure(val message: String) : SyncOutcome
}
