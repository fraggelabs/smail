package dev.fraggelabs.smail

import dev.fraggelabs.smail.navigation.SmailDestination
import dev.fraggelabs.smail.ui.components.RelativeTimeFormatter
import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.ZoneOffset
import java.time.ZonedDateTime

class SmailDestinationTest {

    @Test
    fun `navigation3 destination keys serialize cleanly`() {
        val destinations: List<SmailDestination> = listOf(
            SmailDestination.Onboarding(isAddingAccount = true),
            SmailDestination.Inbox,
            SmailDestination.Reader("acct:INBOX:42"),
            SmailDestination.Composer("acct", replyToMessageId = "acct:INBOX:42", mode = "REPLY"),
            SmailDestination.Settings,
        )
        destinations.forEach { dest ->
            val encoded = Json.encodeToString(SmailDestination.serializer(), dest)
            val decoded = Json.decodeFromString(SmailDestination.serializer(), encoded)
            assertEquals(dest, decoded)
        }
    }

    @Test
    fun `relative time formatter renders today, yesterday, same-year, and prior-year cleanly`() {
        val zone = ZoneOffset.UTC
        val now = ZonedDateTime.of(2026, 12, 30, 15, 30, 0, 0, zone).toInstant().toEpochMilli()
        val earlierToday = ZonedDateTime.of(2026, 12, 30, 9, 15, 0, 0, zone).toInstant().toEpochMilli()
        val yesterday = ZonedDateTime.of(2026, 12, 29, 20, 0, 0, 0, zone).toInstant().toEpochMilli()
        val earlierYear = ZonedDateTime.of(2026, 6, 14, 12, 0, 0, 0, zone).toInstant().toEpochMilli()
        val priorYear = ZonedDateTime.of(2025, 11, 4, 8, 0, 0, 0, zone).toInstant().toEpochMilli()

        assertEquals("09:15", RelativeTimeFormatter.format(earlierToday, now, zone))
        assertEquals("Yesterday", RelativeTimeFormatter.format(yesterday, now, zone))
        assertTrue(RelativeTimeFormatter.format(earlierYear, now, zone).contains("14"))
        assertEquals("2025-11-04", RelativeTimeFormatter.format(priorYear, now, zone))
    }
}
