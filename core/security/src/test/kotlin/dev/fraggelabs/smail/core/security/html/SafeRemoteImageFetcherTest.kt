package dev.fraggelabs.smail.core.security.html

import dev.fraggelabs.smail.core.security.tls.HardenedHttpClientFactory
import okhttp3.Dns
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okhttp3.tls.HandshakeCertificates
import okhttp3.tls.HeldCertificate
import okio.Buffer
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.net.InetAddress
import java.net.UnknownHostException

class SafeRemoteImageFetcherTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    private lateinit var server: MockWebServer
    private lateinit var fetcher: SafeRemoteImageFetcher
    private lateinit var clientCerts: HandshakeCertificates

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
        clientCerts = HandshakeCertificates.Builder()
            .addTrustedCertificate(localhostCert.certificate)
            .build()

        server = MockWebServer()
        server.useHttps(serverCerts.sslSocketFactory(), false)
        server.start()

        val client = HardenedHttpClientFactory.create(clientCerts.trustManager, dns = Dns.SYSTEM)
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

    @Test
    fun `public internet DNS blocks loopback, link-local, RFC 1918, CGNAT, and IPv6 ULA addresses`() {
        val blockedIps = listOf(
            "127.0.0.1",
            "::1",
            "10.0.0.1",
            "172.16.0.1",
            "172.31.255.254",
            "192.168.1.1",
            "169.254.169.254",
            "100.64.0.1",
            "0.0.0.0",
            "224.0.0.1",
            "fe80::1",
            "fc00::1",
            "fd12:3456:789a::1",
        )
        blockedIps.forEach { ip ->
            assertTrue("Expected $ip to be blocked", PublicInternetDns.isBlockedAddress(InetAddress.getByName(ip)))
        }

        val allowedIps = listOf(
            "93.184.216.34",
            "1.1.1.1",
            "172.32.0.1",
            "2606:2800:220:1:248:1893:25c8:1946",
        )
        allowedIps.forEach { ip ->
            assertFalse("Expected $ip to be allowed", PublicInternetDns.isBlockedAddress(InetAddress.getByName(ip)))
        }

        val dns = PublicInternetDns(delegate = Dns { listOf(InetAddress.getByName("192.168.1.10")) })
        val threw = runCatching { dns.lookup("intranet.local") }.exceptionOrNull()
        assertTrue(threw is UnknownHostException)
    }

    @Test
    fun `fetcher with PublicInternetDns blocks loopback HTTPS probe to localhost`() {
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

        val hardenedClient = HardenedHttpClientFactory.create(
            trustManager = clientCerts.trustManager,
            dns = PublicInternetDns(),
        )
        val ssrfSafeFetcher = SafeRemoteImageFetcher(httpClient = hardenedClient, maxBytes = 1024L)
        assertNull(ssrfSafeFetcher.fetchSafeRasterImage(server.url("/local-secret.png").toString()))
        assertEquals(0, server.requestCount)
    }

    @Test
    fun `raster image sniffer detects valid raster files and rejects SVG payloads`() {
        val pngFile = tempFolder.newFile("inline.bin").apply {
            writeBytes(
                byteArrayOf(
                    0x89.toByte(), 0x50, 0x4E, 0x47, 0x0D, 0x0A, 0x1A, 0x0A,
                    0x00, 0x00, 0x00, 0x0D, 0x49, 0x48, 0x44, 0x52,
                ),
            )
        }
        val svgFile = tempFolder.newFile("evil.bin").apply {
            writeText("<svg xmlns='http://www.w3.org/2000/svg'><script>alert(1)</script></svg>")
        }

        assertEquals("image/png", RasterImageSniffer.sniffFromFile(pngFile))
        assertNull(RasterImageSniffer.sniffFromFile(svgFile))
    }
}
