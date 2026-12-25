package com.axonys.ai

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AccessTime
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.Checkbox
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.TimeInput
import androidx.compose.material3.TimePickerState
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp

import com.axonys.ai.ui.components.AxonysCard
import com.axonys.ai.ui.components.AxonysCaption
import com.axonys.ai.ui.components.AxonysPrimaryButton
import com.axonys.ai.ui.components.AxonysScreenTitle

/**
 * Écran d'onboarding Board : une question par page, barre de progression,
 * champ de saisie adapté au type de question, bouton "Passer" toujours
 * disponible, navigation Retour / Suivant.
 *
 * Ce composable est pur (pas d'accès réseau) : l'appelant alimente la question
 * courante et reçoit les réponses via les callbacks.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun TimePickerDialogWrapper(
    title: String,
    state: TimePickerState,
    onConfirm: () -> Unit,
    onDismiss: () -> Unit,
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        confirmButton = {
            Button(onClick = onConfirm) { Text("OK") }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("Annuler") }
        },
        title = { Text(title) },
        text = {
            // `TimeInput` (saisie HH:MM) plutôt que le cadran : il tient dans la
            // largeur d'un AlertDialog, contrairement au cadran qui se retrouve
            // rogné sur téléphone.
            TimeInput(
                state = state,
                modifier = Modifier.fillMaxWidth(),
            )
        }
    )
}

/** Champ horaire en lecture seule. Un vrai bouton, pas un `OutlinedTextField`
 *  cliquable : le champ texte avale le tap et le sélecteur ne s'ouvre jamais. */
@Composable
private fun TimeField(
    label: String,
    value: String,
    modifier: Modifier = Modifier,
    onClick: () -> Unit,
) {
    OutlinedButton(
        onClick = onClick,
        modifier = modifier,
        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 10.dp),
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = label,
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Text(
                text = value.ifBlank { "Choisir" },
                style = MaterialTheme.typography.bodyLarge,
            )
        }
        Icon(Icons.Filled.AccessTime, contentDescription = "Choisir l'heure")
    }
}

/** Parse une heure « HH:MM » (24 h) en couple (heure, minute), ou null si invalide. */
private fun parseClockTime(value: String): Pair<Int, Int>? {
    val parts = value.trim().split(":")
    if (parts.size != 2) return null
    val hour = parts[0].toIntOrNull() ?: return null
    val minute = parts[1].toIntOrNull() ?: return null
    if (hour !in 0..23 || minute !in 0..59) return null
    return hour to minute
}

/** Formate un état de sélecteur en « HH:MM » (24 h). */
@OptIn(ExperimentalMaterial3Api::class)
private fun formatClockTime(state: TimePickerState): String =
    "${state.hour.toString().padStart(2, '0')}:${state.minute.toString().padStart(2, '0')}"

/** Aligne le sélecteur sur une valeur « HH:MM » existante (sans effet si vide). */
@OptIn(ExperimentalMaterial3Api::class)
private fun TimePickerState.applyClockTime(value: String) {
    parseClockTime(value)?.let { (hour, minute) ->
        this.hour = hour
        this.minute = minute
    }
}

/** Sélecteur initialisé sur une valeur « HH:MM » (repli 08:00 si vide/invalide). */
@OptIn(ExperimentalMaterial3Api::class)
private fun timePickerStateFor(value: String): TimePickerState {
    val (hour, minute) = parseClockTime(value) ?: (8 to 0)
    return TimePickerState(initialHour = hour, initialMinute = minute, is24Hour = true)
}

/** Valeur par défaut du briefing (miroir de `backend/user_profile.py`). */
private fun defaultTimeFor(id: String): String = when (id) {
    "q_briefing" -> "08:00"
    else -> ""
}

