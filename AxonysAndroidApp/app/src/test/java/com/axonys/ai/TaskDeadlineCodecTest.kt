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

    @Test fun rejectsNonexistentDstTime() {
        assertNull(TaskDeadlineCodec.encode(LocalDateTime.of(2026, 3, 29, 2, 30), ZoneId.of("Europe/Paris")))
    }
}
