package com.axonys.ai

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Brief compte rendu mesurable : libellés purs des passages de suivis. */
class FollowRunAccountTest {

    private fun run(
        status: String = "nothing",
        seen: Int = 0,
        new: Int = 0,
        proposalId: String? = null,
        reason: String? = null,
        id: String = "run-1"
    ) = FollowRunItem(
        id = id, kind = "web_watch", ref_id = "watch-1", status = status,
        seen_count = seen, new_count = new, proposal_id = proposalId,
        bilan_fallback_reason = reason
    )

    @Test
    fun unchangedIsADistinctStatus() {
        assertEquals("Inchangé", followRunStatusLabel("nothing", "UNCHANGED"))
        assertEquals("Rien de nouveau", followRunStatusLabel("nothing", "CAP"))
        assertEquals("Nouveau", followRunStatusLabel("new", "UNCHANGED"))
        assertEquals("Erreur", followRunStatusLabel("error", "MODEL_ERROR"))
    }

    @Test
    fun absenceReasonsAreHumanAndNeverSilent() {
        assertEquals(
            "Sources inchangées depuis le dernier bilan.",
            bilanAbsenceReasonLabel("UNCHANGED")
        )
        assertEquals(
            "Bilan IA désactivé : résumé extractif seulement.",
            bilanAbsenceReasonLabel("DISABLED")
        )
        assertEquals(
            "Plafond de bilans du jour atteint : résumé extractif.",
            bilanAbsenceReasonLabel("CAP")
        )
        assertNull(bilanAbsenceReasonLabel("INCONNU"))
        assertNull(bilanAbsenceReasonLabel(null))
    }

    @Test
    fun countersComposeOnlyPresentMeasures() {
        assertEquals(
            "3 vu(s) · 2 nouveau(x) · 1 proposition créée",
            followCountersLabel(run(seen = 3, new = 2, proposalId = "p1"))
        )
        assertNull(followCountersLabel(run()))
        assertEquals("4 vu(s)", followCountersLabel(run(seen = 4)))
    }

    @Test
    fun newRunDetectionForImmediateResult() {
        assertTrue(isNewFollowRun("run-1", run(id = "run-2")))
        assertFalse(isNewFollowRun("run-1", run(id = "run-1")))
        assertTrue(isNewFollowRun(null, run(id = "run-9")))
        assertFalse(isNewFollowRun(null, null))
    }

    @Test
    fun terminalOutputFallsBackToStderr() {
        val proposal = AgentProposalItem(
            id = "p1", type = "terminal_plan", status = "completed",
            arguments = mapOf(
                "terminal_stdout_tail" to "  ",
                "terminal_stderr_tail" to "Traceback (bornée)"
            )
        )
        assertEquals("Traceback (bornée)", proposal.terminalOutputText())
        val other = proposal.copy(type = "web_digest")
        assertNull(other.terminalOutputText())
    }
}