/** Créneaux par défaut (miroir de `backend/user_profile.py`). */
private fun defaultRangeFor(id: String): Pair<String, String> = when (id) {
    "q_quiet_hours" -> "22:00" to "07:00"
    else -> "09:00" to "18:00"
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun OnboardingScreen(
    questionId: String,
    questionLabel: String,
    questionWhy: String,
    questionType: String = "text",
    options: List<String> = emptyList(),
    optionLabel: (String) -> String = { it },
    maxItems: Int? = null,
    currentAnswer: Any? = null,
    stepIndex: Int,
    totalSteps: Int,
    onAnswer: (Any?) -> Unit,
    onSkip: () -> Unit,
    onBack: () -> Unit,
    onNext: () -> Unit,
    isLoading: Boolean = false,
    isLastStep: Boolean = false,
) {
    val progress = (stepIndex + 1).toFloat() / totalSteps.coerceAtLeast(1)

    // État local de la réponse en cours, réinitialisé à chaque nouvelle question
    // (questionId comme keyForce pour reset quand la question change).
    var answerText by remember(questionId) { mutableStateOf("") }
    var selectedSingle by remember(questionId) { mutableStateOf<String?>(null) }
    var selectedMulti by remember(questionId) { mutableStateOf(mutableListOf<String>()) }

    // Créneaux horaires pré-remplis avec les valeurs par défaut du catalogue
    // backend : l'écran reste utilisable sans manipulation obligatoire, et le
    // bouton « Suivant » n'est plus bloqué par un 08:00 implicite.
    val (defaultStart, defaultEnd) = defaultRangeFor(questionId)
    val defaultTime = defaultTimeFor(questionId)
    var answerTime by remember(questionId) { mutableStateOf(defaultTime) }
    var timeStart by remember(questionId) { mutableStateOf(defaultStart) }
    var timeEnd by remember(questionId) { mutableStateOf(defaultEnd) }

    // Un `TimePickerState` par champ horaire. Il est déjà observable : inutile
    // de l'encapsuler dans un `mutableStateOf`.
    val timePickerState = remember(questionId) { timePickerStateFor(defaultTime) }
    val startPickerState = remember(questionId) { timePickerStateFor(defaultStart) }
    val endPickerState = remember(questionId) { timePickerStateFor(defaultEnd) }
    // Champ dont le sélecteur est ouvert : null, "time", "start" ou "end".
    var openTimePicker by remember(questionId) { mutableStateOf<String?>(null) }

    // Pré-remplir avec la réponse existante en mode édition (currentAnswer fourni).
    LaunchedEffect(currentAnswer) {
        if (currentAnswer != null) {
            when (questionType) {
                "text" -> {
                    if (answerText.isBlank()) answerText = currentAnswer as? String ?: ""
                }
                "time" -> {
                    (currentAnswer as? String)?.takeIf { it.isNotBlank() }?.let {
                        answerTime = it
                        timePickerState.applyClockTime(it)
                    }
                }
                "single" -> {
                    if (selectedSingle == null) selectedSingle = currentAnswer as? String
                }
                "multi" -> {
                    if (selectedMulti.isEmpty()) {
                        selectedMulti = (currentAnswer as? List<*>)?.mapNotNull { it as? String }?.toMutableList() ?: mutableListOf()
                    }
                }
                "range" -> {
                    val map = currentAnswer as? Map<*, *>
                    (map?.get("start") as? String)?.takeIf { it.isNotBlank() }?.let {
                        timeStart = it
                        startPickerState.applyClockTime(it)
                    }
                    (map?.get("end") as? String)?.takeIf { it.isNotBlank() }?.let {
                        timeEnd = it
                        endPickerState.applyClockTime(it)
                    }
                }
            }
        }
    }

    val hasAnswer: Boolean = when (questionType) {
        "text" -> answerText.isNotBlank()
        "single" -> selectedSingle != null
        "multi" -> selectedMulti.isNotEmpty()
        "time" -> answerTime.isNotBlank()
        "range" -> timeStart.isNotBlank() && timeEnd.isNotBlank()
        else -> false
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(16.dp)
            .verticalScroll(rememberScrollState()),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        // En-tête : titre + progression
        AxonysScreenTitle(
            title = "Bienvenue dans Axonys",
            subtitle = "Question ${stepIndex + 1} sur $totalSteps"
        )

        LinearProgressIndicator(
            progress = { progress },
            modifier = Modifier.fillMaxWidth()
        )

        Spacer(modifier = Modifier.height(24.dp))

        // Carte question + saisie
        AxonysCard {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(20.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Text(
                    text = questionLabel,
                    style = MaterialTheme.typography.titleLarge,
                    color = MaterialTheme.colorScheme.onSurface
                )
                Spacer(modifier = Modifier.height(8.dp))
                Text(
                    text = questionWhy,
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Spacer(modifier = Modifier.height(16.dp))

                // Champ de saisie selon le type de question
                when (questionType) {
                    "text" -> {
                        OutlinedTextField(
                            value = answerText,
                            onValueChange = { answerText = it },
                            label = { Text(text = "Ta réponse") },
                            placeholder = { Text(text = "Tapez ici…") },
                            singleLine = false,
                            maxLines = 3,
                            modifier = Modifier.fillMaxWidth()
                        )
                    }
                    "single" -> {
                        options.forEach { opt ->
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                RadioButton(
                                    selected = selectedSingle == opt,
                                    onClick = { selectedSingle = opt },
                                    colors = androidx.compose.material3.RadioButtonDefaults.colors(
                                        selectedColor = MaterialTheme.colorScheme.primary,
                                        unselectedColor = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                )
                                Text(text = optionLabel(opt), style = MaterialTheme.typography.bodyMedium)
                            }
                        }
                    }
                    "multi" -> {
                        if (options.isEmpty()) {
                            // Mode texte libre : jusqu'à max_items champs de saisie
                            Column(modifier = Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                // Afficher les objectifs déjà saisis
                                selectedMulti.forEachIndexed { index, value ->
                                    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                        OutlinedTextField(
                                            value = value,
                                            onValueChange = { newValue ->
                                                val newList = selectedMulti.toMutableList()
                                                newList[index] = newValue
                                                selectedMulti = newList
                                            },
                                            label = { Text(text = "Objectif ${index + 1}") },
                                            placeholder = { Text(text = "Ex: Apprendre Kotlin, Lancer mon projet, ...") },
                                            modifier = Modifier.weight(1f)
                                        )
                                        IconButton(onClick = {
                                            val newList = selectedMulti.toMutableList()
                                            newList.removeAt(index)
                                            selectedMulti = newList
                                        }) {
                                            Icon(Icons.Filled.Delete, contentDescription = "Supprimer", tint = MaterialTheme.colorScheme.error)
                                        }
                                    }
                                }
                                // Champ pour ajouter un nouvel objectif (visible si place dispo)
                                if (selectedMulti.size < (maxItems ?: 5)) {
                                    OutlinedTextField(
                                        value = answerText,
                                        onValueChange = { answerText = it },
                                        label = { Text(text = "Ajouter un objectif") },
                                        placeholder = { Text(text = "Tapez un objectif et validez (Entrée)") },
                                        modifier = Modifier.fillMaxWidth(),
                                        singleLine = true,
                                        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
                                        keyboardActions = KeyboardActions(onDone = {
                                            if (answerText.isNotBlank() && selectedMulti.size < (maxItems ?: 5)) {
                                                selectedMulti = (selectedMulti + answerText).toMutableList()
                                                answerText = ""
                                            }
                                        })
                                    )
                                }
                                // Indication visuelle du nombre d'objectifs max
                                if (selectedMulti.isEmpty()) {
                                    Text(
                                        text = "Vous pouvez ajouter jusqu'à ${maxItems ?: 3} objectifs",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.7f)
                                    )
                                }
                            }
                        } else {
                            // Mode choix multiples avec options prédéfinies (checkboxes)
                            options.forEach { opt ->
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Checkbox(
                                        checked = selectedMulti.contains(opt),
                                        onCheckedChange = { checked ->
                                            val newSet = selectedMulti.toMutableSet()
                                            if (checked) {
                                                if (newSet.size < (maxItems ?: Int.MAX_VALUE)) newSet += opt
                                            } else {
                                                newSet -= opt
                                            }
                                            selectedMulti = newSet.toMutableList()
                                        }
                                    )
                                    Text(text = optionLabel(opt), style = MaterialTheme.typography.bodyMedium)
                                }
                            }
                        }
                    }
                    "time" -> {
                        TimeField(
                            label = "Heure du briefing",
                            value = answerTime,
                            modifier = Modifier.fillMaxWidth(),
                            onClick = {
                                timePickerState.applyClockTime(answerTime)
                                openTimePicker = "time"
                            },
                        )
                        if (openTimePicker == "time") {
                            TimePickerDialogWrapper(
                                title = "Heure du briefing",
                                state = timePickerState,
                                onConfirm = {
                                    answerTime = formatClockTime(timePickerState)
                                    openTimePicker = null
                                },
                                onDismiss = { openTimePicker = null },
                            )
                        }
                    }
                    "range" -> {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            TimeField(
                                label = "Début",
                                value = timeStart,
                                modifier = Modifier.weight(1f),
                                onClick = {
                                    startPickerState.applyClockTime(timeStart)
                                    openTimePicker = "start"
                                },
                            )
                            TimeField(
                                label = "Fin",
                                value = timeEnd,
                                modifier = Modifier.weight(1f),
                                onClick = {
                                    endPickerState.applyClockTime(timeEnd)
                                    openTimePicker = "end"
                                },
                            )
                        }
                        if (openTimePicker == "start") {
                            TimePickerDialogWrapper(
                                title = "Heure de début",
                                state = startPickerState,
                                onConfirm = {
                                    timeStart = formatClockTime(startPickerState)
                                    openTimePicker = null
                                },
                                onDismiss = { openTimePicker = null },
                            )
                        }
                        if (openTimePicker == "end") {
                            TimePickerDialogWrapper(
                                title = "Heure de fin",
                                state = endPickerState,
                                onConfirm = {
                                    timeEnd = formatClockTime(endPickerState)
                                    openTimePicker = null
                                },
                                onDismiss = { openTimePicker = null },
                            )
                        }
                    }
                }

                Spacer(modifier = Modifier.height(16.dp))
                Row(
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    TextButton(onClick = onBack) {
                        Text(text = "Retour")
                    }
                    TextButton(onClick = onSkip) {
                        Text(text = "Passer")
                    }
                }
                Spacer(modifier = Modifier.height(8.dp))
                // Bouton d'action principale : désactivé tant qu'aucune réponse n'est saisie
                // (sauf si l'utilisateur choisit de passer via le bouton Passer ci-dessus).
                val buttonLabel = if (isLastStep) "Terminer" else "Suivant"
                AxonysPrimaryButton(
                    text = buttonLabel,
                    onClick = {
                        val valeur = when (questionType) {
                            "text" -> answerText.takeIf { it.isNotBlank() }
                            "single" -> selectedSingle
                            "multi" -> if (selectedMulti.isNotEmpty()) selectedMulti else null
                            "time" -> answerTime.takeIf { it.isNotBlank() }
                            "range" -> if (timeStart.isNotBlank() && timeEnd.isNotBlank()) mapOf("start" to timeStart, "end" to timeEnd) else null
                            else -> null
                        }
                        onAnswer(valeur)
                    },
                    enabled = !isLoading && hasAnswer,
                    modifier = Modifier.fillMaxWidth()
                )
            }
        }
    }
}