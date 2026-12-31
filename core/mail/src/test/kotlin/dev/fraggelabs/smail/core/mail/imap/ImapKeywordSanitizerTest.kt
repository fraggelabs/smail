package dev.fraggelabs.smail.core.mail.imap

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ImapKeywordSanitizerTest {

    @Test
    fun `toImapKeyword normalizes Swedish diacritics, spaces, and punctuation`() {
        assertEquals("kvitton_2026", ImapKeywordSanitizer.toImapKeyword("Kvitton 2026"))
        assertEquals("rakningar_lan", ImapKeywordSanitizer.toImapKeyword("Räkningar & Lån!"))
        assertEquals("ar_o_a", ImapKeywordSanitizer.toImapKeyword("År Ö Ä"))
    }

    @Test(expected = IllegalArgumentException::class)
    fun `toImapKeyword rejects empty or punctuation-only names`() {
        ImapKeywordSanitizer.toImapKeyword("   !!!   ")
    }

    @Test
    fun `isValidKeyword enforces RFC 3501 atom constraints`() {
        assertTrue(ImapKeywordSanitizer.isValidKeyword("receipts"))
        assertTrue(ImapKeywordSanitizer.isValidKeyword("\$label1"))
        assertTrue(ImapKeywordSanitizer.isValidKeyword("work-2026_urgent"))

        assertFalse(ImapKeywordSanitizer.isValidKeyword(""))
        assertFalse(ImapKeywordSanitizer.isValidKeyword("\\Flagged"))
        assertFalse(ImapKeywordSanitizer.isValidKeyword("has space"))
        assertFalse(ImapKeywordSanitizer.isValidKeyword("bad*wildcard"))
        assertFalse(ImapKeywordSanitizer.isValidKeyword("bad(paren)"))
        assertFalse(ImapKeywordSanitizer.isValidKeyword("a".repeat(49)))
    }

    @Test
    fun `filterUserKeywords strips internal server and spam keywords`() {
        val raw = arrayOf(
            "NonJunk",
            "\$MDNSent",
            "\$Forwarded",
            "\$HasAttachment",
            "receipts",
            "Receipts",
            "\$label1",
            "\\Seen",
            "bad space",
        )
        val filtered = ImapKeywordSanitizer.filterUserKeywords(raw)
        assertEquals(listOf("receipts", "\$label1"), filtered)
    }

    @Test
    fun `defaultDisplayName and defaultColorArgb recognize Thunderbird labels and format custom keywords`() {
        assertEquals("Important", ImapKeywordSanitizer.defaultDisplayName("\$label1"))
        assertEquals(0xFFE53935L, ImapKeywordSanitizer.defaultColorArgb("\$label1"))
        assertEquals("Work", ImapKeywordSanitizer.defaultDisplayName("\$label2"))
        assertEquals("To Do", ImapKeywordSanitizer.defaultDisplayName("\$label4"))

        assertEquals("Tax Receipts", ImapKeywordSanitizer.defaultDisplayName("tax_receipts"))
        assertEquals("Client A", ImapKeywordSanitizer.defaultDisplayName("client-a"))
    }
}
