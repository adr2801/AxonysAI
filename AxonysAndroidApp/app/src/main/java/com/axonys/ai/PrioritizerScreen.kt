package com.axonys.ai

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.ui.platform.LocalContext
import androidx.compose.material3.TextButton
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.animation.slideInVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Close
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Text
import com.axonys.ai.ui.components.AxonysCaption
import com.axonys.ai.ui.components.AxonysEmptyState
import com.axonys.ai.ui.components.AxonysPrimaryButton
import com.axonys.ai.ui.components.AxonysRadii
import com.axonys.ai.ui.components.AxonysScreenTitle
import com.axonys.ai.ui.components.AxonysSection
import com.axonys.ai.ui.components.AxonysSliderRow
import com.axonys.ai.ui.components.AxonysSpacing
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.delay

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun PrioritizerScreen(
    iaPrioriseur: MlpPrioriseur,
    tasks: List<TaskItem>,
    onTasksChange: (List<TaskItem>) -> Unit,
    onTaskComplete: (TaskItem) -> Unit = {},
    onImpromptuBriefing: () -> Unit,
    onTaskDeadlineChange: (TaskItem, String?) -> Unit = { _, _ -> },
    onTaskDelete: (TaskItem) -> Unit = {},
    onTaskReminderChange: (TaskItem, Int) -> Unit = { _, _ -> },
    onTaskRepeatChange: (TaskItem, String?) -> Unit = { _, _ -> },
    focusedTaskId: Int? = null,
    onFocusedTaskShown: (Int) -> Unit = {}
) {
    val accentColor = if (MaterialTheme.colorScheme.background.luminance() > 0.5f) {
        Color(0xFFB39DDB)
    } else {
        MaterialTheme.colorScheme.primary
    }
    var taskName by remember { mutableStateOf("") }
    var deadline by remember { mutableStateOf<String?>(null) }
    var reminderMinutes by remember { mutableStateOf(15) }
    var repeatRule by remember { mutableStateOf<String?>(null) }
    var repeatUntil by remember { mutableStateOf<String?>(null) }
    val context = LocalContext.current
    var urgency by remember { mutableStateOf(5f) }
    var importance by remember { mutableStateOf(5f) }
    var duration by remember { mutableStateOf(5f) }
    var envy by remember { mutableStateOf(5f) }
    var energy by remember { mutableStateOf(5f) }
    val listState = androidx.compose.foundation.lazy.rememberLazyListState()
    var highlightedTaskId by remember { mutableStateOf<Int?>(null) }

    LaunchedEffect(focusedTaskId, tasks) {
        val targetId = focusedTaskId ?: return@LaunchedEffect
        val taskIndex = tasks.indexOfFirst { it.id == targetId }
        if (taskIndex >= 0) {
            listState.animateScrollToItem(taskIndex + 1)
            highlightedTaskId = targetId
            delay(2400)
            if (highlightedTaskId == targetId) highlightedTaskId = null
            onFocusedTaskShown(targetId)
        }
    }

    LazyColumn(
        state = listState,
        modifier = Modifier.fillMaxSize().padding(horizontal = AxonysSpacing.lg),
        verticalArrangement = Arrangement.spacedBy(AxonysSpacing.sm),
        contentPadding = PaddingValues(top = AxonysSpacing.lg, bottom = AxonysSpacing.xl)
    ) {
        item {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                AxonysScreenTitle(
                    title = "Priorités",
                    subtitle = "Organisez votre journée",
                    modifier = Modifier.weight(1f)
                )
            }
            Spacer(modifier = Modifier.height(AxonysSpacing.lg))
            AxonysPrimaryButton(
                text = "Briefing impromptu",
                onClick = { onImpromptuBriefing() },
                modifier = Modifier.fillMaxWidth().height(56.dp)
            )
            Spacer(modifier = Modifier.height(AxonysSpacing.md))
            OutlinedTextField(
                value = taskName,
                onValueChange = { taskName = it },
                label = { Text("Nouvelle tâche...") },
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(AxonysRadii.card),
                singleLine = true,
                colors = OutlinedTextFieldDefaults.colors(
                    focusedTextColor = MaterialTheme.colorScheme.onSurface,
                    unfocusedTextColor = MaterialTheme.colorScheme.onSurface,
                    focusedBorderColor = accentColor,
                    unfocusedBorderColor = MaterialTheme.colorScheme.outlineVariant,
                    focusedLabelColor = MaterialTheme.colorScheme.primary,
                    unfocusedLabelColor = MaterialTheme.colorScheme.onSurfaceVariant,
                    cursorColor = MaterialTheme.colorScheme.primary
                )
            )
            Spacer(modifier = Modifier.height(AxonysSpacing.lg))
            AxonysSliderRow("Urgence", urgency, accentColor) { urgency = it }
            AxonysSliderRow("Importance", importance, accentColor) { importance = it }
            AxonysSliderRow("Durée", duration, accentColor) { duration = it }
            AxonysSliderRow("Envie", envy, accentColor) { envy = it }
            AxonysSliderRow("Énergie", energy, accentColor) { energy = it }
            TextButton(onClick = { pickTaskDeadline(context) { deadline = it } }) {
                Text(deadline?.let(TaskDeadlineCodec::display) ?: "Ajouter une échéance (facultatif)")
            }
            if (deadline != null) TextButton(onClick = { deadline = null }) { Text("Sans échéance") }
            TextButton(onClick = {
                val presets = TaskReminderLabels.PRESETS_MINUTES
                val next = presets.getOrNull(presets.indexOf(reminderMinutes) + 1) ?: presets.first()
                reminderMinutes = next
            }) {
                Text("Rappel : ${TaskReminderLabels.reminderLabel(reminderMinutes)}")
            }
            TextButton(onClick = {
                repeatRule = when (repeatRule) {
                    null -> "daily"
                    "daily" -> "weekly"
                    "weekly" -> "monthly"
                    else -> null
                }
                if (repeatRule == null) repeatUntil = null
            }) {
                Text("Répéter : ${TaskReminderLabels.repeatLabel(repeatRule)}")
            }
            if (repeatRule != null) {
                TextButton(onClick = { pickTaskDeadline(context) { repeatUntil = it } }) {
                    Text(repeatUntil?.let { "Jusqu'au ${TaskDeadlineCodec.display(it)}" } ?: "Jusqu'au… (facultatif)")
                }
                if (repeatUntil != null) TextButton(onClick = { repeatUntil = null }) { Text("Sans fin") }
            }
            AxonysPrimaryButton(
                text = "Ajouter à mes priorités",
                onClick = {
                    if (taskName.isNotBlank()) {
                        val score = iaPrioriseur.forward(urgency.toDouble(), importance.toDouble(), duration.toDouble(), envy.toDouble(), energy.toDouble())
                        val newList = (tasks + TaskItem(
                            name = taskName,
                            due_at = deadline,
                            score = score * 100,
                            urgency = urgency.toInt(),
                            importance = importance.toInt(),
                            duration = duration.toInt(),
                            envy = envy.toInt(),
                            energy = energy.toInt(),
                            reminder_minutes_before = TaskReminderLabels.sanitize(reminderMinutes),
                            repeat_rule = TaskReminderLabels.sanitizeRepeat(repeatRule),
                            repeat_until = repeatUntil
                        )).sortedByDescending { it.score ?: 0.0 }
                        onTasksChange(newList)
                        taskName = ""
                        deadline = null
                        reminderMinutes = 15
                        repeatRule = null
                        repeatUntil = null
                    }
                },
                modifier = Modifier.fillMaxWidth().height(56.dp).padding(top = AxonysSpacing.sm)
            )
            Spacer(modifier = Modifier.height(AxonysSpacing.xl))
            AxonysSection(title = "Votre liste", count = tasks.size.takeIf { it > 0 }) {
                if (tasks.isEmpty()) {
                    AxonysEmptyState(
                        title = "Aucune priorité",
                        subtitle = "Ajoutez votre première tâche ci-dessus."
                    )
                }
            }
            Spacer(modifier = Modifier.height(AxonysSpacing.sm))
        }
        itemsIndexed(
            items = tasks,
            // Clé stable sans index : le tri ne casse plus l'animation/l'état.
            key = { _, task ->
                task.id?.toString() ?: task.localId.takeIf { it.isNotBlank() } ?: "task_${task.hashCode()}"
            }
        ) { _, task ->
            AnimatedVisibility(visible = true, enter = slideInVertically() + fadeIn(), exit = shrinkVertically() + fadeOut()) {
                TaskCard(
                    task, onTaskDeadlineChange, { onTaskComplete(task) }, { onTaskDelete(task) },
                    onTaskReminderChange, onTaskRepeatChange,
                    highlighted = task.id != null && task.id == highlightedTaskId
                )
            }
        }
    }
}

