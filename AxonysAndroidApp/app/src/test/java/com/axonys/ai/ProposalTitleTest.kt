package com.axonys.ai

import org.junit.Assert.assertEquals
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
