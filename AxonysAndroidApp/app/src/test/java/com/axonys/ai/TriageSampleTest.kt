package com.axonys.ai

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertNotNull
import org.junit.Test

class TriageSampleTest {

    @Test
    fun validFeedbackBuildsBoundedSample() {
        val sample = buildTriageSample(
            userId = "user-1",
            label = "too_early",
            title = "  Relire le contrat de prestation ",
            source = "gmail",
            sender = "Marc Dupont <marc@example.com>",
            hourOfDay = 9,
            dayOfWeek = 2
        )
        assertNotNull(sample)
        requireNotNull(sample)
        assertEquals("too_early", sample.label)
        assertEquals("Relire le contrat de prestation", sample.title)
        assertEquals("example.com", sample.senderDomain)
        assertEquals(9, sample.hourOfDay)
    }

    @Test
    fun invalidSamplesAreRejected() {
        assertNull(buildTriageSample("user-1", "unknown_label", "Titre", "gmail", "", 9, 2))
        assertNull(buildTriageSample("user-1", "useful", "   ", "gmail", "", 9, 2))
        assertNull(buildTriageSample("", "useful", "Titre", "gmail", "", 9, 2))
        assertNull(buildTriageSample("user-1", "useful", "Titre", "gmail", "", 25, 2))
        assertNull(buildTriageSample("user-1", "useful", "Titre", "gmail", "", 9, 0))
    }

    @Test
    fun titleIsBoundedAndSenderOptional() {
        val sample = buildTriageSample("u", "useful", "x".repeat(500), "gmail", "", 12, 4)
        assertNotNull(sample)
        assertEquals(160, requireNotNull(sample).title.length)
        assertEquals("", requireNotNull(
            buildTriageSample("u", "useful", "T", "gmail", "pas un email", 12, 4)
        ).senderDomain)
    }
}
