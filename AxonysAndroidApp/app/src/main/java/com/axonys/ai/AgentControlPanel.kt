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
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ExpandLess
import androidx.compose.material.icons.filled.ExpandMore
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.Checkbox
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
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
import androidx.compose.runtime.saveable.rememberSaveable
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
    val autonomyByDomain: Map<String, String> = emptyMap(),
    val signedIn: Boolean,
    val pending: Boolean = false,
    val statusMessage: String? = null
)

@Composable
internal fun AgentPanelOverviewContent(
    state: AgentPanelOverviewState,
    onEnabledChange: (Boolean) -> Unit,
    onAutonomyDomainChange: (AgentAutonomyDomain, Boolean) -> Unit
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
    Text("Autonomie par domaine", style = MaterialTheme.typography.titleMedium)
    // Pause globale : les contrôles d'autonomie sont grisés (audit v10) —
    // le vert « actif » ne doit jamais coexister avec un agent en pause.
    val autonomyUsable = state.signedIn && state.enabled
    AgentPanelAutonomyControl(
        label = "Tâches Axonys",
        description = if (state.autonomyByDomain[AgentAutonomyDomain.TASKS.key] == "manual")
            "Mode manuel : chaque action attend ta confirmation."
        else "Peut préparer et créer des sous-tâches après un rappel. Annulable tant qu’elles sont intactes.",
        enabled = state.autonomyByDomain[AgentAutonomyDomain.TASKS.key] == "bounded",
        signedIn = autonomyUsable,
        onChange = { onAutonomyDomainChange(AgentAutonomyDomain.TASKS, it) }
    )
    AgentPanelAutonomyControl(
        label = "Plan du jour",
        description = if (state.autonomyByDomain[AgentAutonomyDomain.DAY_PLANNING.key] == "manual")
            "Mode manuel : chaque action attend ta confirmation."
        else "Peut décaler l’échéance interne d’une tâche. La modification reste annulable.",
        enabled = state.autonomyByDomain[AgentAutonomyDomain.DAY_PLANNING.key] == "bounded",
        signedIn = autonomyUsable,
        onChange = { onAutonomyDomainChange(AgentAutonomyDomain.DAY_PLANNING, it) }
    )
    if (state.signedIn && !state.enabled) {
        Text(
            "Agent en pause : ces choix sont sans effet tant qu’il n’est pas réactivé.",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
    }
    Text("Autres domaines · consultatifs", style = MaterialTheme.typography.titleSmall)
    Text("Agenda · consultatif — suggestions sans modifier l’agenda.", style = MaterialTheme.typography.bodySmall)
    Text("Workspace · consultatif — aucune mutation externe automatique.", style = MaterialTheme.typography.bodySmall)
    Text("Web · consultatif — lecture et synthèse uniquement.", style = MaterialTheme.typography.bodySmall)
    Text("Routines · consultatif — chaque exécution reste une proposition.", style = MaterialTheme.typography.bodySmall)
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
private fun AgentPanelAutonomyControl(
    label: String,
    description: String,
    enabled: Boolean,
    signedIn: Boolean,
    onChange: (Boolean) -> Unit
) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Column(modifier = Modifier.weight(1f)) {
            Text(label)
            Text(description, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        com.axonys.ai.ui.components.AxonysSwitch(
            checked = enabled,
            enabled = signedIn,
            onCheckedChange = onChange
        )
    }
}

@Composable
internal fun AgentPanelDisclosure(
    label: String,
    expanded: Boolean,
    summary: String? = null,
    onToggle: () -> Unit
) {
    // Cible pleine largeur de 48 dp avec chevron visible : un simple libellé
    // cliquable, sans indicateur d'expansion, donnait l'impression d'un
    // bouton mort (retour utilisateur, centre de contrôle). Repliée, la
    // section affiche son résumé d'état (audit UI v14) au lieu d'un titre sec.
    TextButton(
        onClick = onToggle,
        modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp)
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(if (expanded) "Masquer $label" else label)
            if (!expanded && !summary.isNullOrBlank()) {
                Text(
                    summary,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 2
                )
            }
        }
        Icon(
            imageVector = if (expanded) Icons.Filled.ExpandLess else Icons.Filled.ExpandMore,
            contentDescription = if (expanded) "Masquer la section" else "Afficher la section"
        )
    }
}

