package dev.fraggelabs.smail.core.mail.autoconfig

import dev.fraggelabs.smail.core.security.tls.HardenedHttpClientFactory
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.test.runTest
import okhttp3.mockwebserver.Dispatcher
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okhttp3.mockwebserver.RecordedRequest
import okhttp3.tls.HandshakeCertificates
import okhttp3.tls.HeldCertificate
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.minidns.dnsmessage.DnsMessage
import org.minidns.dnsmessage.Question
import org.minidns.record.MX
import org.minidns.record.Record
import org.minidns.record.SRV
import java.net.InetAddress

class AutoconfigAndDnsTest {

    private lateinit var server: MockWebServer
    private lateinit var clientCerts: HandshakeCertificates

    @Before
    fun setUp() {
        val localhost = InetAddress.getByName("localhost").canonicalHostName
        val cert = HeldCertificate.Builder()
            .addSubjectAlternativeName(localhost)
            .addSubjectAlternativeName("localhost")
            .addSubjectAlternativeName("127.0.0.1")
            .build()
        val serverCerts = HandshakeCertificates.Builder().heldCertificate(cert).build()
        clientCerts = HandshakeCertificates.Builder().addTrustedCertificate(cert.certificate).build()

        server = MockWebServer()
        server.useHttps(serverCerts.sslSocketFactory(), false)
        server.start()
    }

    @After
    fun tearDown() {
        server.shutdown()
    }

    @Test
    fun `xml parser rejects XXE, billion laughs, and oversized payloads`() {
        val xxe = """
            <?xml version="1.0"?>
            <!DOCTYPE foo [<!ENTITY xxe SYSTEM "file:///etc/passwd">]>
            <clientConfig version="1.1"><emailProvider><displayName>&xxe;</displayName></emailProvider></clientConfig>
        """.trimIndent()
        assertNull(MozillaXmlParser.parseOrNull(xxe))

        val billionLaughs = """
            <!DOCTYPE lolz [<!ENTITY lol "lol"><!ENTITY lol2 "&lol;&lol;">]>
            <clientConfig version="1.1"><emailProvider><displayName>&lol2;</displayName></emailProvider></clientConfig>
        """.trimIndent()
        assertNull(MozillaXmlParser.parseOrNull(billionLaughs))

        val oversized = "<clientConfig version=\"1.1\">" + "a".repeat(200_000) + "</clientConfig>"
        assertNull(MozillaXmlParser.parseOrNull(oversized))
    }

    @Test
    fun `security filter rejects plaintext entries and prefers implicit TLS`() {
        val plainOnlyXml = """
            <clientConfig version="1.1">
              <emailProvider id="unsafe.example">
                <incomingServer type="imap">
                  <hostname>imap.unsafe.example</hostname>
                  <port>143</port>
                  <socketType>plain</socketType>
                  <username>%EMAILADDRESS%</username>
                </incomingServer>
                <outgoingServer type="smtp">
                  <hostname>smtp.unsafe.example</hostname>
                  <port>25</port>
                  <socketType>plain</socketType>
                  <username>%EMAILADDRESS%</username>
                </outgoingServer>
              </emailProvider>
            </clientConfig>
        """.trimIndent()
        val parsedPlain = MozillaXmlParser.parseOrNull(plainOnlyXml)!!
        assertNull(
            AutoconfigSecurityFilter.filterAndBuild(
                parsedPlain,
                "alice@unsafe.example",
                DiscoverySource.DOMAIN_AUTOCONFIG,
                "unsafe.example",
            ),
        )

        val mixedXml = """
            <clientConfig version="1.1">
              <emailProvider id="mixed.example">
                <displayName>Mixed Mail</displayName>
                <incomingServer type="imap">
                  <hostname>imap.mixed.example</hostname>
                  <port>143</port>
                  <socketType>STARTTLS</socketType>
                  <username>%EMAILLOCALPART%</username>
                </incomingServer>
                <incomingServer type="imap">
                  <hostname>imap.mixed.example</hostname>
                  <port>993</port>
                  <socketType>SSL</socketType>
                  <username>%EMAILADDRESS%</username>
                </incomingServer>
                <outgoingServer type="smtp">
                  <hostname>smtp.mixed.example</hostname>
                  <port>465</port>
                  <socketType>SSL</socketType>
                  <username>%EMAILADDRESS%</username>
                </outgoingServer>
              </emailProvider>
            </clientConfig>
        """.trimIndent()
        val config = AutoconfigSecurityFilter.filterAndBuild(
            MozillaXmlParser.parseOrNull(mixedXml)!!,
            "alice@mixed.example",
            DiscoverySource.DOMAIN_AUTOCONFIG,
            "mixed.example",
        )
        assertNotNull(config)
        assertEquals(TlsMode.IMPLICIT_TLS, config!!.imap.tlsMode)
        assertEquals(993, config.imap.port)
        assertEquals("alice@mixed.example", config.imap.username)
        assertEquals(465, config.smtp.port)
    }

