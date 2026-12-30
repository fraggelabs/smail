package dev.fraggelabs.smail.core.security

import org.junit.Assert.assertTrue
import org.junit.Test

class SecurityConstantsTest {
    @Test
    fun `csp policy permanently denies scripts and external origins`() {
        assertTrue(SecurityConstants.HTML_CSP_HEADER.contains("default-src 'none'"))
        assertTrue(SecurityConstants.HTML_CSP_HEADER.contains("img-src 'self' data:"))
        assertTrue(SecurityConstants.HTML_CSP_HEADER.contains("base-uri 'none'"))
        assertTrue(SecurityConstants.HTML_CSP_HEADER.contains("form-action 'none'"))
    }
}
