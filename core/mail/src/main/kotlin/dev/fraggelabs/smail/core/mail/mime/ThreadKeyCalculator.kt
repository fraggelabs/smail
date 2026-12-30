package dev.fraggelabs.smail.core.mail.mime

import java.security.MessageDigest
import java.util.Locale

/**
 * Computes a deterministic local thread grouping key inspired by RFC 5256 / JWZ threading.
 *
 * Priority:
 * 1. First (root) Message-ID in `References`.
 * 2. `In-Reply-To` Message-ID.
 * 3. Own `Message-ID` when subject is blank, or normalized subject (stripping localized
 *    `Re:`, `Fwd:`, `Fw:`, `Sv:`, `Aw:`, `Antw:` prefixes).
 */
object ThreadKeyCalculator {

    private val REPLY_PREFIX_REGEX = Regex(
        pattern = """^(?:(?:re|fwd?|sv|aw|antw|vs|res)(?:\[\d+])?:\s*)+""",
        option = RegexOption.IGNORE_CASE,
    )

    fun compute(
        messageId: String?,
        inReplyTo: String?,
        references: List<String>,
        subject: String,
    ): String {
        val rootRef = references.firstOrNull { it.isNotBlank() }?.trim()?.lowercase(Locale.ROOT)
        if (!rootRef.isNullOrEmpty()) {
            return "ref:${sha256Prefix(rootRef)}"
        }

        val replyTarget = inReplyTo?.trim()?.lowercase(Locale.ROOT)
        if (!replyTarget.isNullOrEmpty()) {
            return "ref:${sha256Prefix(replyTarget)}"
        }

        val normalizedSubject = normalizeSubject(subject)
        if (normalizedSubject.isNotEmpty()) {
            return "sub:${sha256Prefix(normalizedSubject)}"
        }

        val ownId = messageId?.trim()?.lowercase(Locale.ROOT).orEmpty()
        return "msg:${sha256Prefix(ownId)}"
    }

    fun normalizeSubject(subject: String): String =
        subject.trim()
            .replace(REPLY_PREFIX_REGEX, "")
            .replace(Regex("\\s+"), " ")
            .trim()
            .lowercase(Locale.ROOT)

    private fun sha256Prefix(input: String): String {
        val digest = MessageDigest.getInstance("SHA-256").digest(input.toByteArray(Charsets.UTF_8))
        return digest.take(12).joinToString("") { "%02x".format(it) }
    }
}
