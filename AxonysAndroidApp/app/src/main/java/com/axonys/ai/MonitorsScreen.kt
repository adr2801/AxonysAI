package com.axonys.ai

import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import com.axonys.ai.ui.components.AxonysCaption
import com.axonys.ai.ui.components.AxonysCard
import com.axonys.ai.ui.components.AxonysDangerTextButton
import com.axonys.ai.ui.components.AxonysDialog
import com.axonys.ai.ui.components.AxonysEmptyState
import com.axonys.ai.ui.components.AxonysOutlinedButton
import com.axonys.ai.ui.components.AxonysPrimaryButton
import com.axonys.ai.ui.components.AxonysSpacing
import com.axonys.ai.ui.components.AxonysStatusChip
import com.axonys.ai.ui.components.AxonysTone

private fun monitorStatusLabel(status: String): String = when (status) {
    "active" -> "Actif"
    "paused" -> "En pause"
    else -> status
}

private fun monitorFilterLabel(item: MonitorItem): String {
    val spec = item.spec
    return when (item.kind) {
        "drive" -> if (spec.name_contains.isNullOrBlank()) "Tous les changements" else "Nom : ${spec.name_contains}"
        "web" -> if (spec.topic.isNotBlank()) "Sujet : ${spec.topic}" else spec.urls.take(2).joinToString(" · ")
        "feed" -> spec.feed_url ?: "—"
        else -> listOf(
            spec.from_contains?.takeIf { it.isNotBlank() }?.let { "De : $it" },
            spec.subject_contains?.takeIf { it.isNotBlank() }?.let { "Objet : $it" }
        ).filterNotNull().joinToString(" · ").ifBlank { "—" }
    }
}

private fun monitorKindLabel(kind: String): String = when (kind) {
    "drive" -> "Drive"
    "web" -> "Web"
    "feed" -> "Flux"
    else -> "Gmail"
}

/** Refonte — section Moniteurs du Suivis : 100 % système, sans ViewModel
 *  dans les lignes (captures Paparazzi directes). */
@Composable
fun MonitorsSection(viewModel: MainViewModel, onOpenChatProposal: (String) -> Unit = {}) {
    var showCreate by remember { mutableStateOf(false) }
    var pendingDelete by remember { mutableStateOf<MonitorItem?>(null) }
    var historyFor by remember { mutableStateOf<MonitorItem?>(null) }

    LaunchedEffect(Unit) { viewModel.loadMonitors(); viewModel.refreshFollowRuns() }

    historyFor?.let { target ->
        LaunchedEffect(target.id) { viewModel.loadFollowHistory("monitor", target.id) }
        val historyKey = "monitor:${target.id}"
        FollowRunHistoryDialog(
            title = "Passages — ${monitorFilterLabel(target)}",
            runs = if (viewModel.followHistoryKey == historyKey) {
                viewModel.followHistoryRuns
            } else viewModel.followHistory("monitor", target.id),
            loading = viewModel.followHistoryKey == historyKey && viewModel.followHistoryLoading,
            error = if (viewModel.followHistoryKey == historyKey) viewModel.followHistoryError else null,
            onRetry = { viewModel.loadFollowHistory("monitor", target.id) },
            onLaunchNow = { viewModel.runFollowNow("monitor", target.id) },
            onDismiss = { historyFor = null }
        )
    }

    if (pendingDelete != null) AxonysDialog(
        title = "Supprimer ce moniteur ?",
        message = "La surveillance s'arrête. Les propositions déjà reçues restent dans le chat.",
        confirmLabel = "Supprimer",
        onConfirm = {
            viewModel.deleteMonitor(pendingDelete?.id ?: "")
            pendingDelete = null
        },
        dismissLabel = "Garder",
        onDismiss = { pendingDelete = null },
        danger = true
    )

    Column(
        modifier = Modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(AxonysSpacing.sm)
    ) {
        // Message de retour ViewModel (succès, erreur)
        viewModel.monitorMessage?.let { msg ->
            AxonysCaption(text = msg)
            Spacer(modifier = Modifier.height(AxonysSpacing.xs))
        }

        when {
            viewModel.monitorsLoading && viewModel.monitors.isEmpty() -> {
                Box(
                    modifier = Modifier.fillMaxWidth().padding(AxonysSpacing.xl),
                    contentAlignment = Alignment.Center
                ) { CircularProgressIndicator() }
            }
            viewModel.monitors.isEmpty() && !showCreate -> {
                AxonysEmptyState(
                    title = "Aucun moniteur",
                    subtitle = "Surveille un expéditeur, un dossier Drive, un sujet web.",
                    actionLabel = "Nouveau moniteur",
                    onAction = { showCreate = true }
                )
            }
            else -> {
                viewModel.monitors.forEach { item ->
                    key(item.id) {
                        LaunchedEffect(item.id) { viewModel.ensureLastFollowRun("monitor", item.id) }
                        MonitorRow(
                            item = item,
                            busy = viewModel.monitorPendingId == item.id,
                            onResume = { viewModel.setMonitorStatus(item.id, "active") },
                            onPause = { viewModel.setMonitorStatus(item.id, "paused") },
                            onDelete = { pendingDelete = item },
                            lastRun = viewModel.lastFollowRun("monitor", item.id),
                            runBusy = viewModel.followRunPendingRef == item.id,
                            onRunNow = { viewModel.runFollowNow("monitor", item.id) },
                            onHistory = { historyFor = item },
                            bilanEnabled = viewModel.followBilanEnabled,
                            consecutiveErrors = viewModel.consecutiveFollowErrors("monitor", item.id),
                            onOpenProposal = onOpenChatProposal
                        )
                    }
                }
            }
        }

        // Bouton ou formulaire toujours accessible en bas
        Spacer(modifier = Modifier.height(AxonysSpacing.xs))
        if (showCreate) {
            MonitorCreateForm(
                busy = viewModel.monitorPendingId == "create",
                onCancel = { showCreate = false },
                onCreate = { kind, from, subject, name, interval, urls, topic, question, feedUrl ->
                    viewModel.createMonitor(kind, from, subject, name, interval, urls, topic, question, feedUrl)
                    showCreate = false
                }
            )
        } else {
            AxonysPrimaryButton(
                text = "Nouveau moniteur",
                onClick = { showCreate = true },
                modifier = Modifier.fillMaxWidth()
            )
        }
    }
}

