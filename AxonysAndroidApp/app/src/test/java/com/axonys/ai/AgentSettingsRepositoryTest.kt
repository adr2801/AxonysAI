package com.axonys.ai

import com.google.gson.Gson
import org.junit.Assert.*
import org.junit.Test

/**
 * Tests covering agent settings repository contracts required by Phase 5:
 * opt-in/out, offline outbox, FCM token rotation, action refusal policy,
 * and account isolation.
 */
class AgentSettingsRepositoryTest {

    private val gson = Gson()

    // --- Opt-in / Opt-out ---

    @Test
    fun optOutSerializesAndRestoresWithoutCorruption() {
        val intent = AgentSettingsIntent(enabled = false)
        val json = gson.toJson(intent)
        val restored = gson.fromJson(json, AgentSettingsIntent::class.java)
        assertEquals(false, restored.enabled)
        assertNull(restored.dailyLimit)
        assertTrue(restored.scenarioChanges.isEmpty())
    }

    @Test
    fun optInAfterOptOutOverwritesPreviousValue() {
        val merged = AgentSettingsIntent(enabled = false)
            .merge(AgentSettingsIntent(enabled = true))
        assertEquals(true, merged.enabled)
    }

    @Test
    fun scenarioOptOutDoesNotChangeGlobalEnabledState() {
        val remote = AgentSettings(
            configured = true, enabled = true, timezone = "Europe/Paris",
            scenarios = listOf("morning_briefing", "task_due", "calendar_prep")
        )
        val patch = AgentSettingsIntent(
            scenarioChanges = mapOf("calendar_prep" to false)
        ).patch(remote)
        // Global state unchanged
        assertEquals(true, patch.enabled)
        // calendar_prep removed, others preserved
        assertEquals(listOf("morning_briefing", "task_due"), patch.scenarios)
    }

    @Test
    fun scenarioOptInDoesNotReactivateDisabledAgent() {
        val remote = AgentSettings(
            configured = true, enabled = false, timezone = "Europe/Paris",
            scenarios = listOf("morning_briefing")
        )
        val patch = AgentSettingsIntent(
            scenarioChanges = mapOf("task_due" to true)
        ).patch(remote)
        assertEquals(false, patch.enabled)
        assertTrue(patch.scenarios!!.contains("task_due"))
    }

    // --- Offline outbox ---

    @Test
    fun multipleOfflineIntentsMergeCorrectly() {
        val first = AgentSettingsIntent(enabled = false, dailyLimit = 10)
        val second = AgentSettingsIntent(dailyLimit = 5, quietStart = "22:00:00", quietEnd = "07:00:00")
        val third = AgentSettingsIntent(scenarioChanges = mapOf("calendar_prep" to true))

        val merged = first.merge(second).merge(third)

        assertEquals(false, merged.enabled)
        assertEquals(5, merged.dailyLimit)
        assertEquals("22:00:00", merged.quietStart)
        assertEquals("07:00:00", merged.quietEnd)
        assertTrue(merged.scenarioChanges.containsKey("calendar_prep"))
        assertTrue(merged.scenarioChanges["calendar_prep"]!!)
    }

    @Test
    fun outboxSerializationRoundTripPreservesAllFields() {
        val intent = AgentSettingsIntent(
            enabled = true,
            dailyLimit = 3,
            quietStart = "23:00:00",
            quietEnd = "06:30:00",
            briefingTime = "07:45:00",
            scenarioChanges = mapOf("task_due" to true, "calendar_prep" to false)
        )
        val json = gson.toJson(intent)
        val restored = gson.fromJson(json, AgentSettingsIntent::class.java)

        assertEquals(intent.enabled, restored.enabled)
        assertEquals(intent.dailyLimit, restored.dailyLimit)
        assertEquals(intent.quietStart, restored.quietStart)
        assertEquals(intent.quietEnd, restored.quietEnd)
        assertEquals(intent.briefingTime, restored.briefingTime)
        assertEquals(intent.scenarioChanges, restored.scenarioChanges)
    }

    @Test
    fun patchAppliesOutboxOverRemoteState() {
        val remote = AgentSettings(
            configured = true, enabled = true, timezone = "Europe/Paris",
            quiet_hours_start = "22:00:00", quiet_hours_end = "08:00:00",
            daily_notification_limit = 10,
            scenarios = listOf("morning_briefing")
        )
        val offlineIntent = AgentSettingsIntent(
            dailyLimit = 3,
            scenarioChanges = mapOf("task_due" to true)
        )
        val patch = offlineIntent.patch(remote)

        assertEquals(3, patch.daily_notification_limit)
        assertTrue(patch.scenarios!!.contains("morning_briefing"))
        assertTrue(patch.scenarios!!.contains("task_due"))
        // Quiet hours not touched by the intent → not sent in patch
        assertNull(patch.quiet_hours_start)
    }

    // --- FCM token rotation ---

    @Test
    fun pushTokenRequestSerializesWithPlatform() {
        val request = PushTokenRequest(token = "fcm-token-abc123")
        val json = gson.toJson(request)
        assertTrue(json.contains("\"token\":\"fcm-token-abc123\""))
        assertTrue(json.contains("\"platform\":\"android\""))
    }

    @Test
    fun pushTokenRequestDefaultsPlatformToAndroid() {
        val request = PushTokenRequest(token = "any-token")
        assertEquals("android", request.platform)
    }

