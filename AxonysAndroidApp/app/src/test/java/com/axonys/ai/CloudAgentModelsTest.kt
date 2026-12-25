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

    @Test fun memoryFactWithoutStatusDoesNotCrashAndReadsActive() {
        // Crash réel du 09/12 : un ancien serveur omet « status », Gson laisse
        // null dans le champ pourtant typé non-null → NPE au rendu de la ligne.
        val legacy = Gson().fromJson(
            """{"fact":"Devis à envoyer vendredi","source":"gmail","confidence":0.8}""",
            MemoryFact::class.java
        )
        assertNull(legacy.status)
        assertEquals("Actif", memoryFactStatusLabel(legacy.status))
        assertEquals("Actif", memoryFactStatusLabel(null))
        assertEquals("Actif", memoryFactStatusLabel("  "))
        assertEquals("Résolu", memoryFactStatusLabel("resolved"))
        assertEquals("Écarté", memoryFactStatusLabel("discarded"))
        assertEquals("Actif", memoryFactStatusLabel("active"))
    }

    @Test fun memoryFactContradictionMarkerIsSurfacedSafely() {
        // Audit v10 : les faits en contradiction explicite sont signalés en tête.
        val legacy = Gson().fromJson(
            """{"fact":"Ancien fait","source":"gmail"}""",
            MemoryFact::class.java
        )
        // relatedRefs absent du JSON → null côté Gson : aucun crash, pas de contradiction.
        assertFalse(legacy.isContradicted())
        assertNull(memoryFactContradictionLabel(legacy))
        val contradicted = Gson().fromJson(
            """{"fact":"Nouvelle version","source":"user_input","relatedRefs":["lien:1","contradiction:abc:USER_CORRECTION"]}""",
            MemoryFact::class.java
        )
        assertTrue(contradicted.isContradicted())
        assertEquals("corrigé par toi", memoryFactContradictionLabel(contradicted))
        val unrelated = MemoryFact(fact = "Fait simple", relatedRefs = listOf("source:42"))
        assertFalse(unrelated.isContradicted())
        assertNull(memoryFactContradictionLabel(unrelated))
    }

    @Test fun attentionSummaryIsTypedAndDefaultsEmpty() {
        val summary = Gson().fromJson(
            """{"period_days":7,"entries":6,"attention_cost":6,"average_score":0.62,"daily_units":2,"decisions":{"observed":{"count":6,"cost":6}},"domains":{"commitment_follow_up":{"count":4,"cost":4}},"feedback":{"useful":3}}""",
            AttentionSummaryResponse::class.java
        )
        assertEquals(6, summary.entries)
        assertEquals(4, summary.domains["commitment_follow_up"]?.count)
        assertEquals(3, summary.feedback["useful"])
        assertTrue(Gson().fromJson("{}", AttentionSummaryResponse::class.java).domains.isEmpty())
        assertEquals("Promesses", agentAttentionDomainLabel("commitment_follow_up"))
        assertEquals("Autre", agentAttentionDomainLabel("domaine_inconnu"))
    }

    @Test fun journalAndAttentionScoreContracts() {
        val journal = Gson().fromJson(
            """{"entries":[{"kind":"proposal","ref_id":"p1","label":"web_digest","status":"accepted","at":"2026-12-09T10:00:00Z"},{"kind":"run_event","ref_id":"r1","label":"completed_verified","status":"completed_verified","at":"2026-12-09T11:00:00Z"}]}""",
            AgentJournalResponse::class.java
        )
        assertEquals(2, journal.entries.size)
        assertEquals("Proposition", agentJournalKindLabel(journal.entries[0].kind))
        assertEquals("terminé", agentJournalStatusLabel("completed_verified"))
        assertEquals("Score d’attention : 62 %", proposalAttentionScoreLabel(mapOf("attention_score" to 0.62)))
        assertEquals("Score d’attention : 100 %", proposalAttentionScoreLabel(mapOf("attention_score" to 1.7)))
        assertNull(proposalAttentionScoreLabel(emptyMap()))
        assertNull(proposalAttentionScoreLabel(mapOf("attention_score" to "abc")))
    }

    @Test fun featuredChatProposalSelectsUnshownUrgentOrHighScore() {
        val now = "2026-12-09T12:00:00Z"
        fun proposal(id: String, score: Double?, expires: String? = null, status: String = "awaiting_confirmation") =
            AgentProposalItem(
                id = id, type = "commitment_follow_up", status = status,
                arguments = mapOf("attention_score" to score),
                expires_at = expires
            )
        val low = proposal("low", 0.3)
        val high = proposal("high", 0.8)
        val soon = proposal("soon", 0.2, expires = "2026-12-10T06:00:00Z")
        assertEquals("high", featuredChatProposal(listOf(low, high, soon), emptySet(), now)?.id)
        assertEquals("soon", featuredChatProposal(listOf(low, soon), emptySet(), now)?.id)
        assertNull(featuredChatProposal(listOf(low), emptySet(), now))
        assertNull(featuredChatProposal(listOf(high), setOf("high"), now))
        assertNull(featuredChatProposal(
            listOf(proposal("done", 0.9, status = "completed")), emptySet(), now))
    }

    @Test fun generatedFileParsingIsStrict() {
        val json = """{"filename":"recap.csv","content_type":"text/csv","data_b64":"YSJiIiwK","size_bytes":5}"""
        val file = parseGeneratedFile(json)
        assertEquals("recap.csv", file?.filename)
        assertEquals("text/csv", file?.contentType)
        assertTrue(file?.isText == true)
        assertNull(parseGeneratedFile("""{"filename":"../etc/passwd","content_type":"text/plain","data_b64":"eA==","size_bytes":1}"""))
        assertNull(parseGeneratedFile("""{"filename":"x.txt"}"""))
        assertNull(parseGeneratedFile(null))
        assertNull(parseGeneratedFile("pas du json"))
        // Miroir du plafond backend : taille déclarée et MIME concordant exigés.
        assertNull(parseGeneratedFile("""{"filename":"recap.csv","content_type":"text/csv","data_b64":"YSJiIiwK","size_bytes":300000}"""))
        assertNull(parseGeneratedFile("""{"filename":"recap.csv","content_type":"text/plain","data_b64":"YSJiIiwK","size_bytes":5}"""))
        assertNull(parseGeneratedFile("""{"filename":"notes.txt","content_type":"text/plain","data_b64":"${"A".repeat(360001)}","size_bytes":5}"""))
        val pdf = parseGeneratedFile("""{"filename":"rapport.pdf","content_type":"application/pdf","data_b64":"JVBERi0xLjQ=","size_bytes":8}""")
        assertEquals("rapport.pdf", pdf?.filename)
        assertFalse(pdf?.isText == true)
        val xlsx = parseGeneratedFile("""{"filename":"depenses.xlsx","content_type":"application/vnd.openxmlformats-officedocument.spreadsheetml.sheet","data_b64":"UEsDBA==","size_bytes":4}""")
        assertEquals("xlsx", xlsx?.extension)
    }

    @Test fun preparedContentGatesDirectConfirmation() {
        fun item(steps: List<String> = emptyList(), draft: String? = null) = AgentProposalItem(
            id = "p1", type = "email_follow_up", status = "awaiting_confirmation",
            arguments = mapOf("draft_preview" to draft),
            prepared_steps = steps
        )
        assertFalse(item().hasPreparedContent())
        assertFalse(item(draft = "  ").hasPreparedContent())
        assertTrue(item(steps = listOf("relire le contrat")).hasPreparedContent())
        assertTrue(item(draft = "Bonjour, voici le brouillon…").hasPreparedContent())
        // Arguments AXON préparés : les clés d'affichage seules ne comptent pas.
        assertFalse(AgentProposalItem(
            id = "ax1", type = "global:x:v1", status = "awaiting_confirmation",
            arguments = mapOf("title" to "T", "summary" to "S", "reason" to "R")
        ).hasPreparedArguments())
        assertTrue(AgentProposalItem(
            id = "ax2", type = "global:x:v1", status = "awaiting_confirmation",
            arguments = mapOf("title" to "T", "query" to "budget 2026")
        ).hasPreparedArguments())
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
