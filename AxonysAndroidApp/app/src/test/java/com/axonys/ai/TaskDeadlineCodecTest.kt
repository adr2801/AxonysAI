package com.axonys.ai

import java.time.LocalDateTime
import java.time.ZoneId
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class TaskDeadlineCodecTest {
    @Test fun convertsLocalDeadlineToUtc() {
        assertEquals("2026-10-02T10:30:00Z", TaskDeadlineCodec.encode(
            LocalDateTime.of(2026, 10, 2, 12, 30), ZoneId.of("Europe/Paris")))
    }

    @Test fun displayLooseFormatsSpaceSeparatedTimestamp() {
        // Phase 9 (§12) : les horodatages mémoire « AAAA-MM-JJ HH:mm:ss »
        // ne doivent plus fuiter tronqués à la date seule.
        assertEquals("26/10/2026 14:32", TaskDeadlineCodec.displayLoose("2026-10-26 14:32:00"))
        assertEquals("26/10/2026 14:32", TaskDeadlineCodec.displayLoose("2026-10-26T14:32:00"))
        assertEquals("valeur libre", TaskDeadlineCodec.displayLoose("valeur libre"))
    }

    @Test fun rejectsNonexistentDstTime() {
        assertNull(TaskDeadlineCodec.encode(LocalDateTime.of(2026, 3, 29, 2, 30), ZoneId.of("Europe/Paris")))
    }
}
