package dev.fraggelabs.smail.core.mail.autoconfig

import dev.fraggelabs.smail.core.security.phishing.PublicSuffixResolver
import java.util.Locale

/**
 * Extracts the registrable base domain (eTLD+1) from an MX host
 * (e.g., `mailserver.purelymail.com` -> `purelymail.com`,
 * `mx1.mail.example.co.uk` -> `example.co.uk`).
 */
object MxDomainExtractor {

    fun extractBaseDomain(mxHost: String): String? {
        val cleaned = mxHost.trim().trimEnd('.').lowercase(Locale.ROOT)
        if (!AutoconfigSecurityFilter.isValidHostname(cleaned)) return null
        return PublicSuffixResolver.registrableDomain(cleaned).takeIf { it.contains('.') }
    }
}