/** Libellé + ton d'un statut de passage de suivi (journal unifié 083). */
fun followRunStatusLabel(status: String, bilanReason: String? = null): String = when {
    status == "new" -> "Nouveau"
    status == "error" -> "Erreur"
    // État distinct du brief mesurable : sources inchangées = aucun appel modèle.
    bilanReason == "UNCHANGED" -> "Inchangé"
    else -> "Rien de nouveau"
}

/** Compteurs mesurables d'un passage, ou null s'il n'y a rien à compter. */
fun followCountersLabel(run: FollowRunItem): String? {
    val parts = mutableListOf<String>()
    if (run.seen_count > 0) parts += "${run.seen_count} vu(s)"
    if (run.new_count > 0) parts += "${run.new_count} nouveau(x)"
    if (!run.proposal_id.isNullOrBlank()) parts += "1 proposition créée"
    return parts.takeIf { it.isNotEmpty() }?.joinToString(" · ")
}

/** Bilan avec ses URLs en liens cliquables (sources citées, brief mesurable). */
@Composable
private fun linkedBilanText(bilan: String) {
    val linkColor = MaterialTheme.colorScheme.primary
    val annotated = remember(bilan, linkColor) {
        androidx.compose.ui.text.buildAnnotatedString {
            var cursor = 0
            val urlPattern = Regex("https?://[^\\s)\\]]+")
            urlPattern.findAll(bilan).forEach { match ->
                append(bilan.substring(cursor, match.range.first))
                pushLink(androidx.compose.ui.text.LinkAnnotation.Url(match.value))
                withStyle(
                    androidx.compose.ui.text.SpanStyle(
                        color = linkColor,
                        textDecoration = androidx.compose.ui.text.style.TextDecoration.Underline
                    )
                ) { append(match.value) }
                pop()
                cursor = match.range.last + 1
            }
            append(bilan.substring(cursor))
        }
    }
    Text(annotated, style = MaterialTheme.typography.bodySmall)
}

/** Coût et durée secondaires d'un bilan (jamais en titre). */
fun followBilanMetaLabel(run: FollowRunItem): String? {
    val parts = mutableListOf<String>()
    run.bilan_model?.takeIf { it.isNotBlank() }?.let { parts += it }
    run.bilan_duration_ms?.takeIf { it > 0 }?.let { parts += "${it / 1000} s" }
    run.bilan_cost_usd?.takeIf { it > 0 }?.let { parts += "%.4f $".format(it) }
    return parts.takeIf { it.isNotEmpty() }?.joinToString(" · ")
}

