package com.axonys.ai

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.material3.MaterialTheme
import android.util.Log
import androidx.compose.ui.platform.LocalContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch

/**
 * Refonte — hôte d'overlay unique : UN SEUL écran par-dessus la base à la
 * fois, jamais d'empilement. Le retour système le referme (géré dans
 * MainScreen avant le tiroir et le journal de navigation).
 */
enum class AxonysOverlay { SUIVIS, MEMORY, DECISIONS, CONNECTEURS }

@Composable
fun AxonysOverlayHost(
    viewModel: MainViewModel,
    currentUserId: String,
    onOpenPriorities: (String?) -> Unit,
    onOpenChatProposal: (String) -> Unit = {},
    onReconnect: () -> Unit = {},
    // Appliqué APRÈS le fond : les marges système réduisent la zone utile
    // mais le fond opaque couvre toujours tout l'écran.
    contentModifier: Modifier = Modifier
) {
    val overlay = viewModel.overlay ?: return
    val repository = remember { AxonysRepository() }
    val context = LocalContext.current
    var integrationsToken by remember { mutableStateOf<String?>(null) }
    var integrationsTokenLoading by remember { mutableStateOf(true) }
    
    // Récupère un token d'identité frais pour l'écran Connecteurs
    LaunchedEffect(viewModel, overlay) {
        integrationsTokenLoading = true
        try {
            integrationsToken = AuthManager.getFreshIdentityToken(context)
        } finally {
            integrationsTokenLoading = false
        }
    }

    Box(
        modifier = Modifier.fillMaxSize()
            .background(MaterialTheme.colorScheme.background)
            .then(contentModifier)
    ) {
        when (overlay) {
            AxonysOverlay.SUIVIS -> SuivisScreen(
                viewModel,
                initialSegment = viewModel.suivisSegment,
                onOpenChatProposal = onOpenChatProposal,
                onDismiss = viewModel::closeOverlay
            )
            AxonysOverlay.MEMORY -> MemoryExplorerScreen(
                currentUserId = currentUserId,
                repository = repository,
                onDismiss = viewModel::closeOverlay,
                onDeleteFact = { fact ->
                    try {
                        repository.deleteMemoryFact(DeleteMemoryRequest(fact, currentUserId))
                            .status.equals("success", ignoreCase = true)
                    } catch (e: Exception) {
                        Log.e("MemoryDelete", "Error: ${e.message}")
                        false
                    }
                }
            )
            AxonysOverlay.DECISIONS -> DecisionsScreen(
                viewModel = viewModel,
                onDismiss = viewModel::closeOverlay,
                onOpenPriorities = { taskId ->
                    viewModel.closeOverlay()
                    onOpenPriorities(taskId)
                }
            )
            AxonysOverlay.CONNECTEURS -> IntegrationsScreen(
                identityToken = integrationsToken.orEmpty(),
                identityTokenLoading = integrationsTokenLoading,
                onClose = { viewModel.closeOverlay() },
                onNavigateToPage = { viewModel.closeOverlay() },
                onReconnect = onReconnect,
                refreshSignal = viewModel.connectorRefreshCounter
            )
        }
    }
}
