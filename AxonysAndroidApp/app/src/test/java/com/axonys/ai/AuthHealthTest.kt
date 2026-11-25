package com.axonys.ai

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

class AuthHealthTest {

    @Before
    fun reset() {
        AuthHealth.acknowledge()
    }

    @Test
    fun threeConsecutive401TriggerReauth() {
        AuthHealth.acknowledge()
        AuthHealth.record(401, "/v1/agent/settings")
        assertFalse(AuthHealth.reauthRequired.value)
        AuthHealth.record(401, "/v1/agent/activity")
        assertFalse(AuthHealth.reauthRequired.value)
        AuthHealth.record(401, "/chat/stream")
        assertTrue(AuthHealth.reauthRequired.value)
    }

    @Test
    fun successResetsCounter() {
        AuthHealth.acknowledge()
        AuthHealth.record(401, "/v1/agent/settings")
        AuthHealth.record(401, "/v1/agent/settings")
        AuthHealth.record(200, "/v1/agent/settings")
        AuthHealth.record(401, "/v1/agent/settings")
        assertFalse(AuthHealth.reauthRequired.value)
    }

    @Test
    fun publicStatusNeverCounts() {
        AuthHealth.acknowledge()
        repeat(5) { AuthHealth.record(401, "/v1/public/status") }
        assertFalse(AuthHealth.reauthRequired.value)
    }

    @Test
    fun acknowledgeClears() {
        AuthHealth.acknowledge()
        repeat(3) { AuthHealth.record(401, "/v1/agent/settings") }
        assertTrue(AuthHealth.reauthRequired.value)
        AuthHealth.acknowledge()
        assertFalse(AuthHealth.reauthRequired.value)
    }

    @Test
    fun unauthenticated401NeverCounts() {
        AuthHealth.acknowledge()
        repeat(5) { AuthHealth.record(401, "/v1/agent/settings", false) }
        assertFalse(AuthHealth.reauthRequired.value)
    }

    @Test
    fun unauthenticated401DoesNotBreakStreakNorCompleteIt() {
        AuthHealth.acknowledge()
        AuthHealth.record(401, "/v1/agent/settings")
        AuthHealth.record(401, "/v1/agent/settings")
        AuthHealth.record(401, "/v1/agent/settings", false)
        assertFalse(AuthHealth.reauthRequired.value)
        AuthHealth.record(401, "/v1/agent/settings")
        assertTrue(AuthHealth.reauthRequired.value)
    }
}
