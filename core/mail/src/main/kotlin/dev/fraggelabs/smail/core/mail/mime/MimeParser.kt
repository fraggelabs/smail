package dev.fraggelabs.smail.core.mail.mime

import dev.fraggelabs.smail.core.mail.MailAddress
import dev.fraggelabs.smail.core.mail.ParsedAttachmentMeta
import dev.fraggelabs.smail.core.mail.ParsedInlinePart
import dev.fraggelabs.smail.core.mail.ParsedMessageBody
import dev.fraggelabs.smail.core.mail.RemoteEnvelope
import dev.fraggelabs.smail.core.mail.imap.ImapKeywordSanitizer
import dev.fraggelabs.smail.core.security.files.AttachmentFilenameSanitizer
import dev.fraggelabs.smail.core.security.html.HtmlSanitizer
import dev.fraggelabs.smail.core.security.html.RasterImageSniffer
import jakarta.mail.Address
import jakarta.mail.Flags
import jakarta.mail.Message
import jakarta.mail.Multipart
import jakarta.mail.Part
import jakarta.mail.internet.ContentType
import jakarta.mail.internet.InternetAddress
import jakarta.mail.internet.MimeBodyPart
import jakarta.mail.internet.MimeMessage
import jakarta.mail.internet.MimeUtility
import java.io.ByteArrayOutputStream
import java.io.InputStream
import java.io.OutputStream
import java.nio.charset.Charset
import java.util.Locale

/**
 * Defensive RFC 5322 / MIME parser.
 *
 * Security & reliability controls:
 * - Caps recursive multipart nesting depth ([MAX_MIME_DEPTH]) and text body size ([MAX_TEXT_BYTES])
 *   to prevent MIME-bomb DoS / OOM.
 * - Immediately sanitizes untrusted HTML through [HtmlSanitizer] so raw HTML never escapes `:core:mail`.
 * - Sanitizes all attachment filenames through [AttachmentFilenameSanitizer].
 * - Extracts `Delivered-To` and `X-Original-To` headers alongside `To`/`Cc` for accurate reply alias selection.
 */
object MimeParser {

    private const val MAX_MIME_DEPTH = 16
    internal const val MAX_TEXT_BYTES = 2 * 1024 * 1024
    private const val MAX_INLINE_IMAGE_BYTES = 2 * 1024 * 1024
    private const val SNIPPET_MAX_CHARS = 180

    private val MESSAGE_ID_TOKEN_REGEX = Regex("<[^\\s<>]+>")

    fun parseEnvelope(
        uid: Long,
        message: MimeMessage,
        snippet: String = "",
        hasAttachments: Boolean = false,
    ): RemoteEnvelope {
        val messageId = message.getHeader("Message-ID")?.firstOrNull()?.trim()
        val inReplyTo = extractMessageIds(message.getHeader("In-Reply-To")).firstOrNull()
        val references = extractMessageIds(message.getHeader("References"))
        val subject = decodeHeaderText(message.subject.orEmpty())

        val from = parseAddresses(message.from).firstOrNull()
            ?: MailAddress(address = "unknown@invalid", displayName = null)
        val replyTo = parseAddresses(message.replyTo).firstOrNull()?.address
        val to = parseAddresses(message.getRecipients(Message.RecipientType.TO))
        val cc = parseAddresses(message.getRecipients(Message.RecipientType.CC))
        val deliveredTo = extractDeliveredToAddresses(message)

        val sentAt = message.sentDate?.time ?: message.receivedDate?.time ?: 0L
        val receivedAt = message.receivedDate?.time ?: sentAt
        val flags = message.flags

        return RemoteEnvelope(
            uid = uid,
            messageIdHeader = messageId,
            inReplyToHeader = inReplyTo,
            references = references,
            threadKey = ThreadKeyCalculator.compute(messageId, inReplyTo, references, subject),
            subject = subject,
            from = from,
            replyTo = replyTo,
            to = to,
            cc = cc,
            deliveredTo = deliveredTo,
            snippet = snippet.take(SNIPPET_MAX_CHARS),
            sentAtEpochMs = sentAt,
            receivedAtEpochMs = receivedAt,
            sizeBytes = message.size.toLong().coerceAtLeast(0L),
            isRead = flags.contains(Flags.Flag.SEEN),
            isFlagged = flags.contains(Flags.Flag.FLAGGED),
            isDraft = flags.contains(Flags.Flag.DRAFT),
            hasAttachments = hasAttachments,
            keywords = ImapKeywordSanitizer.filterUserKeywords(flags.userFlags),
        )
    }

