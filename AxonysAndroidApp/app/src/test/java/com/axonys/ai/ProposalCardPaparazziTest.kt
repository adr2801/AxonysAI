package com.axonys.ai

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import app.cash.paparazzi.DeviceConfig.Companion.PIXEL_6
import app.cash.paparazzi.Paparazzi
import com.axonys.ai.ui.components.AxonysTheme
import com.axonys.ai.ui.components.ProposalCard
import org.junit.Rule
import org.junit.Test
import java.time.Duration
import java.time.Instant

/** Carte de proposition unique : en-attente, terminée réversible, refusée. */
class ProposalCardPaparazziTest {
    @get:Rule
    val paparazzi = Paparazzi(deviceConfig = PIXEL_6)

    private fun snapshotCard(dark: Boolean, content: @androidx.compose.runtime.Composable () -> Unit) {
        paparazzi.snapshot {
            AxonysTheme(dark = dark) {
                Column(
                    modifier = Modifier
                        .fillMaxSize()
                        .background(MaterialTheme.colorScheme.background)
                        .padding(16.dp)
                ) {
                    content()
                }
            }
        }
    }

    @Test
    fun proposition_a_decider_sombre() {
        snapshotCard(dark = true) {
            ProposalCard(
                title = "Préparer la réunion de lundi",
                text = "Je peux découper cette tâche en trois étapes concrètes.",
                reason = "La réunion a lieu dans deux jours.",
                status = "awaiting_confirmation",
                pending = true,
                confirmable = true,
                isAxon = false,
                confirmEnabled = true,
                confirming = false,
                onConfirm = {},
                onSnooze = {},
                onDismiss = {},
                source = "Tâches Axonys",
                createdAt = "2020-01-02T10:00:00Z",
                expiresAt = "2026-12-10T18:00:00+01:00",
                preparedPlan = listOf(
                    "Rassembler les notes du dernier point",
                    "Lister les décisions attendues",
                    "Préparer un ordre du jour court",
                ),
                onFeedback = {},
                confirmLabel = "Ajouter ces tâches",
                onUndo = {},
                arguments = emptyMap(),
            )
        }
    }

    @Test
    fun proposition_a_decider_clair() {
        snapshotCard(dark = false) {
            ProposalCard(
                title = "Répondre au message de la banque",
                text = "Un brouillon de réponse est prêt, sans envoi automatique.",
                reason = "La demande attend une réponse depuis hier.",
                status = "awaiting_confirmation",
                pending = true,
                confirmable = true,
                isAxon = false,
                confirmEnabled = true,
                confirming = false,
                onConfirm = {},
                onSnooze = {},
                onDismiss = {},
                source = "Gmail",
                createdAt = "2020-01-02T10:00:00Z",
                preparedDraft = "Bonjour, je vous confirme avoir pris connaissance de votre demande.",
                feedbackRecorded = true,
                onFeedback = {},
                confirmLabel = "Créer le brouillon",
                onUndo = {},
                arguments = emptyMap(),
            )
        }
    }

    @Test
    fun proposition_digest_bilan_complet() {
        // Compte rendu de veille sur la carte (brief mesurable) : le bilan
        // complet non tronqué, pas le résumé de deux lignes.
        snapshotCard(dark = true) {
            ProposalCard(
                title = "Comparatif web",
                text = null,
                reason = "Veille récurrente : sources relues en sandbox, extraits factuels.",
                status = "awaiting_confirmation",
                pending = true,
                confirmable = false,
                isAxon = false,
                confirmEnabled = true,
                confirming = false,
                onConfirm = {},
                onSnooze = {},
                onDismiss = {},
                source = "Veille web",
                // Date absolue stable (format « JJ/MM HH:mm ») : une date du
                // jour même rendait le snapshot caduc chaque minuit.
                createdAt = "2026-01-14T08:00:00Z",
                preparedBilan = "Le fournisseur a baissé son tarif de 12 % cette semaine " +
                    "(Info A), et la date limite de l'offre est repoussée au 30 janvier (Info B). " +
                    "Sources citées : Info A, Info B.",
                arguments = emptyMap(),
            )
        }
    }

