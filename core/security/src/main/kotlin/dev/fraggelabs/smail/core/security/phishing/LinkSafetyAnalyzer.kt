package dev.fraggelabs.smail.core.security.phishing

import kotlinx.serialization.Serializable
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import java.net.IDN
import java.util.Locale

@Serializable
enum class LinkRiskReason {
    DISPLAY_TEXT_DOMAIN_MISMATCH,
    PUNYCODE_OR_IDN_HOMOGRAPH,
    USERINFO_SPOOFING,
    PLAINTEXT_HTTP,
    UNSAFE_SCHEME,
}

/**
 * Pre-analyzed link metadata persisted alongside sanitized HTML so link safety inspection
 * works identically offline and with WebView JavaScript permanently disabled.
 */
@Serializable
data class SanitizedLink(
    val token: String,
    val originalHref: String,
    val visibleText: String,
    val targetHost: String?,
    val riskReasons: Set<LinkRiskReason>,
) {
    val requiresWarning: Boolean
        get() = riskReasons.isNotEmpty()
}

/**
 * Analyzes HTML anchor text and `href` targets at sanitization time (zero JS required)
 * to detect deceptive links, homographs, userinfo spoofing, and disallowed schemes.
 */
object LinkSafetyAnalyzer {

    private val ALLOWED_SCHEMES = setOf("https", "http", "mailto")

    // Matches URLs or bare domain-like display texts (e.g. "https://bank.com/login" or "paypal.com/verify")
    private val DOMAIN_IN_TEXT_REGEX = Regex(
        pattern = """(?:https?://(?:[^\s/@]+@)?)?([A-Za-z0-9-]+(?:\.[A-Za-z0-9-]+)+)(?:[:/?#]|$)""",
        option = RegexOption.IGNORE_CASE,
    )

    // Matches bare email addresses such as "user@example.com" (no scheme/path)
    private val BARE_EMAIL_REGEX = Regex(
        pattern = """^[A-Za-z0-9._%+\-]+@[A-Za-z0-9.\-]+\.[A-Za-z]{2,}$""",
    )

    fun isAllowedScheme(href: String): Boolean {
        val scheme = extractScheme(href) ?: return false
        return scheme in ALLOWED_SCHEMES
    }

    fun analyze(
        token: String,
        visibleText: String,
        rawHref: String,
    ): SanitizedLink {
        val trimmedHref = rawHref.trim()
        val trimmedText = visibleText.trim()
        val scheme = extractScheme(trimmedHref)
        val risks = mutableSetOf<LinkRiskReason>()

        if (scheme == null || scheme !in ALLOWED_SCHEMES) {
            risks += LinkRiskReason.UNSAFE_SCHEME
            return SanitizedLink(
                token = token,
                originalHref = trimmedHref,
                visibleText = trimmedText,
                targetHost = null,
                riskReasons = risks,
            )
        }

        if (scheme == "mailto") {
            return SanitizedLink(
                token = token,
                originalHref = trimmedHref,
                visibleText = trimmedText,
                targetHost = trimmedHref.substringAfter('@', missingDelimiterValue = "").ifBlank { null },
                riskReasons = emptySet(),
            )
        }

        if (scheme == "http") {
            risks += LinkRiskReason.PLAINTEXT_HTTP
        }

        val parsedUrl = trimmedHref.toHttpUrlOrNull()
        if (parsedUrl == null) {
            risks += LinkRiskReason.UNSAFE_SCHEME
            return SanitizedLink(
                token = token,
                originalHref = trimmedHref,
                visibleText = trimmedText,
                targetHost = null,
                riskReasons = risks,
            )
        }

        val host = parsedUrl.host.lowercase(Locale.ROOT)
        if (parsedUrl.username.isNotEmpty() || parsedUrl.password.isNotEmpty()) {
            risks += LinkRiskReason.USERINFO_SPOOFING
        }

        if (isPunycodeOrIdn(trimmedHref, host)) {
            risks += LinkRiskReason.PUNYCODE_OR_IDN_HOMOGRAPH
        }

        val displayedDomain = extractDisplayedDomain(trimmedText)
        if (displayedDomain != null) {
            val targetRegistrable = registrableDomain(host)
            val displayedRegistrable = registrableDomain(displayedDomain)
            if (targetRegistrable != displayedRegistrable) {
                risks += LinkRiskReason.DISPLAY_TEXT_DOMAIN_MISMATCH
            }
        }

        return SanitizedLink(
            token = token,
            originalHref = trimmedHref,
            visibleText = trimmedText,
            targetHost = host,
            riskReasons = risks,
        )
    }

    private fun extractScheme(href: String): String? {
        // Strip leading control chars/whitespace browsers might ignore in scheme parsing
        val cleaned = href.trimStart { it.code <= 0x20 }
        val colonIdx = cleaned.indexOf(':')
        if (colonIdx <= 0) return null
        val candidate = cleaned.substring(0, colonIdx)
        if (!candidate.all(::isValidSchemeChar)) {
            return null
        }
        return candidate.lowercase(Locale.ROOT)
    }

    private fun isValidSchemeChar(ch: Char): Boolean =
        ch.isLetterOrDigit() || ch == '+' || ch == '-' || ch == '.'

    private fun isPunycodeOrIdn(rawHref: String, normalizedHost: String): Boolean {
        if (normalizedHost.split('.').any { it.startsWith("xn--") }) return true
        val authority = rawHref.substringAfter("://", "")
            .substringBefore('/')
            .substringBefore('?')
            .substringBefore('#')
            .substringAfterLast('@')
            .substringBefore(':')
        return authority.any { it.code > 0x7F }
    }

    private fun extractDisplayedDomain(visibleText: String): String? {
        if (visibleText.isBlank() || BARE_EMAIL_REGEX.matches(visibleText)) return null
        return DOMAIN_IN_TEXT_REGEX.findAll(visibleText)
            .mapNotNull { match -> extractCandidateDomain(visibleText, match) }
            .firstOrNull()
    }

    private fun extractCandidateDomain(visibleText: String, match: MatchResult): String? {
        val matchStart = match.range.first
        val hasExplicitScheme = match.value.startsWith("http://", ignoreCase = true) ||
            match.value.startsWith("https://", ignoreCase = true)
        // Skip bare email-address domains embedded in prose (e.g. "Contact support@example.com"),
        // while still inspecting URLs containing '@' in query strings, paths, or userinfo.
        if (!hasExplicitScheme && matchStart > 0 && visibleText[matchStart - 1] == '@') {
            return null
        }
        val candidate = match.groupValues[1].lowercase(Locale.ROOT)
        val tld = candidate.substringAfterLast('.')
        if (tld.length < 2 || !tld.all { it.isLetter() }) return null
        return runCatching { IDN.toASCII(candidate).lowercase(Locale.ROOT) }.getOrDefault(candidate)
    }

    private fun registrableDomain(host: String): String =
        PublicSuffixResolver.registrableDomain(host)
}