fun agentAttentionDomainLabel(domain: String): String = when (domain) {
    "task_due" -> "Échéances"
    "morning_briefing" -> "Briefing du matin"
    "calendar_prep", "calendar_agenda_prep" -> "Agenda"
    "email_follow_up" -> "Suivis e-mail"
    "commitment_follow_up" -> "Promesses"
    "web_digest", "web_watch" -> "Veilles web"
    "day_replan" -> "Plan du jour"
    "skill_preview" -> "Routines"
    "workspace_draft" -> "Brouillons"
    "event_suggestion" -> "Suggestions"
    "notification" -> "Notifications"
    else -> "Autre"
}

fun agentJournalKindLabel(kind: String): String = when (kind) {
    "proposal" -> "Proposition"
    "job" -> "Travail"
    "notification" -> "Notification"
    "attention" -> "Attention"
    "feedback" -> "Retour"
    "run_event" -> "Sous-agent"
    else -> "Activité"
}

fun agentJournalStatusLabel(status: String): String = when (status) {
    "awaiting_confirmation" -> "en attente"
    "accepted" -> "acceptée"
    "completed", "completed_verified" -> "terminé"
    "failed", "dead" -> "en échec"
    "running" -> "en cours"
    "cancelled" -> "annulé"
    "resolved" -> "résolu"
    "observed" -> "observé"
    "refused" -> "refusé"
    "recorded" -> "enregistré"
    else -> status
}

