package com.axonys.ai

import android.Manifest
import android.app.TimePickerDialog
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.Checkbox
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import com.axonys.ai.ui.components.AxonysCard
import com.axonys.ai.ui.components.AxonysSlider
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import java.util.Locale

data class AgentPanelOverviewState(
    val status: String,
    val enabled: Boolean,
    val autonomyEnabled: Boolean,
    val signedIn: Boolean,
    val pending: Boolean = false,
    val statusMessage: String? = null
)

@Composable
internal fun AgentPanelOverviewContent(
    state: AgentPanelOverviewState,
    onEnabledChange: (Boolean) -> Unit,
    onAutonomyChange: (Boolean) -> Unit
) {
    Text("Ton agent cloud", style = MaterialTheme.typography.titleLarge, fontWeight = androidx.compose.ui.text.font.FontWeight.Bold)
    Text(state.status, maxLines = 2, overflow = TextOverflow.Ellipsis)
    Row(verticalAlignment = Alignment.CenterVertically) {
        Text("Autoriser l’agent", modifier = Modifier.weight(1f))
        com.axonys.ai.ui.components.AxonysSwitch(
            checked = state.enabled,
            enabled = state.signedIn,
            onCheckedChange = onEnabledChange
        )
    }
    Row(verticalAlignment = Alignment.CenterVertically) {
        Column(modifier = Modifier.weight(1f)) {
            Text("Autonomie bornée")
            Text(
                if (state.autonomyEnabled) "Certaines actions Axonys limitées peuvent être appliquées automatiquement, comme le découpage d’une tâche. Les actions Workspace restent soumises à confirmation."
                else "Mode consultatif : les propositions attendent ton choix.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
        com.axonys.ai.ui.components.AxonysSwitch(
            checked = state.autonomyEnabled,
            enabled = state.signedIn,
            onCheckedChange = onAutonomyChange
        )
    }
    if (state.pending) {
        Text(
            "Changement en attente : le serveur ne l’applique qu’après synchronisation.",
            maxLines = 2,
            overflow = TextOverflow.Ellipsis
        )
    }
    state.statusMessage?.let {
        Text(
            it,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            maxLines = 4,
            overflow = TextOverflow.Ellipsis
        )
    }
}

@Composable
internal fun AgentPanelDisclosure(
    label: String,
    expanded: Boolean,
    onToggle: () -> Unit
) {
    TextButton(onClick = onToggle) {
        Text(if (expanded) "Masquer $label" else label)
    }
}

@Composable
fun AgentControlPanel(viewModel: MainViewModel) {
    val context = LocalContext.current
    // Panneau « Supprimer mes données cloud » retiré : l'export JSON couvre
    // l'accès aux données ; l'effacement reste disponible côté ViewModel/route
    // sur demande explicite (droit à l'effacement préservé, sans panneau dédié).
    var confirmFeedbackClear by remember { mutableStateOf(false) }
    var showDeliveryOptions by remember { mutableStateOf(false) }
    var showFeedbackDetails by remember { mutableStateOf(false) }
    var showResponsibilities by remember { mutableStateOf(false) }
    var showLocalAndActivity by remember { mutableStateOf(false) }
    var responsibilityTitle by remember { mutableStateOf("") }
    var responsibilityOutcome by remember { mutableStateOf("") }
    var budget by remember(viewModel.agentDailyLimit) { mutableStateOf(viewModel.agentDailyLimit.toFloat()) }
    val signedIn = AgentSettingsOutbox.owner(context) != null
    val localFallbackPermissions = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions()
    ) { permissions ->
        if (permissions.values.all { it }) viewModel.updateLocalFallbackEnabled(true)
    }
    LaunchedEffect(Unit) { viewModel.syncCloudAgentSettings(); viewModel.refreshAgentActivity() }
    LaunchedEffect(viewModel.responsibilityFormClearSignal) {
        if (viewModel.responsibilityFormClearSignal > 0) {
            responsibilityTitle = ""
            responsibilityOutcome = ""
        }
    }

    if (confirmFeedbackClear) com.axonys.ai.ui.components.AxonysDialog(
        onDismiss = { confirmFeedbackClear = false },
        title = "Effacer les retours ?",
        message = "Tous les retours enregistrés pour ton compte seront supprimés. Les propositions ne seront pas modifiées.",
        confirmLabel = "Effacer",
        onConfirm = {
            confirmFeedbackClear = false
            viewModel.clearAgentFeedback()
        },
        dismissLabel = "Garder",
        danger = true
    )

    com.axonys.ai.ui.components.AxonysCard(modifier = Modifier.padding(vertical = 12.dp)) {
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            AgentPanelOverviewContent(
                state = AgentPanelOverviewState(
                    status = when {
                viewModel.agentSettingsPending -> "Modification locale en attente"
                !viewModel.agentSettingsLoaded -> "État serveur non confirmé"
                viewModel.agentReadiness == null -> "Réglages chargés, exécution serveur non confirmée"
                viewModel.agentReadiness?.delivery_enabled == false -> "Serveur en pause globale"
                viewModel.agentReadiness?.background_enabled == false -> "Boucles cloud désactivées sur le serveur"
                viewModel.agentReadiness?.shadow_mode == true -> "Observation cloud · aucune notification envoyée"
                viewModel.cloudAgentEnabled -> "Actif même lorsque l’app est fermée"
                else -> "Agent en pause"
                    },
                    enabled = viewModel.cloudAgentEnabled,
                    autonomyEnabled = viewModel.agentAutonomousMode,
                    signedIn = signedIn,
                    pending = viewModel.agentSettingsPending,
                    statusMessage = viewModel.agentStatusMessage
                ),
                onEnabledChange = viewModel::updateCloudAgentEnabled,
                onAutonomyChange = viewModel::updateAgentAutonomousMode
            )
            Text("Sources : tâches Axonys et agenda Google. Workspace reste en lecture seule; Axonys prépare des suggestions, sans modifier tes données.", style = MaterialTheme.typography.bodySmall)
            if (com.google.firebase.FirebaseApp.getApps(context).isEmpty()) Text("FCM non configuré sur cet appareil : l’activité reste consultable dans l’app.", style = MaterialTheme.typography.bodySmall)
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("Limite de notifications", modifier = Modifier.weight(1f))
                com.axonys.ai.ui.components.AxonysSwitch(checked = viewModel.agentDailyLimit == -1, enabled = signedIn,
                    onCheckedChange = { unlimited ->
                        if (unlimited) viewModel.updateAgentDailyLimit(-1)
                        else viewModel.updateAgentDailyLimit(budget.toInt().coerceAtLeast(1))
                    })
            }
            Text(if (viewModel.agentDailyLimit == -1) "Aucune limite quotidienne" else "Maximum : ${viewModel.agentDailyLimit} notifications par jour")
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(modifier = Modifier.weight(1f)) {
                    Text("Mode discret")
                    Text(
                        "1 notification par jour, le reste au digest du soir.",
                        style = MaterialTheme.typography.bodySmall
                    )
                }
                com.axonys.ai.ui.components.AxonysSwitch(checked = viewModel.agentDiscreteMode, enabled = signedIn,
                    onCheckedChange = viewModel::updateAgentDiscreteMode)
            }
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(modifier = Modifier.weight(1f)) {
                    Text("Notifs « c'est fait » personnalisées")
                    Text(
                        "Enrichies depuis tes serveurs MCP (lecture seule) avec reformulation sobre. Mode discret = sobre.",
                        style = MaterialTheme.typography.bodySmall
                    )
                }
                com.axonys.ai.ui.components.AxonysSwitch(checked = viewModel.agentNotifPersonalized, enabled = signedIn,
                    onCheckedChange = viewModel::updateAgentNotifPersonalized)
            }
            if (viewModel.agentDailyLimit != -1) {
                AxonysSlider(
                    value = budget,
                    onValueChange = { budget = it },
                    valueRange = 0f..50f,
                    steps = 49,
                    enabled = signedIn,
                    onValueChangeFinished = { viewModel.updateAgentDailyLimit(budget.toInt()) },
                    activeColor = MaterialTheme.colorScheme.primary
                )
            }
            AgentPanelDisclosure("Options de livraison", showDeliveryOptions) {
                showDeliveryOptions = !showDeliveryOptions
            }
            if (showDeliveryOptions) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text("Horaires silencieux")
                        Text(
                            if (viewModel.agentQuietStart != null)
                                "Aucune notification entre ${viewModel.agentQuietStart?.take(5)} et ${viewModel.agentQuietEnd?.take(5)}."
                            else "Désactivés : les notifications arrivent à tout moment.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    com.axonys.ai.ui.components.AxonysSwitch(checked = viewModel.agentQuietStart != null, enabled = signedIn, onCheckedChange = {
                        if (it) viewModel.updateAgentQuietHours("22:00:00", "08:00:00") else viewModel.updateAgentQuietHours(null, null)
                    })
                }
                if (viewModel.agentQuietStart != null) {
                    Row {
                        TextButton(onClick = {
                            TimePickerDialog(context, { _, hour, minute ->
                                viewModel.updateAgentQuietHours(String.format(Locale.US, "%02d:%02d:00", hour, minute), viewModel.agentQuietEnd ?: "08:00:00")
                            }, 22, 0, true).show()
                        }) { Text("Début ${viewModel.agentQuietStart?.take(5)}") }
                        TextButton(onClick = {
                            TimePickerDialog(context, { _, hour, minute ->
                                viewModel.updateAgentQuietHours(viewModel.agentQuietStart ?: "22:00:00", String.format(Locale.US, "%02d:%02d:00", hour, minute))
                            }, 8, 0, true).show()
                        }) { Text("Fin ${viewModel.agentQuietEnd?.take(5)}") }
                    }
                }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text("Notifications push sur cet appareil")
                        Text(
                            "Reçois les alertes même app fermée. Réglage par appareil uniquement.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    com.axonys.ai.ui.components.AxonysSwitch(checked = viewModel.agentPushEnabled, enabled = signedIn, onCheckedChange = viewModel::updateAgentPushEnabled)
                }
                TextButton(onClick = {
                    context.startActivity(Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS).putExtra(Settings.EXTRA_APP_PACKAGE, context.packageName))
                }) { Text("Vérifier les autorisations Android") }
            }
            AgentPanelDisclosure("Retours et mesures", showFeedbackDetails) {
                showFeedbackDetails = !showFeedbackDetails
            }
            if (showFeedbackDetails) {
            Text("Tes retours", style = MaterialTheme.typography.titleMedium)
            Text("Retours mémorisés · ${viewModel.agentFeedbackSummary.period_days} jours",
                style = MaterialTheme.typography.labelLarge)
            Text("Ces compteurs servent à ajuster les suggestions de ce compte. Ils ne réentraînent pas le modèle.",
                style = MaterialTheme.typography.bodySmall)
            if (viewModel.agentFeedbackSummary.items.isEmpty()) {
                Text("Aucun retour enregistré.", style = MaterialTheme.typography.bodySmall)
            } else {
                viewModel.agentFeedbackSummary.items.forEach { item ->
                    Text(
                        "${agentFeedbackSourceLabel(item.source)} · " +
                            "${agentFeedbackCounterLabel(item.label)} : ${item.count}",
                        style = MaterialTheme.typography.bodySmall
                    )
                }
                TextButton(
                    onClick = { confirmFeedbackClear = true },
                    enabled = signedIn && !viewModel.agentFeedbackClearPending
                ) {
                    Text(if (viewModel.agentFeedbackClearPending) "Effacement…" else "Effacer mes retours")
                }
            }
            if (viewModel.agentFeedbackSummary.proposal_outcomes.isNotEmpty()) {
                Text("Résultats des propositions", style = MaterialTheme.typography.labelLarge)
                viewModel.agentFeedbackSummary.proposal_outcomes.forEach { item ->
                    Text(
                        "${agentProposalOutcomeLabel(item.status)} : ${item.count}",
                        style = MaterialTheme.typography.bodySmall
                    )
                }
            }
            val evaluationMetrics = viewModel.agentFeedbackSummary.event_evaluations
            if (evaluationMetrics.jobs > 0) {
                Text("Évaluations événementielles", style = MaterialTheme.typography.labelLarge)
                Text(
                    "${evaluationMetrics.events} événements · ${evaluationMetrics.proposed} propositions · " +
                        "${evaluationMetrics.failed} échecs · ${evaluationMetrics.shadow_jobs} en shadow",
                    style = MaterialTheme.typography.bodySmall
                )
            }
            viewModel.accountMetrics?.let { metrics ->
                Text("Mesures · ${metrics.period_days} jours", style = MaterialTheme.typography.titleMedium)
                val doneResp = metrics.responsibilities["completed"] ?: 0
                val deadJobs = metrics.jobs["dead"] ?: 0
                val fallbacks = metrics.jobs["briefing_fallbacks"] ?: 0
                Text(
                    "$doneResp responsabilité(s) terminée(s) · $deadJobs travail(s) en échec · " +
                        "$fallbacks briefing(s) de secours.",
                    style = MaterialTheme.typography.bodySmall
                )
                // T6 : sandbox par outil (lecture web, navigateur) pour la semaine d'observation.
                val byTool = (metrics.sandbox["by_tool"] as? Map<*, *>)
                    ?.entries
                    ?.mapNotNull { (k, v) -> (v as? Number)?.let { "$k : ${it.toInt()}" } }
                    ?.sorted()
                    ?.joinToString(" · ")
                if (!byTool.isNullOrBlank()) {
                    Text(
                        "Sandbox : $byTool.",
                        style = MaterialTheme.typography.bodySmall
                    )
                }
            }
            // T16b : rythme observé (compteurs déterministes, jamais d'inférence opaque).
            val profile = viewModel.agentWorkingProfile
            if (profile.isNotEmpty()) {
                val done = (profile["steps_completed"] as? Number)?.toInt() ?: 0
                val waiting = (profile["steps_wait_user"] as? Number)?.toInt() ?: 0
                Text(
                    "Rythme observé : $done étape(s) terminée(s), $waiting en attente de toi.",
                    style = MaterialTheme.typography.bodySmall
                )
            }
            }
            AgentPanelDisclosure("Responsabilités confiées", showResponsibilities) {
                showResponsibilities = !showResponsibilities
            }
            if (showResponsibilities) {
            // Saisie manuelle repliée (usage expert) : le parcours principal est
            // la progression autonome, pas ce formulaire.
            var showManualResponsibility by remember { mutableStateOf(false) }
            TextButton(onClick = { showManualResponsibility = !showManualResponsibility }) {
                Text(if (showManualResponsibility) "Masquer la saisie manuelle" else "Confier manuellement (expert)")
            }
            if (showManualResponsibility) {
                OutlinedTextField(
                    value = responsibilityTitle,
                    onValueChange = { responsibilityTitle = it.take(160) },
                    label = { Text("Objectif") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                OutlinedTextField(
                    value = responsibilityOutcome,
                    onValueChange = { responsibilityOutcome = it.take(500) },
                    label = { Text("Résultat attendu") },
                    minLines = 2,
                    maxLines = 4,
                    modifier = Modifier.fillMaxWidth()
                )
                Button(
                    onClick = { viewModel.createResponsibility(responsibilityTitle, responsibilityOutcome) },
                    enabled = signedIn && viewModel.cloudAgentEnabled && !viewModel.responsibilityCreatePending &&
                        responsibilityTitle.isNotBlank() && responsibilityOutcome.isNotBlank(),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text(if (viewModel.responsibilityCreatePending) "Envoi…" else "Confier à Axonys")
                }
                Text(
                    "Cette première version prépare un plan depuis ton texte uniquement. Elle ne lit pas Gmail, Calendar ou Drive et n’exécute aucune action externe.",
                    style = MaterialTheme.typography.bodySmall
                )
            }
            if (viewModel.agentResponsibilities.isEmpty()) {
                Text("Aucune responsabilité confiée.", style = MaterialTheme.typography.bodySmall)
            }
            viewModel.agentResponsibilities.take(10).forEach { responsibility ->
                Column(modifier = Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text(responsibility.title, style = MaterialTheme.typography.titleSmall)
                    Text(responsibility.expected_outcome, style = MaterialTheme.typography.bodySmall)
                    Text(
                        when (responsibility.status) {
                            "planning" -> "Préparation en cours"
                            "active" -> "En cours"
                            "paused" -> "En pause"
                            "waiting_for_user" -> "En attente de toi"
                            "completed" -> "Terminée"
                            "failed" -> "Préparation échouée; tu peux la relancer"
                            "cancelled" -> "Annulée"
                            else -> "État inconnu"
                        },
                        style = MaterialTheme.typography.labelMedium
                    )
                    // Plan = les étapes qu'Axonys suit seul, app fermée. Cocher =
                    // valider une étape (ou la rouvrir) ; Axonys prévient quand
                    // il attend une précision au lieu d'avancer.
                    if (responsibility.steps.isNotEmpty()) {
                        val doneCount = responsibility.steps.count { it.completed }
                        Text(
                            "Plan préparé par Axonys ($doneCount/${responsibility.steps.size}) :",
                            style = MaterialTheme.typography.labelMedium
                        )
                    }
                    responsibility.steps.forEach { step ->
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Checkbox(
                                checked = step.completed,
                                enabled = responsibility.status == "active" && viewModel.responsibilityPendingId != responsibility.id,
                                onCheckedChange = { completed ->
                                    viewModel.updateResponsibilityStep(responsibility.id, step.id, completed)
                                }
                            )
                            Text(step.text, style = MaterialTheme.typography.bodySmall)
                        }
                    }
                    responsibility.verified_result?.takeIf {
                        responsibility.status == "completed" && it.isNotBlank()
                    }?.let { result ->
                        Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                            Text("Résultat obtenu", style = MaterialTheme.typography.labelMedium)
                            Text(result, style = MaterialTheme.typography.bodySmall)
                        }
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        if (responsibility.status in setOf("planning", "active", "waiting_for_user")) {
                            TextButton(
                                onClick = { viewModel.transitionResponsibility(responsibility.id, "pause") },
                                enabled = viewModel.responsibilityPendingId != responsibility.id
                            ) { Text("Pause") }
                        }
                        if (responsibility.status in setOf("paused", "failed")) {
                            TextButton(
                                onClick = { viewModel.transitionResponsibility(responsibility.id, "resume") },
                                enabled = viewModel.cloudAgentEnabled && viewModel.responsibilityPendingId != responsibility.id
                            ) { Text(if (responsibility.status == "failed") "Relancer" else "Reprendre") }
                        }
                        if (responsibility.status !in setOf("completed", "cancelled")) {
                            TextButton(
                                onClick = { viewModel.transitionResponsibility(responsibility.id, "cancel") },
                                enabled = viewModel.responsibilityPendingId != responsibility.id
                            ) { Text("Annuler") }
                        }
                    }
                }
            }
            }
            AgentPanelDisclosure("Mode local et activité récente", showLocalAndActivity) {
                showLocalAndActivity = !showLocalAndActivity
            }
            if (showLocalAndActivity) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("Réflexes locaux hors ligne", modifier = Modifier.weight(1f))
                Switch(checked = viewModel.localFallbackEnabled, onCheckedChange = { enabled ->
                    if (!enabled) {
                        viewModel.updateLocalFallbackEnabled(false)
                    } else {
                        val required = listOf(
                            Manifest.permission.ACCESS_COARSE_LOCATION,
                            Manifest.permission.READ_CALENDAR,
                        ) + if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                            listOf(Manifest.permission.POST_NOTIFICATIONS)
                        } else emptyList()
                        val missing = required.filter {
                            ContextCompat.checkSelfPermission(context, it) != PackageManager.PERMISSION_GRANTED
                        }
                        if (missing.isEmpty()) viewModel.updateLocalFallbackEnabled(true)
                        else localFallbackPermissions.launch(missing.toTypedArray())
                    }
                })
            }
            Text("Opt-in séparé : capteurs locaux, localisation approximative et agenda de cet appareil. Les permissions ne sont demandées qu’à l’activation; aucun second briefing cloud.", style = MaterialTheme.typography.bodySmall)
            TextButton(onClick = viewModel::refreshAgentActivity, enabled = signedIn) { Text("Actualiser") }
            if (viewModel.agentActivity.notifications.isEmpty()) Text("Aucune notification enregistrée. Ce n’est pas une vérification de ton agenda.")
            viewModel.agentActivity.notifications.take(5).forEach { item ->
                AxonysCard {
                    Column(Modifier.padding(12.dp)) {
                        Text(item.title, style = MaterialTheme.typography.titleSmall)
                        Text(item.message)
                        Text("Pourquoi ? ${AgentRuntimePolicy.explanation(item.type)}", style = MaterialTheme.typography.bodySmall)
                        Text("${AgentRuntimePolicy.statusLabel(item.status)} · ${item.created_at?.let(TaskDeadlineCodec::display) ?: ""}", style = MaterialTheme.typography.labelSmall)
                    }
                }
            }
            viewModel.agentActivity.jobs.take(5).forEach { job ->
                Text("${AgentRuntimePolicy.explanation(job.type)} — ${AgentRuntimePolicy.statusLabel(job.status)}${if (job.shadow == "true") " (observation sans envoi)" else ""}")
                job.skip_reason?.let { Text("Non envoyé : ${AgentRuntimePolicy.skipExplanation(it)}", style = MaterialTheme.typography.bodySmall) }
                if (job.status == "dead") {
                    Text("Échec après ${job.attempts} tentative(s) : ${job.error_code ?: "indisponibilité"}")
                    OutlinedButton(onClick = { viewModel.retryAgentJob(job.id) }, enabled = viewModel.cloudAgentEnabled) { Text("Réessayer ce travail") }
                }
            }
            }
        }
    }
}
