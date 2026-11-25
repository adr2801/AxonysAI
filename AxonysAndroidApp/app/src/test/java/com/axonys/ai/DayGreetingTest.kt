package com.axonys.ai

import org.junit.Assert.assertEquals
import org.junit.Test

class DayGreetingTest {

    @Test
    fun greetingFollowsTimeOfDay() {
        assertEquals("Bonsoir", dayGreeting(0))
        assertEquals("Bonsoir", dayGreeting(5))
        assertEquals("Bonjour", dayGreeting(6))
        assertEquals("Bonjour", dayGreeting(12))
        assertEquals("Bon après-midi", dayGreeting(13))
        assertEquals("Bon après-midi", dayGreeting(18))
        assertEquals("Bonsoir", dayGreeting(19))
        assertEquals("Bonsoir", dayGreeting(23))
    }

    @Test
    fun outOfRangeHoursAreClamped() {
        assertEquals("Bonsoir", dayGreeting(-3))
        assertEquals("Bonsoir", dayGreeting(99))
    }
}
