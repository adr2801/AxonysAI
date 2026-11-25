package com.axonys.ai

import com.axonys.ai.ui.components.proposalStatusLabel
import com.axonys.ai.ui.components.proposalStatusTone
import com.axonys.ai.ui.components.AxonysTone
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ProposalLabelsTest {

    @Test
    fun knownSourcesAndLabelsAreHumanReadable() {
        assertEquals("Suivi d’e-mail", agentFeedbackSourceLabel("email_follow_up"))
        assertEquals("Gmail", agentFeedbackSourceLabel("gmail"))
        assertEquals("Briefing du matin", agentFeedbackSourceLabel("morning_briefing"))
        assertEquals("Plan du jour", agentFeedbackSourceLabel("day_replan"))
        assertEquals("Trop tôt", agentFeedbackCounterLabel("too_early"))
        assertEquals("Urgence incorrecte", agentFeedbackCounterLabel("wrong_urgency"))
        assertEquals("Refusées/ignorées", agentProposalOutcomeLabel("dismissed"))
        assertEquals("Terminées", agentProposalOutcomeLabel("completed"))
        assertEquals("À vérifier", agentProposalOutcomeLabel("execution_unknown"))
    }

    @Test
    fun confirmBlockedReasonNamesTheExactCause() {
        assertEquals(null, taskConfirmBlockedReason(true, true, true))
        assertTrue(
            taskConfirmBlockedReason(true, false, true)!!.contains("pause")
        )
        assertTrue(
            taskConfirmBlockedReason(true, true, false)!!.contains("Rappels")
        )
        val server = taskConfirmBlockedReason(false, true, true)!!
        assertTrue(server.contains("AGENT_MCP_ACTIONS_ENABLED"))
        assertEquals(null, calendarConfirmBlockedReason(true, true, true))
        assertTrue(
            calendarConfirmBlockedReason(true, true, false)!!.contains("agenda")
        )
    }

    @Test
    fun decidedProposalStatusesRemainHumanReadableInHistory() {
        assertEquals("Refusée", proposalStatusLabel("rejected"))
        assertEquals("Ignorée", proposalStatusLabel("dismissed"))
        assertEquals("Expirée", proposalStatusLabel("expired"))
        assertEquals("Résultat à vérifier", proposalStatusLabel("execution_unknown"))
        assertEquals("Annulée", proposalStatusLabel("undone"))
        assertEquals(AxonysTone.Error, proposalStatusTone("expired"))
        assertEquals(AxonysTone.Warning, proposalStatusTone("execution_unknown"))
        assertEquals(AxonysTone.Neutral, proposalStatusTone("rejected"))
    }

    @Test
    fun responsibilityStatusIsHumanReadable() {
        assertEquals("En cours", responsibilityStatusLabel("active"))
        assertEquals("En attente de toi", responsibilityStatusLabel("waiting_for_user"))
        assertEquals("Échue", responsibilityStatusLabel("expired"))
        assertEquals("whatever", responsibilityStatusLabel("whatever"))
    }

    @Test
    fun messageTimestampsFormatDiscreetly() {
        assertEquals(null, formatMessageTimestamp(null))
        assertEquals(null, formatMessageTimestamp("  "))
        assertEquals(null, formatMessageTimestamp("pas-une-date"))
        // Date ancienne explicite : format jour + heure (fuseau appareil),
        // jamais vide ni exception, microsecondes tolérées.
        val dayPattern = Regex("\\d{2}/\\d{2} \\d{2}:\\d{2}")
        for (iso in listOf("2020-01-02T10:00:00+00:00", "2020-01-02T10:00:00.123456+00:00",
            "2020-01-02T10:00:00Z")) {
            val formatted = formatMessageTimestamp(iso)
            assertTrue("$iso -> $formatted", formatted != null && formatted.matches(dayPattern))
        }
        // Aujourd'hui (fuseau de l'appareil) : heure seule.
        val local = java.util.Calendar.getInstance()
        local.set(java.util.Calendar.HOUR_OF_DAY, 10)
        local.set(java.util.Calendar.MINUTE, 0)
        local.set(java.util.Calendar.SECOND, 0)
        val isoLocal = java.text.SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ssXXX", java.util.Locale.US)
            .apply { timeZone = local.timeZone }
            .format(local.time)
        val formatted = formatMessageTimestamp(isoLocal)
        assertTrue(formatted != null && formatted.matches(Regex("\\d{2}:\\d{2}")))
    }

    @Test
    fun unknownIdentifiersPassThroughUnchanged() {
        assertEquals("some_future_type", agentFeedbackSourceLabel("some_future_type"))
        assertEquals("some_future_label", agentFeedbackCounterLabel("some_future_label"))
        assertEquals("Refusées/ignorées", agentProposalOutcomeLabel("dismissed"))
        assertEquals("some_future_status", agentProposalOutcomeLabel("some_future_status"))
    }

    @Test
    fun reversibleFlagSurvivesLegacyPayloads() {
        // Serveur ancien sans champ : null = repli local (2 types historiquement
        // annulables), jamais de crash equals/hashCode.
        val legacy = com.google.gson.Gson().fromJson(
            """{"id":"p1","type":"task_breakdown","status":"completed"}""",
            AgentProposalItem::class.java
        )
        assertEquals(null, legacy.reversible)
        val recent = com.google.gson.Gson().fromJson(
            """{"id":"p2","type":"email_follow_up","status":"completed","reversible":false}""",
            AgentProposalItem::class.java
        )
        assertEquals(false, recent.reversible)
    }

    @Test
    fun reversibleFlagDistinguishesOtherwiseIdenticalCards() {
        val base = AxonysChatMessage(
            text = "", isUser = false, isAgentProposal = true,
            agentProposalId = "p1", agentProposalType = "task_breakdown",
            agentProposalStatus = "completed"
        )
        // Sans flag (serveur ancien) vs flag explicite : états distincts,
        // hash distincts — pas de carte Undo fantôme réutilisée.
        assertTrue(base != base.copy(agentProposalReversible = true))
        assertTrue(base.copy(agentProposalReversible = true).hashCode() != base.hashCode())
        assertEquals(base, base.copy())
    }
}
