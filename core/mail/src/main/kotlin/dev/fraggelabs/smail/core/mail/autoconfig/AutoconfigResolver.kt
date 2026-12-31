package dev.fraggelabs.smail.core.mail.autoconfig

import dev.fraggelabs.smail.core.security.SecurityConstants
import dev.fraggelabs.smail.core.security.SmailLogger
import dev.fraggelabs.smail.core.security.headers.HeaderSanitizer
import dev.fraggelabs.smail.core.security.tls.HardenedHttpClientFactory
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.io.InputStream
import java.util.Locale

/**
 * Configurable HTTPS endpoint templates for autoconfig discovery.
 * Production uses standard Thunderbird-compatible HTTPS URLs; tests can point at MockWebServer.
 */
data class AutoconfigEndpointTemplates(
    val domainAutoconfigUrl: (domain: String) -> String = { d ->
        "https://autoconfig.$d/mail/config-v1.1.xml"
    },
    val wellKnownAutoconfigUrl: (domain: String) -> String = { d ->
        "https://$d/.well-known/autoconfig/mail/config-v1.1.xml"
    },
    val ispdbUrl: (domain: String) -> String = { d ->
        "https://autoconfig.thunderbird.net/v1.1/$d"
    },
)

/**
 * Prioritized Thunderbird-style email autoconfig resolver:
 * 1. Domain HTTPS Autoconfig (`autoconfig.<domain>` then `<domain>/.well-known/autoconfig/...`)
 * 2. RFC 6186 DNS SRV (`_imaps._tcp` / `_submissions._tcp`, STARTTLS fallback `_imap`/`_submission`)
 * 3. MX Record -> Provider base domain HTTPS Autoconfig -> Mozilla ISPDB (`<domain>`, then `<mxDomain>`)
 *
 * Security & privacy invariants:
 * - Strictly HTTPS-only for all HTTP lookups; never falls back to plaintext HTTP.
 * - Never transmits the user's local-part (full email address) to external endpoints.
 * - Enforces 128 KiB XML size cap and XXE-hardened parsing.
 * - Rejects plaintext/unencrypted IMAP or SMTP server configs.
 */
