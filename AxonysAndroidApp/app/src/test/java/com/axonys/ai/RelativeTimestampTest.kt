package com.axonys.ai

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale
import java.util.TimeZone

class RelativeTimestampTest {

    /** Midi pile UTC : moins 3 h reste le même jour calendaire dans tous les fuseaux. */
    private fun fixedNoonUtc(): Long {
        val calendar = Calendar.getInstance(TimeZone.getTimeZone("UTC"))
        calendar.set(2026, Calendar.OCTOBER, 7, 15, 0, 0)
        calendar.set(Calendar.MILLISECOND, 0)
        return calendar.timeInMillis
    }

    private fun iso(millis: Long): String {
        val formatter = SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ssXXX", Locale.US)
        formatter.timeZone = TimeZone.getTimeZone("UTC")
        return formatter.format(Date(millis))
    }

    @Test
    fun freshMessagesAreRelative() {
        val now = fixedNoonUtc()
        assertEquals("à l’instant", formatRelativeTimestamp(iso(now - 10_000), now))
        assertEquals("il y a 5 min", formatRelativeTimestamp(iso(now - 5 * 60_000), now))
        assertEquals("il y a 59 min", formatRelativeTimestamp(iso(now - 59 * 60_000), now))
    }

    @Test
    fun sameDayFallsBackToAbsoluteHour() {
        val now = fixedNoonUtc()
        val threeHoursAgo = now - 3 * 3_600_000
        val expected = SimpleDateFormat("HH:mm", Locale.getDefault()).format(Date(threeHoursAgo))
        assertEquals(expected, formatRelativeTimestamp(iso(threeHoursAgo), now))
    }

    @Test
    fun yesterdayIsNamed() {
        val now = fixedNoonUtc()
        val twentyHoursAgo = now - 20 * 3_600_000
        val result = formatRelativeTimestamp(iso(twentyHoursAgo), now) ?: ""
        assertTrue(result.startsWith("hier "))
    }

    @Test
    fun unreadableIsHidden() {
        assertNull(formatRelativeTimestamp(null))
        assertNull(formatRelativeTimestamp(""))
        assertNull(formatRelativeTimestamp("hier vers midi"))
    }

    @Test
    fun upcomingRunsUseFutureRelativeLabelsAndHideInvalidDates() {
        val now = fixedNoonUtc()
        assertEquals("dans 25 min", formatNextRunTimestamp(iso(now + 25 * 60_000), now))
        assertEquals("dans 2 h 30", formatNextRunTimestamp(iso(now + 150 * 60_000), now))
        assertEquals("horaire dépassé", formatNextRunTimestamp(iso(now - 1), now))
        assertNull(formatNextRunTimestamp("not-a-date", now))
        assertNull(formatNextRunTimestamp(null, now))
    }

    @Test
    fun nextCalendarDayIsNamedInTheDeviceTimezone() {
        val originalZone = TimeZone.getDefault()
        try {
            TimeZone.setDefault(TimeZone.getTimeZone("UTC"))
            val now = isoToMillisForTest("2026-10-07T15:00:00Z")
            val tomorrow = "2026-10-08T17:00:00Z"
            assertEquals("demain à 17:00", formatNextRunTimestamp(tomorrow, now))
        } finally {
            TimeZone.setDefault(originalZone)
        }
    }

    private fun isoToMillisForTest(value: String): Long =
        java.time.Instant.parse(value).toEpochMilli()
}