    fun parseBody(message: MimeMessage): ParsedMessageBody {
        val state = MimeWalkState()
        walkPart(message, depth = 0, state = state)

        val plainText = state.plainParts.joinToString("\n\n").trim().ifEmpty { null }
        val rawHtml = state.htmlParts.joinToString("\n").trim().ifEmpty { null }
        val sanitizedHtmlResult = rawHtml?.let { HtmlSanitizer.sanitize(it) }

        val snippetSource = plainText
            ?: sanitizedHtmlResult?.sanitizedHtml?.let(HtmlSanitizer::extractPlainText)
            ?: ""

        return ParsedMessageBody(
            plainText = plainText,
            sanitizedHtmlResult = sanitizedHtmlResult,
            attachments = state.attachments.toList(),
            inlineParts = state.inlineParts.toMap(),
            snippet = normalizeSnippet(snippetSource),
        )
    }

    /**
     * Streams the attachment at [targetPartIndex] directly to [outputStream] with a hard byte cap,
     * avoiding loading large attachments into RAM.
     */
    fun streamAttachmentPart(
        message: MimeMessage,
        targetPartIndex: Int,
        outputStream: OutputStream,
        maxBytes: Long,
    ): Boolean {
        val targetPart = findAttachmentPart(message, targetPartIndex) ?: return false
        targetPart.inputStream.use { input ->
            val buffer = ByteArray(8192)
            var total = 0L
            while (true) {
                val read = input.read(buffer)
                if (read == -1) break
                total += read
                if (total > maxBytes) return false
                outputStream.write(buffer, 0, read)
            }
        }
        return true
    }

    fun detectHasAttachments(part: Part, depth: Int = 0): Boolean {
        if (depth > MAX_MIME_DEPTH) return false
        if (isAttachmentPart(part)) return true
        val mimeType = normalizedMimeType(part.contentType)
        if (!mimeType.startsWith("multipart/")) return false
        val content = runCatching { part.content }.getOrNull()
        if (content is Multipart) {
            for (i in 0 until content.count) {
                if (detectHasAttachments(content.getBodyPart(i), depth + 1)) return true
            }
        }
        return false
    }

    private class MimeWalkState {
        val plainParts = mutableListOf<String>()
        val htmlParts = mutableListOf<String>()
        val attachments = mutableListOf<ParsedAttachmentMeta>()
        val inlineParts = linkedMapOf<String, ParsedInlinePart>()
        var attachmentIndex = 0
        var accumulatedTextBytes = 0
    }

    private fun walkPart(part: Part, depth: Int, state: MimeWalkState) {
        if (depth > MAX_MIME_DEPTH) return
        val mimeType = normalizedMimeType(part.contentType)
        if (mimeType.startsWith("multipart/")) {
            walkMultipart(part, depth, state)
            return
        }

        val contentId = extractContentId(part)
        val disposition = part.disposition?.lowercase(Locale.ROOT)
        val isInline = disposition == Part.INLINE || (!contentId.isNullOrEmpty() && disposition != Part.ATTACHMENT)

        when {
            isInlineRasterImage(isInline, contentId, mimeType) -> collectInlineImage(part, contentId!!, state)
            isAttachmentPart(part) -> collectAttachment(part, contentId, mimeType, isInline, state)
            else -> collectTextPart(part, mimeType, state)
        }
    }

