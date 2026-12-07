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
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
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
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.axonys.ai.ui.components.AxonConfirmForm
import com.axonys.ai.ui.components.AxonysEmptyState
import com.axonys.ai.ui.components.AxonysScreenTitle
import com.axonys.ai.ui.components.ProposalCard

@OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class)
@Composable
fun DecisionsScreen(
    viewModel: MainViewModel,
    onDismiss: () -> Unit,
    onOpenPriorities: (String) -> Unit = {}
) {
    var query by remember { mutableStateOf("") }
    var filter by remember { mutableStateOf("all") }
    val normalized = spotlightFold(query.trim())
    
    // Propositions historiques et AXON partagent le même modèle : un seul
    // rendu, aucun composant dédié.
    val allProposals = remember(viewModel.agentProposals, viewModel.axonProposals) {
        viewModel.agentProposals + viewModel.axonProposals
    }
    val decisions = allProposals.filter { proposal ->
        val matchesFilter = filter == "all" || proposal.status == filter
        val title = spotlightFold(proposalDisplayTitle(proposal.type, proposal.arguments))
        matchesFilter && (normalized.isBlank() || title.contains(normalized))
    }

    Column(Modifier.fillMaxSize().padding(20.dp)) {
        Row(Modifier.fillMaxWidth()) {
            AxonysScreenTitle(
                title = "Décisions",
                subtitle = "Historique des propositions et de tes choix.",
                modifier = Modifier.weight(1f)
            )
            TextButton(onClick = onDismiss) { Text("Fermer") }
        }
        Spacer(Modifier.height(12.dp))
        OutlinedTextField(
            value = query,
            onValueChange = { query = it.take(100) },
            modifier = Modifier.fillMaxWidth(),
            singleLine = true,
            label = { Text("Rechercher") },
            placeholder = { Text("titre, action…") }
        )
        Spacer(Modifier.height(8.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            listOf(
                "all" to "Toutes",
                "awaiting_confirmation" to "À décider",
                "completed" to "Faites",
                "rejected" to "Refusées"
            ).forEach { (value, label) ->
                FilterChip(selected = filter == value, onClick = { filter = value }, label = { Text(label) })
            }
        }
        val legacyPending = viewModel.agentProposals.count { it.status == "awaiting_confirmation" }
        val axonPending = viewModel.axonProposals.count { it.status == "awaiting_confirmation" }
        if (legacyPending > 0 && (filter == "all" || filter == "awaiting_confirmation")) {
            Spacer(Modifier.height(4.dp))
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                TextButton(onClick = { viewModel.dismissAllAgentProposals() }) {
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
        if (decisions.isEmpty()) {
            AxonysEmptyState(
                title = "Aucune décision",
                subtitle = if (query.isBlank()) "Les propositions de l'agent apparaîtront ici." else "Aucun résultat pour cette recherche."
            )
        } else {
            LazyColumn(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                items(decisions, key = { it.id }) { proposal ->
                    val isAxon = viewModel.axonProposals.any { it.id == proposal.id }
                    ProposalCard(
                        title = proposalDisplayTitle(proposal.type, proposal.arguments),
                        text = proposal.arguments.proposalText("proposal_text")
                            ?: proposal.arguments.proposalText("summary"),
                        reason = proposal.arguments.proposalText("reason"),
                        status = proposal.status,
                        pending = proposal.status == "awaiting_confirmation",
                        confirmable = isAxon,
                        isAxon = isAxon,
                        confirmEnabled = true,
                        confirming = viewModel.confirmingActionProposalFor == proposal.id,
                        onConfirm = { viewModel.openAxonConfirmForm(proposal) },
                        onSnooze = {
                            if (isAxon) viewModel.snoozeAxonProposal(proposal.id, 60)
                            else viewModel.snoozeAgentProposal(proposal.id, 60)
                        },
                        onDismiss = {
                            if (isAxon) viewModel.dismissAxonProposal(proposal.id)
                            else viewModel.dismissAgentProposal(proposal.id)
                        },
                        resultSummary = proposal.result_summary,
                        resultTaskId = proposal.arguments.proposalText("result_task_id"),
                        onOpenPriorities = onOpenPriorities,
                    )
                }
            }
        }
    }

    AxonProposalConfirmDialog(viewModel)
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
