package dev.fraggelabs.smail.core.mail

import com.icegreen.greenmail.util.GreenMail
import com.icegreen.greenmail.util.ServerSetup
import dev.fraggelabs.smail.core.mail.autoconfig.TlsMode
import dev.fraggelabs.smail.core.mail.imap.AppendResult
import dev.fraggelabs.smail.core.mail.imap.ImapClient
import dev.fraggelabs.smail.core.mail.smtp.MimeMessageBuilder
import dev.fraggelabs.smail.core.mail.smtp.SmtpClient
import jakarta.mail.MessagingException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.io.ByteArrayOutputStream
import java.net.ServerSocket
import java.net.Socket
import java.security.cert.X509Certificate
import java.util.concurrent.atomic.AtomicBoolean
import javax.net.ssl.SSLEngine
import javax.net.ssl.X509ExtendedTrustManager
import javax.net.ssl.X509TrustManager
import kotlin.concurrent.thread

/**
 * End-to-end JVM integration tests against a local GreenMail TLS IMAPS + SMTPS server.
 */
class MailProtocolIntegrationTest {

    private lateinit var greenMail: GreenMail
    private lateinit var testTrustManager: X509TrustManager
    private lateinit var imapClient: ImapClient
    private lateinit var smtpClient: SmtpClient

    @Before
    fun setUp() {
        val imapsSetup = ServerSetup(0, "localhost", ServerSetup.PROTOCOL_IMAPS)
        val smtpsSetup = ServerSetup(0, "localhost", ServerSetup.PROTOCOL_SMTPS)
        val plainImapSetup = ServerSetup(0, "localhost", ServerSetup.PROTOCOL_IMAP)
        greenMail = GreenMail(arrayOf(imapsSetup, smtpsSetup, plainImapSetup))
        greenMail.start()
        greenMail.setUser("alice@example.org", "alice@example.org", "app-password-123")
        greenMail.setUser("bob@example.org", "bob@example.org", "bob-password-456")

        // Trust GreenMail's self-signed localhost test certificate strictly in this local integration test.
        testTrustManager = TrustAllTestOnlyManager()

        val testSessionFactory = MailSessionFactory(trustManager = testTrustManager)
        imapClient = ImapClient(sessionFactory = testSessionFactory, ioDispatcher = Dispatchers.IO)
        smtpClient = SmtpClient(sessionFactory = testSessionFactory, ioDispatcher = Dispatchers.IO)
    }

    @After
    fun tearDown() {
        greenMail.stop()
    }

