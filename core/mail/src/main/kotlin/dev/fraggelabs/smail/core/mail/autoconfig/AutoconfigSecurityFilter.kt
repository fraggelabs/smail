package dev.fraggelabs.smail.core.mail.autoconfig

import dev.fraggelabs.smail.core.mail.MailProtocolDefaults
import java.util.Locale

/**
 * Validates discovered server endpoints, rejects plaintext/unencrypted configs,
 * prefers implicit TLS (IMAPS 993 / SMTPS 465) over STARTTLS, and expands
 * username placeholders strictly on-device.
 */
internal object AutoconfigSecurityFilter {

    private const val MAX_HOSTNAME_LENGTH = 253
    private const val MIN_PORT = 1
    private const val MAX_PORT = 65535
    private val LABEL_REGEX = Regex("^[A-Za-z0-9](?:[A-Za-z0-9-]{0,61}[A-Za-z0-9])?$")

    fun filterAndBuild(
        raw: RawAutoconfigDocument,
        emailAddress: String,
        source: DiscoverySource,
        resolvedDomain: String,
    ): DiscoveredMailConfig? {
        val imap = selectBestEndpoint(
            candidates = raw.incomingServers.filter { it.type == "imap" },
            emailAddress = emailAddress,
            defaultImplicitPort = MailProtocolDefaults.IMAPS_PORT,
            defaultStartTlsPort = MailProtocolDefaults.IMAP_STARTTLS_PORT,
        ) ?: return null

        val smtp = selectBestEndpoint(
            candidates = raw.outgoingServers.filter { it.type == "smtp" },
            emailAddress = emailAddress,
            defaultImplicitPort = MailProtocolDefaults.SMTPS_PORT,
            defaultStartTlsPort = MailProtocolDefaults.SMTP_STARTTLS_PORT,
        ) ?: return null

        return DiscoveredMailConfig(
            imap = imap,
            smtp = smtp,
            source = source,
            providerDisplayName = raw.displayName?.take(120),
            resolvedDomain = resolvedDomain,
        )
    }

    fun isValidHostname(rawHost: String): Boolean {
        val host = rawHost.trim().trimEnd('.')
        if (host.isEmpty() || host.length > MAX_HOSTNAME_LENGTH) return false
        if (host.any { it.code <= 0x20 || it.code == 0x7F }) return false
        val labels = host.split('.')
        if (labels.size < 2) return false
        return labels.all { LABEL_REGEX.matches(it) }
    }

    fun isValidPort(port: Int): Boolean = port in MIN_PORT..MAX_PORT

    fun expandUsernameTemplate(template: String?, emailAddress: String): String {
        val normalizedEmail = emailAddress.trim()
        if (template.isNullOrBlank()) return normalizedEmail
        val localPart = normalizedEmail.substringBefore('@')
        val domain = normalizedEmail.substringAfter('@')
        return template
            .replace("%EMAILADDRESS%", normalizedEmail, ignoreCase = true)
            .replace("%EMAILLOCALPART%", localPart, ignoreCase = true)
            .replace("%EMAILDOMAIN%", domain, ignoreCase = true)
            .trim()
            .ifEmpty { normalizedEmail }
    }

    private fun selectBestEndpoint(
        candidates: List<RawAutoconfigServer>,
        emailAddress: String,
        defaultImplicitPort: Int,
        defaultStartTlsPort: Int,
    ): ServerEndpoint? {
        val validEndpoints = candidates.mapNotNull { candidate ->
            val tlsMode = parseSecureSocketType(candidate.socketType) ?: return@mapNotNull null
            val host = candidate.hostname.trim().trimEnd('.').lowercase(Locale.ROOT)
            if (!isValidHostname(host)) return@mapNotNull null

            val port = candidate.port ?: when (tlsMode) {
                TlsMode.IMPLICIT_TLS -> defaultImplicitPort
                TlsMode.STARTTLS -> defaultStartTlsPort
            }
            if (!isValidPort(port)) return@mapNotNull null

            ServerEndpoint(
                host = host,
                port = port,
                tlsMode = tlsMode,
                username = expandUsernameTemplate(candidate.usernameTemplate, emailAddress),
            )
        }

        // Prefer implicit TLS (IMAPS / SMTPS) over STARTTLS.
        return validEndpoints.firstOrNull { it.tlsMode == TlsMode.IMPLICIT_TLS }
            ?: validEndpoints.firstOrNull { it.tlsMode == TlsMode.STARTTLS }
    }

    private fun parseSecureSocketType(socketType: String): TlsMode? =
        when (socketType.trim().uppercase(Locale.ROOT)) {
            "SSL", "TLS" -> TlsMode.IMPLICIT_TLS
            "STARTTLS" -> TlsMode.STARTTLS
            else -> null // Reject "plain", "none", or unknown modes strictly.
        }
}
