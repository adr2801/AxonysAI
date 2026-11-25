package com.axonys.ai

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class LocalQueryIntentTest {
    @Test
    fun recognizesDirectPersonalLocationQuestions() {
        assertTrue(LocalQueryIntent.asksForPersonalLocation("Où suis-je ?"))
        assertTrue(LocalQueryIntent.asksForPersonalLocation("Quelle est ma localisation actuelle ?"))
    }

    @Test
    fun doesNotMistakeAnEventLocationForTheUsersLocation() {
        assertFalse(LocalQueryIntent.asksForPersonalLocation("En quelle année a eu lieu l'événement où il a gagné ?"))
        assertFalse(LocalQueryIntent.asksForPersonalLocation("Où a eu lieu la finale ?"))
    }
}