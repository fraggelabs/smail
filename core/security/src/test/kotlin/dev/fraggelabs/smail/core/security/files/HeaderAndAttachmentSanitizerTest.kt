package dev.fraggelabs.smail.core.security.files

import dev.fraggelabs.smail.core.security.headers.HeaderSanitizer
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class HeaderAndAttachmentSanitizerTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    @Test
    fun `header sanitizer strips CR LF injection payloads from subjects and display names`() {
        val injectedSubject = "Invoice #42\r\nBcc: attacker@evil.example\nX-Injected: yes"
        val safeSubject = HeaderSanitizer.sanitizeHeaderValue(injectedSubject)
        assertFalse(safeSubject.contains('\r'))
        assertFalse(safeSubject.contains('\n'))
        assertEquals("Invoice #42 Bcc: attacker@evil.example X-Injected: yes", safeSubject)

        val safeName = HeaderSanitizer.sanitizeDisplayName(
            """Alice "Admin"""" + "\r\nBcc: evil@x.org",
        )
        assertFalse(safeName.contains('\r'))
        assertFalse(safeName.contains('\n'))
        assertFalse(safeName.contains('"'))

        assertEquals("alice@example.org", HeaderSanitizer.requireValidEmailAddress("  alice@example.org "))
        assertNull(HeaderSanitizer.sanitizeMessageIdOrNull("<id@a.org>\r\nBcc: evil@x.org"))
        assertEquals("<msg-1@example.org>", HeaderSanitizer.sanitizeMessageIdOrNull("<msg-1@example.org>"))
    }

    @Test(expected = IllegalArgumentException::class)
    fun `email validator rejects CRLF header injection`() {
        HeaderSanitizer.requireValidEmailAddress("alice@example.org\r\nBcc: evil@example.org")
    }

    @Test
    fun `attachment filename sanitizer defeats traversal, RLO spoofing, null bytes, and long names`() {
        assertEquals("passwd", AttachmentFilenameSanitizer.sanitize("../../../etc/passwd"))
        assertEquals("evil.apk", AttachmentFilenameSanitizer.sanitize("""..\..\Windows\evil.apk"""))
        assertEquals("bashrc", AttachmentFilenameSanitizer.sanitize("...bashrc"))
        assertEquals("attachment", AttachmentFilenameSanitizer.sanitize("   \u0000\u202E   "))

        // Unicode RLO spoofing: "invoice<RLO>gpj.apk" displays as "invoicekpa.jpg" in naive UIs.
        val rloSpoof = "invoice\u202Egpj.apk"
        val safeRlo = AttachmentFilenameSanitizer.sanitize(rloSpoof)
        assertEquals("invoicegpj.apk", safeRlo)
        assertTrue(AttachmentFilenameSanitizer.isPotentiallyDangerousExtension(safeRlo))
        assertTrue(AttachmentFilenameSanitizer.isPotentiallyDangerousExtension("report.svg"))
        assertFalse(AttachmentFilenameSanitizer.isPotentiallyDangerousExtension("report.pdf"))

        val oversized = "a".repeat(300) + ".pdf"
        val truncated = AttachmentFilenameSanitizer.sanitize(oversized)
        assertTrue(truncated.length <= 128)
        assertTrue(truncated.endsWith(".pdf"))
    }

    @Test
    fun `safe temp file manager confines files strictly inside cache attachments directory`() {
        val manager = SafeTempFileManager(tempFolder.root)
        val file = manager.createAttachmentFile("../../evil/secret.pdf")
        assertEquals("attachments", file.parentFile?.name)
        assertTrue(file.name.endsWith("_secret.pdf"))
    }

    @Test
    fun `detects MIME-type spoofing and dangerous MIME types even on benign filenames`() {
        // APK or HTML disguised as invoice.pdf MUST be flagged
        assertTrue(
            AttachmentFilenameSanitizer.isPotentiallyDangerousMimeType(
                "application/vnd.android.package-archive",
            ),
        )
        assertTrue(
            AttachmentFilenameSanitizer.isPotentiallyDangerousAttachment(
                filename = "invoice.pdf",
                mimeType = "application/vnd.android.package-archive",
            ),
        )
        assertTrue(
            AttachmentFilenameSanitizer.isPotentiallyDangerousAttachment(
                filename = "invoice.pdf",
                mimeType = "text/html; charset=utf-8",
            ),
        )
        assertTrue(
            AttachmentFilenameSanitizer.isPotentiallyDangerousAttachment(
                filename = "photo.png",
                mimeType = "image/svg+xml",
            ),
        )
        assertTrue(
            AttachmentFilenameSanitizer.isPotentiallyDangerousAttachment(
                filename = "readme.txt",
                mimeType = "application/x-sh",
            ),
        )
        // Extension-vs-MIME mismatch on common safe extension (e.g. .pdf declared as zip)
        assertTrue(
            AttachmentFilenameSanitizer.hasMimeExtensionConflict("invoice.pdf", "application/zip"),
        )
        assertTrue(
            AttachmentFilenameSanitizer.isPotentiallyDangerousAttachment("invoice.pdf", "application/zip"),
        )
        // Dangerous MIME on unknown extension
        assertTrue(
            AttachmentFilenameSanitizer.isPotentiallyDangerousAttachment(
                filename = "payload.bin",
                mimeType = "application/vnd.android.package-archive",
            ),
        )
        // Legitimate safe pairs remain unobstructed
        assertFalse(
            AttachmentFilenameSanitizer.isPotentiallyDangerousAttachment("invoice.pdf", "application/pdf"),
        )
        assertFalse(
            AttachmentFilenameSanitizer.isPotentiallyDangerousAttachment("invoice.pdf", "application/octet-stream"),
        )
        assertFalse(
            AttachmentFilenameSanitizer.isPotentiallyDangerousAttachment("photo.jpg", "image/jpeg"),
        )
    }
}
