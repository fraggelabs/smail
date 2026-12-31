package dev.fraggelabs.smail.core.mail

import dev.fraggelabs.smail.core.mail.autoconfig.TlsMode
import dev.fraggelabs.smail.core.security.html.SanitizedHtmlResult
import kotlinx.serialization.Serializable

data class ImapServerConfig(
    val host: String,
    val port: Int,
    val tlsMode: TlsMode,
    val username: String,
    val password: String,
)

data class SmtpServerConfig(
    val host: String,
    val port: Int,
    val tlsMode: TlsMode,
    val username: String,
    val password: String,
)

@Serializable
data class MailAddress(
    val address: String,
    val displayName: String? = null,
)

enum class FolderRole {
    INBOX,
    SENT,
    DRAFTS,
    ARCHIVE,
    TRASH,
    JUNK,
    CUSTOM,
}

data class RemoteFolder(
    val fullName: String,
    val displayName: String,
    val role: FolderRole,
    val delimiter: String,
    val unreadCount: Int,
    val totalCount: Int,
)

data class RemoteEnvelope(
    val uid: Long,
    val messageIdHeader: String?,
    val inReplyToHeader: String?,
    val references: List<String>,
    val threadKey: String,
    val subject: String,
    val from: MailAddress,
    val replyTo: String?,
    val to: List<MailAddress>,
    val cc: List<MailAddress>,
    /** `Delivered-To` / `X-Original-To` headers for reply alias auto-selection. */
    val deliveredTo: List<String>,
    val snippet: String,
    val sentAtEpochMs: Long,
    val receivedAtEpochMs: Long,
    val sizeBytes: Long,
    val isRead: Boolean,
    val isFlagged: Boolean,
    val isDraft: Boolean,
    val hasAttachments: Boolean,
    val keywords: List<String> = emptyList(),
)

data class ParsedAttachmentMeta(
    val partIndex: Int,
    val contentId: String?,
    val filename: String,
    val mimeType: String,
    val sizeBytes: Long,
    val isInline: Boolean,
)

data class ParsedInlinePart(
    val contentId: String,
    val mimeType: String,
    val bytes: ByteArray,
) {
    override fun equals(other: Any?): Boolean {
        if (this === other) return true
        if (other !is ParsedInlinePart) return false
        return contentId == other.contentId && mimeType == other.mimeType && bytes.contentEquals(other.bytes)
    }

    override fun hashCode(): Int {
        var result = contentId.hashCode()
        result = 31 * result + mimeType.hashCode()
        result = 31 * result + bytes.contentHashCode()
        return result
    }
}

data class ParsedMessageBody(
    val plainText: String?,
    val sanitizedHtmlResult: SanitizedHtmlResult?,
    val attachments: List<ParsedAttachmentMeta>,
    val inlineParts: Map<String, ParsedInlinePart>,
    val snippet: String,
)

data class OutgoingAttachment(
    val filename: String,
    val mimeType: String,
    val bytes: ByteArray,
) {
    override fun equals(other: Any?): Boolean {
        if (this === other) return true
        if (other !is OutgoingAttachment) return false
        return filename == other.filename && mimeType == other.mimeType && bytes.contentEquals(other.bytes)
    }

    override fun hashCode(): Int {
        var result = filename.hashCode()
        result = 31 * result + mimeType.hashCode()
        result = 31 * result + bytes.contentHashCode()
        return result
    }
}

data class OutgoingMailDraft(
    val from: MailAddress,
    val to: List<MailAddress>,
    val cc: List<MailAddress> = emptyList(),
    val bcc: List<MailAddress> = emptyList(),
    val subject: String,
    val plainTextBody: String,
    val inReplyTo: String? = null,
    val references: List<String> = emptyList(),
    val attachments: List<OutgoingAttachment> = emptyList(),
)

data class BuiltMimeMessage(
    val messageIdHeader: String,
    val rawMimeBytes: ByteArray,
) {
    override fun equals(other: Any?): Boolean {
        if (this === other) return true
        if (other !is BuiltMimeMessage) return false
        return messageIdHeader == other.messageIdHeader && rawMimeBytes.contentEquals(other.rawMimeBytes)
    }

    override fun hashCode(): Int = 31 * messageIdHeader.hashCode() + rawMimeBytes.contentHashCode()
}