class AutoconfigResolver(
    private val httpClient: OkHttpClient = HardenedHttpClientFactory.create(),
    private val dnsLookup: DnsLookup = AndroidDnsResolverLookup(),
    private val endpoints: AutoconfigEndpointTemplates = AutoconfigEndpointTemplates(),
    private val ioDispatcher: CoroutineDispatcher = Dispatchers.IO,
) {

    suspend fun discover(
        emailAddress: String,
        onStageChanged: (AutoconfigStage) -> Unit = {},
    ): DiscoveredMailConfig? = withContext(ioDispatcher) {
        val validEmail = runCatching { HeaderSanitizer.requireValidEmailAddress(emailAddress) }
            .getOrNull() ?: return@withContext null
        val domain = validEmail.substringAfter('@').lowercase(Locale.ROOT)
        if (!AutoconfigSecurityFilter.isValidHostname(domain)) return@withContext null

        // Stage 1: Domain-level Mozilla Autoconfig (HTTPS only)
        onStageChanged(AutoconfigStage.CHECKING_DOMAIN)
        fetchAndFilterXml(
            url = endpoints.domainAutoconfigUrl(domain),
            emailAddress = validEmail,
            source = DiscoverySource.DOMAIN_AUTOCONFIG,
            resolvedDomain = domain,
        )?.let { return@withContext it }

        fetchAndFilterXml(
            url = endpoints.wellKnownAutoconfigUrl(domain),
            emailAddress = validEmail,
            source = DiscoverySource.DOMAIN_WELL_KNOWN,
            resolvedDomain = domain,
        )?.let { return@withContext it }

        // Stage 2: RFC 6186 DNS SRV Records
        onStageChanged(AutoconfigStage.CHECKING_DNS_SRV)
        discoverViaSrv(validEmail, domain)?.let { return@withContext it }

        // Stage 3: MX Record Resolution + Provider Autoconfig / Mozilla ISPDB
        onStageChanged(AutoconfigStage.CHECKING_MX_RECORDS)
        val mxBaseDomains = resolveMxBaseDomains(domain)
        SmailLogger.d(TAG, "Resolved MX base domains for $domain: $mxBaseDomains")

        if (mxBaseDomains.isNotEmpty()) {
            onStageChanged(AutoconfigStage.CHECKING_PROVIDER)
            discoverViaMxProvider(validEmail, domain, mxBaseDomains)?.let { return@withContext it }
        }

        onStageChanged(AutoconfigStage.CHECKING_ISPDB)
        discoverViaIspdb(validEmail, domain, mxBaseDomains)?.let { return@withContext it }

        null
    }

    private fun discoverViaMxProvider(
        emailAddress: String,
        domain: String,
        mxBaseDomains: List<String>,
    ): DiscoveredMailConfig? {
        for (mxDomain in mxBaseDomains) {
            if (mxDomain == domain) continue
            fetchAndFilterXml(
                url = endpoints.domainAutoconfigUrl(mxDomain),
                emailAddress = emailAddress,
                source = DiscoverySource.MX_PROVIDER_AUTOCONFIG,
                resolvedDomain = mxDomain,
            )?.let { return it }

            fetchAndFilterXml(
                url = endpoints.wellKnownAutoconfigUrl(mxDomain),
                emailAddress = emailAddress,
                source = DiscoverySource.MX_PROVIDER_AUTOCONFIG,
                resolvedDomain = mxDomain,
            )?.let { return it }
        }
        return null
    }

    private fun discoverViaIspdb(
        emailAddress: String,
        domain: String,
        mxBaseDomains: List<String>,
    ): DiscoveredMailConfig? {
        val ispdbCandidates = linkedSetOf(domain).apply { addAll(mxBaseDomains) }
        for (candidateDomain in ispdbCandidates) {
            fetchAndFilterXml(
                url = endpoints.ispdbUrl(candidateDomain),
                emailAddress = emailAddress,
                source = DiscoverySource.MOZILLA_ISPDB,
                resolvedDomain = candidateDomain,
            )?.let { return it }
        }
        return null
    }

    private suspend fun discoverViaSrv(emailAddress: String, domain: String): DiscoveredMailConfig? {
        val imapEndpoint = dnsLookup.querySrv("_imaps._tcp.$domain").firstOrNull()?.let { srv ->
            ServerEndpoint(
                host = srv.target,
                port = srv.port,
                tlsMode = TlsMode.IMPLICIT_TLS,
                username = emailAddress,
            )
        } ?: dnsLookup.querySrv("_imap._tcp.$domain").firstOrNull()?.let { srv ->
            ServerEndpoint(
                host = srv.target,
                port = srv.port,
                tlsMode = TlsMode.STARTTLS,
                username = emailAddress,
            )
        } ?: return null

        val smtpEndpoint = dnsLookup.querySrv("_submissions._tcp.$domain").firstOrNull()?.let { srv ->
            ServerEndpoint(
                host = srv.target,
                port = srv.port,
                tlsMode = TlsMode.IMPLICIT_TLS,
                username = emailAddress,
            )
        } ?: dnsLookup.querySrv("_submission._tcp.$domain").firstOrNull()?.let { srv ->
            ServerEndpoint(
                host = srv.target,
                port = srv.port,
                tlsMode = TlsMode.STARTTLS,
                username = emailAddress,
            )
        } ?: return null

        return DiscoveredMailConfig(
            imap = imapEndpoint,
            smtp = smtpEndpoint,
            source = DiscoverySource.DNS_SRV,
            providerDisplayName = domain,
            resolvedDomain = domain,
        )
    }

    private suspend fun resolveMxBaseDomains(domain: String): List<String> =
        dnsLookup.queryMx(domain)
            .mapNotNull { mx -> MxDomainExtractor.extractBaseDomain(mx.exchange) }
            .distinct()

    private fun fetchAndFilterXml(
        url: String,
        emailAddress: String,
        source: DiscoverySource,
        resolvedDomain: String,
    ): DiscoveredMailConfig? {
        if (!url.startsWith("https://", ignoreCase = true)) return null
        val xml = fetchBoundedHttpsText(url) ?: return null
        val parsed = MozillaXmlParser.parseOrNull(xml) ?: return null
        return AutoconfigSecurityFilter.filterAndBuild(
            raw = parsed,
            emailAddress = emailAddress,
            source = source,
            resolvedDomain = resolvedDomain,
        )
    }

    private fun fetchBoundedHttpsText(url: String): String? {
        val request = Request.Builder()
            .url(url)
            .header("User-Agent", USER_AGENT)
            .header("Accept", "application/xml, text/xml;q=0.9")
            .get()
            .build()

        return try {
            httpClient.newCall(request).execute().use { response ->
                if (!response.isSuccessful) return null
                val contentLength = response.body.contentLength()
                if (contentLength > SecurityConstants.MAX_AUTOCONFIG_XML_BYTES) return null
                val bytes = readBounded(response.body.byteStream(), SecurityConstants.MAX_AUTOCONFIG_XML_BYTES)
                    ?: return null
                bytes.toString(Charsets.UTF_8)
            }
        } catch (e: IOException) {
            SmailLogger.d(TAG, "Autoconfig probe skipped/failed for $url: ${e.javaClass.simpleName}")
            null
        }
    }

    private fun readBounded(stream: InputStream, limit: Long): ByteArray? {
        val out = ByteArrayOutputStream()
        val buffer = ByteArray(4096)
        var total = 0L
        while (true) {
            val read = stream.read(buffer)
            if (read == -1) break
            total += read
            if (total > limit) return null
            out.write(buffer, 0, read)
        }
        return out.toByteArray()
    }

    companion object {
        private const val TAG = "AutoconfigResolver"
        private const val USER_AGENT = "smail/1.0"
    }
}
