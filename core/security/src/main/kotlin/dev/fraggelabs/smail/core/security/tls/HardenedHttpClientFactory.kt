package dev.fraggelabs.smail.core.security.tls

import okhttp3.ConnectionSpec
import okhttp3.Dns
import okhttp3.Interceptor
import okhttp3.OkHttpClient
import okhttp3.Response
import okhttp3.TlsVersion
import java.io.IOException
import java.util.concurrent.TimeUnit
import javax.net.ssl.X509TrustManager

/**
 * Factory for strictly HTTPS-only [OkHttpClient] instances used by autoconfig and
 * opt-in remote image proxying.
 *
 * Guarantees:
 * - TLS 1.3 and TLS 1.2 only (never cleartext).
 * - Blocks HTTPS -> HTTP redirect downgrades and caps redirect chains to [MAX_REDIRECTS].
 * - Zero persistent cookies.
 */
object HardenedHttpClientFactory {

    const val MAX_REDIRECTS: Int = 3
    private const val CONNECT_TIMEOUT_SECONDS: Long = 10L
    private const val READ_TIMEOUT_SECONDS: Long = 15L
    private const val WRITE_TIMEOUT_SECONDS: Long = 15L

    private val strictConnectionSpec: ConnectionSpec = ConnectionSpec.Builder(ConnectionSpec.MODERN_TLS)
        .tlsVersions(TlsVersion.TLS_1_3, TlsVersion.TLS_1_2)
        .build()

    fun create(
        trustManager: X509TrustManager = StrictTlsSocketFactory.systemDefaultTrustManager(),
        dns: Dns = Dns.SYSTEM,
    ): OkHttpClient {
        val socketFactory = StrictTlsSocketFactory.create(trustManager)
        return OkHttpClient.Builder()
            .sslSocketFactory(socketFactory, trustManager)
            .dns(dns)
            .connectionSpecs(listOf(strictConnectionSpec))
            .followRedirects(false)
            .followSslRedirects(false)
            .addInterceptor(HttpsOnlyRedirectInterceptor(MAX_REDIRECTS))
            .connectTimeout(CONNECT_TIMEOUT_SECONDS, TimeUnit.SECONDS)
            .readTimeout(READ_TIMEOUT_SECONDS, TimeUnit.SECONDS)
            .writeTimeout(WRITE_TIMEOUT_SECONDS, TimeUnit.SECONDS)
            .build()
    }
}

/**
 * Enforces HTTPS-only requests and manually follows up to [maxRedirects] HTTPS redirects,
 * throwing [IOException] on any cleartext request or HTTPS -> HTTP downgrade attempt.
 */
internal class HttpsOnlyRedirectInterceptor(
    private val maxRedirects: Int = HardenedHttpClientFactory.MAX_REDIRECTS,
) : Interceptor {

    override fun intercept(chain: Interceptor.Chain): Response {
        var request = chain.request()
        if (!request.isHttps) {
            throw IOException("Blocked non-HTTPS request to ${request.url.host}")
        }

        var response = chain.proceed(request)
        var redirectCount = 0

        while (response.code in REDIRECT_CODES) {
            val location = response.header("Location") ?: break
            val nextUrl = request.url.resolve(location)
                ?: run {
                    response.close()
                    throw IOException("Invalid redirect Location header")
                }

            if (!nextUrl.isHttps) {
                response.close()
                throw IOException("Blocked HTTPS-to-HTTP redirect downgrade")
            }

            redirectCount++
            if (redirectCount > maxRedirects) {
                response.close()
                throw IOException("Exceeded maximum HTTPS redirect count ($maxRedirects)")
            }

            response.close()
            request = request.newBuilder()
                .url(nextUrl)
                .removeHeader("Authorization")
                .removeHeader("Referer")
                .build()
            response = chain.proceed(request)
        }

        return response
    }

    companion object {
        private val REDIRECT_CODES = setOf(301, 302, 303, 307, 308)
    }
}
