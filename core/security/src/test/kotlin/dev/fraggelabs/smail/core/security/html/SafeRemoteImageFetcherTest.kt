package dev.fraggelabs.smail.core.security.html

import dev.fraggelabs.smail.core.security.tls.HardenedHttpClientFactory
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okhttp3.tls.HandshakeCertificates
import okhttp3.tls.HeldCertificate
import okio.Buffer
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Before
import org.junit.Test
import java.net.InetAddress

class SafeRemoteImageFetcherTest {

    private lateinit var server: MockWebServer
    private lateinit var fetcher: SafeRemoteImageFetcher

    @Before
    fun setUp() {
        val localhost = InetAddress.getByName("localhost").canonicalHostName
        val localhostCert = HeldCertificate.Builder()
            .addSubjectAlternativeName(localhost)
            .addSubjectAlternativeName("localhost")
            .addSubjectAlternativeName("127.0.0.1")
            .build()
        val serverCerts = HandshakeCertificates.Builder()
            .heldCertificate(localhostCert)
            .build()
        val clientCerts = HandshakeCertificates.Builder()
            .addTrustedCertificate(localhostCert.certificate)
            .build()

        server = MockWebServer()
        server.useHttps(serverCerts.sslSocketFactory(), false)
        server.start()

        val client = HardenedHttpClientFactory.create(clientCerts.trustManager)
        fetcher = SafeRemoteImageFetcher(httpClient = client, maxBytes = 1024L)
    }

    @After
    fun tearDown() {
        server.shutdown()
    }

    @Test
    fun `accepts valid https png image and strips referer`() {
        val pngBytes = byteArrayOf(
            0x89.toByte(), 0x50, 0x4E, 0x47, 0x0D, 0x0A, 0x1A, 0x0A,
            0x00, 0x00, 0x00, 0x0D, 0x49, 0x48, 0x44, 0x52,
        )
        server.enqueue(
            MockResponse()
                .setResponseCode(200)
                .addHeader("Content-Type", "image/png")
                .setBody(Buffer().write(pngBytes)),
        )

        val result = fetcher.fetchSafeRasterImage(server.url("/banner.png").toString())
        assertNotNull(result)
        assertEquals("image/png", result!!.mimeType)
        assertEquals(pngBytes.size, result.bytes.size)

        val recorded = server.takeRequest()
        assertNull(recorded.getHeader("Referer"))
        assertEquals("smail/1.0", recorded.getHeader("User-Agent"))
    }

    @Test
    fun `rejects svg images, spoofed mime magic bytes, oversized images, and http downgrades`() {
        // 1. SVG explicitly blocked
        server.enqueue(
            MockResponse()
                .setResponseCode(200)
                .addHeader("Content-Type", "image/svg+xml")
                .setBody("<svg xmlns='http://www.w3.org/2000/svg'><script>alert(1)</script></svg>"),
        )
        assertNull(fetcher.fetchSafeRasterImage(server.url("/evil.svg").toString()))

        // 2. HTML spoofed as image/png rejected by magic-byte check
        server.enqueue(
            MockResponse()
                .setResponseCode(200)
                .addHeader("Content-Type", "image/png")
                .setBody("<html><body>not a png</body></html>"),
        )
        assertNull(fetcher.fetchSafeRasterImage(server.url("/spoof.png").toString()))

        // 3. Oversized response (> 1024 bytes test cap) rejected
        val huge = ByteArray(2048).apply {
            this[0] = 0x89.toByte()
            this[1] = 0x50
            this[2] = 0x4E
            this[3] = 0x47
        }
        server.enqueue(
            MockResponse()
                .setResponseCode(200)
                .addHeader("Content-Type", "image/png")
                .setBody(Buffer().write(huge)),
        )
        assertNull(fetcher.fetchSafeRasterImage(server.url("/huge.png").toString()))

        // 4. HTTPS -> HTTP redirect downgrade strictly blocked
        server.enqueue(
            MockResponse()
                .setResponseCode(302)
                .addHeader("Location", "http://evil.example/downgraded.png"),
        )
        assertNull(fetcher.fetchSafeRasterImage(server.url("/redirect").toString()))

        // 5. Direct HTTP URL rejected
        assertNull(fetcher.fetchSafeRasterImage("http://example.org/tracker.png"))
    }
}