@Composable
fun TaskCard(
    task: TaskItem,
    onDeadlineChange: (TaskItem, String?) -> Unit = { _, _ -> },
    onComplete: () -> Unit = {},
    onDelete: () -> Unit = {},
    onReminderChange: (TaskItem, Int) -> Unit = { _, _ -> },
    onRepeatChange: (TaskItem, String?) -> Unit = { _, _ -> },
    highlighted: Boolean = false
) {
    val context = LocalContext.current
    val taskScore = task.score ?: 0.0
    // Barre de score : rouge système si urgent, ambre si moyen, zinc si bas
    // (une basse priorité n'est pas un succès : adieu le vert néon).
    val accentColor = when {
        taskScore >= 70 -> MaterialTheme.colorScheme.error
        taskScore >= 40 -> com.axonys.ai.ui.components.AxonysColors.Amber
        else -> MaterialTheme.colorScheme.onSurfaceVariant
    }
    com.axonys.ai.ui.components.AxonysCard(
        modifier = Modifier.fillMaxWidth().padding(vertical = AxonysSpacing.xs).then(
            if (highlighted) Modifier.border(
                2.dp, MaterialTheme.colorScheme.primary,
                RoundedCornerShape(AxonysRadii.card)
            ) else Modifier
        )
    ) {
        Row(modifier = Modifier.fillMaxWidth().height(IntrinsicSize.Min), verticalAlignment = Alignment.CenterVertically) {
            Box(modifier = Modifier.fillMaxHeight().width(4.dp).background(accentColor))
            Row(modifier = Modifier.padding(AxonysSpacing.md).weight(1f), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        task.name ?: "Sans titre",
                        fontWeight = FontWeight.SemiBold,
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurface,
                        maxLines = 2
                    )
                    Spacer(modifier = Modifier.height(2.dp))
                    Text(
                        "● ${(task.score ?: 0.0).toInt()}% prioritaire",
                        style = MaterialTheme.typography.bodySmall.copy(fontFamily = androidx.compose.ui.text.font.FontFamily.Monospace),
                        color = accentColor
                    )
                    task.due_at?.let { AxonysCaption(text = TaskDeadlineCodec.display(it)) }
                    AxonysCaption(text = "Rappel : ${TaskReminderLabels.reminderLabel(task.reminder_minutes_before)}")
                    task.repeat_rule?.let { AxonysCaption(text = "↻ ${TaskReminderLabels.repeatLabel(it)}") }
                    task.repeat_until?.let { AxonysCaption(text = "Jusqu'au ${TaskDeadlineCodec.display(it)}") }
                    if (task.id != null) {
                        Row {
                            TextButton(onClick = { pickTaskDeadline(context) { onDeadlineChange(task, it) } }, contentPadding = PaddingValues(0.dp)) { Text("Échéance", style = MaterialTheme.typography.labelSmall) }
                            if (task.due_at != null) {
                                Spacer(modifier = Modifier.width(8.dp))
                                TextButton(onClick = { onDeadlineChange(task, null) }, contentPadding = PaddingValues(0.dp)) { Text("Retirer", style = MaterialTheme.typography.labelSmall) }
                            }
                        }
                        Row {
                            TextButton(onClick = {
                                val presets = TaskReminderLabels.PRESETS_MINUTES
                                val next = presets.getOrNull(presets.indexOf(task.reminder_minutes_before) + 1) ?: presets.first()
                                onReminderChange(task, next)
                            }, contentPadding = PaddingValues(0.dp)) { Text("Rappel", style = MaterialTheme.typography.labelSmall) }
                            Spacer(modifier = Modifier.width(8.dp))
                            TextButton(onClick = {
                                onRepeatChange(task, when (task.repeat_rule) {
                                    null -> "daily"
                                    "daily" -> "weekly"
                                    "weekly" -> "monthly"
                                    else -> null
                                })
                            }, contentPadding = PaddingValues(0.dp)) { Text(if (task.repeat_rule == null) "Répéter" else "↻", style = MaterialTheme.typography.labelSmall) }
                            if (task.repeat_rule != null) {
                                Spacer(modifier = Modifier.width(8.dp))
                                TextButton(onClick = { onRepeatChange(task, null) }, contentPadding = PaddingValues(0.dp)) { Text("Stop", style = MaterialTheme.typography.labelSmall) }
                            }
                        }
                    }
                }
                Row(horizontalArrangement = Arrangement.spacedBy(AxonysSpacing.xs)) {
                    if (task.status != "completed") {
                        IconButton(
                            onClick = onComplete,
                            modifier = Modifier.size(32.dp).background(
                                MaterialTheme.colorScheme.primary.copy(alpha = 0.12f), CircleShape
                            )
                        ) {
                            Icon(
                                imageVector = Icons.Filled.Check,
                                contentDescription = "Marquer comme faite",
                                tint = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.size(16.dp)
                            )
                        }
                    }
                    IconButton(
                        onClick = onDelete,
                        modifier = Modifier.size(32.dp).background(
                            MaterialTheme.colorScheme.error.copy(alpha = 0.10f), CircleShape
                        )
                    ) {
                        Icon(
                            imageVector = Icons.Filled.Close,
                            contentDescription = "Supprimer la tâche",
                            tint = MaterialTheme.colorScheme.error,
                            modifier = Modifier.size(16.dp)
                        )
                    }
                }
            }
        }
    }
}
