package com.axonys.ai

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Contrôle v13 — carte terminal confirmable et lisible, bilan complet. */
class TerminalProposalTest {

    private fun terminalProposal(args: Map<String, Any?>) = AgentProposalItem(
        id = "prop-terminal-1",
        type = "terminal_plan",
        arguments = args,
        status = "awaiting_confirmation",
    )

    @Test
    fun storedHashedTerminalPlanIsConfirmableInOneTap() {
        val proposal = terminalProposal(
            mapOf(
                "terminal_plan_id" to "plan-1",
                "terminal_plan_hash" to "sha256:abc",
                "guidebook" to "analyser_tableau",
                "script_preview" to "open('sortie.txt','w').write('x')",
                "inputs" to listOf("notes.txt"),
                "expected_outputs" to listOf("sortie.txt"),
            )
        )
        // Décisions et chat rendent le bouton Confirmer via hasPreparedContent.
        assertTrue(proposal.hasPreparedContent())
        assertEquals("Exécuter le plan", proposalConfirmLabel("terminal_plan", isAxon = false))
        assertEquals("Plan terminal", agentProposalTitle("terminal_plan"))
        assertEquals(
            "open('sortie.txt','w').write('x')",
            proposal.terminalScriptPreview()
        )
        assertEquals(
            listOf("Mode : analyser_tableau", "Entrées : notes.txt", "Sorties attendues : sortie.txt"),
            proposal.terminalPlanLines()
        )
    }

    @Test
    fun terminalPlanWithoutHashIsNotConfirmable() {
        val proposal = terminalProposal(mapOf("terminal_plan_id" to "plan-1"))
        assertFalse(proposal.hasPreparedContent())
        assertNull(proposal.terminalScriptPreview())
    }

    @Test
    fun consultativeTypesHaveNoForm() {
        // 404 du 13/12 soir : web_digest ne doit jamais ouvrir de formulaire AXON.
        assertTrue(isConsultativeProposalType("web_digest"))
        assertTrue(isConsultativeProposalType("event_suggestion"))
        assertTrue(isConsultativeProposalType("day_replan"))
        assertTrue(isConsultativeProposalType("workspace_draft"))
        assertFalse(isConsultativeProposalType("email_follow_up"))
        assertFalse(isConsultativeProposalType("task_breakdown"))
        assertFalse(isConsultativeProposalType("terminal_plan"))
    }

    @Test
    fun bilanTextExtractedFromDigestBodyOnlyWhenPresent() {
        val withBilan = mapOf(
            "body" to "Le sujet a bougé sur deux sources.\n\nSources lues :\n- Info A — détail"
        )
        assertEquals("Le sujet a bougé sur deux sources.", proposalBilanText(withBilan))
        val extractiveOnly = mapOf(
            "body" to "Comparatif (2/2 sources lues en sandbox)\n- Info A — détail"
        )
        assertNull(proposalBilanText(extractiveOnly))
        assertEquals(
            "Bilan de routine complet.",
            proposalBilanText(mapOf("bilan" to "Bilan de routine complet."))
        )
    }
}