fun followRunStatusTone(status: String): AxonysTone = when (status) {
    "new" -> AxonysTone.Success
    "error" -> AxonysTone.Error
    else -> AxonysTone.Neutral
}

/**
 * Ligne « dernier passage » d'une carte de suivi : résultat consultable
 * (statut explicite, résumé, heure relative) au lieu de la seule
 * configuration — « rien de nouveau » est un résultat rassurant explicite.
 */
@Composable
fun FollowRunLine(
    lastRun: FollowRunItem?,
    running: Boolean,
    onRunNow: () -> Unit,
    onHistory: () -> Unit,
    bilanEnabled: Boolean? = null,
    consecutiveErrors: Int = 0,
    onOpenProposal: ((String) -> Unit)? = null
) {
    Column(verticalArrangement = Arrangement.spacedBy(AxonysSpacing.xs)) {
        if (lastRun != null) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                AxonysStatusChip(
                    text = followRunStatusLabel(lastRun.status, lastRun.bilan_fallback_reason),
                    tone = followRunStatusTone(lastRun.status)
                )
                Spacer(modifier = Modifier.width(AxonysSpacing.xs))
                followCountersLabel(lastRun)?.let { counters ->
                    Text(
                        counters,
                        style = MaterialTheme.typography.bodySmall,
                        modifier = Modifier.weight(1f)
                    )
                }
            }
            // Compte rendu complet sur la carte (brief mesurable) : jamais le
            // résumé tronqué seul quand un bilan existe.
            val bilan = lastRun.bilan_text?.takeIf { it.isNotBlank() }
            if (bilan != null) {
                linkedBilanText(bilan)
                followBilanMetaLabel(lastRun)?.let { meta ->
                    AxonysCaption(text = "Bilan IA · $meta")
                }
            } else {
                // Jamais un vide : raison humaine persistée, sinon résumé relu.
                val reasonLabel = bilanAbsenceReasonLabel(lastRun.bilan_fallback_reason)
                if (reasonLabel != null) {
                    Text(reasonLabel, style = MaterialTheme.typography.bodySmall,
                        fontWeight = FontWeight.Medium)
                } else if (lastRun.summary.isBlank()) {
                    Text("Pas de bilan pour ce passage.",
                        style = MaterialTheme.typography.bodySmall,
                        fontWeight = FontWeight.Medium)
                } else if (lastRun.summary.isNotBlank()) {
                    Text(
                        lastRun.summary,
                        style = MaterialTheme.typography.bodySmall,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                if (lastRun.status == "error" && !lastRun.error_code.isNullOrBlank()) {
                    AxonysCaption(text = "Erreur : ${lastRun.error_code}")
                }
            }
            if (consecutiveErrors >= 2) {
                AxonysCaption(text = "Attention : erreurs répétées sur les derniers passages.")
            }
            AxonysCaption(
                text = "Dernier passage : ${TaskDeadlineCodec.relativeLabel(lastRun.finished_at)}"
            )
        } else {
            // Sixième état explicite (brief) : jamais passé n'est pas un vide.
            Row(verticalAlignment = Alignment.CenterVertically) {
                AxonysStatusChip(text = "Jamais passé", tone = AxonysTone.Warning)
                Spacer(modifier = Modifier.width(AxonysSpacing.xs))
                Text(
                    "Aucun passage pour l'instant — lance le premier pour voir le résultat ici.",
                    style = MaterialTheme.typography.bodySmall,
                    modifier = Modifier.weight(1f)
                )
            }
        }
        if (bilanEnabled == false) {
            AxonysCaption(text = "Bilan IA désactivé : résumés extractifs seulement.")
        }
        Row(horizontalArrangement = Arrangement.spacedBy(AxonysSpacing.sm)) {
            AxonysOutlinedButton(
                text = if (running) "Lancement…" else "Lancer maintenant",
                onClick = onRunNow,
                enabled = !running,
                modifier = Modifier.heightIn(min = 48.dp)
            )
            TextButton(
                onClick = onHistory,
                enabled = lastRun != null,
                modifier = Modifier.heightIn(min = 48.dp)
            ) { Text("Historique") }
            val proposalId = lastRun?.proposal_id
            if (onOpenProposal != null && !proposalId.isNullOrBlank()) {
                TextButton(
                    onClick = { onOpenProposal(proposalId) },
                    modifier = Modifier.heightIn(min = 48.dp)
                ) { Text("Voir la proposition") }
            }
        }
    }
}

