package com.axonys.ai

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.axonys.ai.ui.components.AxonysEmptyState
import androidx.compose.ui.text.font.FontFamily
import com.axonys.ai.ui.components.AxonysOutlinedButton
import com.axonys.ai.ui.components.AxonysPrimaryButton
import com.axonys.ai.ui.components.AxonysStatusChip
import com.axonys.ai.ui.components.AxonysTone
import kotlinx.coroutines.delay

private val FOCUS_PRESETS_MINUTES = listOf(15, 25, 50)

/**
 * Phase F — mode Focus : une seule tâche à la fois, plein écran minimal.
 * Minuteur optionnel (fin = message, jamais de clôture automatique),
 * sortie en un geste. Les urgences trient, l'humain décide.
 */
@Composable
fun FocusScreen(
    viewModel: MainViewModel,
    onDismiss: () -> Unit,
    onOpenPriorities: () -> Unit = {}
) {
    val pending = viewModel.prioritizedTasks
        .filter { it.status == "pending" }
        .sortedWith(compareByDescending<TaskItem> { it.urgency }.thenByDescending { it.score ?: 0.0 })
    var index by remember { mutableIntStateOf(0) }
    val safeIndex = index.coerceIn(0, (pending.size - 1).coerceAtLeast(0))
    val task = pending.getOrNull(safeIndex)

    var presetMinutes by remember { mutableIntStateOf(25) }
    var remainingSeconds by remember { mutableIntStateOf(25 * 60) }
    var running by remember { mutableStateOf(false) }
    var finished by remember { mutableStateOf(false) }

    LaunchedEffect(pending.isEmpty()) {
        if (pending.isEmpty()) index = 0
    }

    LaunchedEffect(task?.localId, presetMinutes) {
        remainingSeconds = presetMinutes * 60
        running = false
        finished = false
    }
    LaunchedEffect(running) {
        while (running && remainingSeconds > 0) {
            delay(1_000)
            remainingSeconds--
        }
        if (running && remainingSeconds <= 0) {
            running = false
            finished = true
        }
    }

    Box(
        modifier = Modifier.fillMaxSize()
            .background(MaterialTheme.colorScheme.background)
            .padding(24.dp)
    ) {
        Column(modifier = Modifier.fillMaxSize()) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(modifier = Modifier.weight(1f)) {
                    Text("Focus", style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
                    Text(
                        if (pending.isEmpty()) "Aucune tâche en attente."
                        else "Tâche ${safeIndex + 1} sur ${pending.size}",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                TextButton(onClick = onDismiss) { Text("Quitter") }
            }
            Spacer(modifier = Modifier.height(24.dp))
            if (task == null) {
                AxonysEmptyState(
                    title = "Rien en attente",
                    subtitle = "Ajoute une tâche ou profite du calme.",
                    actionLabel = "Voir les priorités",
                    onAction = { onDismiss(); onOpenPriorities() }
                )
            } else {
                Text(
                    task.name ?: "Sans titre",
                    style = MaterialTheme.typography.headlineSmall,
                    fontWeight = FontWeight.SemiBold
                )
                Spacer(modifier = Modifier.height(8.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    if (task.urgency >= 8) {
                        AxonysStatusChip(text = "Urgent", tone = AxonysTone.Error)
                    }
                    task.due_at?.let {
                        AxonysStatusChip(
                            text = formatRelativeTimestamp(it) ?: it,
                            tone = AxonysTone.Info
                        )
                    }
                }
                Spacer(modifier = Modifier.height(32.dp))
                Text(
                    "%02d:%02d".format(remainingSeconds / 60, remainingSeconds % 60),
                    fontSize = 60.sp,
                    fontWeight = FontWeight.Bold,
                    fontFamily = FontFamily.Monospace,
                    color = MaterialTheme.colorScheme.onBackground,
                    modifier = Modifier.align(Alignment.CenterHorizontally)
                )
                Spacer(modifier = Modifier.height(8.dp))
                Row(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    modifier = Modifier.align(Alignment.CenterHorizontally)
                ) {
                    FOCUS_PRESETS_MINUTES.forEach { minutes ->
                        FilterChip(
                            selected = presetMinutes == minutes && !running,
                            onClick = { presetMinutes = minutes },
                            label = { Text("$minutes min") }
                        )
                    }
                }
                if (finished) {
                    Text(
                        "Temps écoulé — à toi de décider.",
                        color = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.align(Alignment.CenterHorizontally)
                    )
                }
                Spacer(modifier = Modifier.height(16.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    AxonysOutlinedButton(
                        text = if (running) "Pause" else "Démarrer",
                        onClick = { running = !running },
                        modifier = Modifier.weight(1f)
                    )
                    AxonysOutlinedButton(
                        text = "Réinitialiser",
                        onClick = {
                            remainingSeconds = presetMinutes * 60
                            running = false
                            finished = false
                        },
                        modifier = Modifier.weight(1f)
                    )
                }
                Spacer(modifier = Modifier.height(8.dp))
                AxonysPrimaryButton(
                    text = "C’est fait",
                    onClick = {
                        viewModel.completeTask(task)
                        finished = false
                    },
                    modifier = Modifier.fillMaxWidth()
                )
                Spacer(modifier = Modifier.height(8.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    AxonysOutlinedButton(
                        text = "Précédente",
                        onClick = { index = (safeIndex - 1).coerceAtLeast(0); finished = false },
                        enabled = safeIndex > 0,
                        modifier = Modifier.weight(1f)
                    )
                    AxonysOutlinedButton(
                        text = "Suivante",
                        onClick = { index = safeIndex + 1; finished = false },
                        enabled = safeIndex < pending.size - 1,
                        modifier = Modifier.weight(1f)
                    )
                }
            }
        }
    }
}