    @Test
    fun proposition_terminale_confirmable() {
        snapshotCard(dark = false) {
            ProposalCard(
                title = "Plan terminal — analyser_tableau",
                text = "Script relu ci-dessous avant exécution ; les sorties deviennent des fichiers de ton compte.",
                reason = null,
                status = "awaiting_confirmation",
                pending = true,
                confirmable = true,
                isAxon = false,
                confirmEnabled = true,
                confirming = false,
                onConfirm = {},
                onSnooze = {},
                onDismiss = {},
                source = "Axonys",
                // Relative à l'instant présent : « expire dans 55 min » stable,
                // jamais de bombe à retardement calendaire dans le snapshot.
                expiresAt = Instant.now().plus(Duration.ofMinutes(55)).toString(),
                preparedPlan = listOf(
                    "Mode : analyser_tableau",
                    "Entrées : notes.txt",
                    "Sorties attendues : sortie.txt",
                ),
                preparedScript = "data = open('notes.txt').read()\nopen('sortie.txt', 'w').write(data.upper())",
                preparedBilan = "Le tableau contient 12 lignes exploitables.",
                confirmLabel = "Exécuter le plan",
                arguments = emptyMap(),
            )
        }
    }

    @Test
    fun proposition_compacte_avec_deja_fait() {
        snapshotCard(dark = true) {
            ProposalCard(
                title = "Promesse détectée : devis à envoyer",
                text = null,
                reason = "Échéance de la promesse dépassée : vérifier si c’est fait.",
                status = "awaiting_confirmation",
                pending = true,
                confirmable = true,
                isAxon = false,
                confirmEnabled = true,
                confirming = false,
                onConfirm = {},
                onSnooze = {},
                onDismiss = {},
                onAlreadyDone = {},
                onEdit = {},
                compact = true,
                source = "Gmail",
                expiresAt = "2026-12-11T18:00:00+01:00",
                reversible = true,
                arguments = mapOf("attention_score" to 0.69),
            )
        }
    }

    @Test
    fun texte_partage_a_trier() {
        snapshotCard(dark = true) {
            SharedCaptureCard(
                capture = CaptureItem(
                    id = "capture-1",
                    kind = "note",
                    raw_text = "Bonjour, je t’envoie le devis demain. Peux-tu le relire ?",
                    status = "inbox"
                ),
                onAnalyze = {},
                onDiscard = {}
            )
        }
    }

    @Test
    fun proposition_terminee_reversible() {
        snapshotCard(dark = true) {
            ProposalCard(
                title = "Relire le contrat",
                text = null,
                reason = null,
                status = "completed",
                pending = false,
                confirmable = false,
                isAxon = false,
                confirmEnabled = false,
                confirming = false,
                onConfirm = {},
                onSnooze = {},
                onDismiss = {},
                resultSummary = "Clôturé hier.",
                source = "Suivi de promesse",
                createdAt = "2020-01-02T10:00:00Z",
                reversible = true,
                onUndo = {},
                arguments = emptyMap(),
            )
        }
    }

    @Test
    fun proposition_terminee_avec_retour_replie() {
        snapshotCard(dark = true) {
            ProposalCard(
                title = "Préparer la réunion de lundi",
                text = null,
                reason = null,
                status = "completed",
                pending = false,
                confirmable = false,
                isAxon = false,
                confirmEnabled = false,
                confirming = false,
                onConfirm = {},
                onSnooze = {},
                onDismiss = {},
                resultSummary = "Trois tâches ajoutées.",
                source = "Tâches Axonys",
                createdAt = "2020-01-02T10:00:00Z",
                reversible = true,
                onUndo = {},
                onFeedback = {},
                arguments = emptyMap(),
            )
        }
    }

    @Test
    fun proposition_filtree_par_triage() {
        snapshotCard(dark = false) {
            ProposalCard(
                title = "Suivi e-mail : relire le contrat",
                text = "Un brouillon de réponse est prêt.",
                reason = "Aucune réponse depuis 3 jours.",
                status = "rejected",
                pending = false,
                confirmable = false,
                isAxon = false,
                confirmEnabled = false,
                confirming = false,
                onConfirm = {},
                onSnooze = {},
                onDismiss = {},
                source = "Gmail",
                createdAt = "2020-01-02T10:00:00Z",
                arguments = mapOf(
                    "local_triage_decision" to "rejected",
                    "local_triage_score" to "0.3"
                ),
            )
        }
    }

    @Test
    fun proposition_refusee_non_reversible() {
        snapshotCard(dark = false) {
            ProposalCard(
                title = "Créer un événement agenda",
                text = null,
                reason = null,
                status = "completed",
                pending = false,
                confirmable = false,
                isAxon = false,
                confirmEnabled = false,
                confirming = false,
                onConfirm = {},
                onSnooze = {},
                onDismiss = {},
                resultSummary = "Événement créé dans Google Agenda.",
                source = "Google Calendar",
                createdAt = "2020-01-02T10:00:00Z",
                reversible = false,
                arguments = emptyMap(),
            )
        }
    }
}