/**
 * Historique des 20 derniers passages d'un suivi (filtre serveur), du plus
 * récent au plus ancien. Le compte rendu entier d'abord — jamais le résumé
 * tronqué devant — puis le résumé extractif étiqueté comme preuve.
 */
@Composable
fun FollowRunHistoryDialog(
    title: String,
    runs: List<FollowRunItem>,
    onDismiss: () -> Unit,
    loading: Boolean = false,
    error: String? = null,
    onRetry: (() -> Unit)? = null,
    onLaunchNow: (() -> Unit)? = null
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = {
            Column(
                modifier = Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(AxonysSpacing.sm)
            ) {
                when {
                    loading -> Row(verticalAlignment = Alignment.CenterVertically) {
                        CircularProgressIndicator(modifier = Modifier.heightIn(min = 24.dp))
                        Spacer(modifier = Modifier.width(AxonysSpacing.xs))
                        Text("Chargement de l'historique…", style = MaterialTheme.typography.bodySmall)
                    }
                    error != null && runs.isEmpty() -> {
                        Text(error, style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.error)
                        if (onRetry != null) {
                            TextButton(onClick = onRetry, modifier = Modifier.heightIn(min = 48.dp)) {
                                Text("Réessayer")
                            }
                        }
                    }
                    runs.isEmpty() -> {
                        Text(
                            "Aucun passage enregistré pour ce suivi : il n'a jamais été lancé, " +
                                "ou le journal n'a pas encore été alimenté.",
                            style = MaterialTheme.typography.bodySmall
                        )
                        if (onLaunchNow != null) {
                            TextButton(onClick = onLaunchNow, modifier = Modifier.heightIn(min = 48.dp)) {
                                Text("Lancer maintenant")
                            }
                        }
                    }
                    else -> runs.forEach { run ->
                        Column(verticalArrangement = Arrangement.spacedBy(AxonysSpacing.xs)) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                AxonysStatusChip(
                                    text = followRunStatusLabel(run.status, run.bilan_fallback_reason),
                                    tone = followRunStatusTone(run.status)
                                )
                                Spacer(modifier = Modifier.width(AxonysSpacing.xs))
                                followCountersLabel(run)?.let { counters ->
                                    Text(counters, style = MaterialTheme.typography.bodySmall,
                                        fontWeight = FontWeight.Medium)
                                }
                            }
                            val bilan = run.bilan_text?.takeIf { it.isNotBlank() }
                            if (bilan != null) {
                                linkedBilanText(bilan)
                                followBilanMetaLabel(run)?.let { meta ->
                                    AxonysCaption(text = "Bilan IA · $meta")
                                }
                                if (run.summary.isNotBlank()) {
                                    AxonysCaption(text = "Résumé extractif")
                                    Text(
                                        run.summary,
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                            } else {
                                bilanAbsenceReasonLabel(run.bilan_fallback_reason)?.let { reason ->
                                    Text(reason, style = MaterialTheme.typography.bodySmall,
                                        fontWeight = FontWeight.Medium)
                                }
                                if (run.summary.isNotBlank()) {
                                    Text(run.summary, style = MaterialTheme.typography.bodySmall)
                                }
                                if (run.status == "error") {
                                    AxonysCaption(
                                        text = "Erreur" +
                                            (run.error_code?.takeIf { it.isNotBlank() }
                                                ?.let { " : $it" } ?: "") + "."
                                    )
                                    if (onLaunchNow != null) {
                                        TextButton(onClick = onLaunchNow,
                                            modifier = Modifier.heightIn(min = 48.dp)) {
                                            Text("Réessayer")
                                        }
                                    }
                                }
                            }
                            AxonysCaption(
                                text = TaskDeadlineCodec.display(run.finished_at ?: run.started_at ?: "")
                            )
                        }
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss, modifier = Modifier.heightIn(min = 48.dp)) {
                Text("Fermer")
            }
        }
    )
}

/** Ligne moniteur pure : pastille système, actions bornées. */
@Composable
fun MonitorRow(
    item: MonitorItem,
    busy: Boolean,
    onResume: () -> Unit,
    onPause: () -> Unit,
    onDelete: () -> Unit,
    lastRun: FollowRunItem? = null,
    runBusy: Boolean = false,
    onRunNow: () -> Unit = {},
    onHistory: () -> Unit = {},
    bilanEnabled: Boolean? = null,
    consecutiveErrors: Int = 0,
    onOpenProposal: ((String) -> Unit)? = null
) {
    val paused = item.status == "paused"
    AxonysCard {
        Column(verticalArrangement = Arrangement.spacedBy(AxonysSpacing.xs)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    monitorKindLabel(item.kind),
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.SemiBold,
                    modifier = Modifier.weight(1f)
                )
                AxonysStatusChip(
                    text = monitorStatusLabel(item.status),
                    tone = if (paused) AxonysTone.Neutral else AxonysTone.Info
                )
            }
            Text(monitorFilterLabel(item), style = MaterialTheme.typography.bodySmall)
            AxonysCaption(text = "Tous les ${item.spec.interval_minutes} min.")
            FollowRunLine(
                lastRun = lastRun,
                running = runBusy,
                onRunNow = onRunNow,
                onHistory = onHistory,
                bilanEnabled = bilanEnabled,
                consecutiveErrors = consecutiveErrors,
                onOpenProposal = onOpenProposal
            )
            Row(horizontalArrangement = Arrangement.spacedBy(AxonysSpacing.sm)) {
                if (paused) {
                    AxonysOutlinedButton(text = "Reprendre", onClick = onResume, enabled = !busy)
                } else {
                    AxonysOutlinedButton(text = "Pause", onClick = onPause, enabled = !busy)
                }
                AxonysDangerTextButton(text = "Supprimer", onClick = onDelete, enabled = !busy)
            }
        }
    }
}

