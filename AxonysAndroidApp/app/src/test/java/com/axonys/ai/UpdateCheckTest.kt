package com.axonys.ai

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class UpdateCheckTest {

    @Test
    fun newerTagTriggersUpdate() {
        assertTrue(isUpdateAvailable("v1.5.2", "1.5.1"))
        assertTrue(isUpdateAvailable("1.10.0", "1.9.9"))
        assertTrue(isUpdateAvailable("v2.0", "1.99.99"))
    }

    @Test
    fun sameOrOlderTagDoesNotTriggerUpdate() {
        assertFalse(isUpdateAvailable("v1.5.1", "1.5.1"))
        assertFalse(isUpdateAvailable("1.5.0", "1.5.1"))
        assertFalse(isUpdateAvailable("v1.5", "1.5.1"))
    }

    @Test
    fun invalidTagsNeverTriggerUpdate() {
        assertFalse(isUpdateAvailable("", "1.5.1"))
        assertFalse(isUpdateAvailable("latest", "1.5.1"))
        assertFalse(isUpdateAvailable("v1.5.2", ""))
    }
}