    @Test
    fun `minidns wire codec parses SRV and MX packets and survives malformed or cyclic input`() {
        val srvName = "_imaps._tcp.example.org"
        val inClass = Record.CLASS.IN.value
        val srvPacket = DnsMessage.builder()
            .setQrFlag(true)
            .setQuestion(Question(srvName, Record.TYPE.SRV))
            .addAnswer(
                Record(srvName, Record.TYPE.SRV, inClass, 300, SRV(20, 5, 993, "backup.example.org")),
            )
            .addAnswer(
                Record(srvName, Record.TYPE.SRV, inClass, 300, SRV(10, 10, 993, "imap.example.org")),
            )
            .addAnswer(Record(srvName, Record.TYPE.SRV, inClass, 300, SRV(0, 0, 0, ".")))
            .build()
            .toArray()

        val srvs = MiniDnsWireCodec.parseSrvResponse(srvPacket)
        assertEquals(2, srvs.size)
        assertEquals("imap.example.org", srvs[0].target)
        assertEquals("backup.example.org", srvs[1].target)

        val mxPacket = DnsMessage.builder()
            .setQrFlag(true)
            .setQuestion(Question("custom.org", Record.TYPE.MX))
            .addAnswer(Record("custom.org", Record.TYPE.MX, inClass, 300, MX(20, "mx2.purelymail.com")))
            .addAnswer(Record("custom.org", Record.TYPE.MX, inClass, 300, MX(10, "mailserver.purelymail.com")))
            .build()
            .toArray()

        val mxs = MiniDnsWireCodec.parseMxResponse(mxPacket)
        assertEquals(2, mxs.size)
        assertEquals("mailserver.purelymail.com", mxs[0].exchange)
        assertEquals("purelymail.com", MxDomainExtractor.extractBaseDomain(mxs[0].exchange))
        assertEquals("example.co.uk", MxDomainExtractor.extractBaseDomain("mx1.mail.example.co.uk"))

        // Malformed / truncated / cyclic compression pointer bytes must never crash
        assertTrue(MiniDnsWireCodec.parseSrvResponse(byteArrayOf(0x01, 0x02)).isEmpty())
        val cyclic = byteArrayOf(
            0x12, 0x34, 0x81.toByte(), 0x80.toByte(),
            0x00, 0x01, 0x00, 0x01, 0x00, 0x00, 0x00, 0x00,
            0xC0.toByte(), 0x0C, 0x00, 0x21, 0x00, 0x01,
        )
        assertTrue(MiniDnsWireCodec.parseSrvResponse(cyclic).isEmpty())
    }

