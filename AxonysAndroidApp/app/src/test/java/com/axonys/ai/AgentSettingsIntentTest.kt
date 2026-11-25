package com.axonys.ai

import com.google.gson.Gson
import org.junit.Assert.*
import org.junit.Test

class AgentSettingsIntentTest {
    private val remote = AgentSettings(configured = true, enabled = true, timezone = "Europe/Paris",
        scenarios = listOf("morning_briefing", "task_due"))

    @Test fun offlinePauseSurvivesSerializationAndLaterScenarioChanges() {
        val intent = AgentSettingsIntent(enabled = false).merge(AgentSettingsIntent(scenarioChanges = mapOf("calendar_prep" to true)))
        val restored = Gson().fromJson(Gson().toJson(intent), AgentSettingsIntent::class.java)
        val patch = restored.patch(remote)
        assertEquals(false, patch.enabled)
        assertTrue(patch.scenarios!!.containsAll(listOf("morning_briefing", "task_due", "calendar_prep")))
    }

    @Test fun editingOneScenarioPreservesOthersFromServer() {
        val patch = AgentSettingsIntent(scenarioChanges = mapOf("task_due" to false)).patch(remote)
        assertEquals(listOf("morning_briefing"), patch.scenarios)
    }

    @Test fun newerIntentWinsOnlyForTouchedFields() {
        val merged = AgentSettingsIntent(enabled = false, dailyLimit = 5).merge(AgentSettingsIntent(dailyLimit = 2))
        assertEquals(false, merged.enabled)
        assertEquals(2, merged.dailyLimit)
    }

    @Test fun discreteModeSurvivesMergeAndPatch() {
        val patch = AgentSettingsIntent(discrete = true).patch(remote)
        assertEquals(true, patch.discrete_mode)
        assertNull(patch.daily_notification_limit)
    }

    @Test fun notifStyleSurvivesMergeAndPatch() {
        val patch = AgentSettingsIntent(notifStyle = "personnalise").patch(remote)
        assertEquals("personnalise", patch.notif_style)
        val merged = AgentSettingsIntent(notifStyle = "sobre").merge(AgentSettingsIntent())
        assertEquals("sobre", merged.notifStyle)
    }

    @Test fun clearingQuietHoursDoesNotSerializeStaleBounds() {
        val intent = AgentSettingsIntent(quietStart = "22:00:00", quietEnd = "08:00:00")
            .merge(AgentSettingsIntent(clearQuiet = true))
        val json = Gson().toJson(intent.patch(remote))
        assertTrue(json.contains("\"clear_quiet_hours\":true"))
        assertFalse(json.contains("quiet_hours_start"))
        assertFalse(json.contains("quiet_hours_end"))
    }

    @Test fun replacingQuietHoursRemovesClearInstruction() {
        val patch = AgentSettingsIntent(clearQuiet = true).merge(
            AgentSettingsIntent(quietStart = "23:00:00", quietEnd = "07:00:00", clearQuiet = false)).patch(remote)
        assertEquals(false, patch.clear_quiet_hours)
        assertEquals("23:00:00", patch.quiet_hours_start)
    }

    @Test fun pausedServerIsNotReactivatedByScenarioEdit() {
        assertEquals(false, AgentSettingsIntent(scenarioChanges = mapOf("calendar_prep" to true))
            .patch(remote.copy(enabled = false)).enabled)
    }

    @Test fun scenarioOptInDoesNotImplicitlyEnableNewAgent() {
        assertEquals(false, AgentSettingsIntent(scenarioChanges = mapOf("task_due" to true))
            .patch(remote.copy(configured = false, enabled = false)).enabled)
    }

    @Test fun accountOutboxKeysNeverOverlap() {
        assertNotEquals(AgentSettingsOutbox.key("account-a"), AgentSettingsOutbox.key("account-b"))
    }
}
