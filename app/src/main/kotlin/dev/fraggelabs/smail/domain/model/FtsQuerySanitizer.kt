package dev.fraggelabs.smail.domain.model

/**
 * Converts free-form user search input into a safe SQLite FTS4 MATCH prefix expression
 * plus an escaped SQLite `LIKE` substring pattern for partial/Unicode matching.
 *
 * Strips FTS4 operators (`"`, `*`, `:`, `-`, `(`, `)`, `^`, `AND`, `OR`, `NOT`, `NEAR`)
 * so user input can never trigger SQLite FTS syntax errors or query-operator injection.
 */
object FtsQuerySanitizer {

    private val FTS_RESERVED_KEYWORDS = setOf("AND", "OR", "NOT", "NEAR")
    private val NEAR_OPERATOR_REGEX = Regex("""\bNEAR/\d+\b""", RegexOption.IGNORE_CASE)
    private val TOKEN_SPLIT_REGEX = Regex("""[^\p{L}\p{N}]+""")

    fun toSafeMatchQuery(rawQuery: String): String? {
        val tokens = rawQuery
            .replace(NEAR_OPERATOR_REGEX, " ")
            .trim()
            .split(TOKEN_SPLIT_REGEX)
            .filter { it.isNotEmpty() && it.uppercase() !in FTS_RESERVED_KEYWORDS }
            .take(8)

        if (tokens.isEmpty()) return null
        // SQLite FTS4 prefix queries require unquoted `token*` (NOT `"token"*`).
        return tokens.joinToString(" ") { token -> "$token*" }
    }

    fun toLikePattern(rawQuery: String): String {
        val trimmed = rawQuery.trim()
        val escaped = trimmed
            .replace("\\", "\\\\")
            .replace("%", "\\%")
            .replace("_", "\\_")
        return "%$escaped%"
    }
}
