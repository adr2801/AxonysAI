package com.axonys.ai

import org.junit.Assert.*
import org.junit.Test

class AgentRuntimePolicyTest {
    @Test fun deniedPermissionsOrPauseNeverAllowDisplay() {
        assertFalse(AgentRuntimePolicy.canDisplayNotifications(true, true, true, true))
        assertFalse(AgentRuntimePolicy.canDisplayNotifications(false, false, true, true))
        assertFalse(AgentRuntimePolicy.canDisplayNotifications(false, true, false, true))
        assertFalse(AgentRuntimePolicy.canDisplayNotifications(false, true, true, false))
        assertTrue(AgentRuntimePolicy.canDisplayNotifications(false, true, true, true))
    }

    @Test fun identityFailuresAreNotRetriedAndTransientFailuresAreBounded() {
        assertFalse(AgentRuntimePolicy.shouldRetry(401, 0))
        assertFalse(AgentRuntimePolicy.shouldRetry(403, 0))
        assertTrue(AgentRuntimePolicy.shouldRetry(429, 0))
        assertTrue(AgentRuntimePolicy.shouldRetry(503, 2))
        assertFalse(AgentRuntimePolicy.shouldRetry(503, 6))
    }
}