    @Test
    fun differentTokensProduceDifferentRequests() {
        val old = PushTokenRequest(token = "old-token")
        val new = PushTokenRequest(token = "new-token")
        assertNotEquals(old.token, new.token)
        assertEquals(old.platform, new.platform)
    }

    // --- Action refusal / retry policy ---

    @Test
    fun authErrorsAreNeverRetried() {
        assertFalse(AgentRuntimePolicy.shouldRetry(401, 0))
        assertFalse(AgentRuntimePolicy.shouldRetry(403, 0))
    }

    @Test
    fun serverErrorsAreRetriedUpToLimit() {
        assertTrue(AgentRuntimePolicy.shouldRetry(500, 0))
        assertTrue(AgentRuntimePolicy.shouldRetry(502, 3))
        assertTrue(AgentRuntimePolicy.shouldRetry(503, 5))
        assertFalse(AgentRuntimePolicy.shouldRetry(500, 6))
    }

    @Test
    fun rateLimitIsRetried() {
        assertTrue(AgentRuntimePolicy.shouldRetry(429, 0))
        assertTrue(AgentRuntimePolicy.shouldRetry(429, 5))
        assertFalse(AgentRuntimePolicy.shouldRetry(429, 6))
    }

    @Test
    fun clientErrorsOtherThanAuthAreNotRetried() {
        assertFalse(AgentRuntimePolicy.shouldRetry(400, 0))
        assertFalse(AgentRuntimePolicy.shouldRetry(404, 0))
        assertFalse(AgentRuntimePolicy.shouldRetry(422, 0))
    }

    @Test
    fun networkErrorWithNullStatusIsRetried() {
        assertTrue(AgentRuntimePolicy.shouldRetry(null, 0))
        assertTrue(AgentRuntimePolicy.shouldRetry(null, 5))
        assertFalse(AgentRuntimePolicy.shouldRetry(null, 6))
    }

    @Test
    fun notificationDisplayRequiresAllConditions() {
        assertTrue(AgentRuntimePolicy.canDisplayNotifications(paused = false, pushEnabled = true, appAllowed = true, channelAllowed = true))
        assertFalse(AgentRuntimePolicy.canDisplayNotifications(paused = true, pushEnabled = true, appAllowed = true, channelAllowed = true))
        assertFalse(AgentRuntimePolicy.canDisplayNotifications(paused = false, pushEnabled = false, appAllowed = true, channelAllowed = true))
        assertFalse(AgentRuntimePolicy.canDisplayNotifications(paused = false, pushEnabled = true, appAllowed = false, channelAllowed = true))
        assertFalse(AgentRuntimePolicy.canDisplayNotifications(paused = false, pushEnabled = true, appAllowed = true, channelAllowed = false))
    }

    // --- Account isolation ---

    @Test
    fun outboxKeysAreIsolatedByAccount() {
        val keyA = AgentSettingsOutbox.key("account-alpha")
        val keyB = AgentSettingsOutbox.key("account-beta")
        assertNotEquals(keyA, keyB)
        assertTrue(keyA.contains("account-alpha"))
        assertTrue(keyB.contains("account-beta"))
    }

    @Test
    fun emptyOutboxProducesMinimalPatch() {
        val remote = AgentSettings(
            configured = true, enabled = true, timezone = "America/New_York",
            scenarios = listOf("morning_briefing")
        )
        val patch = AgentSettingsIntent().patch(remote)
        assertEquals(true, patch.enabled)
        assertNull(patch.scenarios) // no scenario change → null (not sent)
    }

    // --- DTO contract stability ---

    @Test
    fun agentNotificationItemDeserializesWithOptionalCreatedAt() {
        val json = """{"id":"n-1","type":"task_due","title":"Rappel","message":"Échéance demain"}"""
        val item = gson.fromJson(json, AgentNotificationItem::class.java)
        assertEquals("n-1", item.id)
        assertEquals("task_due", item.type)
        assertNull(item.created_at)
    }

    @Test
    fun agentProposalItemDeserializesWithDefaults() {
        val json = """{"id":"p-1","type":"calendar_prep","arguments":{},"status":"pending","prepared_steps":[]}"""
        val item = gson.fromJson(json, AgentProposalItem::class.java)
        assertEquals("p-1", item.id)
        assertTrue(item.arguments.isEmpty())
        assertTrue(item.prepared_steps.isEmpty())
        assertNull(item.result_summary)
        assertNull(item.expires_at)
    }

    @Test
    fun agentSettingsDeserializesWithDefaults() {
        val json = """{"enabled":true,"timezone":"Europe/Paris","briefing_time":"08:00:00","daily_notification_limit":5,"scenarios":[]}"""
        val settings = gson.fromJson(json, AgentSettings::class.java)
        assertEquals(false, settings.configured)
        assertEquals("08:00:00", settings.briefing_time)
        assertEquals(5, settings.daily_notification_limit)
        assertTrue(settings.scenarios.isEmpty())
    }

    @Test
    fun agentActionConfirmResponseContainsJobId() {
        val json = """{"status":"accepted","job_id":"job-xyz"}"""
        val response = gson.fromJson(json, AgentActionConfirmResponse::class.java)
        assertEquals("accepted", response.status)
        assertEquals("job-xyz", response.job_id)
    }
}