    private fun walkMultipart(part: Part, depth: Int, state: MimeWalkState) {
        val multipart = runCatching { part.content as? Multipart }.getOrNull() ?: return
        for (i in 0 until multipart.count) {
            walkPart(multipart.getBodyPart(i), depth + 1, state)
        }
    }

    private fun isInlineRasterImage(isInline: Boolean, contentId: String?, mimeType: String): Boolean {
        if (!isInline || contentId.isNullOrEmpty()) return false
        return mimeType.startsWith("image/") && mimeType != "image/svg+xml"
    }

    private fun collectInlineImage(part: Part, contentId: String, state: MimeWalkState) {
        val bytes = readBoundedBytes(part.inputStream, MAX_INLINE_IMAGE_BYTES.toLong()) ?: return
        val verifiedMime = RasterImageSniffer.sniffMimeType(bytes) ?: return
        state.inlineParts[contentId] = ParsedInlinePart(contentId, verifiedMime, bytes)
    }

    private fun collectAttachment(
        part: Part,
        contentId: String?,
        mimeType: String,
        isInline: Boolean,
        state: MimeWalkState,
    ) {
        val rawFilename = part.fileName?.let(::decodeHeaderText)
        val safeName = AttachmentFilenameSanitizer.sanitize(rawFilename ?: defaultFilenameForMime(mimeType))
        state.attachments += ParsedAttachmentMeta(
            partIndex = state.attachmentIndex++,
            contentId = contentId,
            filename = safeName,
            mimeType = mimeType,
            sizeBytes = part.size.toLong().coerceAtLeast(0L),
            isInline = isInline,
        )
    }

    private fun collectTextPart(part: Part, mimeType: String, state: MimeWalkState) {
        val remaining = MAX_TEXT_BYTES - state.accumulatedTextBytes
        if (remaining <= 0) return
        when (mimeType) {
            "text/plain" -> {
                val (text, bytesRead) = readPartTextBounded(part, remaining)
                if (text.isNotEmpty()) {
                    state.plainParts += text
                    state.accumulatedTextBytes += bytesRead
                }
            }
            "text/html" -> {
                val (html, bytesRead) = readPartTextBounded(part, remaining)
                if (html.isNotEmpty()) {
                    state.htmlParts += html
                    state.accumulatedTextBytes += bytesRead
                }
            }
        }
    }

    private fun findAttachmentPart(part: Part, targetIndex: Int): Part? {
        var currentIndex = 0
        fun search(node: Part, depth: Int): Part? {
            if (depth > MAX_MIME_DEPTH) return null
            val mimeType = normalizedMimeType(node.contentType)
            if (mimeType.startsWith("multipart/")) {
                val multipart = runCatching { node.content as? Multipart }.getOrNull() ?: return null
                for (i in 0 until multipart.count) {
                    val found = search(multipart.getBodyPart(i), depth + 1)
                    if (found != null) return found
                }
                return null
            }
            if (isAttachmentPart(node)) {
                if (currentIndex == targetIndex) return node
                currentIndex++
            }
            return null
        }
        return search(part, 0)
    }

    private fun isAttachmentPart(part: Part): Boolean {
        val disposition = part.disposition?.lowercase(Locale.ROOT)
        val mimeType = normalizedMimeType(part.contentType)
        if (disposition == Part.ATTACHMENT) return true
        if (!part.fileName.isNullOrBlank() && mimeType != "text/plain" && mimeType != "text/html") {
            return extractContentId(part).isNullOrEmpty() || disposition == Part.ATTACHMENT
        }
        return false
    }

    private fun extractDeliveredToAddresses(message: MimeMessage): List<String> {
        val headers = buildList {
            message.getHeader("Delivered-To")?.let { addAll(it) }
            message.getHeader("X-Original-To")?.let { addAll(it) }
        }
        return headers.flatMap { raw ->
            runCatching {
                InternetAddress.parse(raw, false).mapNotNull { it.address?.trim()?.lowercase(Locale.ROOT) }
            }.getOrDefault(emptyList())
        }.distinct()
    }

