package dev.fraggelabs.smail.core.mail.mime

import dev.fraggelabs.smail.core.mail.FolderRole
import dev.fraggelabs.smail.core.mail.MailAddress
import dev.fraggelabs.smail.core.mail.MailSessionFactory
import dev.fraggelabs.smail.core.mail.OutgoingAttachment
import dev.fraggelabs.smail.core.mail.OutgoingMailDraft
import dev.fraggelabs.smail.core.mail.imap.ImapFolderMapper
import dev.fraggelabs.smail.core.mail.smtp.MimeMessageBuilder
import jakarta.mail.Part
import jakarta.mail.internet.MimeBodyPart
import jakarta.mail.internet.MimeMessage
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayInputStream
import java.io.InputStream
import java.nio.charset.Charset

class MimeAndThreadingTest {

    @Test
    fun `thread key calculator groups replies by root reference or normalized localized subject`() {
        val rootKey = ThreadKeyCalculator.compute(
            messageId = "<msg-2@example.org>",
            inReplyTo = "<msg-1@example.org>",
            references = listOf("<root@example.org>", "<msg-1@example.org>"),
            subject = "Re: Totally changed subject",
        )
        val siblingKey = ThreadKeyCalculator.compute(
            messageId = "<msg-3@example.org>",
            inReplyTo = "<msg-2@example.org>",
            references = listOf("<root@example.org>", "<msg-1@example.org>", "<msg-2@example.org>"),
            subject = "Sv: Another subject",
        )
        assertEquals(rootKey, siblingKey)

        val subA = ThreadKeyCalculator.compute(null, null, emptyList(), "Invoice #99")
        val subB = ThreadKeyCalculator.compute(null, null, emptyList(), "Re: Sv: Fwd: Invoice   #99")
        assertEquals(subA, subB)
    }

    @Test
    fun `folder mapper prioritizes RFC 6154 SPECIAL-USE attributes and falls back to names`() {
        assertEquals(FolderRole.SENT, ImapFolderMapper.resolveRole("CustomSent", arrayOf("\\Sent")))
        assertEquals(FolderRole.ARCHIVE, ImapFolderMapper.resolveRole("All", arrayOf("\\Archive")))
        assertEquals(FolderRole.TRASH, ImapFolderMapper.resolveRole("Bin", arrayOf("\\Trash")))
        assertEquals(FolderRole.INBOX, ImapFolderMapper.resolveRole("INBOX", emptyArray()))
        assertEquals(FolderRole.SENT, ImapFolderMapper.resolveRole("Sent Items", emptyArray()))
        assertEquals(FolderRole.DRAFTS, ImapFolderMapper.resolveRole("Utkast", emptyArray()))
        assertEquals(FolderRole.CUSTOM, ImapFolderMapper.resolveRole("Work/Receipts", emptyArray()))
    }

    @Test
    fun `mime builder hardens CRLF injection and mime parser extracts Delivered-To and sanitized HTML`() {
        val draft = OutgoingMailDraft(
            from = MailAddress("billing@custom.org", "Alice Billing\r\nBcc: evil@attacker.org"),
            to = listOf(MailAddress("recipient@example.org", "Bob")),
            cc = listOf(MailAddress("finance@custom.org")),
            subject = "Quarterly Report\r\nBcc: injected@attacker.org",
            plainTextBody = "Hello from smail!",
            inReplyTo = "<parent@example.org>",
            references = listOf("<root@example.org>", "<parent@example.org>"),
            attachments = listOf(
                OutgoingAttachment(
                    filename = "../../../invoice\u202Egpj.pdf",
                    mimeType = "application/pdf",
                    bytes = "%PDF-1.4 sample".toByteArray(),
                ),
            ),
        )

        val built = MimeMessageBuilder.build(draft)
        val rawString = built.rawMimeBytes.toString(Charsets.UTF_8)
        assertFalse(rawString.contains("\r\nBcc: injected@attacker.org"))
        assertFalse(rawString.contains("\r\nBcc: evil@attacker.org"))
        assertTrue(built.messageIdHeader.startsWith("<"))
        assertTrue(built.messageIdHeader.endsWith("@custom.org>"))

        // Parse back + inject Delivered-To header to verify alias-matching header persistence.
        val session = MailSessionFactory().createOfflineSession()
        val parsedMsg = MimeMessage(session, ByteArrayInputStream(built.rawMimeBytes)).apply {
            addHeader("Delivered-To", "alias-match@custom.org")
        }

        val envelope = MimeParser.parseEnvelope(uid = 42L, message = parsedMsg, hasAttachments = true)
        assertEquals(built.messageIdHeader, envelope.messageIdHeader)
        assertEquals("billing@custom.org", envelope.from.address)
        assertEquals(listOf("alias-match@custom.org"), envelope.deliveredTo)
        assertEquals(listOf("finance@custom.org"), envelope.cc.map { it.address })
        assertEquals("<parent@example.org>", envelope.inReplyToHeader)

        val body = MimeParser.parseBody(parsedMsg)
        assertEquals("Hello from smail!", body.plainText)
        assertEquals(1, body.attachments.size)
        assertEquals("invoicegpj.pdf", body.attachments[0].filename)
    }

