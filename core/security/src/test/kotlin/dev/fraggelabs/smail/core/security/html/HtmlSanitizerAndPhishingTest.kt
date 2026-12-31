package dev.fraggelabs.smail.core.security.html

import dev.fraggelabs.smail.core.security.phishing.LinkRiskReason
import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class HtmlSanitizerAndPhishingTest {

    @Test
    fun `strips scripts, event handlers, iframes, forms, svg, and unsafe css`() {
        val hostileHtml = """
            <html>
              <head>
                <meta http-equiv="refresh" content="0;url=https://evil.example">
                <style>body { background: url(https://track.evil.example/css.png); }</style>
              </head>
              <body>
                <script>alert('xss')</script>
                <p onclick="steal()" style="color: #222; background-image: url(https://track.evil.example/p.gif); expression(alert(1))">
                  Hello safe text
                </p>
                <iframe src="https://evil.example/frame"></iframe>
                <form action="https://evil.example/phish"><input type="password"></form>
                <svg onload="alert(2)"><script>evil()</script></svg>
                <img src="x" onerror="alert(3)">
              </body>
            </html>
        """.trimIndent()

        val result = HtmlSanitizer.sanitize(hostileHtml)
        val html = result.sanitizedHtml

        assertTrue(html.contains("Hello safe text"))
        assertFalse(html.contains("<script", ignoreCase = true))
        assertFalse(html.contains("alert(", ignoreCase = true))
        assertFalse(html.contains("onclick", ignoreCase = true))
        assertFalse(html.contains("onerror", ignoreCase = true))
        assertFalse(html.contains("<iframe", ignoreCase = true))
        assertFalse(html.contains("<form", ignoreCase = true))
        assertFalse(html.contains("<svg", ignoreCase = true))
        assertFalse(html.contains("url(", ignoreCase = true))
        assertFalse(html.contains("expression(", ignoreCase = true))
        assertTrue(html.contains("color: #222"))
        assertTrue(result.hasComplexInlineStyling)
    }

    @Test
    fun `inspects duplicate href links independently without javascript and detects phishing risks`() {
        val html = """
            <p><a href="https://evil.example/steal">Read invoice</a></p>
            <p><a href="https://evil.example/steal">https://mybank.com/verify</a></p>
            <p><a href="https://bank.com@evil.example/login">Sign in</a></p>
            <p><a href="https://xn--pple-43d.com/account">Account</a></p>
            <p><a href="http://legacy.example.org/news">Newsletter</a></p>
            <p><a href="javascript:alert(1)">Do not click</a></p>
            <p><a href="intent://scan/#Intent;end">Deep link</a></p>
        """.trimIndent()

        val result = HtmlSanitizer.sanitize(html)

        // Only 5 valid links survive (javascript: and intent: are unlinked completely).
        assertEquals(5, result.links.size)
        assertFalse(result.sanitizedHtml.contains("javascript:", ignoreCase = true))
        assertFalse(result.sanitizedHtml.contains("intent://", ignoreCase = true))

        // First link to evil.example has benign text ("Read invoice") -> no mismatch warning.
        val link0 = result.links["link-0"]!!
        assertEquals("Read invoice", link0.visibleText)
        assertFalse(LinkRiskReason.DISPLAY_TEXT_DOMAIN_MISMATCH in link0.riskReasons)

        // Second link to the SAME href has deceptive display text -> flagged accurately!
        val link1 = result.links["link-1"]!!
        assertEquals("https://mybank.com/verify", link1.visibleText)
        assertTrue(LinkRiskReason.DISPLAY_TEXT_DOMAIN_MISMATCH in link1.riskReasons)

        // Userinfo spoofing
        assertTrue(LinkRiskReason.USERINFO_SPOOFING in result.links["link-2"]!!.riskReasons)

        // Punycode / IDN homograph
        assertTrue(LinkRiskReason.PUNYCODE_OR_IDN_HOMOGRAPH in result.links["link-3"]!!.riskReasons)

        // Plaintext HTTP
        assertTrue(LinkRiskReason.PLAINTEXT_HTTP in result.links["link-4"]!!.riskReasons)

        // Sanitized anchors point to virtual local origin tokens, never raw hrefs.
        assertTrue(result.sanitizedHtml.contains("https://appassets.androidplatform.net/link/link-0"))
        assertTrue(result.sanitizedHtml.contains("https://appassets.androidplatform.net/link/link-1"))
    }

    @Test
    fun `gates remote images by default, blocks http and svg data uris, and supports zero-js opt-in reload`() {
        val html = """
            <img src="https://cdn.example.org/banner.png" srcset="https://cdn.example.org/2x.png 2x" alt="Banner">
            <img src="http://tracker.example.org/pixel.gif">
            <img src="cid:inline-logo@example.org">
            <img src="data:image/svg+xml;base64,PHN2ZyBvbmxvYWQ9ImFsZXJ0KDEpIi8+">
        """.trimIndent()

        val result = HtmlSanitizer.sanitize(html)

        assertTrue(result.hasRemoteImages)
        assertTrue(result.hasBlockedHttpImages)
        assertEquals(mapOf("img-0" to "https://cdn.example.org/banner.png"), result.remoteImages)
        assertEquals(setOf("inline-logo@example.org"), result.inlineCidReferences)

        // Default output has NO external image URLs, NO srcset, NO http tracker, NO data:image/svg+xml.
        assertFalse(result.sanitizedHtml.contains("https://cdn.example.org"))
        assertFalse(result.sanitizedHtml.contains("srcset"))
        assertFalse(result.sanitizedHtml.contains("tracker.example.org"))
        assertFalse(result.sanitizedHtml.contains("svg+xml"))
        assertTrue(result.sanitizedHtml.contains("data-smail-img-token=\"img-0\""))
        assertTrue(result.sanitizedHtml.contains("https://appassets.androidplatform.net/cid/inline-logo%40example.org"))

        // Opt-in reload rewrites token -> virtual proxy path without needing JS or relaxing CSP.
        val enabledHtml = HtmlSanitizer.enableRemoteImages(result.sanitizedHtml, result.remoteImages)
        assertTrue(enabledHtml.contains("src=\"https://appassets.androidplatform.net/remote-img/img-0\""))
        assertFalse(enabledHtml.contains("data-smail-img-token"))

        // Verify full @Serializable round-trip for Room MessageBodyEntity offline persistence.
        val encoded = Json.encodeToString(SanitizedHtmlResult.serializer(), result)
        val decoded = Json.decodeFromString(SanitizedHtmlResult.serializer(), encoded)
        assertEquals(result, decoded)
    }

    @Test
    fun `flags phishing display-text URLs containing at-sign while skipping bare email addresses`() {
        val html = """
            <p><a href="https://evil.example/steal">https://bank.com/login?email=user@example.com</a></p>
            <p><a href="https://evil.example/phish">bank.com/verify?u=alice@example.org</a></p>
            <p><a href="https://evil.example/phish">https://alice@bank.com/login</a></p>
            <p><a href="https://crm.example.net/contact">user@example.com</a></p>
            <p><a href="https://helpdesk.other.net/ticket">Contact support@example.org</a></p>
            <p><a href="https://bank.com/auth">https://bank.com/login?email=user@example.com</a></p>
        """.trimIndent()

        val result = HtmlSanitizer.sanitize(html)

        // URLs in display text with '@' in query/userinfo pointing to a different domain MUST trigger mismatch
        assertTrue(LinkRiskReason.DISPLAY_TEXT_DOMAIN_MISMATCH in result.links["link-0"]!!.riskReasons)
        assertTrue(LinkRiskReason.DISPLAY_TEXT_DOMAIN_MISMATCH in result.links["link-1"]!!.riskReasons)
        assertTrue(LinkRiskReason.DISPLAY_TEXT_DOMAIN_MISMATCH in result.links["link-2"]!!.riskReasons)

        // Bare email address or prose containing an email address must NOT trigger false positive mismatch
        assertFalse(LinkRiskReason.DISPLAY_TEXT_DOMAIN_MISMATCH in result.links["link-3"]!!.riskReasons)
        assertFalse(LinkRiskReason.DISPLAY_TEXT_DOMAIN_MISMATCH in result.links["link-4"]!!.riskReasons)

        // Same registrable domain with '@' in query string must NOT trigger mismatch
        assertFalse(LinkRiskReason.DISPLAY_TEXT_DOMAIN_MISMATCH in result.links["link-5"]!!.riskReasons)
    }
}
