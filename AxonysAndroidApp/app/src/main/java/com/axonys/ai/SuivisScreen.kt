package com.axonys.ai

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.exclude
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import com.axonys.ai.ui.components.AxonysScreenTitle
import com.axonys.ai.ui.components.AxonysSegment
import com.axonys.ai.ui.components.AxonysSpacing

/**
 * Refonte — Suivis : fusion Moniteurs + Veilles web en UN overlay.
 * Même concept (surveillances récurrentes qui alimentent les propositions,
 * sans notification directe), un seul segment à la fois, un seul Fermer.
 */
@Composable
fun SuivisScreen(
    viewModel: MainViewModel,
    initialSegment: Int = 0,
    onOpenChatProposal: (String) -> Unit = {},
    onDismiss: () -> Unit
) {
    var segment by remember(initialSegment) { mutableStateOf(initialSegment.coerceIn(0, 2)) }
    val activeMonitors = viewModel.monitors.count { it.status == "active" }
    val activeWatches = viewModel.webWatches.count { it.status == "active" }
    val activeSkills = viewModel.userSkills.count { it.status == "active" }
    // Compteurs honnêtes pendant le chargement (pas de « 0 actif » trompeur).
    val loading = (viewModel.monitorsLoading || viewModel.webWatchesLoading) &&
        viewModel.monitors.isEmpty() && viewModel.webWatches.isEmpty()

    val scrollState = rememberScrollState()
    LaunchedEffect(segment) {
        scrollState.scrollTo(0)
    }

    Box(
        modifier = Modifier.fillMaxSize()
            .background(MaterialTheme.colorScheme.background)
            .padding(AxonysSpacing.lg)
    ) {
        Column(modifier = Modifier.fillMaxSize()) {
            SuivisHeader(
                activeMonitors = activeMonitors,
                activeWatches = activeWatches,
                activeSkills = activeSkills,
                loading = loading,
                segment = segment,
                onSegment = { segment = it },
                onDismiss = onDismiss
            )
            Spacer(modifier = Modifier.height(AxonysSpacing.sm))
            Column(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth()
                    // Le clavier ne doit pas recouvrir le formulaire de
                    // création. On retire la barre de navigation déjà comptée
                    // par l'hôte d'overlay pour ne pas la compter deux fois.
                    .windowInsetsPadding(WindowInsets.ime.exclude(WindowInsets.navigationBars))
                    .verticalScroll(scrollState)
            ) {
                when (segment) {
                    0 -> MonitorsSection(viewModel, onOpenChatProposal)
                    1 -> WebWatchSection(viewModel, onOpenChatProposal)
                    else -> SkillsSection(viewModel, onOpenChatProposal)
                }
                Spacer(modifier = Modifier.height(AxonysSpacing.xl))
            }
        }
    }
}

/** En-tête Suivis pur : titre vivant, segment, Fermer. */
@Composable
fun SuivisHeader(
    activeMonitors: Int,
    activeWatches: Int,
    activeSkills: Int = 0,
    loading: Boolean,
    segment: Int,
    onSegment: (Int) -> Unit,
    onDismiss: () -> Unit
) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        AxonysScreenTitle(
            title = "Suivis",
            subtitle = if (loading) "Chargement des suivis…"
            else "$activeMonitors moniteur${if (activeMonitors > 1) "s" else ""} · " +
                "$activeWatches veille${if (activeWatches > 1) "s" else ""} · " +
                "$activeSkills routine${if (activeSkills > 1) "s" else ""} actifs.",
            modifier = Modifier.weight(1f)
        )
        TextButton(onClick = onDismiss) { Text("Fermer") }
    }
    Spacer(modifier = Modifier.height(AxonysSpacing.sm))
    AxonysSegment(
        options = listOf("Moniteurs", "Veilles", "Routines"),
        selected = segment,
        onSelect = onSegment
    )
}
