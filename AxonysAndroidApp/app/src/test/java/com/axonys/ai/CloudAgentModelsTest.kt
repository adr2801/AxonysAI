package com.axonys.ai

import com.google.gson.Gson
import org.junit.Assert.*
import org.junit.Test

class CloudAgentModelsTest {
    @Test fun activityContractsKeepBusinessIdsAndDoNotRequirePayloads() {
        val json = """{"jobs":[{"id":"job-id","type":"calendar_prep","status":"completed","attempts":1,"shadow":"true"}],"notifications":[{"id":"notification-id","type":"task_due","title":"Rappel","message":"Rapport","status":"acknowledged"}]}"""
        val activity = Gson().fromJson(json, AgentActivityResponse::class.java)
        assertEquals("job-id", activity.jobs.single().id)
        assertEquals("notification-id", activity.notifications.single().id)
        assertEquals("true", activity.jobs.single().shadow)
    }

    @Test fun readinessDistinguishesShadowAndGlobalPause() {
        val readiness = Gson().fromJson("""{"status":"ready","background_enabled":true,"shadow_mode":true,"delivery_enabled":false}""", AgentReadinessResponse::class.java)
        assertTrue(readiness.shadow_mode)
        assertFalse(readiness.delivery_enabled)
    }

    @Test fun proposalFeedbackSummaryIsTypedAndDefaultsEmpty() {
        val summary = Gson().fromJson(
            """{"period_days":30,"items":[{"source":"google_calendar","label":"wrong_urgency","count":2}],"proposal_outcomes":[{"status":"rejected","count":1}],"event_evaluations":{"jobs":3,"failed":1,"events":4,"proposed":1,"shadow_jobs":1}}""",
            AgentProposalFeedbackSummaryResponse::class.java
        )
        assertEquals(30, summary.period_days)
        assertEquals("google_calendar", summary.items.single().source)
        assertEquals(2, summary.items.single().count)
        assertEquals("rejected", summary.proposal_outcomes.single().status)
        assertEquals(4, summary.event_evaluations.events)
        assertTrue(Gson().fromJson("{}", AgentProposalFeedbackSummaryResponse::class.java).items.isEmpty())
    }

    @Test fun workspaceDraftCarriesOptionalGmailReference() {
        val pushed = Gson().fromJson(
            """{"id":"d1","draft_type":"gmail_reply","subject":"Re: X","body":"Bonjour","status":"confirmed","external_draft_id":"g123"}""",
            WorkspaceDraftItem::class.java
        )
        assertEquals("g123", pushed.external_draft_id)
        val legacy = Gson().fromJson(
            """{"id":"d1","draft_type":"gmail_reply","subject":"Re: X","body":"Bonjour","status":"prepared"}""",
            WorkspaceDraftItem::class.java
        )
        assertNull(legacy.external_draft_id)
    }

    @Test fun oauthStatusReportsPerSourceDriveHealth() {
        val status = Gson().fromJson(
            """{"connected":true,"scopes":["https://www.googleapis.com/auth/drive.readonly"],"sources":{"drive":{"granted":true,"cursor_set":true},"gmail":{"granted":true}}}""",
            GoogleOAuthStatusResponse::class.java
        )
        assertTrue(status.connected)
        assertTrue(status.sources?.get("drive")?.granted == true)
        assertTrue(status.sources?.get("drive")?.cursor_set == true)
        val legacy = Gson().fromJson(
            """{"connected":false,"scopes":[]}""",
            GoogleOAuthStatusResponse::class.java
        )
        assertFalse(legacy.connected)
        assertNull(legacy.sources)
    }

    @Test fun browseRunContractsAreBoundedAndPartial() {
        val request = BrowseRunRequest(
            "https://example.com/a",
            listOf(BrowseRunStep("read", "r1"), BrowseRunStep("click", "r2"))
        )
        val raw = Gson().toJson(request)
        assertTrue(raw.contains("r1"))
        val response = Gson().fromJson(
            """{"url":"https://example.com/a","completed":false,"steps":[{"ok":true,"action":"read","target_ref":"r1","text":"Bonjour"},{"ok":false,"error":"SESSION_STOPPED"}],"refs":[]}""",
            BrowseRunResponse::class.java
        )
        assertFalse(response.completed)
        assertEquals(2, response.steps.size)
        assertEquals("Bonjour", response.steps.first().text)
        assertEquals("SESSION_STOPPED", response.steps.last().error)
    }

    @Test fun monitorContractsCarryKindAndSpec() {
        val item = Gson().fromJson(
            """{"id":"m1","kind":"gmail","status":"active","spec":{"from_contains":"factures@","interval_minutes":60}}""",
            MonitorItem::class.java
        )
        assertEquals("gmail", item.kind)
        assertEquals("factures@", item.spec.from_contains)
        assertEquals(60, item.spec.interval_minutes)
        val request = MonitorCreateRequest(kind = "drive", name_contains = "budget", interval_minutes = 120)
        assertEquals("drive", Gson().fromJson(Gson().toJson(request), MonitorCreateRequest::class.java).kind)
    }