    @Test
    fun `mime parser sanitizes hostile HTML and extracts cid inline images`() {
        val rawMime = """
            From: Newsletter <news@example.org>
            To: alice@custom.org
            Delivered-To: shop@custom.org
            Subject: Deal
            MIME-Version: 1.0
            Content-Type: multipart/related; boundary="rel-bound"

            --rel-bound
            Content-Type: text/html; charset=UTF-8

            <html><body>
              <script>alert('xss')</script>
              <p>Welcome</p>
              <img src="cid:logo1@example.org">
              <img src="https://tracker.example.org/pixel.png">
              <a href="https://evil.example">https://bank.com</a>
            </body></html>
            --rel-bound
            Content-Type: image/png
            Content-ID: <logo1@example.org>
            Content-Disposition: inline
            Content-Transfer-Encoding: base64

            iVBORw0KGgoAAAANSUhEUgAAAAEAAAABCAQAAAC1HAwCAAAAC0lEQVR42mNk+A8AAQUBAScY42YAAAAASUVORK5CYII=
            --rel-bound--
        """.trimIndent()

        val session = MailSessionFactory().createOfflineSession()
        val msg = MimeMessage(session, ByteArrayInputStream(rawMime.toByteArray(Charsets.UTF_8)))
        val envelope = MimeParser.parseEnvelope(uid = 1L, message = msg)
        val body = MimeParser.parseBody(msg)

        assertEquals(listOf("shop@custom.org"), envelope.deliveredTo)
        assertNotNull(body.sanitizedHtmlResult)
        val sanitized = body.sanitizedHtmlResult!!
        assertFalse(sanitized.sanitizedHtml.contains("<script", ignoreCase = true))
        assertTrue(sanitized.hasRemoteImages)
        assertEquals(setOf("logo1@example.org"), sanitized.inlineCidReferences)
        assertTrue(body.inlineParts.containsKey("logo1@example.org"))
        assertEquals("image/png", body.inlineParts["logo1@example.org"]?.mimeType)
        assertEquals(1, sanitized.links.size)
        assertTrue(sanitized.links.values.first().requiresWarning)
    }

    @Test
    fun `mime parser rejects spoofed inline cid image and sniffs concrete raster mime type`() {
        val rawMime = """
            From: Sender <news@example.org>
            To: alice@custom.org
            Subject: Inline test
            MIME-Version: 1.0
            Content-Type: multipart/related; boundary="rel-bound"

            --rel-bound
            Content-Type: text/html; charset=UTF-8

            <html><body><img src="cid:fake@example.org"><img src="cid:real@example.org"></body></html>
            --rel-bound
            Content-Type: image/png
            Content-ID: <fake@example.org>
            Content-Disposition: inline

            <svg xmlns="http://www.w3.org/2000/svg"><script>alert(1)</script></svg>
            --rel-bound
            Content-Type: image/jpeg
            Content-ID: <real@example.org>
            Content-Disposition: inline
            Content-Transfer-Encoding: base64

            iVBORw0KGgoAAAANSUhEUgAAAAEAAAABCAQAAAC1HAwCAAAAC0lEQVR42mNk+A8AAQUBAScY42YAAAAASUVORK5CYII=
            --rel-bound--
        """.trimIndent()

        val session = MailSessionFactory().createOfflineSession()
        val msg = MimeMessage(session, ByteArrayInputStream(rawMime.toByteArray(Charsets.UTF_8)))
        val body = MimeParser.parseBody(msg)

        // Spoofed SVG disguised as image/png is dropped completely
        assertFalse(body.inlineParts.containsKey("fake@example.org"))
        // Real PNG mislabeled as image/jpeg is stored with verified concrete image/png MIME
        assertEquals("image/png", body.inlineParts["real@example.org"]?.mimeType)
    }

    @Test
    fun `mime parser reads text parts via bounded stream without calling part content and respects charset`() {
        val latin1 = Charset.forName("ISO-8859-1")
        val prefix = "Hälsningar från smail! ".toByteArray(latin1)
        val totalStreamBytes = 100_000
        var bytesConsumed = 0

        val countingStream = object : InputStream() {
            override fun read(): Int {
                if (bytesConsumed >= totalStreamBytes) return -1
                val b = prefix[bytesConsumed % prefix.size].toInt() and 0xFF
                bytesConsumed++
                return b
            }

            override fun read(b: ByteArray, off: Int, len: Int): Int {
                if (bytesConsumed >= totalStreamBytes) return -1
                val toCopy = minOf(len, totalStreamBytes - bytesConsumed)
                for (i in 0 until toCopy) {
                    b[off + i] = prefix[(bytesConsumed + i) % prefix.size]
                }
                bytesConsumed += toCopy
                return toCopy
            }
        }

        val fakePart: Part = object : MimeBodyPart() {
            override fun getContentType(): String = "text/plain; charset=ISO-8859-1"
            override fun getContent(): Any = throw AssertionError("Must not call part.content for bounded text read")
            override fun getInputStream(): InputStream = countingStream
        }

        val (decoded, readCount) = MimeParser.readPartTextBounded(fakePart, maxBytes = 128)
        assertEquals(128, readCount)
        assertEquals(128, bytesConsumed)
        assertTrue(decoded.startsWith("Hälsningar från smail!"))
    }
}