/** Centre de contrôle : attention mesurée, mémoire récente et santé des connecteurs. */
@Composable
internal fun AgentPanelAttentionMemoryContent(
    attentionState: AgentAttentionLoadState,
    facts: List<SituationFactItem>,
    googleConnected: Boolean,
    mcpServers: List<McpServerItem>,
    journalEntries: List<AgentJournalItem> = emptyList(),
    onRetry: () -> Unit = {}
) {
    Text("Attention mesurée", style = MaterialTheme.typography.titleMedium)
    when (attentionState) {
        AgentAttentionLoadState.NotLoaded ->
            Text(
                "Les mesures d’attention ne sont pas encore chargées.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        AgentAttentionLoadState.Loading ->
            Text("Chargement des mesures d’attention…", style = MaterialTheme.typography.bodySmall)
        AgentAttentionLoadState.Unavailable -> {
            Text(
                "Mesure d’attention indisponible. Vérifie la connexion et l’état du service.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            TextButton(onClick = onRetry, modifier = Modifier.heightIn(min = 48.dp)) {
                Text("Réessayer")
            }
        }
        is AgentAttentionLoadState.Available -> {
            val attention = attentionState.summary
            if (attention.entries == 0) {
                Text(
                    "Aucun événement mesuré sur les ${attention.period_days} derniers jours.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            } else {
                Text(
                    "${attention.entries} événement(s) mesuré(s) sur ${attention.period_days} jours · coût ${attention.attention_cost}",
                    style = MaterialTheme.typography.bodySmall
                )
                Text(
                    "Aujourd’hui : ${attention.daily_units} unité(s) consommée(s) · score moyen ${(attention.average_score * 100).toInt()} %",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                attention.domains.entries
                    .sortedByDescending { it.value.cost }
                    .take(3)
                    .forEach { (domain, count) ->
                        Text(
                            "${agentAttentionDomainLabel(domain)} : ${count.count} · coût ${count.cost}",
                            style = MaterialTheme.typography.bodySmall
                        )
                    }
            }
            attention.feedback.entries
                .sortedByDescending { it.value }
                .take(3)
                .forEach { (label, count) ->
                    Text(
                        "${agentFeedbackCounterLabel(label)} : $count",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            // Mesure shadow (phase 6) : projection du garde-fou sur les
            // propositions déjà observées ; le garde-fou reste éteint
            // par défaut (décisions enregistrées inchangées).
            val shadow = attention.shadow
            if (shadow != null && shadow.observed_proposals > 0) {
                Text(
                    "Mesure shadow : ${shadow.observed_proposals} proposition(s) observée(s) · " +
                        "${shadow.would_avoid_below_live_threshold} évitée(s) sous le seuil live " +
                        "(seuil ${(shadow.min_score * 100).toInt()} %) · " +
                        "${shadow.guardrail_refused} refusé(s) · " +
                        "${shadow.source_silences} silence(s) de source",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
    }
    if (journalEntries.isNotEmpty()) {
        Text("Journal récent", style = MaterialTheme.typography.titleMedium)
        journalEntries.take(5).forEach { entry ->
            Text(
                "${agentJournalKindLabel(entry.kind)} · ${agentJournalStatusLabel(entry.status)}" +
                    (entry.at?.let { " · ${TaskDeadlineCodec.display(it)}" } ?: ""),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 2
            )
        }
    }
    Text("Mémoire récente", style = MaterialTheme.typography.titleMedium)
    if (facts.isEmpty()) {
        Text(
            "Aucun souvenir récent à afficher.",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
    } else {
        facts.take(3).forEach { fact ->
            Text(fact.title, style = MaterialTheme.typography.titleSmall, maxLines = 2)
            val origin = when {
                fact.source == "user_input" -> "Corrigé par toi"
                fact.isConfirmed() -> "Confirmé par toi"
                else -> "Observé par Axonys"
            }
            Text(
                "$origin${fact.valid_until?.let { " · jusqu’au ${TaskDeadlineCodec.display(it)}" } ?: ""}",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
    Text("Connecteurs", style = MaterialTheme.typography.titleMedium)
    Text(
        "Google Workspace : ${if (googleConnected) "connecté" else "non connecté"}",
        style = MaterialTheme.typography.bodySmall
    )
    if (mcpServers.isEmpty()) {
        Text(
            "Aucun serveur MCP configuré.",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
    } else {
        val active = mcpServers.count { it.status == "active" }
        Text(
            "Serveurs MCP : $active actif(s) sur ${mcpServers.size}",
            style = MaterialTheme.typography.bodySmall
        )
    }
}

/** Effet concret d'un niveau d'autonomie, dit en langage humain (audit v10). */
fun autonomyEffectSummary(level: Int): String = when (level) {
    0 -> "Observer seulement : rien n’est proposé dans ce domaine."
    1 -> "Préparer : des propositions à relire, rien n’est exécuté."
    2 -> "Lecture autonome : l’agent lit et prépare dans ses limites."
    3 -> "Réversible autonome : les sous-tâches réversibles peuvent partir."
    4 -> "Envoi borné : préparation plafonnée — envoi toujours confirmé exactement."
    else -> "Renforcé : chaîne bornée vérifiée — envoi toujours confirmé exactement."
}

/**
 * Niveaux d'autonomie 0–5 par domaine, réglés depuis le centre de contrôle.
 * 4 = envoi borné (plafond quotidien serveur), 5 = chaîne bornée avec
 * vérification ; tout reste journalisé et révocable ici. Rappel du brief
 * envoi sûr : aucun niveau n'envoie un e-mail seul — l'envoi exige toujours
 * la confirmation exacte (destinataire, objet et corps dictés).
 */
@Composable
internal fun AgentPanelAutonomyContent(
    levels: Map<String, Int>,
    signedIn: Boolean,
    onLevelChange: (String, Int) -> Unit,
    report: AutonomyReportResponse? = null
) {
    Text("Autonomie par domaine", style = MaterialTheme.typography.titleMedium)
    Text(
        "0 Observer · 1 Préparer · 2 Lecture autonome · 3 Réversible autonome · " +
            "4 Envoi borné · 5 Renforcé. Les niveaux restent plafonnés et " +
            "journalisés côté serveur ; un e-mail n’est envoyé que sur ta " +
            "confirmation exacte (destinataire, objet et corps dictés), " +
            "jamais automatiquement, quel que soit le niveau.",
        style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant
    )
    var advancedDomains by remember { mutableStateOf<Set<String>>(emptySet()) }
    AgentAutonomyLevelDomain.entries.forEach { domain ->
        Text(domain.label, style = MaterialTheme.typography.labelLarge)
        // Choix à effet en langage clair (audit v10) : trois options parlantes
        // couvrent l'usage courant ; les niveaux 0-5 restent en avancé.
        val currentLevel = levels[domain.key] ?: 1
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            listOf(
                0 to "Observer seulement",
                1 to "Préparer et proposer",
                3 to "Agir avec limites",
            ).forEach { (level, label) ->
                FilterChip(
                    selected = currentLevel == level,
                    enabled = signedIn,
                    onClick = { onLevelChange(domain.key, level) },
                    label = {
                        Text(
                            label,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    },
                    modifier = Modifier.weight(1f).height(48.dp)
                )
            }
        }
        val advancedOpen = domain.key in advancedDomains || currentLevel in setOf(2, 4, 5)
        TextButton(
            onClick = {
                advancedDomains = if (domain.key in advancedDomains) {
                    advancedDomains - domain.key
                } else {
                    advancedDomains + domain.key
                }
            },
            modifier = Modifier.heightIn(min = 48.dp)
        ) {
            Text(if (advancedOpen) "Masquer les niveaux avancés" else "Niveaux avancés (0 à 5)")
        }
        if (advancedOpen) {
        // Grille 2 colonnes à largeurs égales : aucun bouton ne déborde sur
        // le bord ni ne se replie en hauteur quand la police est grande.
        (0..5).toList().chunked(2).forEach { rowLevels ->
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                rowLevels.forEach { level ->
                    FilterChip(
                        selected = (levels[domain.key] ?: 1) == level,
                        enabled = signedIn,
                        onClick = { onLevelChange(domain.key, level) },
                        label = {
                            Text(
                                autonomyLevelLabel(level),
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        },
                        modifier = Modifier.weight(1f).height(48.dp)
                    )
                }
            }
        }
        }
        // Effet concret du niveau courant, en langage humain (audit v10).
        Text(
            autonomyEffectSummary(levels[domain.key] ?: 1),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
    }
    report?.let { summary ->
        val actions30d = summary.proposal_actions_30d.values.sum()
        Text(
            "Actions autonomes (30 jours) : $actions30d · Envois aujourd’hui : ${summary.sends_today}",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
    }
}

/** Réglage Soul : choix fermés + instructions libres bornées, séparés de la
 *  mémoire et des autorisations (le texte libre ne lève aucun garde-fou). */
@Composable
internal fun AgentPanelSoulContent(
    soul: SoulProfileItem,
    signedIn: Boolean,
    conflicts: List<String> = emptyList(),
    onChange: (SoulProfileItem) -> Unit
) {
    Text("Personnalité (Soul)", style = MaterialTheme.typography.titleMedium)
    Text(
        "Un réglage court et stable, séparé de ta mémoire et de tes autorisations.",
        style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant
    )
    Text("Ton", style = MaterialTheme.typography.labelLarge)
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        listOf("sobre" to "Sobre", "chaleureux" to "Chaleureux", "complice" to "Complice")
            .forEach { (value, label) ->
                FilterChip(
                    selected = soul.tone == value,
                    enabled = signedIn,
                    onClick = { onChange(soul.copy(tone = value)) },
                    label = { Text(label) },
                    modifier = Modifier.weight(1f).height(48.dp)
                )
            }
    }
    Text("Longueur", style = MaterialTheme.typography.labelLarge)
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        listOf("courte" to "Courte", "equilibree" to "Équilibrée", "detaillee" to "Détaillée")
            .forEach { (value, label) ->
                FilterChip(
                    selected = soul.verbosity == value,
                    enabled = signedIn,
                    onClick = { onChange(soul.copy(verbosity = value)) },
                    label = { Text(label) },
                    modifier = Modifier.weight(1f).height(48.dp)
                )
            }
    }
    Text("Proactivité", style = MaterialTheme.typography.labelLarge)
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        listOf("discrete" to "Discrète", "equilibree" to "Équilibrée", "presente" to "Présente")
            .forEach { (value, label) ->
                FilterChip(
                    selected = soul.proactivity == value,
                    enabled = signedIn,
                    onClick = { onChange(soul.copy(proactivity = value)) },
                    label = { Text(label) },
                    modifier = Modifier.weight(1f).height(48.dp)
                )
            }
    }
    Text("Quand tu corriges l'agent", style = MaterialTheme.typography.labelLarge)
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        listOf("directe" to "Directe", "expliquee" to "Expliquée")
            .forEach { (value, label) ->
                FilterChip(
                    selected = soul.correction == value,
                    enabled = signedIn,
                    onClick = { onChange(soul.copy(correction = value)) },
                    label = { Text(label) },
                    modifier = Modifier.weight(1f).height(48.dp)
                )
            }
    }
    Row(verticalAlignment = Alignment.CenterVertically) {
        Text(
            "Rester silencieux en cas de doute",
            modifier = Modifier.weight(1f),
            style = MaterialTheme.typography.bodySmall
        )
        com.axonys.ai.ui.components.AxonysSwitch(
            checked = soul.prefer_silence_when_uncertain,
            enabled = signedIn,
            onCheckedChange = { onChange(soul.copy(prefer_silence_when_uncertain = it)) }
        )
    }
    AgentPanelFreeInstructionsSection(soul, signedIn, conflicts, onChange)
}

/** Instructions libres bornées de la Soul : brouillon local, enregistrement
 *  explicite en un geste. Les conflits avec les choix fermés sont signalés
 *  ici, jamais tranchés en silence. */
@Composable
internal fun AgentPanelFreeInstructionsSection(
    soul: SoulProfileItem,
    signedIn: Boolean,
    conflicts: List<String>,
    onChange: (SoulProfileItem) -> Unit
) {
    // Avancé explicite (S2) : le champ brut n'est plus une surface principale —
    // la conversation propose la même consigne en carte confirmable (S1).
    var freeExpanded by rememberSaveable { mutableStateOf(false) }
    AgentPanelDisclosure(
        label = "Instructions brutes",
        expanded = freeExpanded,
        summary = "Avancé — ou dis ta personnalité en conversation",
        onToggle = { freeExpanded = !freeExpanded }
    )
    if (freeExpanded) {
    Text(
        "Court (500 caractères max), visible ici, jamais au-dessus des " +
            "garde-fous : ne peut pas autoriser d'envoi, lever un silence " +
            "ni élargir l'autonomie.",
        style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant
    )
    var freeDraft by remember(soul.free_instructions) {
        mutableStateOf(soul.free_instructions)
    }
    OutlinedTextField(
        value = freeDraft,
        onValueChange = { freeDraft = it.take(500) },
        enabled = signedIn,
        label = { Text("Ex. humour sec, jamais de listes sauf demande") },
        minLines = 2,
        maxLines = 4,
        modifier = Modifier.fillMaxWidth()
    )
    Row(verticalAlignment = Alignment.CenterVertically) {
        Text(
            "${freeDraft.length}/500" +
                soul.free_instructions_updated_at.takeIf { it.isNotBlank() }
                    ?.let { " · mises à jour le ${TaskDeadlineCodec.display(it)}" }.orEmpty(),
            modifier = Modifier.weight(1f),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        TextButton(
            onClick = {
                onChange(soul.copy(free_instructions = freeDraft.trim()))
            },
            enabled = signedIn && freeDraft.trim() != soul.free_instructions,
            modifier = Modifier.heightIn(min = 48.dp)
        ) { Text("Enregistrer les instructions") }
    }
    if (conflicts.isNotEmpty()) {
        val conflictLabels = mapOf(
            "tone_sobre_vs_humour" to
                "Ton sobre réglé ci-dessus, mais tes instructions demandent de l'humour.",
            "tone_vs_no_humour" to
                "Ton réglé avec humour possible, mais tes instructions demandent du sérieux sans humour.",
            "verbosity_courte_vs_detail" to
                "Longueur courte réglée, mais tes instructions demandent du détail.",
            "verbosity_detaillee_vs_short" to
                "Longueur détaillée réglée, mais tes instructions demandent du court.",
            "silence_vs_signal_all" to
                "Silence en cas de doute réglé, mais tes instructions demandent de tout signaler."
        )
        conflicts.forEach { code ->
            Text(
                "⚠ " + (conflictLabels[code]
                    ?: "Tes instructions contredisent un réglage ci-dessus : " +
                        "ajuste l'un des deux pour trancher."),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.error
            )
        }
    }
    }
}

@Composable
fun AgentControlPanel(viewModel: MainViewModel) {
    val context = LocalContext.current
    // Panneau « Supprimer mes données cloud » retiré : l'export JSON couvre
    // l'accès aux données ; l'effacement reste disponible côté ViewModel/route
    // sur demande explicite (droit à l'effacement préservé, sans panneau dédié).
    var confirmFeedbackClear by remember { mutableStateOf(false) }
    var confirmStopAll by remember { mutableStateOf(false) }
    var selectedTab by rememberSaveable { mutableStateOf(0) }
    // Lien profond : chaque ouverture ciblée du panneau (ex. Réglages →
    // Identité) applique l'onglet demandé, même si un onglet était restauré.
    LaunchedEffect(viewModel.agentPanelTabRequest) {
        selectedTab = viewModel.agentPanelTab
    }
    // rememberSaveable : l'état d'expansion survit à la rotation et à la
    // recréation du panneau (avant : remember simple, la section ouverte
    // se refermait silencieusement, bouton perçu comme mort).
    var showDeliveryOptions by rememberSaveable { mutableStateOf(false) }
    var showFeedbackDetails by rememberSaveable { mutableStateOf(false) }
    var showResponsibilities by rememberSaveable { mutableStateOf(false) }
    var showAttentionMemory by rememberSaveable { mutableStateOf(false) }
    var showSoul by rememberSaveable { mutableStateOf(false) }
    var showScenarios by rememberSaveable { mutableStateOf(false) }
    var showAutonomyLevels by rememberSaveable { mutableStateOf(false) }
    var showLocalAndActivity by rememberSaveable { mutableStateOf(false) }
    var responsibilityTitle by remember { mutableStateOf("") }
    var responsibilityOutcome by remember { mutableStateOf("") }
    var budget by remember(viewModel.agentDailyLimit) { mutableStateOf(viewModel.agentDailyLimit.toFloat()) }
    val signedInOwner = AgentSettingsOutbox.owner(context)
    val signedIn = signedInOwner != null
    val localFallbackPermissions = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions()
    ) { permissions ->
        if (permissions.values.all { it }) viewModel.updateLocalFallbackEnabled(true)
    }
    val notifPermissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { }
    fun requestNotifPermissionIfNeeded() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            ContextCompat.checkSelfPermission(
                context, Manifest.permission.POST_NOTIFICATIONS
            ) != PackageManager.PERMISSION_GRANTED
        ) {
            notifPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
        }
    }
    var notificationCaptureEnabled by remember(signedInOwner) {
        mutableStateOf(
            signedInOwner?.let { NotificationService.isCaptureEnabled(context, it) } ?: false
        )
    }
    LaunchedEffect(signedInOwner) { viewModel.syncCloudAgentSettings(); viewModel.refreshAgentActivity() }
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

    if (confirmStopAll) com.axonys.ai.ui.components.AxonysDialog(
        onDismiss = { confirmStopAll = false },
        title = "Tout arrêter ?",
        message = "L’agent sera mis en pause, les compétences désactivées et les responsabilités actives annulées.",
        confirmLabel = "Tout arrêter",
        onConfirm = {
            confirmStopAll = false
            viewModel.stopAllAgentActions()
        },
        dismissLabel = "Garder actif",
        danger = true
    )

    com.axonys.ai.ui.components.AxonysCard(modifier = Modifier.padding(vertical = 12.dp)) {
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            // Onglets du centre de contrôle (plan ambitieux) : fini les sections
            // repliées — chaque domaine a son écran, l'activité est un onglet dédié.
            com.axonys.ai.ui.components.AxonysSegment(
                options = listOf("Aperçu", "Activité", "Identité", "Autonomie", "Mémoire", "Réglages"),
                selected = selectedTab,
                onSelect = { selectedTab = it }
            )
            if (selectedTab == 1) {
                AgentPanelActivityContent(viewModel)
            }
            if (selectedTab == 0) {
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
                    autonomyByDomain = viewModel.agentAutonomyByDomain,
                    signedIn = signedIn,
                    pending = viewModel.agentSettingsPending,
                    statusMessage = viewModel.agentStatusMessage
                ),
                onEnabledChange = viewModel::updateCloudAgentEnabled,
                onAutonomyDomainChange = viewModel::updateAgentAutonomyDomain
            )
            val pendingDecisions = (viewModel.agentProposals.count {
                it.status == "awaiting_confirmation"
            } + viewModel.axonProposals.count {
                it.status == "awaiting_confirmation"
            })
            val runningResponsibilities = viewModel.agentResponsibilities.count {
                it.status in setOf("planning", "active", "waiting_for_user")
            }
            Text(
                if (pendingDecisions > 0)
                    "$pendingDecisions décision(s) en attente · $runningResponsibilities suivi(s) en cours"
                else "$runningResponsibilities suivi(s) en cours · aucune décision en attente",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            viewModel.agentReadiness?.next_proactive_window_at?.let { nextAt ->
                Text(
                    "Prochaine fenêtre : ${TaskDeadlineCodec.display(nextAt)}",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                OutlinedButton(
                    onClick = { viewModel.updateCloudAgentEnabled(false) },
                    enabled = signedIn && viewModel.cloudAgentEnabled,
                    modifier = Modifier.weight(1f)
                ) { Text("Pause") }
                OutlinedButton(
                    onClick = { viewModel.updateCloudAgentEnabled(true) },
                    enabled = signedIn && !viewModel.cloudAgentEnabled,
                    modifier = Modifier.weight(1f)
                ) { Text("Reprendre") }
            }
            Button(
                onClick = { confirmStopAll = true },
                enabled = signedIn && (viewModel.cloudAgentEnabled || viewModel.userSkills.isNotEmpty() || runningResponsibilities > 0),
                modifier = Modifier.fillMaxWidth()
            ) { Text("Tout arrêter") }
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
            }
            if (selectedTab == 5) {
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
            if (selectedTab == 0) {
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
                val onboardingCompleted =
                    metrics.activation["onboarding_completed"] == true
                val firstValue = metrics.activation["first_value"] == true
                Text(
                    "Activation · onboarding ${if (onboardingCompleted) "terminé" else "à terminer"} · " +
                        "première valeur ${if (firstValue) "mesurée" else "pas encore mesurée"}",
                    style = MaterialTheme.typography.bodySmall
                )
                val fatigueScore = metrics.fatigue.values.sum()
                Text(
                    "Fatigue observée · $fatigueScore signal(s) négatif(s) sur ${metrics.period_days} jours",
                    style = MaterialTheme.typography.bodySmall,
                    color = if (fatigueScore > 0)
                        MaterialTheme.colorScheme.onSurfaceVariant
                    else MaterialTheme.colorScheme.onSurface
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
            if (selectedTab == 3) {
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
                // Gson peut laisser steps/events null si le serveur les omet :
                // orEmpty() rend l'écran insensible à ce payload partiel
                // (crash réel constaté : NPE sur events.take en ouvrant la section).
                val steps = responsibility.steps.orEmpty()
                val events = responsibility.events.orEmpty()
                val taskPresence =
                    com.axonys.ai.ui.components.avatarPresenceForResponsibilityStatus(
                        responsibility.status
                    )
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    com.axonys.ai.ui.components.AxonysAvatar(
                        identity = viewModel.identity,
                        presence = taskPresence,
                        size = 56.dp,
                        bitmapBytes = com.axonys.ai.ui.components.avatarArtifactForPresence(
                            viewModel.identity, taskPresence
                        )?.let { artifactId -> viewModel.avatarBytesById[artifactId] }
                    )
                    Column(
                        modifier = Modifier.weight(1f),
                        verticalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                    Text(
                        viewModel.identity.displayName,
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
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
                            "expired" -> "Expirée; tu peux la relancer"
                            "cancelled" -> "Annulée"
                            else -> "État inconnu"
                        },
                        style = MaterialTheme.typography.labelMedium
                    )
                    val progress = if (steps.isEmpty()) {
                        0
                    } else {
                        steps.count { it.completed } * 100 / steps.size
                    }
                    Text(
                        "Carte de tâche · $progress % · itérations ${responsibility.iteration_count}/${responsibility.max_iterations}",
                        style = MaterialTheme.typography.labelMedium
                    )
                    val currentStep = steps.firstOrNull { !it.completed }
                    currentStep?.let { step ->
                        Text(
                            "En cours : ${step.text}",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    events.take(3).forEach { event ->
                        Text(
                            "${when (event.type) {
                                "plan_ready" -> "Plan prêt"
                                "paused" -> "Pause"
                                "resumed" -> "Reprise"
                                "cancelled" -> "Annulé"
                                "waiting_for_user" -> "Décision requise"
                                "completed" -> "Terminé"
                                else -> "Activité"
                            }} · ${event.summary}",
                            style = MaterialTheme.typography.bodySmall
                        )
                    }
                    // Plan = les étapes qu'Axonys suit seul, app fermée. Cocher =
                    // valider une étape (ou la rouvrir) ; Axonys prévient quand
                    // il attend une précision au lieu d'avancer.
                    if (steps.isNotEmpty()) {
                        val doneCount = steps.count { it.completed }
                        Text(
                            "Plan préparé par Axonys ($doneCount/${steps.size}) :",
                            style = MaterialTheme.typography.labelMedium
                        )
                    }
                    steps.forEach { step ->
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Checkbox(
                                checked = step.completed,
                                // Le serveur accepte le cochage en pause/attente
                                // (reprise explicite tracée) : l'UI doit suivre,
                                // sinon le bouton semble mort dans ces états.
                                // Verrou global == null : le ViewModel ignore
                                // tout tap pendant une autre mutation.
                                enabled = responsibility.status in setOf("active", "paused", "waiting_for_user") &&
                                    viewModel.responsibilityPendingId == null,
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
                        // Verrou global (== null) : pendant une mutation, tous
                        // les boutons sont désactivés plutôt que d'ignorer le
                        // tap en silence quand une autre responsabilité est
                        // en cours (perçu comme un bouton mort).
                        if (responsibility.status in setOf("planning", "active", "waiting_for_user")) {
                            TextButton(
                                onClick = { viewModel.transitionResponsibility(responsibility.id, "pause") },
                                enabled = viewModel.responsibilityPendingId == null,
                                modifier = Modifier.heightIn(min = 48.dp)
                            ) { Text("Pause") }
                        }
                        if (responsibility.status in setOf("paused", "failed", "expired")) {
                            TextButton(
                                onClick = { viewModel.transitionResponsibility(responsibility.id, "resume") },
                                enabled = viewModel.cloudAgentEnabled && viewModel.responsibilityPendingId == null,
                                modifier = Modifier.heightIn(min = 48.dp)
                            ) {
                                Text(
                                    if (responsibility.status in setOf("failed", "expired")) "Relancer"
                                    else "Reprendre"
                                )
                            }
                        }
                        if (responsibility.status !in setOf("completed", "cancelled")) {
                            TextButton(
                                onClick = { viewModel.transitionResponsibility(responsibility.id, "cancel") },
                                enabled = viewModel.responsibilityPendingId == null,
                                modifier = Modifier.heightIn(min = 48.dp)
                            ) { Text("Annuler") }
                        }
                    }
                    }
                }
            }
            }
            if (selectedTab == 4) {
                AgentPanelAttentionMemoryContent(
                    attentionState = viewModel.agentAttentionState,
                    facts = viewModel.situationFacts,
                    googleConnected = viewModel.googleConnected,
                    mcpServers = viewModel.mcpServers,
                    journalEntries = viewModel.agentJournal,
                    onRetry = { viewModel.refreshAgentActivity(force = true) }
                )
            }
            if (selectedTab == 2) {
                AgentPanelIdentityContent(viewModel)

                AgentPanelSoulContent(
                    soul = viewModel.agentSoul,
                    signedIn = signedIn,
                    conflicts = viewModel.agentSoulInstructionConflicts,
                    onChange = viewModel::updateAgentSoul
                )
            }
            if (selectedTab == 3) {
                // Pause globale : niveaux grisés aussi ici (audit v10).
                AgentPanelAutonomyContent(
                    levels = viewModel.agentAutonomyLevels,
                    signedIn = signedIn && viewModel.cloudAgentEnabled,
                    onLevelChange = viewModel::updateAgentAutonomyLevel,
                    report = viewModel.agentAutonomyReport
                )
            }
            if (selectedTab == 5) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text("Morning Briefing")
                        Text(
                            "Axonys résume ta journée chaque matin.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    com.axonys.ai.ui.components.AxonysSwitch(
                        checked = viewModel.isBriefingEnabled,
                        enabled = signedIn,
                        onCheckedChange = { enabled ->
                            viewModel.updateBriefingEnabled(enabled)
                            if (enabled) requestNotifPermissionIfNeeded()
                        }
                    )
                }
                TextButton(onClick = {
                    TimePickerDialog(context, { _, hour, minute ->
                        viewModel.updateBriefingTime(hour, minute)
                    }, viewModel.briefingHour, viewModel.briefingMinute, true).show()
                }) {
                    Text(
                        "Heure du briefing : %02d:%02d".format(
                            viewModel.briefingHour, viewModel.briefingMinute
                        )
                    )
                }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text("Rappels des échéances cloud")
                        Text(
                            "Notifications avant l’échéance de tes tâches.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    com.axonys.ai.ui.components.AxonysSwitch(
                        checked = viewModel.taskRemindersEnabled,
                        enabled = signedIn,
                        onCheckedChange = { enabled ->
                            viewModel.updateCloudScenario("task_due", enabled)
                            if (enabled) requestNotifPermissionIfNeeded()
                        }
                    )
                }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text("Préparation de l’agenda Google")
                        Text(
                            if (viewModel.googleConnected) "Résumé avant chaque rendez-vous."
                            else "Nécessite Workspace cloud connecté.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    com.axonys.ai.ui.components.AxonysSwitch(
                        checked = viewModel.calendarPreparationEnabled,
                        enabled = signedIn && viewModel.googleConnected,
                        onCheckedChange = { enabled ->
                            viewModel.updateCloudScenario("calendar_prep", enabled)
                            if (enabled) requestNotifPermissionIfNeeded()
                        }
                    )
                }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text("Anticipation en arrière-plan")
                        Text(
                            "Moteur, capteurs et GPS continuent hors premier plan (plus de batterie).",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    com.axonys.ai.ui.components.AxonysSwitch(
                        checked = viewModel.anticipationBackgroundEnabled,
                        enabled = signedIn,
                        onCheckedChange = viewModel::updateAnticipationBackgroundEnabled
                    )
                }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text("Lire les notifications du téléphone")
                        Text(
                            if (signedInOwner == null) {
                                "Connecte un compte Google pour activer la capture."
                            } else {
                                "Capture chiffrée sur l’appareil, jusqu’à 50 notifications."
                            },
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    com.axonys.ai.ui.components.AxonysSwitch(
                        checked = notificationCaptureEnabled,
                        enabled = signedInOwner != null,
                        onCheckedChange = { enabled ->
                            signedInOwner?.let { owner ->
                                NotificationService.setCaptureEnabled(context, owner, enabled)
                                notificationCaptureEnabled = enabled
                            }
                        }
                    )
                }
                OutlinedButton(
                    onClick = {
                        context.startActivity(
                            Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS)
                        )
                    },
                    enabled = signedIn,
                    modifier = Modifier.fillMaxWidth()
                ) { Text("Configurer l’accès Android") }
            }
            if (selectedTab == 5) {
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