@Composable
fun MonitorCreateForm(
    busy: Boolean,
    onCancel: () -> Unit,
    onCreate: (String, String, String, String, Int, List<String>, String, String, String?) -> Unit
) {
    var kind by remember { mutableStateOf("gmail") }
    var from by remember { mutableStateOf("") }
    var subject by remember { mutableStateOf("") }
    var name by remember { mutableStateOf("") }
    var topic by remember { mutableStateOf("") }
    var urlText by remember { mutableStateOf("") }
    var question by remember { mutableStateOf("") }
    var feedUrl by remember { mutableStateOf("") }
    var intervalText by remember { mutableStateOf("120") }
    var formError by remember { mutableStateOf<String?>(null) }

    AxonysCard {
        Column(verticalArrangement = Arrangement.spacedBy(AxonysSpacing.sm)) {
            Text("Nouveau moniteur (actif aussitôt créé)", fontWeight = FontWeight.SemiBold)
            Row(horizontalArrangement = Arrangement.spacedBy(AxonysSpacing.sm)) {
                listOf("gmail" to "Gmail", "drive" to "Drive", "web" to "Web", "feed" to "Flux").forEach { (value, label) ->
                    FilterChip(selected = kind == value, onClick = { kind = value }, label = { Text(label) })
                }
            }
            if (kind == "gmail") {
                OutlinedTextField(value = from, onValueChange = { from = it }, label = { Text("Expéditeur contient (2 signes min)") }, modifier = Modifier.fillMaxWidth(), singleLine = true)
                OutlinedTextField(value = subject, onValueChange = { subject = it }, label = { Text("Objet contient (ou expéditeur)") }, modifier = Modifier.fillMaxWidth(), singleLine = true)
            } else if (kind == "drive") {
                OutlinedTextField(value = name, onValueChange = { name = it }, label = { Text("Nom de fichier contient (vide = tout)") }, modifier = Modifier.fillMaxWidth(), singleLine = true)
            } else if (kind == "web") {
                OutlinedTextField(value = topic, onValueChange = { topic = it }, label = { Text("Sujet (sans site connu)") }, modifier = Modifier.fillMaxWidth(), singleLine = true)
                OutlinedTextField(value = urlText, onValueChange = { urlText = it }, label = { Text("Liens https, un par ligne (2 min sans sujet)") }, modifier = Modifier.fillMaxWidth())
                OutlinedTextField(value = question, onValueChange = { question = it.take(200) }, label = { Text("Question (optionnel)") }, modifier = Modifier.fillMaxWidth(), singleLine = true)
            } else {
                OutlinedTextField(value = feedUrl, onValueChange = { feedUrl = it }, label = { Text("URL du flux RSS/Atom (https)") }, modifier = Modifier.fillMaxWidth(), singleLine = true)
            }
            OutlinedTextField(
                value = intervalText, onValueChange = { intervalText = it.filter(Char::isDigit).take(4) },
                label = { Text("Intervalle (30–1440 min)") }, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                modifier = Modifier.width(180.dp), singleLine = true
            )
            formError?.let { Text(it, color = MaterialTheme.colorScheme.error) }
            Row(horizontalArrangement = Arrangement.spacedBy(AxonysSpacing.sm)) {
                AxonysPrimaryButton(
                    text = "Créer et activer",
                    onClick = {
                        val urls = urlText.split("\n").map { it.trim() }.filter { it.isNotEmpty() }
                        val interval = intervalText.toIntOrNull()
                        formError = when {
                            kind == "gmail" && from.isBlank() && subject.isBlank() -> "Expéditeur ou objet requis."
                            kind == "web" && urls.size < 2 && topic.isBlank() -> "Sujet ou 2 liens requis."
                            kind == "web" && urls.any { !it.lowercase().startsWith("https://") } -> "Liens https uniquement."
                            kind == "feed" && !feedUrl.trim().lowercase().startsWith("https://") -> "URL de flux https requise."
                            interval == null || interval !in 30..1440 -> "Intervalle 30–1440."
                            else -> null
                        }
                        if (formError == null) onCreate(
                            kind, from.trim(), subject.trim(), name.trim(), interval ?: 120,
                            urls, topic.trim(), question.trim(),
                            feedUrl.trim().takeIf { it.isNotBlank() }
                        )
                    },
                    enabled = !busy
                )
                TextButton(onClick = onCancel) { Text("Annuler") }
            }
        }
    }
}