    @Test fun draftSendAndEventRescheduleRoundTrip() {
        val sent = Gson().fromJson(
            """{"id":"d1","draft_type":"gmail_reply","body":"Bonjour","status":"confirmed","external_draft_id":"g1","sent_at":"2026-10-09T15:00:00+02:00"}""",
            WorkspaceDraftItem::class.java
        )
        assertEquals("2026-10-09T15:00:00+02:00", sent.sent_at)
        val legacy = Gson().fromJson(
            """{"id":"d1","draft_type":"gmail_reply","body":"Bonjour","status":"confirmed"}""",
            WorkspaceDraftItem::class.java
        )
        assertNull(legacy.sent_at)
        val prep = PrepareCalendarEventRequest(summary = "X", start = "2026-10-16T10:00:00+02:00", end = "2026-10-16T11:00:00+02:00", reschedule_event_id = "ev-1")
        val raw = Gson().toJson(prep)
        assertTrue(raw.contains("ev-1"))
        val back = Gson().fromJson(raw, PrepareCalendarEventRequest::class.java)
        assertEquals("ev-1", back.reschedule_event_id)
    }

    @Test fun missionAndAssistedContracts() {
        val req = BrowseMissionRequest(url = "https://example.com/a", goal = "Trouve les tarifs", max_steps = 3)
        assertEquals(3, Gson().fromJson(Gson().toJson(req), BrowseMissionRequest::class.java).max_steps)
        val res = Gson().fromJson(
            """{"url":"https://example.com/a","goal":"Trouve","steps":[{"ok":true,"action":"read","target_ref":"e1","text":"Bonjour"}],"completed":false,"stopped_reason":"LOGIN_BLOCKED","refs":[]}""",
            BrowseMissionResponse::class.java
        )
        assertFalse(res.completed)
        assertEquals("LOGIN_BLOCKED", res.stopped_reason)
        assertEquals("Bonjour", res.steps.single().text)
        val act = AssistedActRequest(ref = "e0", action = "click")
        assertEquals("click", Gson().fromJson(Gson().toJson(act), AssistedActRequest::class.java).action)
    }

    @Test fun missionSubsetAndPerimeterRoundTrip() {
        val req = BrowseMissionRequest(
            url = "https://example.com/a", goal = "Compare", max_steps = 4,
            domains = listOf("example.com", "docs.example.com"))
        val back = Gson().fromJson(Gson().toJson(req), BrowseMissionRequest::class.java)
        assertEquals(listOf("example.com", "docs.example.com"), back.domains)
        val perimeter = Gson().fromJson(
            """{"domains":["example.com","docs.example.com"]}""",
            SandboxDomainsResponse::class.java)
        assertEquals(2, perimeter.domains.size)
    }

    @Test fun shotContractsCarryBase64Only() {
        val res = Gson().fromJson(
            """{"url":"https://example.com/a","image_base64":"Zg=="}""",
            BrowseShotResponse::class.java)
        assertEquals("https://example.com/a", res.url)
        assertEquals("Zg==", res.image_base64)
        val req = BrowseShotRequest(url = "https://example.com/a")
        assertEquals("https://example.com/a",
            Gson().fromJson(Gson().toJson(req), BrowseShotRequest::class.java).url)
    }

    @Test fun tapContractsCarryViewportAndRef() {
        val res = Gson().fromJson(
            """{"ok":true,"url":"https://example.com/a","tapped_ref":"e0","viewport":{"width":1280,"height":720},"refs":[]}""",
            AssistedTapResponse::class.java)
        assertTrue(res.ok)
        assertEquals("e0", res.tapped_ref)
        assertEquals(1280, res.viewport?.width)
        val tap = AssistedTapRequest(x = 640, y = 360)
        assertEquals(640, Gson().fromJson(Gson().toJson(tap), AssistedTapRequest::class.java).x)
    }

    @Test fun proposalArgumentsKeepNestedJsonAndExposeTextValues() {
        val response = Gson().fromJson(
            """{"proposals":[{"id":"p1","type":"web_digest","status":"awaiting_confirmation","arguments":{"urls":["https://example.com/a"],"prepared_event":{"summary":"Rendez-vous"},"question":"Comparer","count":2,"enabled":true}}],"actions_enabled":true}""",
            AgentProposalsResponse::class.java
        )
        val arguments = response.proposals.single().arguments
        assertEquals(listOf("https://example.com/a"), arguments["urls"])
        assertEquals("Rendez-vous", (arguments["prepared_event"] as Map<*, *>)["summary"])
        assertEquals("Comparer", arguments.proposalText("question"))
        assertEquals("2", arguments.proposalText("count"))
        assertEquals("true", arguments.proposalText("enabled"))
    }

    @Test fun workingProfileIsReadableMap() {
        val res = Gson().fromJson(
            """{"profile":{"steps_completed":12.0,"feedback":{"useful":9.0}}}""",
            WorkingProfileResponse::class.java)
        assertEquals(12, (res.profile["steps_completed"] as? Number)?.toInt())
        assertEquals(emptyMap<String, Any?>(), Gson().fromJson("{}", WorkingProfileResponse::class.java).profile)
    }
}