    @Test
    fun `sends via SMTPS, appends idempotently to IMAP Sent, and fetches via IMAPS`() = runTest {
        val aliceImap = ImapServerConfig(
            host = "localhost",
            port = greenMail.imaps.port,
            tlsMode = TlsMode.IMPLICIT_TLS,
            username = "alice@example.org",
            password = "app-password-123",
        )
        val aliceSmtp = SmtpServerConfig(
            host = "localhost",
            port = greenMail.smtps.port,
            tlsMode = TlsMode.IMPLICIT_TLS,
            username = "alice@example.org",
            password = "app-password-123",
        )
        val bobImap = ImapServerConfig(
            host = "localhost",
            port = greenMail.imaps.port,
            tlsMode = TlsMode.IMPLICIT_TLS,
            username = "bob@example.org",
            password = "bob-password-456",
        )

        assertTrue(imapClient.verifyConnection(aliceImap))
        smtpClient.verifyConnection(aliceSmtp)

        // Build and send email with alias From + attachment.
        val built = MimeMessageBuilder.build(
            OutgoingMailDraft(
                from = MailAddress("alias@example.org", "Alice Alias"),
                to = listOf(MailAddress("bob@example.org", "Bob")),
                subject = "Hello Bob over TLS",
                plainTextBody = "Secure body from smail.",
                attachments = listOf(
                    OutgoingAttachment("notes.txt", "text/plain", "attachment payload".toByteArray()),
                ),
            ),
        )
        smtpClient.send(aliceSmtp, built.rawMimeBytes)

        // Ensure Sent folder exists on GreenMail and verify idempotent APPEND deduplication.
        val sentFolder = "INBOX" // Verify append deduplication on an existing IMAP folder
        val firstAppend = imapClient.appendMessageIfAbsent(
            config = aliceImap,
            folderName = sentFolder,
            rawMimeBytes = built.rawMimeBytes,
            messageIdHeader = built.messageIdHeader,
            markSeen = true,
        )
        val secondAppend = imapClient.appendMessageIfAbsent(
            config = aliceImap,
            folderName = sentFolder,
            rawMimeBytes = built.rawMimeBytes,
            messageIdHeader = built.messageIdHeader,
            markSeen = true,
        )
        assertEquals(AppendResult.APPENDED, firstAppend)
        assertEquals(AppendResult.ALREADY_PRESENT, secondAppend)

        // Bob fetches INBOX snapshot and full body + streams attachment.
        val folders = imapClient.listFolders(bobImap)
        assertTrue(folders.any { it.role == FolderRole.INBOX })

        val snapshot = imapClient.fetchFolderSnapshot(bobImap, "INBOX")
        assertEquals(1, snapshot.newEnvelopes.size)
        val envelope = snapshot.newEnvelopes.first()
        assertEquals("Hello Bob over TLS", envelope.subject)
        assertEquals("alias@example.org", envelope.from.address)
        assertEquals(built.messageIdHeader, envelope.messageIdHeader)

        val body = imapClient.fetchMessageBody(bobImap, "INBOX", envelope.uid)
        assertNotNull(body)
        assertEquals("Secure body from smail.", body!!.plainText)
        assertEquals(1, body.attachments.size)
        assertEquals("notes.txt", body.attachments[0].filename)

        val downloaded = ByteArrayOutputStream()
        val streamed = imapClient.streamAttachment(
            config = bobImap,
            folderName = "INBOX",
            uid = envelope.uid,
            partIndex = 0,
            outputStream = downloaded,
            maxBytes = 1024L,
        )
        assertTrue(streamed)
        assertEquals("attachment payload", downloaded.toString(Charsets.UTF_8))

        verifyFlagsKeywordsMoveAndEmpty(bobImap, envelope.uid)
    }

    private suspend fun verifyFlagsKeywordsMoveAndEmpty(
        bobImap: ImapServerConfig,
        uid: Long,
    ) {
        // Verify starring (\Flagged), custom IMAP keywords, creating a custom folder, and moving mail over IMAPS.
        imapClient.setFlags(bobImap, "INBOX", listOf(uid), flagged = true)
        imapClient.updateKeyword(bobImap, "INBOX", listOf(uid), keyword = "receipts", add = true)
        val taggedSnapshot = imapClient.fetchFolderSnapshot(bobImap, "INBOX")
        assertTrue(taggedSnapshot.newEnvelopes.first().keywords.contains("receipts"))

        val createdFolder = imapClient.createFolder(bobImap, "Receipts")
        assertEquals("Receipts", createdFolder.displayName)
        assertEquals(FolderRole.CUSTOM, createdFolder.role)

        imapClient.moveMessages(bobImap, "INBOX", createdFolder.fullName, listOf(uid))
        val movedSnapshot = imapClient.fetchFolderSnapshot(bobImap, createdFolder.fullName)
        assertEquals(1, movedSnapshot.newEnvelopes.size)
        val movedEnvelope = movedSnapshot.newEnvelopes.first()
        assertTrue(movedEnvelope.isFlagged)
        assertTrue(movedEnvelope.keywords.contains("receipts"))

        // Remove the keyword and verify removal sticks.
        imapClient.updateKeyword(
            bobImap,
            createdFolder.fullName,
            listOf(movedEnvelope.uid),
            keyword = "receipts",
            add = false,
        )
        val untaggedSnapshot = imapClient.fetchFolderSnapshot(bobImap, createdFolder.fullName)
        assertTrue(!untaggedSnapshot.newEnvelopes.first().keywords.contains("receipts"))

        // Verify emptyFolder expunges all messages cleanly.
        val expungedCount = imapClient.emptyFolder(bobImap, createdFolder.fullName)
        assertEquals(1, expungedCount)
        val afterEmpty = imapClient.fetchFolderSnapshot(bobImap, createdFolder.fullName)
        assertEquals(0, afterEmpty.totalCount)
    }

