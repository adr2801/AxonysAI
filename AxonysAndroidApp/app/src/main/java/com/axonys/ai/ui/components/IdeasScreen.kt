package com.axonys.ai.ui.components

import android.graphics.Color as AndroidColor
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.LightbulbCircle
import androidx.compose.material.icons.filled.PlayCircle
import androidx.compose.material.icons.filled.Sync
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.axonys.ai.DreamCandidate
import com.axonys.ai.DreamCompression
import com.axonys.ai.DreamDiaryEntry
import com.axonys.ai.DreamHypothesis
import com.axonys.ai.DreamSettings
import com.axonys.ai.MainViewModel
import com.axonys.ai.ui.components.AxonysColors
import kotlinx.coroutines.launch

/** Jour lisible « JJ/MM/AAAA » depuis une date brute ou ISO (Phase 9). */
private fun dreamDayLabel(value: String?): String {
    val raw = value.orEmpty()
    return if (raw.length >= 10 && raw[4] == '-' && raw[7] == '-') {
        "${raw.substring(8, 10)}/${raw.substring(5, 7)}/${raw.substring(0, 4)}"
    } else {
        com.axonys.ai.TaskDeadlineCodec.displayLoose(raw)
    }
}

private fun hypothesisStatusLabel(status: String): String = when (status) {
    "proposed" -> "Proposée"
    "testing" -> "En test"
    "adopted" -> "Adoptée"
    "dismissed" -> "Ignorée"
    "expired" -> "Expirée"
    else -> "État inconnu"
}

private fun dreamPhaseLabel(phase: String): String = when (phase.lowercase()) {
    "light" -> "LÉGER"
    "rem" -> "REM"
    "deep" -> "PROFOND"
    else -> phase.replace('_', ' ').uppercase()
}