    private fun parseAddresses(addresses: Array<Address>?): List<MailAddress> {
        if (addresses.isNullOrEmpty()) return emptyList()
        return addresses.mapNotNull { addr ->
            when (addr) {
                is InternetAddress -> {
                    val email = addr.address?.trim()?.takeIf { it.isNotEmpty() } ?: return@mapNotNull null
                    val personal = addr.personal?.let(::decodeHeaderText)?.takeIf { it.isNotBlank() }
                    MailAddress(address = email, displayName = personal)
                }
                else -> MailAddress(address = addr.toString().trim(), displayName = null)
            }
        }
    }

    private fun extractMessageIds(headers: Array<String>?): List<String> {
        if (headers.isNullOrEmpty()) return emptyList()
        return headers.flatMap { line ->
            MESSAGE_ID_TOKEN_REGEX.findAll(line).map { it.value }.toList()
        }
    }

    private fun extractContentId(part: Part): String? {
        val directCid = (part as? MimeBodyPart)?.let { runCatching { it.contentID }.getOrNull() }
        val raw = directCid ?: part.getHeader("Content-ID")?.firstOrNull()
        return raw?.trim()?.trim('<', '>')?.takeIf { it.isNotEmpty() }
    }

    private fun normalizedMimeType(contentType: String?): String =
        contentType?.substringBefore(';')?.trim()?.lowercase(Locale.ROOT).orEmpty()

    private fun decodeHeaderText(raw: String): String =
        runCatching { MimeUtility.decodeText(raw) }.getOrDefault(raw).trim()

    internal fun readPartTextBounded(part: Part, maxBytes: Int): Pair<String, Int> {
        if (maxBytes <= 0) return "" to 0
        val bytes = runCatching {
            readUpToBytes(part.inputStream, maxBytes)
        }.getOrDefault(ByteArray(0))
        if (bytes.isEmpty()) return "" to 0
        val charset = resolvePartCharset(part.contentType)
        val decoded = String(bytes, charset)
        return decoded to bytes.size
    }

    private fun resolvePartCharset(rawContentType: String?): Charset {
        if (rawContentType.isNullOrBlank()) return Charsets.UTF_8
        val declared = runCatching {
            ContentType(rawContentType).getParameter("charset")?.trim()
        }.getOrNull()
        if (declared.isNullOrBlank()) return Charsets.UTF_8
        return runCatching {
            Charset.forName(MimeUtility.javaCharset(declared))
        }.getOrDefault(Charsets.UTF_8)
    }

    private fun readUpToBytes(stream: InputStream, limit: Int): ByteArray =
        stream.use { input ->
            val out = ByteArrayOutputStream(minOf(limit, 8192))
            val buf = ByteArray(8192)
            var remaining = limit
            while (remaining > 0) {
                val toRead = minOf(buf.size, remaining)
                val read = input.read(buf, 0, toRead)
                if (read == -1) break
                out.write(buf, 0, read)
                remaining -= read
            }
            out.toByteArray()
        }

    private fun readBoundedBytes(stream: InputStream, limit: Long): ByteArray? =
        stream.use { input ->
            val out = ByteArrayOutputStream()
            val buf = ByteArray(8192)
            var total = 0L
            while (true) {
                val read = input.read(buf)
                if (read == -1) break
                total += read
                if (total > limit) return null
                out.write(buf, 0, read)
            }
            out.toByteArray()
        }

    private fun normalizeSnippet(text: String): String =
        text.replace(Regex("\\s+"), " ").trim().take(SNIPPET_MAX_CHARS)

    private fun defaultFilenameForMime(mimeType: String): String {
        val subtype = mimeType.substringAfter('/', missingDelimiterValue = "bin")
            .replace(Regex("[^A-Za-z0-9]"), "")
            .ifBlank { "bin" }
        return "attachment.$subtype"
    }
}