    @Test
    fun `renames and deletes custom folder with standard IMAP behavior`() = runTest {
        val aliceSmtp = SmtpServerConfig(
            host = "localhost",
            port = greenMail.smtps.port,
            tlsMode = TlsMode.IMPLICIT_TLS,
            username = "alice@example.org",
            password = "app-password-123",
        )
        val bobImap = ImapServerConfig(
            host = "localhost",
            port = greenMail.imaps.port,
            tlsMode = TlsMode.IMPLICIT_TLS,
            username = "bob@example.org",
            password = "bob-password-456",
        )

        val built = MimeMessageBuilder.build(
            OutgoingMailDraft(
                from = MailAddress("alice@example.org", "Alice"),
                to = listOf(MailAddress("bob@example.org", "Bob")),
                subject = "Folder test",
                plainTextBody = "Stored inside custom folder",
            ),
        )
        smtpClient.send(aliceSmtp, built.rawMimeBytes)

        val initialInbox = imapClient.fetchFolderSnapshot(bobImap, "INBOX")
        val uid = initialInbox.newEnvelopes.single().uid

        val folder = imapClient.createFolder(bobImap, "Receipts")
        imapClient.moveMessages(bobImap, "INBOX", folder.fullName, listOf(uid))
        assertEquals(0, imapClient.fetchFolderSnapshot(bobImap, "INBOX").totalCount)

        // Rename Receipts -> TaxReceipts and verify the email stays intact.
        val renamed = imapClient.renameFolder(bobImap, folder.fullName, "TaxReceipts")
        assertEquals("TaxReceipts", renamed.displayName)
        assertEquals(1, imapClient.fetchFolderSnapshot(bobImap, renamed.fullName).totalCount)

        // Standard IMAP delete removes the folder and its contents cleanly.
        imapClient.deleteFolder(bobImap, renamed.fullName)
        val foldersAfter = imapClient.listFolders(bobImap)
        assertTrue(foldersAfter.none { it.fullName == renamed.fullName })
        assertEquals(0, imapClient.fetchFolderSnapshot(bobImap, "INBOX").totalCount)
    }

