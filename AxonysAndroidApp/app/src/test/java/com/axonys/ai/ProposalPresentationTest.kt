package com.axonys.ai

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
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
    fun webWatchLinkFollowsLatestResultAndNeverFallsBackToAnOlderPendingCard() {
        val now = Instant.parse("2026-12-01T10:00:00Z")
        val proposals = listOf(
            AgentProposalItem(
                id = "latest-processed", type = "web_digest", status = "completed",
                arguments = mapOf("watch_id" to "watch-1")
            ),
            AgentProposalItem(
                id = "older-pending", type = "web_digest", status = "awaiting_confirmation",
                arguments = mapOf("watch_id" to "watch-1")
            ),
            AgentProposalItem(
                id = "other-watch", type = "web_digest", status = "awaiting_confirmation",
                arguments = mapOf("watch_id" to "watch-2")
            )
        )

        assertEquals(null, latestVisibleWebWatchProposalId("watch-1", proposals, now))
        assertEquals("other-watch", latestVisibleWebWatchProposalId("watch-2", proposals, now))
        assertEquals(null, latestVisibleWebWatchProposalId("missing", proposals, now))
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

    @Test
    fun axonProposalUsesTheSharedProposalPresentationWithoutLeakingDisplayFieldsIntoArguments() {
        val item = AxonProposal(
            id = "axon-1",
            action_type_id = "user_custom:prepare_trip:v1",
            arguments = mapOf("destination" to "Lyon"),
            title = "Préparer le déplacement",
            summary = "Rassembler les prochaines étapes.",
            reason = "Le rendez-vous approche.",
            status = "awaiting_confirmation",
            expires_at = null,
            created_at = "2026-12-01T10:00:00Z"
        ).toAgentProposalItem()

        assertEquals("Préparer le déplacement", proposalDisplayTitle(item.type, item.arguments))
        assertEquals("Rassembler les prochaines étapes.", item.arguments["summary"])
        assertEquals("Le rendez-vous approche.", item.arguments["reason"])
        assertEquals("Lyon", item.arguments["destination"])
        assertEquals("awaiting_confirmation", item.status)
        assertEquals(null, item.result_summary)
    }

    @Test
    fun axonExecutionUnknownIsPresentedAsNeedingVerification() {
        val item = AxonProposal(
            id = "axon-2",
            action_type_id = "global:create_task:v1",
            status = "execution_unknown",
            expires_at = null,
            created_at = null
        ).toAgentProposalItem()

        assertEquals("execution_unknown", item.status)
        assertEquals("Résultat à vérifier avant toute nouvelle tentative.", item.result_summary)
    }

    @Test
    fun axonTaskResultKeepsTheLinkToPriorities() {
        val item = AxonProposal(
            id = "axon-3",
            action_type_id = "global:create_task:v1",
            status = "executed",
            expires_at = null,
            created_at = null,
            result = mapOf("task_id" to 42)
        ).toAgentProposalItem()

        assertEquals("42", item.arguments.proposalText("result_task_id"))
        assertEquals("Tâche créée dans Priorités.", item.result_summary)
    }

    @Test
    fun todayCountsOnlyVisibleDecisionsAndTargetsTheLatestOne() {
        val visibleMessages = listOf(
            AxonysChatMessage(isAgentProposal = true, agentProposalId = "legacy-pending", agentProposalStatus = "awaiting_confirmation"),
            AxonysChatMessage(isAgentProposal = true, agentProposalId = "axon-pending", agentProposalStatus = "awaiting_confirmation"),
            AxonysChatMessage(isAgentProposal = true, agentProposalId = "completed", agentProposalStatus = "completed"),
            AxonysChatMessage(isAgentProposal = false, agentProposalId = null, agentProposalStatus = null)
        )

        assertEquals(2, awaitingDecisionCount(visibleMessages))
        assertEquals("axon-pending", latestPendingDecisionId(visibleMessages))
        assertEquals(0, awaitingDecisionCount(emptyList()))
        assertEquals(null, latestPendingDecisionId(emptyList()))
    }

    @Test
    fun sourceIsAlwaysHumanReadable() {
        assertEquals(
            "Gmail",
            proposalSourceLabel("email_follow_up", mapOf("source" to "gmail"))
        )
        assertEquals(
            "Google Calendar",
            proposalSourceLabel("calendar_agenda_prep")
        )
        assertEquals(
            "Veille web",
            proposalSourceLabel("web_digest")
        )
        assertEquals(
            "Gmail",
            proposalSourceLabel("event_suggestion", mapOf("email_action" to "report"))
        )
        // Source inconnue : jamais d'identifiant technique à l'écran.
        assertEquals(
            "Axonys",
            proposalSourceLabel("mystery_type", mapOf("source" to "internal_source"))
        )
    }

    @Test
    fun undoFollowsTheServerFlagAndFallsBackConservatively() {
        assertTrue(proposalCanUndo("task_breakdown", "completed", true))
        assertFalse(proposalCanUndo("task_breakdown", "completed", false))
        assertFalse(proposalCanUndo("task_breakdown", "awaiting_confirmation", true))
        assertTrue(proposalCanUndo("commitment_follow_up", "accepted", null))
        assertTrue(proposalCanUndo("email_follow_up", "completed", null))
        assertFalse(proposalCanUndo("calendar_agenda_prep", "completed", null))
    }

    @Test
    fun confirmLabelMatchesThePreparedState() {
        assertEquals("Préparer les étapes", proposalConfirmLabel("task_breakdown", isAxon = false))
        assertEquals(
            "Ajouter ces tâches",
            proposalConfirmLabel("task_breakdown", isAxon = false, hasPreparedPlan = true)
        )
        assertEquals(
            "Créer le brouillon",
            proposalConfirmLabel("email_follow_up", isAxon = false, hasPreparedDraft = true)
        )
        assertEquals("C’est fait", proposalConfirmLabel("commitment_follow_up", isAxon = false))
        // AXON non préparé : le bouton primaire ouvre le formulaire de
        // confirmation — le libellé doit le dire (jamais « Voir les détails »,
        // qui laissait croire à un simple affichage sans effet).
        assertEquals("Remplir pour confirmer", proposalConfirmLabel("global:create_task:v1", true))
        assertEquals(
            "Confirmer",
            proposalConfirmLabel("global:create_task:v1", true, hasPreparedArguments = true)
        )
    }

    @Test
    fun triageFilterBadgeDetecteRejected() {
        val args = mapOf("local_triage_decision" to "rejected")
        assertTrue(isTriageFiltered(args))
        assertEquals("Masquée par le triage local", triageFilterBadge(args))
    }

    @Test
    fun triageFilterBadgeAvecScore() {
        val args = mapOf("local_triage_decision" to "rejected", "local_triage_score" to "0.3")
        assertTrue(isTriageFiltered(args))
        assertEquals("Masquée par le triage local · pertinence 30 %", triageFilterBadge(args))
    }

    @Test
    fun triageFilterBadgeAbsentSiPasRejected() {
        val args = mapOf("local_triage_decision" to "accepted")
        assertFalse(isTriageFiltered(args))
        assertNull(triageFilterBadge(args))
    }

    @Test
    fun triageFilterBadgeAbsentSiChampManquant() {
        val args = mapOf<String, Any?>("other" to "value")
        assertFalse(isTriageFiltered(args))
        assertNull(triageFilterBadge(args))
    }
}
