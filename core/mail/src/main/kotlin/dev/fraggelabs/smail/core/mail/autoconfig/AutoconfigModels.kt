package dev.fraggelabs.smail.core.mail.autoconfig

import kotlinx.serialization.Serializable

@Serializable
enum class TlsMode {
    IMPLICIT_TLS,
    STARTTLS,
}

@Serializable
data class ServerEndpoint(
    val host: String,
    val port: Int,
    val tlsMode: TlsMode,
    val username: String,
)

@Serializable
enum class DiscoverySource {
    DOMAIN_AUTOCONFIG,
    DOMAIN_WELL_KNOWN,
    DNS_SRV,
    MX_PROVIDER_AUTOCONFIG,
    MOZILLA_ISPDB,
}

@Serializable
data class DiscoveredMailConfig(
    val imap: ServerEndpoint,
    val smtp: ServerEndpoint,
    val source: DiscoverySource,
    val providerDisplayName: String? = null,
    val resolvedDomain: String,
)

enum class AutoconfigStage {
    CHECKING_DOMAIN,
    CHECKING_DNS_SRV,
    CHECKING_MX_RECORDS,
    CHECKING_PROVIDER,
    CHECKING_ISPDB,
}
