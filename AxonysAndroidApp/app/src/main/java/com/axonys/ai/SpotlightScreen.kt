package com.axonys.ai

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.ImeAction
import com.axonys.ai.ui.components.AxonysCaption
import com.axonys.ai.ui.components.AxonysEmptyState
import com.axonys.ai.ui.components.AxonysOutlinedButton
import com.axonys.ai.ui.components.AxonysRow
import com.axonys.ai.ui.components.AxonysScreenTitle
import com.axonys.ai.ui.components.AxonysSection
import com.axonys.ai.ui.components.AxonysSpacing
import com.axonys.ai.ui.components.AxonysStatusChip
import com.axonys.ai.ui.components.proposalStatusLabel
import com.axonys.ai.ui.components.proposalStatusTone
import java.text.Normalizer

/** Normalisation insensible aux accents/casse (« tâche » = « tache »). */
internal fun spotlightFold(text: String): String =
    Normalizer.normalize(text.lowercase(), Normalizer.Form.NFD)
        .replace("\\p{Mn}+".toRegex(), "")

/**
 * Spotlight : commande rapide (recherche + actions). Chaque ligne est
 * actionnable et referme l'overlay ; vide = état explicite, jamais un
 * blanc silencieux. Corpus : tâches, propositions, fils.
 */
@Composable
fun SpotlightScreen(
    viewModel: MainViewModel,
    onDismiss: () -> Unit,
    onOpenPriorities: () -> Unit,
    // F4c : les décisions vivent dans le fil (boîte supprimée), la recherche
    // y renvoie au lieu d'ouvrir un overlay. Fil unique : plus de section Fils.
    onOpenChat: () -> Unit = {}
) {
    var query by remember { mutableStateOf("") }
    val q = spotlightFold(query.trim())
    val tasks = viewModel.prioritizedTasks
        .filter { q.isBlank() || spotlightFold(it.name ?: "").contains(q) }
        .take(5)
    val proposals = viewModel.agentProposals
        .filter { q.isBlank() || spotlightFold(proposalDisplayTitle(it.type, it.arguments)).contains(q) }
        .take(5)
    val goTarget: () -> Unit = {
        when {
            tasks.isNotEmpty() -> onOpenPriorities()
            proposals.isNotEmpty() -> onOpenChat()
        }
    }

    SpotlightContent(
        query = query,
        onQuery = { query = it.take(80) },
        onGo = goTarget,
        tasks = tasks,
        proposals = proposals,
        onDismiss = onDismiss,
        onOpenPriorities = onOpenPriorities,
        onOpenChat = onOpenChat
    )
}

/** Contenu Spotlight pur : capturable sans ViewModel. */
@Composable
fun SpotlightContent(
    query: String,
    onQuery: (String) -> Unit,
    onGo: () -> Unit,
    tasks: List<TaskItem>,
    proposals: List<AgentProposalItem>,
    onDismiss: () -> Unit,
    onOpenPriorities: () -> Unit,
    onOpenChat: () -> Unit
) {
    Column(modifier = Modifier.fillMaxSize().padding(AxonysSpacing.lg)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            AxonysScreenTitle(
                title = "Spotlight",
                subtitle = "Rechercher ou agir, partout.",
                modifier = Modifier.weight(1f)
            )
            TextButton(onClick = onDismiss) { Text("Fermer") }
        }
        Spacer(modifier = Modifier.height(AxonysSpacing.sm))
        OutlinedTextField(
            value = query,
            onValueChange = onQuery,
            modifier = Modifier.fillMaxWidth(),
            singleLine = true,
            label = { Text("Rechercher ou agir") },
            placeholder = { Text("tâche, proposition…") },
            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Go),
            keyboardActions = KeyboardActions(onGo = { onGo() })
        )
        Spacer(modifier = Modifier.height(AxonysSpacing.sm))
        if (query.isNotBlank() && tasks.isEmpty() && proposals.isEmpty()) {
            AxonysEmptyState(
                title = "Aucun résultat",
                subtitle = "Essaie un autre mot, sans accent ça marche aussi."
            )
            return@Column
        }
        LazyColumn(verticalArrangement = Arrangement.spacedBy(AxonysSpacing.md)) {
            item {
                AxonysSection(title = "Actions") {
                    AxonysOutlinedButton(
                        text = "Ouvrir les priorités",
                        onClick = onOpenPriorities,
                        modifier = Modifier.fillMaxWidth()
                    )
                }
            }
            if (tasks.isNotEmpty()) {
                item {
                    AxonysSection(title = "Tâches", count = tasks.size) {
                        Column(verticalArrangement = Arrangement.spacedBy(AxonysSpacing.xs)) {
                            tasks.forEach { task ->
                                AxonysRow(
                                    title = task.name ?: "Sans titre",
                                    subtitle = task.due_at?.let(TaskDeadlineCodec::display),
                                    onClick = onOpenPriorities,
                                    trailing = {
                                        if ((task.urgency ?: 0) >= 8) {
                                            AxonysStatusChip(text = "Urgent", tone = com.axonys.ai.ui.components.AxonysTone.Error)
                                        }
                                    }
                                )
                            }
                        }
                    }
                }
            }
            if (proposals.isNotEmpty()) {
                item {
                    AxonysSection(title = "Propositions", count = proposals.size) {
                        Column(verticalArrangement = Arrangement.spacedBy(AxonysSpacing.xs)) {
                            proposals.forEach { proposal ->
                                AxonysRow(
                                    title = proposalDisplayTitle(proposal.type, proposal.arguments),
                                    onClick = onOpenChat,
                                    trailing = {
                                        AxonysStatusChip(
                                            text = proposalStatusLabel(proposal.status),
                                            tone = proposalStatusTone(proposal.status)
                                        )
                                    }
                                )
                            }
                        }
                    }
                }
            }
            item {
                AxonysCaption(text = "Entrée = premier résultat.")
            }
        }
    }
}
