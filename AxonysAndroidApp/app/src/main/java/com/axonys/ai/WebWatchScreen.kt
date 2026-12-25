package com.axonys.ai

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.text.KeyboardOptions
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
import com.axonys.ai.ui.components.WebDigestReaderDialog

private val WATCH_WEEKDAYS = listOf("Lun", "Mar", "Mer", "Jeu", "Ven", "Sam", "Dim")

private fun watchStatusLabel(status: String): String = when (status) {
    "active" -> "Active"
    "paused" -> "En pause"
    else -> "Brouillon"
}

private fun watchStatusTone(status: String): AxonysTone = when (status) {
    "active" -> AxonysTone.Success
    "paused" -> AxonysTone.Warning
    else -> AxonysTone.Neutral
}

/** Refonte — section Veilles du Suivis : 100 % système, carte publique
 *  (captures Paparazzi directes). */
@Composable
fun WebWatchSection(
    viewModel: MainViewModel,
    onOpenChatProposal: (String) -> Unit = {}
) {
    var showCreate by remember { mutableStateOf(false) }
    var pendingDelete by remember { mutableStateOf<WebWatch?>(null) }
    var historyFor by remember { mutableStateOf<WebWatch?>(null) }

    LaunchedEffect(Unit) { viewModel.loadWebWatches(); viewModel.refreshFollowRuns() }

    historyFor?.let { target ->
        LaunchedEffect(target.id) { viewModel.loadFollowHistory("web_watch", target.id) }
        val historyKey = "web_watch:${target.id}"
        FollowRunHistoryDialog(
            title = "Passages — ${target.topic.ifBlank { "Veille" }}",
            runs = if (viewModel.followHistoryKey == historyKey) {
                viewModel.followHistoryRuns
            } else viewModel.followHistory("web_watch", target.id),
            loading = viewModel.followHistoryKey == historyKey && viewModel.followHistoryLoading,
            error = if (viewModel.followHistoryKey == historyKey) viewModel.followHistoryError else null,
            onRetry = { viewModel.loadFollowHistory("web_watch", target.id) },
            onLaunchNow = { viewModel.runFollowNow("web_watch", target.id) },
            onDismiss = { historyFor = null }
        )
    }

    if (pendingDelete != null) AxonysDialog(
        title = "Supprimer cette veille ?",
        message = "La surveillance s'arrête. Les propositions déjà reçues restent dans le chat.",
        confirmLabel = "Supprimer",
        onConfirm = {
            viewModel.deleteWebWatch(pendingDelete?.id ?: "")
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
        viewModel.webWatchMessage?.let { msg ->
            AxonysCaption(text = msg)
            Spacer(modifier = Modifier.height(AxonysSpacing.xs))
        }

        when {
            viewModel.webWatchesLoading && viewModel.webWatches.isEmpty() -> {
                Box(
                    modifier = Modifier.fillMaxWidth().padding(AxonysSpacing.xl),
                    contentAlignment = Alignment.Center
                ) { CircularProgressIndicator() }
            }
            viewModel.webWatches.isEmpty() && !showCreate -> {
                AxonysEmptyState(
                    title = "Aucune veille",
                    subtitle = "Un comparatif régulier de 2 à 4 liens https autorisés, en lecture seule.",
                    actionLabel = "Nouvelle veille",
                    onAction = { showCreate = true }
                )
            }
            else -> {
                viewModel.webWatches.forEach { watch ->
                    key(watch.id) {
                        LaunchedEffect(watch.id) { viewModel.ensureLastFollowRun("web_watch", watch.id) }
                        val latestResult = viewModel.agentProposals.firstOrNull {
                            it.type == "web_digest" && it.arguments.proposalText("watch_id") == watch.id
                        }
                        WebWatchCard(
                            watch = watch,
                            busy = viewModel.webWatchPendingId == watch.id,
                            latestBody = latestResult?.arguments?.proposalText("body"),
                            latestStatus = latestResult?.status,
                            latestProposalId = latestVisibleWebWatchProposalId(watch.id, viewModel.agentProposals),
                            onOpenChatProposal = onOpenChatProposal,
                            bilanEnabled = viewModel.followBilanEnabled,
                            consecutiveErrors = viewModel.consecutiveFollowErrors("web_watch", watch.id),
                            onActivate = { viewModel.setWebWatchStatus(watch.id, "active") },
                            onPause = { viewModel.setWebWatchStatus(watch.id, "paused") },
                            onDelete = { pendingDelete = watch },
                            lastRun = viewModel.lastFollowRun("web_watch", watch.id),
                            runBusy = viewModel.followRunPendingRef == watch.id,
                            onRunNow = { viewModel.runFollowNow("web_watch", watch.id) },
                            onHistory = { historyFor = watch }
                        )
                    }
                }
            }
        }

        // Bouton ou formulaire toujours accessible en bas
        Spacer(modifier = Modifier.height(AxonysSpacing.xs))
        if (showCreate) {
            WebWatchCreateForm(
                busy = viewModel.webWatchPendingId == "create",
                onCancel = { showCreate = false },
                onCreate = { request ->
                    viewModel.createWebWatch(request)
                    showCreate = false
                }
            )
        } else {
            AxonysPrimaryButton(
                text = "Nouvelle veille",
                onClick = { showCreate = true },
                modifier = Modifier.fillMaxWidth()
            )
        }
    }
}

@Composable
fun WebWatchCard(
    watch: WebWatch,
    busy: Boolean,
    latestBody: String? = null,
    latestStatus: String? = null,
    latestProposalId: String? = null,
    onOpenChatProposal: (String) -> Unit = {},
    bilanEnabled: Boolean? = null,
    consecutiveErrors: Int = 0,
    initialReportOpen: Boolean = false,
    onActivate: () -> Unit,
    onPause: () -> Unit,
    onDelete: () -> Unit,
    lastRun: FollowRunItem? = null,
    runBusy: Boolean = false,
    onRunNow: () -> Unit = {},
    onHistory: () -> Unit = {},
    nowMillis: Long = System.currentTimeMillis()
) {
    var showReport by remember { mutableStateOf(initialReportOpen) }
    if (showReport && !latestBody.isNullOrBlank()) {
        WebDigestReaderDialog(
            title = watch.topic.ifBlank { "Rapport de veille" },
            body = latestBody,
            sourceUrls = watch.urls,
            onDismiss = { showReport = false }
        )
    }
    AxonysCard {
        Column(verticalArrangement = Arrangement.spacedBy(AxonysSpacing.xs)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                // Titre d'intention d'abord (audit UI v14) : le sujet prime sur
                // l'horaire technique, relégué en légende quand le sujet existe.
                Text(
                    watch.topic.ifBlank {
                        webWatchScheduleSummary(watch.schedule_kind, watch.hour, watch.minute, watch.weekday)
                    },
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.SemiBold,
                    modifier = Modifier.weight(1f)
                )
                AxonysStatusChip(text = watchStatusLabel(watch.status), tone = watchStatusTone(watch.status))
            }
            if (watch.topic.isNotBlank()) {
                AxonysCaption(
                    text = webWatchScheduleSummary(watch.schedule_kind, watch.hour, watch.minute, watch.weekday)
                )
            }
            // Domaines plutôt qu'URL brutes : lisible d'un coup d'œil.
            watch.urls.mapNotNull {
                runCatching { android.net.Uri.parse(it).host?.lowercase() }.getOrNull() ?: it
            }.distinct().forEach { Text(it, style = MaterialTheme.typography.bodySmall) }
            if (watch.question.isNotBlank()) {
                Text("« ${watch.question} »", style = MaterialTheme.typography.bodySmall)
            }
            if (watch.status == "active") {
                watch.next_run_at?.let { timestamp ->
                    formatNextRunTimestamp(timestamp, nowMillis)?.let { summary ->
                        AxonysCaption(
                            text = if (summary == "horaire dépassé") {
                                "Horaire prévu dépassé · statut à actualiser."
                            } else {
                                "Prochain passage : $summary"
                            }
                        )
                    }
                }
            }
            if (!latestBody.isNullOrBlank()) {
                TextButton(onClick = { showReport = true }) {
                    Text("Consulter le rapport complet")
                }
                webWatchResultStatusLabel(latestStatus)?.let { statusLabel ->
                    AxonysCaption(text = "Proposition : $statusLabel")
                }
                latestProposalId?.let { proposalId ->
                    TextButton(onClick = { onOpenChatProposal(proposalId) }) {
                        Text("Voir dans la discussion")
                    }
                }
            }
            // Journal de passages : le résultat du dernier passage est
            // consultable même sans proposition (rien de nouveau explicite).
            FollowRunLine(
                lastRun = lastRun,
                running = runBusy,
                onRunNow = onRunNow,
                onHistory = onHistory,
                bilanEnabled = bilanEnabled,
                consecutiveErrors = consecutiveErrors,
                onOpenProposal = onOpenChatProposal
            )
            Row(horizontalArrangement = Arrangement.spacedBy(AxonysSpacing.sm)) {
                when (watch.status) {
                    "draft", "paused" -> AxonysOutlinedButton(
                        text = if (watch.status == "draft") "Activer" else "Reprendre",
                        onClick = onActivate, enabled = !busy
                    )
                    "active" -> AxonysOutlinedButton(text = "Pause", onClick = onPause, enabled = !busy)
                }
                AxonysDangerTextButton(text = "Supprimer", onClick = onDelete, enabled = !busy)
            }
        }
    }
}

