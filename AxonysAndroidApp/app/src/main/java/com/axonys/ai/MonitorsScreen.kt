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
fun MonitorsSection(viewModel: MainViewModel) {
    var showCreate by remember { mutableStateOf(false) }
    var pendingDelete by remember { mutableStateOf<MonitorItem?>(null) }

    LaunchedEffect(Unit) { viewModel.loadMonitors() }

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
                        MonitorRow(
                            item = item,
                            busy = viewModel.monitorPendingId == item.id,
                            onResume = { viewModel.setMonitorStatus(item.id, "active") },
                            onPause = { viewModel.setMonitorStatus(item.id, "paused") },
                            onDelete = { pendingDelete = item }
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

/** Ligne moniteur pure : pastille système, actions bornées. */
@Composable
fun MonitorRow(
    item: MonitorItem,
    busy: Boolean,
    onResume: () -> Unit,
    onPause: () -> Unit,
    onDelete: () -> Unit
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
