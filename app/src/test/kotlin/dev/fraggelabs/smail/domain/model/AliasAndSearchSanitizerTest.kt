package dev.fraggelabs.smail.domain.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class AliasAndSearchSanitizerTest {

    private val aliases = listOf(
        SenderAlias("1", "acct", "alice@custom.org", "Alice", isDefault = true),
        SenderAlias("2", "acct", "billing@custom.org", "Alice Billing", isDefault = false),
        SenderAlias("3", "acct", "support@custom.org", "Alice Support", isDefault = false),
    )

    @Test
    fun `alias matcher prioritizes Delivered-To over To, Cc, and primary fallback`() {
        // 1. Delivered-To wins even when To contains a mailing list or different address.
        assertEquals(
            "billing@custom.org",
            AliasMatcher.selectReplyAlias(
                primaryAccountEmail = "alice@custom.org",
                configuredAliases = aliases,
                deliveredTo = listOf("BILLING@custom.org"),
                toAddresses = listOf("support@custom.org"),
                ccAddresses = emptyList(),
            ),
        )

        // 2. Falls back to To when Delivered-To doesn't match any alias.
        assertEquals(
            "support@custom.org",
            AliasMatcher.selectReplyAlias(
                primaryAccountEmail = "alice@custom.org",
                configuredAliases = aliases,
                deliveredTo = listOf("other@external.org"),
                toAddresses = listOf("Support@Custom.org"),
                ccAddresses = listOf("billing@custom.org"),
            ),
        )

        // 3. Falls back to Cc when neither Delivered-To nor To matches.
        assertEquals(
            "billing@custom.org",
            AliasMatcher.selectReplyAlias(
                primaryAccountEmail = "alice@custom.org",
                configuredAliases = aliases,
                deliveredTo = emptyList(),
                toAddresses = listOf("team@external.org"),
                ccAddresses = listOf("billing@custom.org"),
            ),
        )

        // 4. Falls back to account primary/default alias when no header matches.
        assertEquals(
            "alice@custom.org",
            AliasMatcher.selectReplyAlias(
                primaryAccountEmail = "alice@custom.org",
                configuredAliases = aliases,
                deliveredTo = emptyList(),
                toAddresses = listOf("list@lists.example.org"),
                ccAddresses = emptyList(),
            ),
        )
    }

    @Test
    fun `fts query sanitizer strips operators and builds safe FTS4 prefix queries`() {
        assertEquals("invoice* purelymail*", FtsQuerySanitizer.toSafeMatchQuery("invoice purelymail"))
        assertEquals("andrea*", FtsQuerySanitizer.toSafeMatchQuery("Andrea")?.lowercase())
        assertEquals("alice* custom* org*", FtsQuerySanitizer.toSafeMatchQuery("alice@custom.org"))
        assertEquals("report* 2026*", FtsQuerySanitizer.toSafeMatchQuery("""report" OR NEAR/3 * 2026:"""))
        assertNull(FtsQuerySanitizer.toSafeMatchQuery("""   OR AND * ""   """))
        assertEquals("%Andrea%", FtsQuerySanitizer.toLikePattern("  Andrea  "))
        assertEquals("""%100\%\_test%""", FtsQuerySanitizer.toLikePattern("100%_test"))
    }
}
