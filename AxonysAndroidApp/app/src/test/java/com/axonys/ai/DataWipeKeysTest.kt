package com.axonys.ai

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class DataWipeKeysTest {

    private val allKeys = setOf(
        "chat_history_u1_main",
        "chat_history_u1_briefing",
        "chat_history_u2_main",
        "prioritized_tasks_u1",
        "triage_model_u1",
        "thread_metas_u1",
        "cached_facts_u1",
        "cached_prefs_u1",
        "briefing_displayed_u1_notif1",
        "agent_notif_displayed_u1_notif1",
        "agent_notif_id_notif1",
        "agent_notif_id_counter",
        "axonys_registered_push_token",
        "theme_mode",
        "agent_paused_u1",
        "agent_push_enabled_u1",
        "axonys_identity_token",
        "google_id_token",
        "user_id",
        "briefing_enabled"
    )

    @Test
    fun wipeRemovesAccountDataForBothIds() {
        val wiped = localWipeKeys(allKeys, listOf("u1", "u2"))
        assertTrue(wiped.contains("chat_history_u1_main"))
        assertTrue(wiped.contains("chat_history_u1_briefing"))
        assertTrue(wiped.contains("chat_history_u2_main"))
        assertTrue(wiped.contains("prioritized_tasks_u1"))
        assertTrue(wiped.contains("triage_model_u1"))
        assertTrue(wiped.contains("thread_metas_u1"))
        assertTrue(wiped.contains("cached_facts_u1"))
        assertTrue(wiped.contains("cached_prefs_u1"))
        assertTrue(wiped.contains("briefing_displayed_u1_notif1"))
        assertTrue(wiped.contains("agent_notif_displayed_u1_notif1"))
        assertTrue(wiped.contains("agent_notif_id_notif1"))
    }

    @Test
    fun wipeRemovesPushTokenSoRegistrationRetries() {
        val wiped = localWipeKeys(allKeys, listOf("u1"))
        assertTrue(wiped.contains("axonys_registered_push_token"))
    }

    @Test
    fun wipeKeepsSessionPreferencesKillSwitchAndCounter() {
        val wiped = localWipeKeys(allKeys, listOf("u1", "u2"))
        assertFalse(wiped.contains("theme_mode"))
        assertFalse(wiped.contains("agent_paused_u1"))
        assertFalse(wiped.contains("agent_push_enabled_u1"))
        assertFalse(wiped.contains("axonys_identity_token"))
        assertFalse(wiped.contains("google_id_token"))
        assertFalse(wiped.contains("user_id"))
        assertFalse(wiped.contains("briefing_enabled"))
        assertFalse(wiped.contains("agent_notif_id_counter"))
    }

    @Test
    fun wipeIgnoresMissingKeys() {
        assertEquals(emptySet<String>(), localWipeKeys(emptySet(), listOf("u1")))
    }
}
