package com.axonys.ai

import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.foundation.rememberScrollState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.axonys.ai.ui.components.AxonConfirmForm
import com.axonys.ai.ui.components.AxonysEmptyState
import com.axonys.ai.ui.components.CalendarEventFormDialog
import com.axonys.ai.ui.components.calendarArgIso
import com.axonys.ai.ui.components.AxonysScreenTitle
import com.axonys.ai.ui.components.AxonysMenuButton
import com.axonys.ai.ui.components.ProposalCard
import com.axonys.ai.ui.components.WebDigestReaderDialog
import java.text.Normalizer

/** Normalisation insensible aux accents/casse (« tâche » = « tache »).
 *  Domiciliée ici depuis la suppression de l'écran Spotlight mort
 *  (Phase 9) : la recherche Décisions est sa seule consommatrice. */
internal fun spotlightFold(text: String): String =
    Normalizer.normalize(text.lowercase(), Normalizer.Form.NFD)
        .replace("\\p{Mn}+".toRegex(), "")

@OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class)
@Composable
fun DecisionsScreen(
    viewModel: MainViewModel,
    // Null en page du pager (S4 : navigation unique) ; fourni en overlay historique.
    onDismiss: (() -> Unit)? = null,
    onOpenPriorities: (String) -> Unit = {},
    onOpenChatProposal: (String) -> Unit = {},
    onAnalyzeCapture: (String) -> Unit = {}
) {
    var query by remember { mutableStateOf("") }
    var filter by remember { mutableStateOf("all") }
    var confirmDismissAll by remember { mutableStateOf(false) }
    var captureToDiscard by remember { mutableStateOf<CaptureItem?>(null) }
    var editingEmailProposal by remember { mutableStateOf<AgentProposalItem?>(null) }
    var editingCalendarProposal by remember { mutableStateOf<AgentProposalItem?>(null) }
    var readingDigest by remember { mutableStateOf<AgentProposalItem?>(null) }
    val normalized = spotlightFold(query.trim())
    androidx.compose.runtime.LaunchedEffect(Unit) {
        viewModel.refreshCaptureInbox()
        // Fraîcheur de la liste à l'ouverture (page comme overlay) : sans ce
        // rechargement, une carte créée en conversation n'apparaissait qu'après
        // redémarrage — constaté en recette téléphone réelle.
        viewModel.refreshAgentActivity(force = true)
    }
    
    // Propositions historiques et AXON partagent le même modèle : un seul
    // rendu, aucun composant dédié.
    val allProposals = remember(viewModel.agentProposals, viewModel.axonProposals) {
        viewModel.agentProposals + viewModel.axonProposals
    }
    val focusId = viewModel.focusedDecisionProposalId
    androidx.compose.runtime.DisposableEffect(focusId) {
        onDispose {
            if (focusId != null) viewModel.clearFocusedDecisionProposal(focusId)
        }
    }
    val decisions = allProposals.filter { proposal ->
        val matchesFilter = filter == "all" || proposal.status == filter
        val title = spotlightFold(proposalDisplayTitle(proposal.type, proposal.arguments))
        matchesFilter && (normalized.isBlank() || title.contains(normalized))
    }.let { filtered ->
        // Ouverture depuis une notification : la proposition exacte en tête.
        if (focusId == null) filtered else filtered.sortedByDescending { it.id == focusId }
    }
    val pendingCount = allProposals.count { it.status == "awaiting_confirmation" }
    // Doublons d'idées (même type + même titre normalisé) : badge « proposée
    // N fois » plutôt que N cartes identiques présentées comme neuves.
    val duplicateCounts = decisions
        .groupingBy { it.type to spotlightFold(proposalDisplayTitle(it.type, it.arguments)) }
        .eachCount()
    val captures = if (filter == "all" || filter == "awaiting_confirmation") {
        viewModel.captureInbox.filter {
            normalized.isBlank() || spotlightFold(it.raw_text).contains(normalized)
        }
    } else {
        emptyList()
    }

    Column(Modifier.fillMaxSize().padding(20.dp)) {
        // Bouton tiroir en haut à gauche, seul sur sa ligne (même place
        // sur toutes les pages, retour appareil 18/12) : le titre reste
        // aligné au bord gauche avec le contenu dessous.
        AxonysMenuButton(onClick = { viewModel.showSidebar = true })
        Spacer(modifier = Modifier.height(12.dp))
        Row(Modifier.fillMaxWidth()) {
            AxonysScreenTitle(
                title = "Décisions",
                subtitle = if (pendingCount > 0) {
                    "$pendingCount à décider · Historique de tes choix."
                } else {
                    "Historique des propositions et de tes choix."
                },
                modifier = Modifier.weight(1f)
            )
            onDismiss?.let { dismiss ->
                TextButton(onClick = dismiss) { Text("Fermer") }
            }
        }
        Spacer(Modifier.height(12.dp))
        // Phase 4 : proposer un silence d'après les retours répétés (une
        // carte consultative en Décider, jamais appliquée seule).
        if (allProposals.isNotEmpty()) {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                TextButton(onClick = { viewModel.suggestFeedbackRule() }) {
                    Text("Analyser mes retours")
                }
            }
        }
        // Recherche après la première décision (audit UI v14) : sur un écran
        // encore vierge, l'état vide suffit — pas de barre de recherche orpheline.
        if (allProposals.isNotEmpty() || captures.isNotEmpty() || query.isNotBlank()) {
            OutlinedTextField(
                value = query,
                onValueChange = { query = it.take(100) },
                modifier = Modifier.fillMaxWidth(),
                singleLine = true,
                label = { Text("Rechercher") },
                placeholder = { Text("titre, action…") }
            )
            Spacer(Modifier.height(8.dp))
            // Défilable horizontalement : à quatre libellés longs, la rangée
            // écrasait « Refusées » sur trois lignes au bord droit (capture appareil).
            Row(
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                modifier = Modifier.horizontalScroll(rememberScrollState())
            ) {
                listOf(
                    "all" to "Toutes",
                    "awaiting_confirmation" to "À décider",
                    "completed" to "Faites",
                    "rejected" to "Refusées"
                ).forEach { (value, label) ->
                    FilterChip(
                        selected = filter == value,
                        onClick = { filter = value },
                        label = { Text(label, maxLines = 1, softWrap = false) },
                        modifier = Modifier.heightIn(min = 48.dp)
                    )
                }
            }
        }
        val legacyPending = viewModel.agentProposals.count { it.status == "awaiting_confirmation" }
        val axonPending = viewModel.axonProposals.count { it.status == "awaiting_confirmation" }
        if (legacyPending > 0 && (filter == "all" || filter == "awaiting_confirmation")) {
            Spacer(Modifier.height(4.dp))
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                TextButton(onClick = { confirmDismissAll = true }) {
                    Text(
                        "Tout ignorer ($legacyPending)",
                        color = MaterialTheme.colorScheme.error,
                        style = MaterialTheme.typography.labelMedium
                    )
                }
            }
        }
        if (axonPending > 0 && (filter == "all" || filter == "awaiting_confirmation")) {
            Text(
                text = "$axonPending action(s) inventée(s) par l'agent attendent ta décision.",
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
        Spacer(Modifier.height(12.dp))
        // Erreur explicite plutôt qu'un vide silencieux (certification états) :
        // un échec de chargement ne doit jamais ressembler à « rien à décider ».
        if (allProposals.isEmpty() && captures.isEmpty() &&
            !viewModel.agentStatusMessage.isNullOrBlank()) {
            Text(
                viewModel.agentStatusMessage.toString(),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.error
            )
            TextButton(
                onClick = { viewModel.refreshAgentActivity(force = true) },
                modifier = Modifier.heightIn(min = 48.dp)
            ) { Text("Réessayer") }
        }
        if (decisions.isEmpty() && captures.isEmpty()) {
            AxonysEmptyState(
                title = "Aucune décision",
                subtitle = if (query.isBlank()) "Les propositions de l'agent apparaîtront ici." else "Aucun résultat pour cette recherche."
            )
        } else {
            LazyColumn(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                if (captures.isNotEmpty()) {
                    item(key = "shared-captures-heading") {
                        Text(
                            "Textes partagés à trier (${captures.size})",
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.SemiBold
                        )
                    }
                    items(captures, key = { "capture-${it.id}" }) { capture ->
                        SharedCaptureCard(
                            capture = capture,
                            onAnalyze = { onAnalyzeCapture(capture.raw_text) },
                            onDiscard = { captureToDiscard = capture }
                        )
                    }
                }
                items(decisions, key = { it.id }) { proposal ->
                    val isAxon = viewModel.axonProposals.any { it.id == proposal.id }
                    // Événement déjà relu côté serveur (prepare-event) : la
                    // confirmation dédiée agenda devient possible ici aussi,
                    // comme dans le chat — avant, « Modifier » calendrier
                    // était absent de Décisions (bouton mort par absence).
                    val calendarPrepared = proposal.type == "calendar_agenda_prep" &&
                        (proposal.arguments["prepared_event"] as? Map<*, *>)?.isNotEmpty() == true
                    ProposalCard(
                        title = proposalDisplayTitle(proposal.type, proposal.arguments),
                        text = proposal.arguments.proposalText("proposal_text")
                            ?: proposal.arguments.proposalText("summary"),
                        reason = proposal.arguments.proposalText("reason"),
                        status = proposal.status,
                        pending = proposal.status == "awaiting_confirmation",
                        // AXON détaille via le formulaire ; une proposition
                        // préparée (étapes/brouillon) se confirme directement,
                        // comme dans le chat. Sinon « Modifier » prépare.
                        confirmable = isAxon || proposal.hasPreparedContent() || calendarPrepared,
                        isAxon = isAxon,
                        confirmEnabled = true,
                        confirming = viewModel.confirmingActionProposalFor == proposal.id,
                        onConfirm = {
                            if (isAxon && proposal.hasPreparedArguments()) {
                                // Direct : le serveur confirme les arguments stockés.
                                viewModel.confirmAxonProposal(proposal.id, emptyMap())
                            } else if (isAxon) {
                                viewModel.openAxonConfirmForm(proposal)
                            } else if (calendarPrepared) {
                                // Même endpoint dédié que le chat (Palier 1).
                                viewModel.confirmCalendarEvent(proposal.id)
                            } else {
                                viewModel.performProposalAction(proposal.id, "confirm")
                            }
                        },
                        onEdit = if (proposal.type == "terminal_plan" ||
                            proposal.type == "identity_rename" ||
                            proposal.type == "identity_patch" ||
                            isConsultativeProposalType(proposal.type)) {
                            // Plan stocké immuable / lecture seule consultative :
                            // aucun formulaire (le schéma AXON d'un digest de
                            // veille n'existe pas — 404 du 13/12 soir).
                            null
                        } else if (proposal.type == "email_follow_up" && !isAxon) {
                            { editingEmailProposal = proposal }
                        } else if (proposal.type == "calendar_agenda_prep" && !isAxon) {
                            // Même formulaire que le chat : relue puis confirmable
                            // ici sans aller chercher la discussion.
                            { editingCalendarProposal = proposal }
                        } else if (!isAxon || proposal.hasPreparedArguments()) {
                            { viewModel.openAxonConfirmForm(proposal) }
                        } else null,
                        onSnooze = {
                            if (isAxon) viewModel.snoozeAxonProposal(proposal.id, 60)
                            else viewModel.snoozeAgentProposal(proposal.id, 60)
                        },
                        onDismiss = {
                            if (isAxon) viewModel.dismissAxonProposal(proposal.id)
                            else viewModel.dismissAgentProposal(proposal.id)
                        },
                        onAlreadyDone = if (!isAxon) {
                            { viewModel.performProposalAction(proposal.id, "already_done") }
                        } else null,
                        resultSummary = proposal.result_summary,
                        resultTaskId = proposal.arguments.proposalText("result_task_id"),
                        onOpenPriorities = onOpenPriorities,
                        source = proposalSourceLabel(proposal.type, proposal.arguments),
                        createdAt = proposal.created_at,
                        expiresAt = proposal.expires_at,
                        reversible = proposal.reversible,
                        triageNote = viewModel.proposalTriageNote(proposal),
                        preparedPlan = if (proposal.type == "terminal_plan") {
                            proposal.terminalPlanLines()
                        } else proposal.prepared_steps,
                        preparedDraft = proposal.arguments.proposalText("draft_preview"),
                        preparedScript = proposal.terminalScriptPreview(),
                        preparedBilan = proposalBilanText(proposal.arguments),
                        preparedOutput = proposal.terminalOutputText(),
                        feedbackRecorded = proposal.id in viewModel.proposalFeedbackRecorded,
                        feedbackPending = viewModel.proposalFeedbackPending == proposal.id,
                        onFeedback = { label ->
                            if (isAxon) viewModel.feedbackAxonProposal(proposal.id, label)
                            else viewModel.sendProposalFeedback(proposal.id, label)
                        },
                        onMuteType = if (proposal.type in MUTABLE_PROPOSAL_TYPE_KEYS) {
                            { viewModel.applyFeedbackRule(proposal.type, "mute") }
                        } else null,
                        onUndo = if (!isAxon && proposalCanUndo(proposal.type, proposal.status,
                                proposal.reversible)) {
                            { viewModel.undoAgentProposal(proposal.id) }
                        } else null,
                        confirmLabel = proposalConfirmLabel(
                            proposal.type,
                            isAxon,
                            proposal.prepared_steps.isNotEmpty(),
                            !proposal.arguments.proposalText("draft_preview").isNullOrBlank(),
                            proposal.hasPreparedArguments()
                        ),
                        onRegenerate = if (!isAxon && proposal.status == "awaiting_confirmation" &&
                            proposal.type == "task_breakdown" &&
                            proposal.prepared_steps.isNotEmpty()) {
                            { viewModel.regenerateStepsForProposal(proposal.id) }
                        } else null,
                        regenerating = viewModel.generatingTaskStepsFor == proposal.id,
                        arguments = proposal.arguments,
                        duplicateCount = duplicateCounts[
                            proposal.type to spotlightFold(proposalDisplayTitle(proposal.type, proposal.arguments))
                        ]?.takeIf { it > 1 },
                        footer = if (!isAxon && proposal.status == "awaiting_confirmation" && !proposal.hasPreparedContent() && !calendarPrepared) {
                            {
                                // Types confirmables côté contrat : le renvoi vers
                                // la discussion est exact. Types consultatifs
                                // (veille, suggestion, replan…) : aucune
                                // confirmation n'existe nulle part — le dire
                                // honnêtement au lieu de promettre un renvoi.
                                val consultative = isConsultativeProposalType(proposal.type)
                                Text(
                                    if (consultative) {
                                        "Proposition consultative : aucune confirmation requise."
                                    } else {
                                        "Cette proposition se confirme depuis la discussion."
                                    },
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                                // Résultat de veille lisible ici (13/12 soir) :
                                // le rapport complet s'ouvre sans détour, comme
                                // dans Suivis et dans la discussion.
                                if (proposal.type == "web_digest" &&
                                    !proposal.arguments.proposalText("body").isNullOrBlank()) {
                                    TextButton(
                                        onClick = { readingDigest = proposal },
                                        modifier = Modifier.height(48.dp),
                                    ) {
                                        Text("Consulter le rapport complet")
                                    }
                                }
                                TextButton(
                                    onClick = { onOpenChatProposal(proposal.id) },
                                    modifier = Modifier.height(48.dp),
                                ) {
                                    Text("Voir dans la discussion")
                                }
                            }
                        } else null,
                    )
                }
            }
        }
    }

    if (confirmDismissAll) {
        AlertDialog(
            onDismissRequest = { confirmDismissAll = false },
            title = { Text("Tout ignorer ?") },
            text = {
                Text("Toutes les propositions en attente seront ignorées. " +
                    "Cette action ne déclenche aucun effet externe.")
            },
            confirmButton = {
                Button(onClick = {
                    confirmDismissAll = false
                    viewModel.dismissAllAgentProposals()
                }) { Text("Tout ignorer") }
            },
            dismissButton = {
                TextButton(onClick = { confirmDismissAll = false }) { Text("Annuler") }
            }
        )
    }

    captureToDiscard?.let { capture ->
        AlertDialog(
            onDismissRequest = { captureToDiscard = null },
            title = { Text("Ignorer ce texte partagé ?") },
            text = { Text("Il sera retiré de la boîte à trier. Cette action ne l’enverra à personne.") },
            confirmButton = {
                Button(onClick = {
                    viewModel.discardCaptureItem(capture.id)
                    captureToDiscard = null
                }) { Text("Ignorer") }
            },
            dismissButton = {
                TextButton(onClick = { captureToDiscard = null }) { Text("Annuler") }
            }
        )
    }
    editingEmailProposal?.let { proposal ->
        com.axonys.ai.ui.components.EmailDraftEditDialog(
            initialText = proposal.arguments.proposalText("draft_preview").orEmpty(),
            onDismiss = { editingEmailProposal = null },
            onSave = { text ->
                viewModel.performProposalAction(
                    proposal.id, "edit", mapOf("draft_preview" to text))
                editingEmailProposal = null
            }
        )
    }
    editingCalendarProposal?.let { proposal ->
        val rescheduleId = proposal.arguments.proposalText("event_id")?.takeIf { it.isNotBlank() }
        CalendarEventFormDialog(
            initialSummary = proposal.arguments.proposalText("task_title")
                ?: proposal.arguments.proposalText("event_title")
                ?: proposal.arguments.proposalText("subject")
                ?: calendarArgIso(proposal.arguments, "summary")
                ?: proposalDisplayTitle(proposal.type, proposal.arguments),
            initialStartIso = calendarArgIso(
                proposal.arguments, "start", "start_time", "starts_at"),
            initialEndIso = calendarArgIso(
                proposal.arguments, "end", "end_time", "ends_at"),
            rescheduleEventId = rescheduleId,
            onDismiss = { editingCalendarProposal = null },
            onConfirm = { summary, startIso, endIso, _ ->
                // Relecture serveur (prepare-event) puis confirmation dédiée
                // sur la carte, comme dans le chat. Aucune écriture directe.
                viewModel.prepareCalendarEvent(
                    proposal.id, summary, startIso, endIso, "", rescheduleId)
                editingCalendarProposal = null
            }
        )
    }
    readingDigest?.let { proposal ->
        WebDigestReaderDialog(
            title = proposalDisplayTitle(proposal.type, proposal.arguments),
            body = proposal.arguments.proposalText("body").orEmpty(),
            sourceUrls = proposal.arguments.proposalList("urls"),
            onDismiss = { readingDigest = null }
        )
    }
    AxonProposalConfirmDialog(viewModel)
}

@Composable
internal fun SharedCaptureCard(
    capture: CaptureItem,
    onAnalyze: () -> Unit,
    onDiscard: () -> Unit
) {
    Card(Modifier.fillMaxWidth()) {
        Column(
            Modifier.fillMaxWidth().padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Text(
                "Partage Android · texte uniquement",
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Text(capture.raw_text, style = MaterialTheme.typography.bodyMedium)
            Text(
                "Aucune analyse ni aucun e-mail ou service externe n’est modifié automatiquement.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Button(
                    onClick = onAnalyze,
                    modifier = Modifier.weight(1f).heightIn(min = 48.dp)
                ) {
                    Text("Préparer l’analyse")
                }
                TextButton(
                    onClick = onDiscard,
                    modifier = Modifier.heightIn(min = 48.dp)
                ) {
                    Text("Ignorer")
                }
            }
        }
    }
}

@Composable
internal fun AxonProposalConfirmDialog(viewModel: MainViewModel) {
    viewModel.axonConfirmState?.let { state ->
        AlertDialog(
            onDismissRequest = { viewModel.closeAxonConfirmForm() },
            title = { Text(state.uiSchema.title, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold) },
            text = {
                // Pas de verticalScroll ici : AxonConfirmForm défile déjà en
                // interne (Surface -> Column.verticalScroll). Un second scroll
                // vertical imbriqué recevrait une hauteur infinie et planterait.
                Column(Modifier
                    .fillMaxWidth()
                    .padding(16.dp)
                ) {
                    if (state.uiSchema.description.isNotBlank()) {
                        Text(state.uiSchema.description, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        Spacer(Modifier.height(16.dp))
                    }
                    AxonConfirmForm(
                        uiSchema = state.uiSchema,
                        initialArguments = state.proposal.arguments,
                        onConfirm = { arguments ->
                            viewModel.confirmAxonProposal(state.proposal.id, arguments)
                        },
                        onDismiss = { viewModel.closeAxonConfirmForm() },
                        isLoading = viewModel.confirmingActionProposalFor == state.proposal.id
                    )
                }
            },
            confirmButton = { },
            dismissButton = { TextButton(onClick = { viewModel.closeAxonConfirmForm() }) { Text("Fermer") } }
        )
    }
}
