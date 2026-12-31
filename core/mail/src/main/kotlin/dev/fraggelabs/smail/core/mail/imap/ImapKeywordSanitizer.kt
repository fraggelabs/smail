package dev.fraggelabs.smail.core.mail.imap

import java.text.Normalizer
import java.util.Locale

/**
 * Validates and normalizes user-defined email labels to RFC 3501 IMAP keywords (`atom` tokens).
 *
 * Security & interoperability:
 * - Rejects whitespace, control chars, leading `\`, and IMAP atom-specials (`()[]{}\*%"`).
 * - Filters out common internal/spam/client-status server keywords (`NonJunk`, `$MDNSent`, etc.)
 *   so auto-discovered labels remain clean and meaningful.
 * - Recognizes Mozilla Thunderbird's standard `$label1`–`$label5` keywords seamlessly.
 */
object ImapKeywordSanitizer {

    private const val MAX_KEYWORD_LENGTH = 48

    private val DIACRITICS_REGEX = Regex("""\p{InCombiningDiacriticalMarks}+""")
    private val INVALID_SLUG_CHARS = Regex("""[^a-z0-9_$-]+""")
    private val MULTI_UNDERSCORE = Regex("""_+""")

    private val IGNORED_SYSTEM_KEYWORDS = setOf(
        "junk",
        "nonjunk",
        "notjunk",
        "junkrecorded",
        "forwarded",
        "redirected",
        "seen",
        "answered",
        "flagged",
        "deleted",
        "draft",
        "recent",
        "\$junk",
        "\$notjunk",
        "\$mdnsent",
        "\$forwarded",
        "\$phishing",
        "\$hasattachment",
        "\$hasnoattachment",
        "\$submitted",
        "\$signed",
        "\$encrypted",
        "\$has_cal",
        "\$mailflagbit0",
        "\$mailflagbit1",
        "\$mailflagbit2",
    )

    private val THUNDERBIRD_DEFAULTS: Map<String, Pair<String, Long>> = mapOf(
        "\$label1" to ("Important" to 0xFFE53935L),
        "\$label2" to ("Work" to 0xFFFB8C00L),
        "\$label3" to ("Personal" to 0xFF2E9E5BL),
        "\$label4" to ("To Do" to 0xFF1E88E5L),
        "\$label5" to ("Later" to 0xFF8E24AAL),
    )

    val DEFAULT_PALETTE_ARGB: List<Long> = listOf(
        0xFFE53935L, // Ruby
        0xFFFF6D3BL, // Coral
        0xFFF9A825L, // Amber
        0xFF7CB342L, // Lime
        0xFF00A86BL, // Emerald
        0xFF0097A7L, // Teal
        0xFF1E88E5L, // Sky
        0xFF4F46E5L, // Indigo
        0xFF9333EAL, // Violet
        0xFFEC4899L, // Rose
    )

    fun toImapKeyword(displayName: String): String {
        val decomposed = Normalizer.normalize(displayName.trim(), Normalizer.Form.NFD)
        val ascii = DIACRITICS_REGEX.replace(decomposed, "")
            .lowercase(Locale.ROOT)
        val slug = MULTI_UNDERSCORE.replace(INVALID_SLUG_CHARS.replace(ascii, "_"), "_")
            .trim('_')
            .take(MAX_KEYWORD_LENGTH)
        require(slug.isNotEmpty() && isValidKeyword(slug)) {
            "Label name must contain at least one letter or digit."
        }
        return slug
    }

    fun isValidKeyword(keyword: String): Boolean {
        if (keyword.isEmpty() || keyword.length > MAX_KEYWORD_LENGTH) return false
        if (keyword.startsWith('\\')) return false
        return keyword.all { ch ->
            ch.code in 0x21..0x7E && ch !in ATOM_SPECIALS
        }
    }

    fun filterUserKeywords(rawFlags: Array<String>?): List<String> {
        if (rawFlags.isNullOrEmpty()) return emptyList()
        return rawFlags
            .map { it.trim() }
            .filter { raw ->
                isValidKeyword(raw) && raw.lowercase(Locale.ROOT) !in IGNORED_SYSTEM_KEYWORDS
            }
            .distinctBy { it.lowercase(Locale.ROOT) }
    }

    fun defaultDisplayName(imapKeyword: String): String {
        val lower = imapKeyword.lowercase(Locale.ROOT)
        THUNDERBIRD_DEFAULTS[lower]?.let { return it.first }
        return imapKeyword
            .removePrefix("\$")
            .replace('_', ' ')
            .replace('-', ' ')
            .trim()
            .split(' ')
            .filter { it.isNotEmpty() }
            .joinToString(" ") { part ->
                part.replaceFirstChar { ch ->
                    if (ch.isLowerCase()) ch.titlecase(Locale.ROOT) else ch.toString()
                }
            }
            .ifEmpty { imapKeyword }
    }

    fun defaultColorArgb(imapKeyword: String): Long {
        val lower = imapKeyword.lowercase(Locale.ROOT)
        THUNDERBIRD_DEFAULTS[lower]?.let { return it.second }
        val idx = (lower.hashCode() and Int.MAX_VALUE) % DEFAULT_PALETTE_ARGB.size
        return DEFAULT_PALETTE_ARGB[idx]
    }

    private val ATOM_SPECIALS = setOf('(', ')', '{', '}', '[', ']', '%', '*', '"', '\\')
}