    @Test
    fun `discovers custom domain hosted on purelymail via MX provider autoconfig without leaking local-part`() =
        runTest {
            val recordedPaths = mutableListOf<String>()
            server.dispatcher = object : Dispatcher() {
                override fun dispatch(request: RecordedRequest): MockResponse {
                    recordedPaths += request.path.orEmpty()
                    return when (request.path) {
                        "/autoconfig/purelymail.com/mail/config-v1.1.xml" -> MockResponse()
                            .setResponseCode(200)
                            .setBody(PURELYMAIL_XML)
                        else -> MockResponse().setResponseCode(404)
                    }
                }
            }

            val fakeDns = object : DnsLookup {
                override suspend fun querySrv(name: String): List<SrvRecord> = emptyList()
                override suspend fun queryMx(domain: String): List<MxRecord> =
                    if (domain == "mycustomdomain.org") {
                        listOf(MxRecord(10, "mailserver.purelymail.com"))
                    } else {
                        emptyList()
                    }
            }

            val resolver = AutoconfigResolver(
                httpClient = HardenedHttpClientFactory.create(clientCerts.trustManager),
                dnsLookup = fakeDns,
                endpoints = AutoconfigEndpointTemplates(
                    domainAutoconfigUrl = { d -> server.url("/autoconfig/$d/mail/config-v1.1.xml").toString() },
                    wellKnownAutoconfigUrl = { d -> server.url("/wellknown/$d/config-v1.1.xml").toString() },
                    ispdbUrl = { d -> server.url("/ispdb/$d").toString() },
                ),
                ioDispatcher = Dispatchers.IO,
            )

            val stages = mutableListOf<AutoconfigStage>()
            val result = resolver.discover("secret-alice@mycustomdomain.org") { stages += it }

            assertNotNull(result)
            assertEquals(DiscoverySource.MX_PROVIDER_AUTOCONFIG, result!!.source)
            assertEquals("imap.purelymail.com", result.imap.host)
            assertEquals(993, result.imap.port)
            assertEquals(TlsMode.IMPLICIT_TLS, result.imap.tlsMode)
            assertEquals("secret-alice@mycustomdomain.org", result.imap.username)
            assertEquals("smtp.purelymail.com", result.smtp.host)
            assertEquals(465, result.smtp.port)
            assertTrue(AutoconfigStage.CHECKING_MX_RECORDS in stages)
            assertTrue(AutoconfigStage.CHECKING_PROVIDER in stages)

            // Privacy guarantee: local-part NEVER transmitted to any external endpoint!
            assertTrue(recordedPaths.isNotEmpty())
            assertTrue(recordedPaths.none { it.contains("secret-alice", ignoreCase = true) })
            assertFalse(recordedPaths.any { it.contains("@") })
        }

    @Test
    fun `discovers via RFC 6186 DNS SRV and blocks HTTPS to HTTP redirect downgrade`() = runTest {
        server.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse =
                MockResponse()
                    .setResponseCode(302)
                    .addHeader("Location", "http://rogue.example/config.xml")
        }

        val srvDns = object : DnsLookup {
            override suspend fun querySrv(name: String): List<SrvRecord> = when (name) {
                "_imaps._tcp.selfhosted.org" -> listOf(SrvRecord(10, 1, 993, "mail.selfhosted.org"))
                "_submissions._tcp.selfhosted.org" -> listOf(SrvRecord(10, 1, 465, "mail.selfhosted.org"))
                else -> emptyList()
            }
            override suspend fun queryMx(domain: String): List<MxRecord> = emptyList()
        }

        val resolver = AutoconfigResolver(
            httpClient = HardenedHttpClientFactory.create(clientCerts.trustManager),
            dnsLookup = srvDns,
            endpoints = AutoconfigEndpointTemplates(
                domainAutoconfigUrl = { d -> server.url("/autoconfig/$d").toString() },
                wellKnownAutoconfigUrl = { d -> server.url("/wellknown/$d").toString() },
                ispdbUrl = { d -> server.url("/ispdb/$d").toString() },
            ),
            ioDispatcher = Dispatchers.IO,
        )

        val result = resolver.discover("admin@selfhosted.org")
        assertNotNull(result)
        assertEquals(DiscoverySource.DNS_SRV, result!!.source)
        assertEquals("mail.selfhosted.org", result.imap.host)
        assertEquals(993, result.imap.port)
        assertEquals(TlsMode.IMPLICIT_TLS, result.imap.tlsMode)
        assertEquals("mail.selfhosted.org", result.smtp.host)
        assertEquals(465, result.smtp.port)
    }

    companion object {
        private val PURELYMAIL_XML = """
            <?xml version="1.0" encoding="UTF-8"?>
            <clientConfig version="1.1">
              <emailProvider id="purelymail.com">
                <displayName>Purelymail</displayName>
                <incomingServer type="imap">
                  <hostname>imap.purelymail.com</hostname>
                  <port>993</port>
                  <socketType>SSL</socketType>
                  <username>%EMAILADDRESS%</username>
                </incomingServer>
                <outgoingServer type="smtp">
                  <hostname>smtp.purelymail.com</hostname>
                  <port>465</port>
                  <socketType>SSL</socketType>
                  <username>%EMAILADDRESS%</username>
                </outgoingServer>
              </emailProvider>
            </clientConfig>
        """.trimIndent()
    }
}
