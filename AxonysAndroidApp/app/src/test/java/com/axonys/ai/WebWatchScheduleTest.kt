package com.axonys.ai

import org.junit.Assert.assertEquals
import org.junit.Test

class WebWatchScheduleTest {

    @Test
    fun dailySummaryFormatsTime() {
        assertEquals("Chaque jour à 08:00", webWatchScheduleSummary("daily", 8, 0, null))
        assertEquals("Chaque jour à 16:30", webWatchScheduleSummary("daily", 16, 30, null))
    }

    @Test
    fun weeklySummaryNamesDay() {
        assertEquals("Chaque vendredi à 16:00", webWatchScheduleSummary("weekly", 16, 0, 4))
        assertEquals("Chaque lundi à 09:05", webWatchScheduleSummary("weekly", 9, 5, 0))
    }

    @Test
    fun outOfRangeValuesAreClamped() {
        assertEquals("Chaque jour à 23:59", webWatchScheduleSummary("daily", 99, 99, null))
    }

    @Test
    fun resultStatusesStayHumanAndUnknownValuesStayHidden() {
        assertEquals("À examiner", webWatchResultStatusLabel("awaiting_confirmation"))
        assertEquals("Traitée", webWatchResultStatusLabel("completed"))
        assertEquals("Reportée", webWatchResultStatusLabel("snoozed"))
        assertEquals(null, webWatchResultStatusLabel("internal_worker_state"))
        assertEquals(null, webWatchResultStatusLabel(null))
    }
}
