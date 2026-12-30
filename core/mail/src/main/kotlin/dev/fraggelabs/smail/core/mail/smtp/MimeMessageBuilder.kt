package dev.fraggelabs.smail.core.mail.smtp

import dev.fraggelabs.smail.core.mail.BuiltMimeMessage
import dev.fraggelabs.smail.core.mail.MailAddress
import dev.fraggelabs.smail.core.mail.MailSessionFactory
import dev.fraggelabs.smail.core.mail.OutgoingMailDraft
import dev.fraggelabs.smail.core.security.files.AttachmentFilenameSanitizer
import dev.fraggelabs.smail.core.security.headers.HeaderSanitizer
import jakarta.activation.DataHandler
import jakarta.mail.Message
import jakarta.mail.Session
import jakarta.mail.internet.InternetAddress
import jakarta.mail.internet.MimeBodyPart
import jakarta.mail.internet.MimeMessage
import jakarta.mail.internet.MimeMultipart
import jakarta.mail.internet.MimeUtility
import jakarta.mail.util.ByteArrayDataSource
import java.io.ByteArrayOutputStream
import java.util.Date
import java.util.Locale
import java.util.UUID

/**
 * Builds RFC 5322 MIME messages with strict SMTP header-injection hardening and deterministic
 * `Message-ID` generation so the exact same MIME bytes are transmitted over SMTP and appended
 * idempotently to IMAP `\Sent`.
 */
object MimeMessageBuilder {

    fun build(
        draft: OutgoingMailDraft,
        session: Session = MailSessionFactory().createOfflineSession(),
    ): BuiltMimeMessage {
        val safeFrom = toHardenedInternetAddress(draft.from)
        val fromDomain = safeFrom.address.substringAfter('@', "smail.local").lowercase(Locale.ROOT)
        val generatedMessageId = "<${UUID.randomUUID()}@$fromDomain>"

        val mimeMessage = object : MimeMessage(session) {
            override fun updateMessageID() {
                setHeader("Message-ID", generatedMessageId)
            }
        }

        mimeMessage.setFrom(safeFrom)
        mimeMessage.sentDate = Date()

        val toAddresses = draft.to.map(::toHardenedInternetAddress).toTypedArray()
        val ccAddresses = draft.cc.map(::toHardenedInternetAddress).toTypedArray()
        val bccAddresses = draft.bcc.map(::toHardenedInternetAddress).toTypedArray()

        if (toAddresses.isNotEmpty()) {
            mimeMessage.setRecipients(Message.RecipientType.TO, toAddresses)
        }
        if (ccAddresses.isNotEmpty()) {
            mimeMessage.setRecipients(Message.RecipientType.CC, ccAddresses)
        }
        if (bccAddresses.isNotEmpty()) {
            mimeMessage.setRecipients(Message.RecipientType.BCC, bccAddresses)
        }

        val safeSubject = HeaderSanitizer.sanitizeHeaderValue(draft.subject)
        mimeMessage.setSubject(safeSubject, Charsets.UTF_8.name())

        draft.inReplyTo?.let { HeaderSanitizer.sanitizeMessageIdOrNull(it) }?.let { safeInReplyTo ->
            mimeMessage.setHeader("In-Reply-To", safeInReplyTo)
        }
        val safeReferences = draft.references.mapNotNull(HeaderSanitizer::sanitizeMessageIdOrNull)
        if (safeReferences.isNotEmpty()) {
            mimeMessage.setHeader("References", safeReferences.joinToString(" "))
        }

        if (draft.attachments.isEmpty()) {
            mimeMessage.setText(draft.plainTextBody, Charsets.UTF_8.name(), "plain")
        } else {
            val multipart = MimeMultipart("mixed")
            val textPart = MimeBodyPart().apply {
                setText(draft.plainTextBody, Charsets.UTF_8.name(), "plain")
            }
            multipart.addBodyPart(textPart)

            draft.attachments.forEach { attachment ->
                val safeFilename = AttachmentFilenameSanitizer.sanitize(attachment.filename)
                val safeMime = HeaderSanitizer.sanitizeHeaderValue(
                    attachment.mimeType.ifBlank { "application/octet-stream" },
                )
                val attachPart = MimeBodyPart().apply {
                    dataHandler = DataHandler(ByteArrayDataSource(attachment.bytes, safeMime))
                    fileName = MimeUtility.encodeText(safeFilename, Charsets.UTF_8.name(), "B")
                    disposition = MimeBodyPart.ATTACHMENT
                }
                multipart.addBodyPart(attachPart)
            }
            mimeMessage.setContent(multipart)
        }

        mimeMessage.saveChanges()

        val bytes = ByteArrayOutputStream().use { out ->
            mimeMessage.writeTo(out)
            out.toByteArray()
        }

        return BuiltMimeMessage(
            messageIdHeader = generatedMessageId,
            rawMimeBytes = bytes,
        )
    }

    private fun toHardenedInternetAddress(mailAddress: MailAddress): InternetAddress {
        val validEmail = HeaderSanitizer.requireValidEmailAddress(mailAddress.address)
        val safeName = mailAddress.displayName
            ?.let(HeaderSanitizer::sanitizeDisplayName)
            ?.takeIf { it.isNotBlank() }

        return if (safeName != null) {
            InternetAddress(validEmail, safeName, Charsets.UTF_8.name())
        } else {
            InternetAddress(validEmail, true)
        }
    }
}
