package com.axonys.ai

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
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
import com.axonys.ai.ui.components.AxonysStatusChip
import com.axonys.ai.ui.components.proposalStatusLabel
import com.axonys.ai.ui.components.proposalStatusTone

@OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class)
@Composable
fun DecisionsScreen(viewModel: MainViewModel, onDismiss: () -> Unit) {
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
                "rejected" to "Refusées",
                "execution_unknown" to "À vérifier"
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
                    Column(Modifier.fillMaxWidth().padding(vertical = 6.dp)) {
                        Row(Modifier.fillMaxWidth()) {
                            Text(
                                proposalDisplayTitle(proposal.type, proposal.arguments),
                                modifier = Modifier.weight(1f),
                                style = MaterialTheme.typography.bodyLarge
                            )
                            AxonysStatusChip(
                                text = proposalStatusLabel(proposal.status),
                                tone = proposalStatusTone(proposal.status)
                            )
                        }
                        // Bouton "Confirmer" pour propositions AXON en attente
                        if (proposal.status == "awaiting_confirmation" && viewModel.axonProposals.any { it.id == proposal.id }) {
                            Spacer(Modifier.height(8.dp))
                            androidx.compose.material3.FilledTonalButton(
                                onClick = {
                                    viewModel.openAxonConfirmForm(proposal)
                                },
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Text("Confirmer")
                            }
                        }
                        proposal.result_summary?.takeIf { it.isNotBlank() }?.let {
                            Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                    }
                }
            }
        }
    }

    // Dialogue pour le formulaire de confirmation AXON
    viewModel.axonConfirmState?.let { state ->
        AlertDialog(
            onDismissRequest = { viewModel.closeAxonConfirmForm() },
            title = { Text(state.uiSchema.title, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold) },
            text = {
                Column(Modifier
                    .fillMaxWidth()
                    .padding(16.dp)
                    .verticalScroll(rememberScrollState())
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
                        isLoading = false
                    )
                }
            },
            confirmButton = { },
            dismissButton = { TextButton(onClick = { viewModel.closeAxonConfirmForm() }) { Text("Fermer") } }
        )
    }
}
