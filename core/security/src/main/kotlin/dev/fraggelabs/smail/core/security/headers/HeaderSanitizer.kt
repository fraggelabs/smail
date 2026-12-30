package dev.fraggelabs.smail.core.security.headers

/**
 * Prevents SMTP and RFC 5322 MIME header injection by stripping CR, LF, NUL, and control characters
 * from all user-supplied header fields (Subject, Display Names, Recipient Addresses, Thread IDs).
 */
object HeaderSanitizer {

    private const val MAX_HEADER_LENGTH = 998
    private const val MAX_EMAIL_LENGTH = 254

    private val EMAIL_REGEX = Regex(
        pattern = "^[A-Za-z0-9.!#\$%&'*+/=?^_`{|}~-]+@[A-Za-z0-9-]+(?:\\.[A-Za-z0-9-]+)+$",
    )
    private val MESSAGE_ID_REGEX = Regex("^<[^\\s<>@]+@[^\\s<>@]+>$")

    /**
     * Strips CR (`\r`), LF (`\n`), NUL (`\u0000`), and all ASCII control characters (`0x00..0x1F`, `0x7F`),
     * replacing line breaks with single spaces so header folding or injection (`\r\nBcc: ...`) is impossible.
     */
    fun sanitizeHeaderValue(raw: String, maxLength: Int = MAX_HEADER_LENGTH): String {
        val cleaned = buildString(raw.length) {
            var lastWasSpace = false
            for (ch in raw) {
                when {
                    ch == '\r' || ch == '\n' || ch == '\t' -> {
                        if (!lastWasSpace) {
                            append(' ')
                            lastWasSpace = true
                        }
                    }
                    ch.code < 0x20 || ch.code == 0x7F -> {
                        // Drop NUL and all other ASCII control characters completely.
                    }
                    else -> {
                        append(ch)
                        lastWasSpace = ch == ' '
                    }
                }
            }
        }.trim()
        return if (cleaned.length > maxLength) cleaned.take(maxLength).trimEnd() else cleaned
    }

    /**
     * Sanitizes a sender/alias/recipient display name, removing control chars, CR/LF, and double quotes.
     */
    fun sanitizeDisplayName(raw: String): String =
        sanitizeHeaderValue(raw, maxLength = 256)
            .replace("\"", "")
            .trim()

    /**
     * Strictly validates an email address without silently repairing injection payloads.
     *
     * @throws IllegalArgumentException if the address contains CR/LF/control chars or invalid syntax.
     */
    fun requireValidEmailAddress(raw: String): String {
        require(raw.none { it == '\r' || it == '\n' || it.code < 0x20 || it.code == 0x7F }) {
            "Email address contains disallowed control or newline characters."
        }
        val trimmed = raw.trim()
        require(trimmed.isNotEmpty() && trimmed.length <= MAX_EMAIL_LENGTH) {
            "Email address length is invalid."
        }
        require(EMAIL_REGEX.matches(trimmed)) {
            "Email address syntax is invalid."
        }
        return trimmed
    }

    /**
     * Sanitizes an RFC 5322 Message-ID token for `In-Reply-To` / `References` headers.
     * Returns null if the candidate is malformed or contains injection characters.
     */
    fun sanitizeMessageIdOrNull(raw: String): String? {
        if (raw.any(::isDisallowedControlChar)) {
            return null
        }
        val trimmed = raw.trim()
        return trimmed.takeIf { it.length <= MAX_HEADER_LENGTH && MESSAGE_ID_REGEX.matches(it) }
    }

    private fun isDisallowedControlChar(ch: Char): Boolean =
        ch.code < 0x20 || ch.code == 0x7F
}