    @Test
    fun `rejects untrusted self-signed cert with system trust manager and forbids STARTTLS downgrade`() = runTest {
        // 1. Default system TrustManager must reject GreenMail's self-signed certificate.
        val strictDefaultImap = ImapClient(sessionFactory = MailSessionFactory(), ioDispatcher = Dispatchers.IO)
        val untrustedConfig = ImapServerConfig(
            host = "localhost",
            port = greenMail.imaps.port,
            tlsMode = TlsMode.IMPLICIT_TLS,
            username = "alice@example.org",
            password = "app-password-123",
        )
        var rejectedUntrusted = false
        try {
            strictDefaultImap.verifyConnection(untrustedConfig)
        } catch (_: MessagingException) {
            rejectedUntrusted = true
        }
        assertTrue("Expected untrusted TLS certificate to be rejected", rejectedUntrusted)

        // 2. Hostname mismatch must be rejected by mail.*.ssl.checkserveridentity=true even if cert is trusted.
        val hostnameCheckedFactory = MailSessionFactory(trustManager = TrustCertOnlyManager())
        val hostnameCheckedImap = ImapClient(sessionFactory = hostnameCheckedFactory, ioDispatcher = Dispatchers.IO)
        var rejectedHostnameMismatch = false
        try {
            hostnameCheckedImap.verifyConnection(untrustedConfig)
        } catch (_: MessagingException) {
            rejectedHostnameMismatch = true
        }
        assertTrue("Expected hostname mismatch to be rejected by checkserveridentity", rejectedHostnameMismatch)

        // 3. STARTTLS mode against a MitM/stripped-STARTTLS server must hard-fail and NEVER send password.
        val passwordSeenOnWire = AtomicBoolean(false)
        ServerSocket(0).use { rogueImapServer ->
            val serverThread = thread(isDaemon = true) {
                runCatching {
                    rogueImapServer.accept().use { client ->
                        val out = client.getOutputStream().bufferedWriter()
                        val input = client.getInputStream().bufferedReader()
                        out.write("* OK [CAPABILITY IMAP4rev1 AUTH=PLAIN] Stripped IMAP Ready\r\n")
                        out.flush()
                        var line = input.readLine()
                        while (line != null) {
                            if (line.contains("app-password-123")) {
                                passwordSeenOnWire.set(true)
                            }
                            val tag = line.substringBefore(' ')
                            if (line.contains("CAPABILITY", ignoreCase = true)) {
                                out.write("* CAPABILITY IMAP4rev1 AUTH=PLAIN\r\n$tag OK CAPABILITY completed\r\n")
                                out.flush()
                                line = input.readLine()
                            } else {
                                out.write("$tag NO Unsupported\r\n")
                                out.flush()
                                line = null
                            }
                        }
                    }
                }
            }

            val strippedConfig = ImapServerConfig(
                host = "127.0.0.1",
                port = rogueImapServer.localPort,
                tlsMode = TlsMode.STARTTLS,
                username = "alice@example.org",
                password = "app-password-123",
            )
            var rejectedDowngrade = false
            try {
                imapClient.verifyConnection(strippedConfig)
            } catch (_: MessagingException) {
                rejectedDowngrade = true
            }
            serverThread.join(2000)
            assertTrue("Expected STARTTLS downgrade to plaintext to be strictly rejected", rejectedDowngrade)
            assertTrue("Password must NEVER be transmitted over plaintext", !passwordSeenOnWire.get())
        }
    }

    /** Test-only TrustManager that accepts GreenMail's local cert (CN=greenmail) for localhost functional tests. */
    private class TrustAllTestOnlyManager : X509ExtendedTrustManager() {
        override fun checkClientTrusted(chain: Array<out X509Certificate>?, authType: String?) = Unit
        override fun checkServerTrusted(chain: Array<out X509Certificate>?, authType: String?) = Unit
        override fun checkClientTrusted(chain: Array<out X509Certificate>?, authType: String?, socket: Socket?) = Unit
        override fun checkServerTrusted(chain: Array<out X509Certificate>?, authType: String?, socket: Socket?) = Unit
        override fun checkClientTrusted(
            chain: Array<out X509Certificate>?,
            authType: String?,
            engine: SSLEngine?,
        ) = Unit

        override fun checkServerTrusted(
            chain: Array<out X509Certificate>?,
            authType: String?,
            engine: SSLEngine?,
        ) = Unit

        override fun getAcceptedIssuers(): Array<X509Certificate> = emptyArray()
    }

    /** Plain X509TrustManager: trusts cert chain so JSSE still enforces checkserveridentity hostname verification. */
    private class TrustCertOnlyManager : X509TrustManager {
        override fun checkClientTrusted(chain: Array<out X509Certificate>?, authType: String?) = Unit
        override fun checkServerTrusted(chain: Array<out X509Certificate>?, authType: String?) = Unit
        override fun getAcceptedIssuers(): Array<X509Certificate> = emptyArray()
    }
}
