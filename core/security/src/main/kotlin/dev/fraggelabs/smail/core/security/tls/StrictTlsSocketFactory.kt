package dev.fraggelabs.smail.core.security.tls

import java.net.InetAddress
import java.net.Socket
import java.security.KeyStore
import javax.net.ssl.SSLContext
import javax.net.ssl.SSLSocket
import javax.net.ssl.SSLSocketFactory
import javax.net.ssl.TrustManagerFactory
import javax.net.ssl.X509TrustManager

/**
 * Hardened [SSLSocketFactory] enforcing TLS 1.3 and TLS 1.2 exclusively.
 *
 * Explicitly disables legacy protocols (SSLv3, TLS 1.0, TLS 1.1) on every created socket
 * regardless of platform or mail-library defaults.
 */
class StrictTlsSocketFactory(
    private val delegate: SSLSocketFactory,
) : SSLSocketFactory() {

    override fun getDefaultCipherSuites(): Array<String> = delegate.defaultCipherSuites

    override fun getSupportedCipherSuites(): Array<String> = delegate.supportedCipherSuites

    override fun createSocket(): Socket = harden(delegate.createSocket())

    override fun createSocket(s: Socket, host: String, port: Int, autoClose: Boolean): Socket =
        harden(delegate.createSocket(s, host, port, autoClose))

    override fun createSocket(host: String, port: Int): Socket =
        harden(delegate.createSocket(host, port))

    override fun createSocket(
        host: String,
        port: Int,
        localHost: InetAddress,
        localPort: Int,
    ): Socket = harden(delegate.createSocket(host, port, localHost, localPort))

    override fun createSocket(host: InetAddress, port: Int): Socket =
        harden(delegate.createSocket(host, port))

    override fun createSocket(
        address: InetAddress,
        port: Int,
        localAddress: InetAddress,
        localPort: Int,
    ): Socket = harden(delegate.createSocket(address, port, localAddress, localPort))

    private fun harden(socket: Socket): Socket {
        if (socket is SSLSocket) {
            val supported = socket.supportedProtocols.toSet()
            val enabled = ALLOWED_PROTOCOLS.filter { it in supported }.toTypedArray()
            check(enabled.isNotEmpty()) {
                "Neither TLSv1.3 nor TLSv1.2 is supported by the SSL provider."
            }
            socket.enabledProtocols = enabled
            socket.sslParameters = socket.sslParameters.apply {
                endpointIdentificationAlgorithm = "HTTPS"
            }
        }
        return socket
    }

    companion object {
        val ALLOWED_PROTOCOLS: List<String> = listOf("TLSv1.3", "TLSv1.2")

        fun systemDefault(): StrictTlsSocketFactory {
            val trustManager = systemDefaultTrustManager()
            return create(trustManager)
        }

        fun create(trustManager: X509TrustManager): StrictTlsSocketFactory {
            val sslContext = SSLContext.getInstance("TLS")
            sslContext.init(null, arrayOf(trustManager), null)
            return StrictTlsSocketFactory(sslContext.socketFactory)
        }

        fun systemDefaultTrustManager(): X509TrustManager {
            val factory = TrustManagerFactory.getInstance(TrustManagerFactory.getDefaultAlgorithm())
            factory.init(null as KeyStore?)
            return factory.trustManagers
                .filterIsInstance<X509TrustManager>()
                .firstOrNull()
                ?: error("No system X509TrustManager available")
        }
    }
}