private fun dreamHypothesisTypeLabel(type: String): String = when (type.lowercase()) {
    "skill" -> "COMPÉTENCE"
    "routine" -> "ROUTINE"
    "prompt", "instruction" -> "INSTRUCTION"
    else -> type.replace('_', ' ').uppercase()
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun IdeasScreen(
    viewModel: MainViewModel
) {
    val context = androidx.compose.ui.platform.LocalContext.current
    val scope = rememberCoroutineScope()

    // Trigger initial load
    LaunchedEffect(Unit) {
        viewModel.refreshDreamData()
    }

    // Pull-to-refresh state
    val refreshing by remember { mutableStateOf(false) }
    val lazyListState = rememberLazyListState()

    // Compute badge counts
    val candidatesCount = viewModel.dreamCandidates?.candidates?.size ?: 0
    val patternsCount = viewModel.dreamCompressions?.compressions?.size ?: 0
    val hypothesesCount = viewModel.dreamHypotheses?.hypotheses?.size ?: 0
    val pendingHypotheses = viewModel.dreamHypotheses?.hypotheses?.count { it.status == "proposed" } ?: 0
    // File unique « À traiter » (audit UI v14) : les hypothèses proposées
    // d'abord (récentes en premier), le reste en historique ci-dessous.
    val pendingHypothesesList = (viewModel.dreamHypotheses?.hypotheses ?: emptyList())
        .filter { it.status == "proposed" }
        .sortedByDescending { it.created_at }
    val decidedHypotheses = (viewModel.dreamHypotheses?.hypotheses ?: emptyList())
        .filter { it.status != "proposed" }
    val diaryCount = viewModel.dreamDiary?.entries?.size ?: 0

    Box(modifier = Modifier.fillMaxSize()) {
        androidx.compose.foundation.lazy.LazyColumn(
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
            state = lazyListState
        ) {
            // ─── Header ───
            item {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column {
                        Text(
                            "Idées",
                            style = MaterialTheme.typography.headlineMedium,
                            fontWeight = FontWeight.Bold,
                            color = MaterialTheme.colorScheme.onSurface
                        )
                        Text(
                            "Ce qu'Axonys a préparé pendant son rêve — à décider, tester ou ignorer.",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    // Refresh button
                    IconButton(
                        onClick = {
                            scope.launch { viewModel.refreshDreamData(force = true) }
                        },
                        enabled = !refreshing
                    ) {
                        if (refreshing) {
                            CircularProgressIndicator(modifier = Modifier.size(24.dp))
                        } else {
                            Icon(Icons.Filled.Sync, contentDescription = "Rafraîchir", tint = MaterialTheme.colorScheme.primary)
                        }
                    }
                }
            }

            // ─── File unique priorisée : hypothèses à décider ───
            item {
                if (pendingHypothesesList.isNotEmpty()) {
                    SectionHeader(
                        title = "À traiter",
                        subtitle = "${pendingHypothesesList.size} hypothèse(s) à décider — les plus récentes d'abord",
                        icon = Icons.Filled.LightbulbCircle,
                        accent = AxonysColors.Amber
                    )
                }
            }
            items(pendingHypothesesList) { hypothesis ->
                HypothesisCard(
                    hypothesis = hypothesis,
                    onTest = { viewModel.testDreamHypothesis(hypothesis.id) },
                    onAdopt = { viewModel.adoptDreamHypothesis(hypothesis.id) },
                    onDismiss = { viewModel.dismissDreamHypothesis(hypothesis.id) }
                )
            }

            // ─── Section : Rêves — Candidats (Light) ───
            item {
                if (candidatesCount > 0) {
                    SectionHeader(
                        title = "Candidats du rêve",
                        subtitle = "$candidatesCount essais prometteurs",
                        icon = Icons.Filled.PlayCircle,
                        accent = AxonysColors.Emerald // primary action color
                    )
                }
            }
            items(viewModel.dreamCandidates?.candidates ?: emptyList()) { candidate ->
                CandidateCard(
                    candidate = candidate,
                    onTest = { viewModel.testDreamHypothesis(candidate.id) }, // Note: candidates don't have test, but we can link to hypotheses
                    onDismiss = { /* candidates are auto-cleaned by TTL */ }
                )
            }

            // ─── Section : Rêves — Patterns (REM) ───
            item {
                if (patternsCount > 0) {
                    SectionHeader(
                        title = "Motifs repérés",
                        subtitle = "$patternsCount compressions",
                        icon = Icons.Filled.Info,
                        accent = MaterialTheme.colorScheme.secondary
                    )
                }
            }
            items(viewModel.dreamCompressions?.compressions ?: emptyList()) { compression ->
                CompressionCard(compression = compression)
            }

            // ─── Section : hypothèses déjà traitées ───
            item {
                if (decidedHypotheses.isNotEmpty()) {
                    SectionHeader(
                        title = "Hypothèses déjà traitées",
                        subtitle = "${decidedHypotheses.size} hypothèse(s) décidée(s)",
                        icon = Icons.Filled.LightbulbCircle,
                        accent = AxonysColors.Amber
                    )
                }
            }
            items(decidedHypotheses) { hypothesis ->
                HypothesisCard(
                    hypothesis = hypothesis,
                    onTest = { viewModel.testDreamHypothesis(hypothesis.id) },
                    onAdopt = { viewModel.adoptDreamHypothesis(hypothesis.id) },
                    onDismiss = { viewModel.dismissDreamHypothesis(hypothesis.id) }
                )
            }

            // ─── Section : Dream Diary ───
            item {
                if (diaryCount > 0) {
                    SectionHeader(
                        title = "Journal des rêves",
                        subtitle = "$diaryCount entrées",
                        icon = Icons.Filled.Edit,
                        accent = AxonysColors.Emerald
                    )
                }
            }
            items(viewModel.dreamDiary?.entries ?: emptyList()) { entry ->
                DiaryCard(entry = entry)
            }

            // ─── Empty state ───
            item {
                if (candidatesCount == 0 && patternsCount == 0 && hypothesesCount == 0 && diaryCount == 0) {
                    EmptyIdeasState(onRefresh = { viewModel.refreshDreamData(force = true) })
                }
            }

            // Spacer at bottom for navigation
            item {
                Spacer(modifier = Modifier.height(100.dp))
            }
        }

        // Pull-to-refresh indicator
        if (refreshing) {
            LinearProgressIndicator(
                modifier = Modifier.fillMaxWidth(),
                color = MaterialTheme.colorScheme.primary
            )
        }
    }
}

@Composable
private fun SectionHeader(
    title: String,
    subtitle: String,
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    accent: Color
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(bottom = 8.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Surface(
            shape = RoundedCornerShape(8.dp),
            color = accent.copy(alpha = 0.12f),
            modifier = Modifier.size(36.dp)
        ) {
            Icon(imageVector = icon, contentDescription = null, tint = accent, modifier = Modifier.size(20.dp))
        }
        Spacer(modifier = Modifier.width(12.dp))
        Column {
            Text(title, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold, color = MaterialTheme.colorScheme.onSurface)
            Text(subtitle, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

@Composable
private fun CandidateCard(
    candidate: DreamCandidate,
    onTest: () -> Unit,
    onDismiss: () -> Unit
) {
    val accent = AxonysColors.Emerald
    Card(
        modifier = Modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f)
        ),
        shape = RoundedCornerShape(12.dp)
    ) {
        Column(modifier = Modifier.padding(16.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Column {
                    Text(
                        "Essai à blanc : ${candidate.job_type.replace('_', ' ')}",
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.SemiBold,
                        color = accent
                    )
                    Text(
                        "Score: ${"%.2f".format(candidate.score["total"] ?: 0.0)} • Rang #${candidate.rank}",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                Badge(
                    label = "Candidate",
                    color = accent.copy(alpha = 0.15f),
                    textColor = accent
                )
            }
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(top = 12.dp),
                horizontalArrangement = Arrangement.End
            ) {
                TextButton(onClick = onTest) {
                    Text("Voir détails", color = accent)
                    Icon(Icons.Filled.PlayCircle, contentDescription = null, tint = accent, modifier = Modifier.padding(start = 4.dp))
                }
                TextButton(onClick = onDismiss) {
                    Text("Ignorer", color = MaterialTheme.colorScheme.onSurfaceVariant)
                    Icon(Icons.Filled.Delete, contentDescription = null, tint = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(start = 4.dp))
                }
            }
        }
    }
}

@Composable
private fun CompressionCard(compression: DreamCompression) {
    val accent = MaterialTheme.colorScheme.secondary
    val gapAccent = AxonysColors.Amber
    val skillAccent = AxonysColors.Emerald
    Card(
        modifier = Modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f)
        ),
        shape = RoundedCornerShape(12.dp)
    ) {
        Column(modifier = Modifier.padding(16.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Column {
                    Text(
                        "Compression REM",
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.SemiBold,
                        color = accent
                    )
                    Text(
                        "Fenêtre : ${dreamDayLabel(compression.window_start)} → ${dreamDayLabel(compression.window_end)}",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                Badge(label = "Patterns", color = accent.copy(alpha = 0.15f), textColor = accent)
            }

            // Show key patterns
            val compData = compression.compression
            compData?.let { data ->
                val patterns = (data["recurring_patterns"] as? List<*>)?.take(3)
                val gaps = (data["skill_gaps"] as? List<*>)?.take(3)
                val skills = (data["proposed_skills"] as? List<*>)?.take(2)

                Column(modifier = Modifier
                    .fillMaxWidth()
                    .padding(top = 12.dp)) {
                    patterns?.let { p ->
                        p.forEach { pattern ->
                            Row(modifier = Modifier.fillMaxWidth().padding(bottom = 4.dp)) {
                                Icon(Icons.Filled.CheckCircle, contentDescription = null, tint = accent, modifier = Modifier.size(16.dp).padding(end = 8.dp))
                                Text(pattern as String, style = MaterialTheme.typography.bodySmall, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
                            }
                        }
                    }
                    gaps?.let { g ->
                        g.forEach { gap ->
                            Row(modifier = Modifier.fillMaxWidth().padding(bottom = 4.dp)) {
                                Icon(Icons.Filled.LightbulbCircle, contentDescription = null, tint = gapAccent, modifier = Modifier.size(16.dp).padding(end = 8.dp))
                                Text(gap as String, style = MaterialTheme.typography.bodySmall, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
                            }
                        }
                    }
                    skills?.let { s ->
                        s.forEach { skill ->
                            Row(modifier = Modifier.fillMaxWidth().padding(bottom = 4.dp)) {
                                Icon(Icons.Filled.PlayCircle, contentDescription = null, tint = skillAccent, modifier = Modifier.size(16.dp).padding(end = 8.dp))
                                val name = (skill as? Map<*, *>)?.get("name") as? String ?: ""
                                Text(name, style = MaterialTheme.typography.bodySmall, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun HypothesisCard(
    hypothesis: DreamHypothesis,
    onTest: () -> Unit,
    onAdopt: () -> Unit,
    onDismiss: () -> Unit
) {
    var confirmAdoption by remember { mutableStateOf(false) }
    if (confirmAdoption) {
        AxonysDialog(
            title = "Adopter cette hypothèse ?",
            message = "Axonys créera l’objet proposé (${hypothesis.hypothesis_type}) avec les arguments du rêve. Tu pourras ensuite le mettre en pause ou l’annuler.",
            confirmLabel = "Adopter",
            dismissLabel = "Annuler",
            danger = false,
            onDismiss = { confirmAdoption = false },
            onConfirm = {
                confirmAdoption = false
                onAdopt()
            }
        )
    }
    val accent = AxonysColors.Amber
    val statusColor = when (hypothesis.status) {
        "proposed" -> accent
        "testing" -> MaterialTheme.colorScheme.secondary
        "adopted" -> AxonysColors.Emerald
        "dismissed" -> MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.6f)
        "expired" -> MaterialTheme.colorScheme.error
        else -> MaterialTheme.colorScheme.onSurfaceVariant
    }

    Card(
        modifier = Modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f)
        ),
        shape = RoundedCornerShape(12.dp)
    ) {
        Column(modifier = Modifier.padding(16.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Column {
                    Row(
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Badge(
                            label = dreamHypothesisTypeLabel(hypothesis.hypothesis_type),
                            color = accent.copy(alpha = 0.15f),
                            textColor = accent
                        )
                        Spacer(modifier = Modifier.width(8.dp))
                        Text(
                            hypothesis.title,
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.SemiBold,
                            color = MaterialTheme.colorScheme.onSurface
                        )
                    }
                    Text(
                        hypothesis.description,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis
                    )
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier.padding(top = 4.dp)
                    ) {
                        Badge(
                            label = hypothesisStatusLabel(hypothesis.status),
                            color = statusColor.copy(alpha = 0.15f),
                            textColor = statusColor
                        )
                        Spacer(modifier = Modifier.width(8.dp))
                        Text(
                            "Coût: ~${hypothesis.estimated_cost_tokens?.let { "${it} tokens" } ?: "?"} • Valeur: ${hypothesis.estimated_value ?: "?"}",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            }
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(top = 12.dp),
                horizontalArrangement = Arrangement.End
            ) {
                when (hypothesis.status) {
                    "proposed" -> {
                        TextButton(onClick = onTest) {
                            Text("Tester", color = accent)
                            Icon(Icons.Filled.PlayCircle, contentDescription = null, tint = accent, modifier = Modifier.padding(start = 4.dp))
                        }
                        TextButton(onClick = { confirmAdoption = true }) {
                            Text("Adopter", color = AxonysColors.Emerald)
                            Icon(Icons.Filled.CheckCircle, contentDescription = null, tint = AxonysColors.Emerald, modifier = Modifier.padding(start = 4.dp))
                        }
                        TextButton(onClick = onDismiss) {
                            Text("Ignorer", color = MaterialTheme.colorScheme.onSurfaceVariant)
                            Icon(Icons.Filled.Delete, contentDescription = null, tint = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(start = 4.dp))
                        }
                    }
                    "testing" -> {
                        TextButton(onClick = { confirmAdoption = true }) {
                            Text("Adopter", color = AxonysColors.Emerald)
                            Icon(Icons.Filled.CheckCircle, contentDescription = null, tint = AxonysColors.Emerald, modifier = Modifier.padding(start = 4.dp))
                        }
                        TextButton(onClick = onDismiss) {
                            Text("Ignorer", color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                    }
                    else -> {
                        TextButton(onClick = onDismiss) {
                            Text("Supprimer", color = MaterialTheme.colorScheme.error)
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun DiaryCard(entry: DreamDiaryEntry) {
    val accent = AxonysColors.Emerald
    Card(
        modifier = Modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f)
        ),
        shape = RoundedCornerShape(12.dp)
    ) {
        Column(modifier = Modifier.padding(16.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Column {
                    Row(
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Badge(
                            label = dreamPhaseLabel(entry.phase),
                            color = accent.copy(alpha = 0.15f),
                            textColor = accent
                        )
                        Spacer(modifier = Modifier.width(8.dp))
                        Text(
                            dreamDayLabel(entry.dream_date),
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.SemiBold,
                            color = MaterialTheme.colorScheme.onSurface
                        )
                    }
                    Text(
                        "${entry.promoted_count} promus • ${entry.merged_count} fusionnés • ${entry.superseded_count} remplacés",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }

            // Markdown content preview
            androidx.compose.foundation.text.BasicText(
                text = androidx.compose.ui.text.AnnotatedString(entry.content_md.take(300) + if (entry.content_md.length > 300) "…" else ""),
                style = androidx.compose.ui.text.TextStyle(
                    fontFamily = androidx.compose.ui.text.font.FontFamily.Monospace,
                    fontSize = 12.sp,
                    color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.8f)
                ),
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(top = 12.dp)
            )
        }
    }
}

@Composable
private fun EmptyIdeasState(onRefresh: () -> Unit) {
    val accent = MaterialTheme.colorScheme.primary
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(32.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center
    ) {
        Surface(
            shape = RoundedCornerShape(50.dp),
            color = accent.copy(alpha = 0.12f),
            modifier = Modifier.size(80.dp)
        ) {
            Icon(
                imageVector = Icons.Filled.LightbulbCircle,
                contentDescription = null,
                tint = accent,
                modifier = Modifier.size(40.dp)
            )
        }
        Spacer(modifier = Modifier.height(16.dp))
        Text(
            "Aucune idée pour l'instant",
            style = MaterialTheme.typography.headlineSmall,
            fontWeight = FontWeight.SemiBold,
            color = MaterialTheme.colorScheme.onSurface,
            textAlign = androidx.compose.ui.text.style.TextAlign.Center
        )
        Spacer(modifier = Modifier.height(8.dp))
        Text(
            "Le rêve d'Axonys tourne la nuit.\nLes candidats, patterns et hypothèses apparaîtront ici.",
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            textAlign = androidx.compose.ui.text.style.TextAlign.Center,
            lineHeight = 24.sp
        )
        Spacer(modifier = Modifier.height(24.dp))
        FilledTonalButton(
            onClick = onRefresh,
            colors = ButtonDefaults.buttonColors(
                containerColor = accent.copy(alpha = 0.15f),
                contentColor = accent
            )
        ) {
            Row(modifier = Modifier.padding(horizontal = 16.dp)) {
                Icon(Icons.Filled.Sync, contentDescription = null, tint = accent)
                Spacer(modifier = Modifier.width(8.dp))
                Text("Rafraîchir", color = accent)
            }
        }
    }
}

@Composable
private fun Badge(
    label: String,
    color: Color,
    textColor: Color
) {
    Surface(
        shape = RoundedCornerShape(4.dp),
        color = color,
        modifier = Modifier.padding(horizontal = 4.dp, vertical = 2.dp).padding(horizontal = 8.dp, vertical = 2.dp)
    ) {
        Text(
            label,
            style = MaterialTheme.typography.labelSmall.copy(
                fontFamily = androidx.compose.ui.text.font.FontFamily.Monospace,
                fontWeight = FontWeight.Bold
            ),
            color = textColor,
            modifier = Modifier.padding(horizontal = 8.dp, vertical = 2.dp)
        )
    }
}