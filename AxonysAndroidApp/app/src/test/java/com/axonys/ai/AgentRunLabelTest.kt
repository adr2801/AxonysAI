package com.axonys.ai

import org.junit.Assert.assertEquals
import org.junit.Test

/** Libellés de statut des sous-agents (Phase 5) : humain, jamais brut inconnu. */
class AgentRunLabelTest {

    @Test
    fun knownStatusesInFrench() {
        assertEquals("En cours", agentRunStatusLabel("running"))
        assertEquals("Bloqué", agentRunStatusLabel("blocked"))
        assertEquals("Décision requise", agentRunStatusLabel("decision_required"))
        assertEquals("Terminé et vérifié", agentRunStatusLabel("completed_verified"))
        assertEquals("Échec", agentRunStatusLabel("failed"))
        assertEquals("Annulé", agentRunStatusLabel("cancelled"))
    }

    @Test
    fun unknownOrBlankIsNeutral() {
        assertEquals("État inconnu", agentRunStatusLabel(null))
        assertEquals("État inconnu", agentRunStatusLabel(""))
        assertEquals("État inconnu", agentRunStatusLabel("quelque_chose"))
    }
}