private fun skillStatusLabel(skill: UserSkill): String = when (skill.status) {
    "active" -> "Active"
    "paused" -> "En pause"
    "draft" -> if (skill.dry_run) "Brouillon (à simuler)" else "Brouillon"
    "disabled" -> "Désactivée"
    else -> skill.status
}

/**
 * Routines (skills) : liste réelle branchée sur les actions ViewModel
 * existantes (création par description avec simulation automatique,
 * simulation à la demande, activation/pause). Avant, le tiroir
 * « Routines actives » menait aux Réglages sans aucune liste visible.
 */
@Composable
fun SkillsSection(viewModel: MainViewModel, onOpenChatProposal: (String) -> Unit = {}) {
    var showCreate by remember { mutableStateOf(false) }
    var description by remember { mutableStateOf("") }
    var historyFor by remember { mutableStateOf<UserSkill?>(null) }
    LaunchedEffect(Unit) { viewModel.refreshUserSkills(); viewModel.refreshFollowRuns() }
    historyFor?.let { target ->
        LaunchedEffect(target.id) { viewModel.loadFollowHistory("skill", target.id) }
        val historyKey = "skill:${target.id}"
        FollowRunHistoryDialog(
            title = "Passages — ${target.name}",
            runs = if (viewModel.followHistoryKey == historyKey) {
                viewModel.followHistoryRuns
            } else viewModel.followHistory("skill", target.id),
            loading = viewModel.followHistoryKey == historyKey && viewModel.followHistoryLoading,
            error = if (viewModel.followHistoryKey == historyKey) viewModel.followHistoryError else null,
            onRetry = { viewModel.loadFollowHistory("skill", target.id) },
            onLaunchNow = { viewModel.runFollowNow("skill", target.id) },
            onDismiss = { historyFor = null }
        )
    }
    Column(verticalArrangement = Arrangement.spacedBy(AxonysSpacing.sm)) {
        Text(
            "Tes routines travaillent en arrière-plan et préparent des propositions à relire — aucune action externe sans ta confirmation.",
            style = MaterialTheme.typography.bodySmall
        )
        viewModel.skillDryRunPreview?.let { preview ->
            AxonysCard {
                Text("Aperçu de simulation : $preview", style = MaterialTheme.typography.bodySmall)
            }
        }
        if (viewModel.userSkills.isEmpty()) {
            // Phase 9 (§12) : même état vide que les deux segments sœurs
            // (Moniteurs, Veilles), dans une boîte bornée (section, pas
            // plein écran) avec son action de création.
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(280.dp)
            ) {
                AxonysEmptyState(
                    title = "Aucune routine",
                    subtitle = "Tes routines travaillent en arrière-plan et préparent des propositions à relire.",
                    actionLabel = "Nouvelle routine",
                    onAction = { showCreate = true }
                )
            }
        }
        viewModel.userSkills.forEach { skill ->
            LaunchedEffect(skill.id) { viewModel.ensureLastFollowRun("skill", skill.id) }
            val busy = viewModel.skillPendingId == skill.id
            AxonysCard {
                Column(verticalArrangement = Arrangement.spacedBy(AxonysSpacing.xs)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(
                            skill.name,
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.SemiBold,
                            modifier = Modifier.weight(1f)
                        )
                        AxonysStatusChip(
                            text = skillStatusLabel(skill),
                            tone = if (skill.status == "active") AxonysTone.Info else AxonysTone.Neutral
                        )
                    }
                    Text(skill.description, style = MaterialTheme.typography.bodySmall)
                    skill.next_run_at?.let { next ->
                        AxonysCaption(text = "Prochaine exécution : ${TaskDeadlineCodec.display(next)}")
                    }
                    // Récap exact relu avant activation (déclencheur, sources,
                    // actions, arrêt) : l’activation reste un geste explicite.
                    skillRecapLines(skill).forEach { line ->
                        AxonysCaption(text = line)
                    }
                    FollowRunLine(
                        lastRun = viewModel.lastFollowRun("skill", skill.id),
                        running = viewModel.followRunPendingRef == skill.id,
                        onRunNow = { viewModel.runFollowNow("skill", skill.id) },
                        onHistory = { historyFor = skill },
                        bilanEnabled = viewModel.followBilanEnabled,
                        consecutiveErrors = viewModel.consecutiveFollowErrors("skill", skill.id),
                        onOpenProposal = onOpenChatProposal
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(AxonysSpacing.sm)) {
                        AxonysOutlinedButton(
                            text = "Simuler",
                            onClick = { viewModel.dryRunUserSkill(skill.id) },
                            enabled = viewModel.skillPendingId == null,
                            modifier = Modifier.heightIn(min = 48.dp)
                        )
                        if (skill.status == "active") {
                            AxonysOutlinedButton(
                                text = "Pause",
                                onClick = { viewModel.setUserSkillStatus(skill.id, "paused") },
                                enabled = !busy,
                                modifier = Modifier.heightIn(min = 48.dp)
                            )
                        } else {
                            AxonysOutlinedButton(
                                text = "Activer",
                                onClick = { viewModel.setUserSkillStatus(skill.id, "active") },
                                enabled = viewModel.skillPendingId == null,
                                modifier = Modifier.heightIn(min = 48.dp)
                            )
                        }
                    }
                }
            }
        }
        if (showCreate) {
            AxonysCard {
                Column(verticalArrangement = Arrangement.spacedBy(AxonysSpacing.sm)) {
                    Text("Nouvelle routine", fontWeight = FontWeight.SemiBold)
                    OutlinedTextField(
                        value = description,
                        onValueChange = { description = it.take(500) },
                        label = { Text("Décris la routine (12 caractères min)") },
                        modifier = Modifier.fillMaxWidth(),
                        minLines = 2,
                        maxLines = 4
                    )
                    AxonysCaption(text = "Elle est créée en brouillon puis simulée automatiquement ; l’activation reste ton choix.")
                    Row(horizontalArrangement = Arrangement.spacedBy(AxonysSpacing.sm)) {
                        AxonysPrimaryButton(
                            text = if (viewModel.skillPendingId == "create") "Création…" else "Créer et simuler",
                            onClick = {
                                viewModel.createUserSkill(description)
                                description = ""
                                showCreate = false
                            },
                            enabled = viewModel.skillPendingId == null && description.trim().length >= 12,
                            modifier = Modifier.heightIn(min = 48.dp)
                        )
                        TextButton(
                            onClick = { showCreate = false },
                            modifier = Modifier.heightIn(min = 48.dp)
                        ) { Text("Annuler") }
                    }
                }
            }
        } else {
            AxonysPrimaryButton(
                text = "Nouvelle routine",
                onClick = { showCreate = true },
                modifier = Modifier.heightIn(min = 48.dp)
            )
        }
    }
}