@Composable
fun WebWatchCreateForm(
    busy: Boolean,
    onCancel: () -> Unit,
    onCreate: (WebWatchCreateRequest) -> Unit
) {
    var url1 by remember { mutableStateOf("") }
    var url2 by remember { mutableStateOf("") }
    var url3 by remember { mutableStateOf("") }
    var url4 by remember { mutableStateOf("") }
    var useUrl3 by remember { mutableStateOf(false) }
    var useUrl4 by remember { mutableStateOf(false) }
    var topic by remember { mutableStateOf("") }
    var question by remember { mutableStateOf("") }
    var weekly by remember { mutableStateOf(false) }
    var showScheduleOptions by remember { mutableStateOf(false) }
    var weekday by remember { mutableStateOf(0) }
    var hourText by remember { mutableStateOf("8") }
    var minuteText by remember { mutableStateOf("00") }
    var formError by remember { mutableStateOf<String?>(null) }

    AxonysCard {
        Column(verticalArrangement = Arrangement.spacedBy(AxonysSpacing.sm)) {
            Text("Nouvelle veille (brouillon)", fontWeight = FontWeight.SemiBold)
            OutlinedTextField(value = topic, onValueChange = { topic = it }, label = { Text("Sujet (ex. IA, sans site connu)") }, modifier = Modifier.fillMaxWidth(), singleLine = true)
            OutlinedTextField(value = url1, onValueChange = { url1 = it }, label = { Text("Lien https n°1 (optionnel)") }, modifier = Modifier.fillMaxWidth(), singleLine = true)
            OutlinedTextField(value = url2, onValueChange = { url2 = it }, label = { Text("Lien https n°2") }, modifier = Modifier.fillMaxWidth(), singleLine = true)
            if (useUrl3) OutlinedTextField(value = url3, onValueChange = { url3 = it }, label = { Text("Lien https n°3 (optionnel)") }, modifier = Modifier.fillMaxWidth(), singleLine = true)
            if (useUrl4) OutlinedTextField(value = url4, onValueChange = { url4 = it }, label = { Text("Lien https n°4 (optionnel)") }, modifier = Modifier.fillMaxWidth(), singleLine = true)
            if (!useUrl3 || !useUrl4) {
                Row(horizontalArrangement = Arrangement.spacedBy(AxonysSpacing.sm)) {
                    if (!useUrl3) TextButton(onClick = { useUrl3 = true }) { Text("+ 3e lien") }
                    if (!useUrl4) TextButton(onClick = { useUrl4 = true }) { Text("+ 4e lien") }
                }
            }
            OutlinedTextField(value = question, onValueChange = { question = it }, label = { Text("Question (optionnel, 200 signes max)") }, modifier = Modifier.fillMaxWidth())
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(modifier = Modifier.weight(1f)) {
                    AxonysCaption(text = "Rythme : ${webWatchScheduleSummary(if (weekly) "weekly" else "daily", hourText.toIntOrNull() ?: 8, minuteText.toIntOrNull() ?: 0, weekday)} · heure locale")
                }
                TextButton(onClick = { showScheduleOptions = !showScheduleOptions }) {
                    Text(if (showScheduleOptions) "Terminé" else "Modifier")
                }
            }
            if (showScheduleOptions) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(AxonysSpacing.sm)) {
                    FilterChip(selected = !weekly, onClick = { weekly = false }, label = { Text("Quotidien") })
                    FilterChip(selected = weekly, onClick = { weekly = true }, label = { Text("Hebdo") })
                }
                if (weekly) {
                    Row(horizontalArrangement = Arrangement.spacedBy(AxonysSpacing.xs)) {
                        WATCH_WEEKDAYS.forEachIndexed { index, day ->
                            FilterChip(selected = weekday == index, onClick = { weekday = index }, label = { Text(day) })
                        }
                    }
                }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    OutlinedTextField(
                        value = hourText, onValueChange = { hourText = it.filter(Char::isDigit).take(2) },
                        label = { Text("Heure") }, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                        modifier = Modifier.width(96.dp), singleLine = true
                    )
                    Spacer(modifier = Modifier.width(AxonysSpacing.sm))
                    OutlinedTextField(
                        value = minuteText, onValueChange = { minuteText = it.filter(Char::isDigit).take(2) },
                        label = { Text("Min") }, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                        modifier = Modifier.width(96.dp), singleLine = true
                    )
                    Spacer(modifier = Modifier.width(AxonysSpacing.sm))
                    Text("Heure locale", style = MaterialTheme.typography.bodySmall)
                }
            }
            formError?.let { Text(it, color = MaterialTheme.colorScheme.error) }
            Row(horizontalArrangement = Arrangement.spacedBy(AxonysSpacing.sm)) {
                AxonysPrimaryButton(
                    text = "Créer en brouillon",
                    onClick = {
                        val urls = listOf(url1, url2, url3.takeIf { useUrl3 }.orEmpty(), url4.takeIf { useUrl4 }.orEmpty())
                            .map { it.trim() }.filter { it.isNotEmpty() }
                        val cleanTopic = topic.trim().take(200)
                        val hour = hourText.toIntOrNull()
                        val minute = minuteText.toIntOrNull()
                        formError = when {
                            urls.size < 2 && cleanTopic.isEmpty() -> "Sujet ou 2 liens minimum."
                            urls.any { !it.lowercase().startsWith("https://") } -> "Liens https uniquement."
                            hour == null || hour !in 0..23 -> "Heure 0-23."
                            minute == null || minute !in 0..59 -> "Minutes 0-59."
                            else -> null
                        }
                        if (formError == null) {
                            onCreate(
                                WebWatchCreateRequest(
                                    urls = urls,
                                    topic = cleanTopic,
                                    question = question.trim().take(200),
                                    schedule_kind = if (weekly) "weekly" else "daily",
                                    hour = hour ?: 8,
                                    minute = minute ?: 0,
                                    weekday = if (weekly) weekday else null,
                                    // Fuseau de l'appareil, jamais Paris en dur.
                                    timezone = java.util.TimeZone.getDefault().id
                                )
                            )
                        }
                    },
                    enabled = !busy
                )
                TextButton(onClick = onCancel) { Text("Annuler") }
            }
        }
    }
}
