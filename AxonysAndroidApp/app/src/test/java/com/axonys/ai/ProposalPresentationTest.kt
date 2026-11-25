package com.axonys.ai

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.Instant

/** E1 — contrats de présentation des propositions (pur, sans UI). */
class ProposalPresentationTest {

    @Test
    fun spokenTextQuotesRealSubjectAndAddsReason() {
        val text = proposalSpokenText(
            "task_breakdown",
            mapOf(
                "task_title" to "Préparer la réunion de lundi",
                "reason" to "Tu as une réunion à préparer"
            )
        )
        assertEquals(
            "« Préparer la réunion de lundi » — je te propose de découper cette tâche " +
                "en étapes. Tu as une réunion à préparer.",
            text
        )
    }

    @Test
    fun spokenTextWithoutSubjectNeverQuotesGenericTitle() {
        val text = proposalSpokenText("web_digest")
        assertEquals("je te propose de résumer ce que j’ai trouvé.", text)
        assertFalse(text.contains("«"))
    }

    @Test
    fun spokenTextKeepsReasonPunctuation() {
        val text = proposalSpokenText(
            "commitment_follow_up",
            mapOf("title" to "Relire le contrat", "reason" to "Échéance vendredi ?")
        )
        assertTrue(text.endsWith("Échéance vendredi ?"))
        assertFalse(text.endsWith("? "))
    }

    @Test
    fun emailReportSpeaksTheSummaryVerbatim() {
        // Compte-rendu e-mail (report) : le texte serveur est le message de
        // l'agent, jamais une « proposition » reformulée.
        val text = proposalSpokenText(
            "event_suggestion",
            mapOf(
                "title" to "Facture d'avril",
                "summary" to "La facture d'avril est réglée, l'échéance était hier.",
                "email_action" to "report"
            )
        )
        assertEquals("La facture d'avril est réglée, l'échéance était hier.", text)
    }

    @Test
    fun newsletterDigestSpeaksSummaryWithConsultativeAction() {
        val text = proposalSpokenText(
            "event_suggestion",
            mapOf(
                "title" to "Tech Weekly",
                "summary" to "Nouveaux modèles et avancées en robotique.",
                "email_action" to "newsletter_digest"
            )
        )
        assertTrue(text.contains("« Tech Weekly »"))
        assertTrue(text.contains("de consulter ce bilan d'articles"))
        assertTrue(text.contains("Nouveaux modèles et avancées en robotique."))
    }

    @Test
    fun emailReportWithoutSummaryFallsBackToGenericPhrase() {
        val text = proposalSpokenText("event_suggestion", mapOf("title" to "Titre"))
        assertTrue(text.startsWith("« Titre » — je te propose"))
    }

    @Test
    fun emailCheckSpokenAsFollowUp() {
        // check → commitment_follow_up existant : le suivi parle déjà le bon
        // langage (« vérifier cette promesse »), email_action sans effet ici.
        val text = proposalSpokenText(
            "commitment_follow_up",
            mapOf("subject" to "Devis garage", "email_action" to "check",
                  "reason" to "Promesse de devis à vérifier.")
        )
        assertTrue(text.contains("de vérifier cette promesse"))
    }

    @Test
    fun receiptIsOneHonestLine() {
        assertEquals(
            "Relire le contrat · fait — Clôturé hier.",
            proposalReceiptText(
                "commitment_follow_up",
                mapOf("title" to "Relire le contrat"),
                status = "completed",
                resultSummary = "Clôturé hier."
            )
        )
        assertEquals(
            "Découper une tâche · refusé",
            proposalReceiptText("task_breakdown", status = "rejected")
        )
        assertEquals(
            "Préparer un rendez-vous · en cours",
            proposalReceiptText("calendar_agenda_prep", status = "accepted")
        )
        assertEquals(
            "Découper une tâche · expiré",
            proposalReceiptText("task_breakdown", status = "expired")
        )
    }

    @Test
    fun expiredProposalsLeaveTheFeed() {
        val now = Instant.parse("2026-10-12T12:00:00Z")
        // Cache périmé : en attente mais échéance passée → masquée.
        assertFalse(
            proposalFeedVisible(
                AgentProposalItem(
                    id = "p1", type = "task_breakdown", status = "awaiting_confirmation",
                    expires_at = "2026-10-12T11:00:00Z"
                ),
                now
            )
        )
        // Échéance future (offset accepté) → visible.
        assertTrue(
            proposalFeedVisible(
                AgentProposalItem(
                    id = "p2", type = "task_breakdown", status = "awaiting_confirmation",
                    expires_at = "2026-10-12T15:00:00+02:00"
                ),
                now
            )
        )
        // Sans échéance → le serveur reste la source de vérité, visible.
        assertTrue(
            proposalFeedVisible(
                AgentProposalItem(id = "p3", type = "web_digest", status = "awaiting_confirmation"),
                now
            )
        )
        // Statut serveur expired → jamais dans le fil.
        assertFalse(
            proposalFeedVisible(
                AgentProposalItem(id = "p5", type = "task_breakdown", status = "expired"),
                now
            )
        )
    }

    @Test
    fun decidedProposalsLeaveTheThreadFeed() {
        val now = Instant.parse("2026-10-19T10:00:00Z")
        // Tranchée (exécutée) → hors du fil : la trace reste dans Décisions.
        assertFalse(
            proposalFeedVisible(
                AgentProposalItem(
                    id = "p6", type = "calendar_prepared", status = "completed",
                    expires_at = "2026-10-19T09:00:00Z"
                ),
                now
            )
        )
        // Acceptée / refusée / ignorée → hors du fil aussi.
        for (status in listOf("accepted", "rejected", "dismissed")) {
            assertFalse(
                proposalFeedVisible(
                    AgentProposalItem(id = "p7", type = "task_breakdown", status = status),
                    now
                )
            )
        }
    }
}
