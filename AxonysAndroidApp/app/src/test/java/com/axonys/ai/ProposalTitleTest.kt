package com.axonys.ai

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ProposalTitleTest {

    @Test
    fun knownTypesHaveHumanTitles() {
        assertEquals("Découper une tâche", agentProposalTitle("task_breakdown"))
        assertEquals("Comparatif web", agentProposalTitle("web_digest"))
        assertEquals("Promesse à vérifier", agentProposalTitle("commitment_follow_up"))
        assertEquals("Routine proposée", agentProposalTitle("skill_preview"))
        assertEquals(
            "Bilan newsletter",
            agentProposalTitle("event_suggestion", mapOf("email_action" to "newsletter_digest"))
        )
    }

    @Test
    fun identityRenameHasRowAndPreparedContent() {
        assertEquals("Renommer l'assistant", agentProposalTitle("identity_rename"))
        assertEquals(
            "de changer mon nom",
            proposalSpokenAction("identity_rename", emptyMap())
        )
        val prepared = AgentProposalItem(
            id = "p1",
            type = "identity_rename",
            arguments = mapOf("new_name" to "Alfred", "previous_name" to "Axonys"),
            status = "awaiting_confirmation"
        )
        assertTrue(prepared.hasPreparedContent())
        val empty = AgentProposalItem(
            id = "p2", type = "identity_rename", status = "awaiting_confirmation"
        )
        assertFalse(empty.hasPreparedContent())
        assertTrue(proposalCanUndo("identity_rename", "completed", null))
        assertFalse(proposalCanUndo("identity_rename", "awaiting_confirmation", null))
    }

    @Test
    fun identityPatchHasLabelsAndPreparedContent() {
        assertEquals("Réglage d'identité", agentProposalTitle("identity_patch"))
        assertEquals(
            "d'ajuster un réglage",
            proposalSpokenAction("identity_patch", emptyMap())
        )
        val prepared = AgentProposalItem(
            id = "p3",
            type = "identity_patch",
            arguments = mapOf(
                "field" to "theme_mode", "new_value" to "violet",
                "previous_value" to "system"
            ),
            status = "awaiting_confirmation"
        )
        assertTrue(prepared.hasPreparedContent())
        val incomplete = AgentProposalItem(
            id = "p4",
            type = "identity_patch",
            arguments = mapOf("field" to "theme_mode"),
            status = "awaiting_confirmation"
        )
        assertFalse(incomplete.hasPreparedContent())
        assertTrue(proposalCanUndo("identity_patch", "completed", null))
    }

    @Test
    fun unknownTypeFallsBackToGeneric() {
        assertEquals("Suggestion Axonys", agentProposalTitle("futur_type_inconnu"))
    }

    @Test
    fun displayTitlePrefersContentOverType() {
        assertEquals(
            "Facture impayée",
            proposalDisplayTitle("email_follow_up", mapOf("subject" to "Facture impayée"))
        )
        assertEquals(
            "Ma routine",
            proposalDisplayTitle("skill_preview", mapOf("skill_name" to "Ma routine"))
        )
        assertEquals(
            "Le moins cher ?",
            proposalDisplayTitle("web_digest", mapOf("question" to "Le moins cher ?"))
        )
        assertEquals(
            "Découper une tâche",
            proposalDisplayTitle("task_breakdown", mapOf("reason" to "À découper"))
        )
        assertEquals(
            "Suggestion Axonys",
            proposalDisplayTitle("inconnu", emptyMap())
        )
    }
}
