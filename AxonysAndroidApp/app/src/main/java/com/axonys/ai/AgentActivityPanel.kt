package com.axonys.ai

import android.speech.tts.TextToSpeech
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Build
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.FactCheck
import androidx.compose.material.icons.filled.Feedback
import androidx.compose.material.icons.filled.HowToVote
import androidx.compose.material.icons.filled.Notifications
import androidx.compose.material.icons.filled.Psychology
import androidx.compose.material.icons.filled.SmartToy
import androidx.compose.material.icons.filled.Work
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.key
import androidx.compose.runtime.produceState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.axonys.ai.ui.components.AxonysAvatar
import com.axonys.ai.ui.components.isVisuallyEmptyAvatar
import com.axonys.ai.ui.components.AxonysCaption
import com.axonys.ai.ui.components.AxonysPrimaryButton
import com.axonys.ai.ui.components.AxonysRadio
import com.axonys.ai.ui.components.AxonysPulseOrb
import com.axonys.ai.ui.components.AxonysSpacing
import com.axonys.ai.ui.components.AxonysStatusChip
import com.axonys.ai.ui.components.AxonysTone
import java.util.Locale
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * Onglet Activité du centre de contrôle (plan ambitieux, façon Muse) :
 * l'orbe en présence + l'activité récente de ce que l'agent a fait —
 * outils du chat comme travaux d'arrière-plan, propositions, décisions.
 * Aucun contenu libre : noms, statuts et horodatages uniquement.
 */
@Composable
fun AgentPanelActivityContent(viewModel: MainViewModel) {
    val identity = viewModel.identity
    val runningTool = viewModel.runningToolName
    Text("Activité de l'agent", style = MaterialTheme.typography.titleMedium)
    AxonysCaption(
        text = "Tout ce qu${'\''}${identity.displayName} vient de faire — outils, travaux et décisions, horodatés."
    )
    AxonysPulseOrb(
        threadColor = MaterialTheme.colorScheme.primary,
        fast = viewModel.isToolRunning || viewModel.isLoading ||
            com.axonys.ai.ui.components.hasActiveAgentRun(viewModel.agentRuns) ||
            viewModel.agentResponsibilities.any { it.status in setOf("planning", "active") }
    )
    Text(
        text = when {
            runningTool != null -> "${identity.displayName} utilise : $runningTool"
            viewModel.isLoading || viewModel.isModelLaunching -> "${identity.displayName} réfléchit…"
            com.axonys.ai.ui.components.hasActiveAgentRun(viewModel.agentRuns) ||
                viewModel.agentResponsibilities.any { it.status in setOf("planning", "active") } ->
                "${identity.displayName} travaille en arrière-plan…"
            else -> "${identity.displayName} est au repos — rien en cours."
        },
        style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant
    )
    Spacer(Modifier.height(AxonysSpacing.sm))
    val entries = viewModel.agentJournal
    if (entries.isEmpty()) {
        Text(
            "Aucune activité récente : lance une demande dans le chat ou attends le prochain passage d'un suivi.",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
    } else {
        entries.forEach { entry ->
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(vertical = 4.dp)
            ) {
                Icon(
                    imageVector = when (entry.kind) {
                        "tool" -> Icons.Filled.Build
                        "job" -> Icons.Filled.Work
                        "proposal" -> Icons.Filled.HowToVote
                        "notification" -> Icons.Filled.Notifications
                        "feedback" -> Icons.Filled.Feedback
                        "attention" -> Icons.Filled.Psychology
                        "run_event" -> Icons.Filled.SmartToy
                        "audit" -> Icons.Filled.FactCheck
                        else -> Icons.Filled.CheckCircle
                    },
                    contentDescription = null,
                    tint = if (entry.status == "failed" || entry.status == "dead") {
                        MaterialTheme.colorScheme.error
                    } else {
                        MaterialTheme.colorScheme.onSurfaceVariant
                    },
                    modifier = Modifier.size(20.dp)
                )
                Spacer(Modifier.width(AxonysSpacing.sm))
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        journalEntryLabel(entry),
                        style = MaterialTheme.typography.bodySmall,
                        fontWeight = FontWeight.Medium,
                        maxLines = 2
                    )
                    Text(
                        listOfNotNull(
                            agentJournalStatusLabel(entry.status),
                            entry.at?.let { TaskDeadlineCodec.relativeLabel(it) }
                        ).joinToString(" · "),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                if (entry.kind == "job" && !entry.ref_id.isNullOrBlank() &&
                    entry.status in setOf("failed", "dead")) {
                    TextButton(
                        onClick = { viewModel.retryAgentJob(entry.ref_id) },
                        modifier = Modifier.heightIn(min = 48.dp)
                    ) { Text("Réessayer") }
                }
            }
        }
        // Pagination (v17/Y4) : la fenêtre serveur est bornée à 100 entrées ;
        // le bouton n'apparaît que si la fenêtre chargée est pleine.
        if (entries.size >= viewModel.agentJournalLimit &&
            viewModel.agentJournalLimit < 100) {
            TextButton(
                onClick = { viewModel.loadMoreAgentJournal() },
                modifier = Modifier.heightIn(min = 48.dp)
            ) { Text("Charger plus d'activité") }
        }
    }
    AgentSubagentsSection(viewModel)
}

/** Sous-agents bornés (Phase 5) : état, dernier événement, annulation.
 *  Phase 4 (plan v21) : carte de tâche avec avatar 56 dp selon l'état réel
 *  du run et annulation confirmée. */
@Composable
private fun AgentSubagentsSection(viewModel: MainViewModel) {
    LaunchedEffect(Unit) { viewModel.loadAgentRuns() }
    val runs = viewModel.agentRuns
    if (runs.isEmpty()) return
    var confirmCancelRunId by remember { mutableStateOf<String?>(null) }
    Spacer(Modifier.height(AxonysSpacing.md))
    Text(
        "Sous-agents",
        style = MaterialTheme.typography.titleSmall,
        fontWeight = androidx.compose.ui.text.font.FontWeight.SemiBold
    )
    runs.forEach { run ->
        val presence = com.axonys.ai.ui.components.avatarPresenceForAgentRunStatus(run.status)
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier
                .fillMaxWidth()
                .padding(vertical = 4.dp)
        ) {
            AxonysAvatar(
                identity = viewModel.identity,
                presence = presence,
                size = 56.dp,
                bitmapBytes = com.axonys.ai.ui.components.avatarArtifactForPresence(
                    viewModel.identity, presence
                )?.let { artifactId -> viewModel.avatarBytesById[artifactId] }
            )
            Spacer(Modifier.width(AxonysSpacing.sm))
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    viewModel.identity.displayName,
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1
                )
                Text(
                    run.objective,
                    style = MaterialTheme.typography.bodySmall,
                    fontWeight = FontWeight.Medium,
                    maxLines = 2
                )
                Text(
                    listOfNotNull(
                        agentRunStatusLabel(run.status),
                        run.last_event_summary?.takeIf { it.isNotBlank() },
                        run.updated_at?.let { TaskDeadlineCodec.relativeLabel(it) }
                    ).joinToString(" · "),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            if (run.status in setOf("running", "blocked", "decision_required")) {
                TextButton(
                    onClick = { confirmCancelRunId = run.id },
                    modifier = Modifier.heightIn(min = 48.dp)
                ) { Text("Annuler") }
            }
        }
    }
    confirmCancelRunId?.let { runId ->
        val target = runs.firstOrNull { it.id == runId }
        AlertDialog(
            onDismissRequest = { confirmCancelRunId = null },
            title = { Text("Annuler ce sous-agent ?") },
            text = {
                Text(
                    "« ${target?.objective?.takeIf { it.isNotBlank() } ?: "Ce travail"} » " +
                        "sera arrêté côté serveur ; tu pourras le relancer plus tard."
                )
            },
            confirmButton = {
                TextButton(onClick = {
                    confirmCancelRunId = null
                    viewModel.cancelAgentRun(runId)
                }) { Text("Annuler le sous-agent") }
            },
            dismissButton = {
                TextButton(onClick = { confirmCancelRunId = null }) { Text("Continuer") }
            }
        )
    }
}

/** Libellé humain d'une ligne du journal (les outils gardent leur nom technique). */
private fun journalEntryLabel(entry: AgentJournalItem): String {
    val kindLabel = agentJournalKindLabel(entry.kind)
    val label = entry.label.trim()
    return when {
        entry.kind == "tool" && label.isNotBlank() -> "Outil · $label"
        label.isNotBlank() -> "$kindLabel · $label"
        else -> kindLabel
    }
}

/**
 * Onglet Identité : nom de l'assistant, avatar (prédéfinis dessinés ou
 * généré), thème synchronisé au compte, voix du système. La Soul suit dans
 * le même onglet (bloc existant déplacé tel quel).
 */
@Composable
fun AgentPanelIdentityContent(viewModel: MainViewModel) {
    val identity = viewModel.identity
    val context = LocalContext.current
    var nameDraft by remember(identity.name) { mutableStateOf(identity.name) }
    var descriptionDraft by remember { mutableStateOf("") }
    // Un seul écran, actions visibles comptées : le reste vit en Avancé (S2).
    var avatarExpanded by rememberSaveable { mutableStateOf(false) }
    var themeExpanded by rememberSaveable { mutableStateOf(false) }
    var voiceExpanded by rememberSaveable { mutableStateOf(false) }
    var advancedExpanded by rememberSaveable { mutableStateOf(false) }
    LaunchedEffect(advancedExpanded) {
        if (advancedExpanded) viewModel.loadByokState()
    }

    // Vitrine (Phase 1) : l'assistant en grand — avatar animé, nom partout,
    // une phrase dans le ton actuel. Le détail vit dans les trois lignes
    // Avatar / Thème / Voix ci-dessous, jamais en premier plan.
    val identityAvatarBytes = identity.avatar_artifact_id
        ?.let { viewModel.avatarBytesById[it] }
    // Vitrine : présence réelle du panneau ; variante d'état si générée
    // (pause/observation), sinon l'image de base.
    val panelPresence = com.axonys.ai.ui.components.deriveAvatarPresence(
        isPaused = !viewModel.cloudAgentEnabled,
        isAgentRunActive = com.axonys.ai.ui.components.hasActiveAgentRun(viewModel.agentRuns) ||
            viewModel.agentResponsibilities.any { it.status in setOf("planning", "active") }
    )
    val panelAvatarBytes = com.axonys.ai.ui.components.avatarArtifactForPresence(
        identity, panelPresence
    )?.let { viewModel.avatarBytesById[it] } ?: identityAvatarBytes
    val generatedImageUnusable = remember(identity.avatar_artifact_id, identityAvatarBytes) {
        identity.avatar_artifact_id != null && identityAvatarBytes != null && runCatching {
            android.graphics.BitmapFactory.decodeByteArray(
                identityAvatarBytes, 0, identityAvatarBytes.size
            )?.isVisuallyEmptyAvatar() == true
        }.getOrDefault(false)
    }
    Column(
        modifier = Modifier.fillMaxWidth(),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        AxonysAvatar(
            identity = identity,
            presence = panelPresence,
            size = 96.dp,
            bitmapBytes = panelAvatarBytes
        )
        Spacer(Modifier.height(AxonysSpacing.sm))
        Text(
            identity.displayName,
            style = MaterialTheme.typography.titleLarge,
            textAlign = TextAlign.Center
        )
        Spacer(Modifier.height(AxonysSpacing.xs))
        Text(
            "« ${soulToneExample(viewModel.agentSoul.tone)} »",
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            textAlign = TextAlign.Center
        )
        // Repli jamais silencieux (Phase 1) : l'image générée absente ou
        // illisible est dite en langage humain sous la vitrine.
        if (identity.avatar_artifact_id != null &&
            (identityAvatarBytes == null || generatedImageUnusable)
        ) {
            Spacer(Modifier.height(AxonysSpacing.xs))
            AxonysCaption(
                text = if (generatedImageUnusable) {
                    "Ton image générée n'a pas pu être affichée sur cet appareil : " +
                        "c'est le personnage de repli qui s'affiche à la place."
                } else {
                    "Ton avatar généré est enregistré : il apparaîtra dès que la " +
                        "connexion revient. En attendant, c'est le personnage de " +
                        "repli qui s'affiche."
                }
            )
        }
    }
    Spacer(Modifier.height(AxonysSpacing.sm))
    Row(verticalAlignment = Alignment.CenterVertically) {
        OutlinedTextField(
            value = nameDraft,
            onValueChange = { nameDraft = it.take(24) },
            label = { Text("Nom de ton assistant") },
            singleLine = true,
            modifier = Modifier.weight(1f)
        )
        TextButton(
            onClick = {
                val clean = nameDraft.trim()
                if (clean.isNotBlank()) {
                    viewModel.updateIdentity(identity.copy(name = clean))
                }
            },
            enabled = nameDraft.trim().isNotBlank() && nameDraft.trim() != identity.name,
            modifier = Modifier.heightIn(min = 48.dp)
        ) { Text("Enregistrer le nom") }
    }

    AgentPanelDisclosure(
        label = "Changer d'avatar",
        expanded = avatarExpanded,
        summary = if (identity.avatar_artifact_id != null) {
            "Avatar généré actif"
        } else {
            "Actuel : " + (mapOf(
                "nova" to "Nova", "bibo" to "Bibo",
                "zephyr" to "Zéphyr", "miette" to "Miette",
                "felix" to "Félix", "brume" to "Brume",
            )[identity.avatar_preset] ?: identity.avatar_preset)
        },
        onToggle = { avatarExpanded = !avatarExpanded }
    )
    if (avatarExpanded) {
    Text("Avatar prédéfini", style = MaterialTheme.typography.labelLarge)
    listOf(
        "nova" to "Nova", "bibo" to "Bibo", "zephyr" to "Zéphyr",
        "miette" to "Miette", "felix" to "Félix", "brume" to "Brume"
    ).chunked(3).forEach { rowPresets ->
        Row(
            horizontalArrangement = Arrangement.spacedBy(AxonysSpacing.sm),
            modifier = Modifier.fillMaxWidth()
        ) {
            rowPresets.forEach { (preset, label) ->
                Column(
                    horizontalAlignment = Alignment.CenterHorizontally,
                    modifier = Modifier
                        .weight(1f)
                        .clip(androidx.compose.foundation.shape.RoundedCornerShape(12.dp))
                        .background(
                            if (identity.avatar_preset == preset &&
                                identity.avatar_artifact_id == null) {
                                MaterialTheme.colorScheme.primaryContainer
                            } else {
                                MaterialTheme.colorScheme.surfaceContainerLow
                            }
                        )
                        .border(
                            if (identity.avatar_preset == preset &&
                                identity.avatar_artifact_id == null) {
                                2.dp
                            } else {
                                1.dp
                            },
                            if (identity.avatar_preset == preset &&
                                identity.avatar_artifact_id == null) {
                                MaterialTheme.colorScheme.primary
                            } else {
                                MaterialTheme.colorScheme.outlineVariant
                            },
                            androidx.compose.foundation.shape.RoundedCornerShape(12.dp)
                        )
                        // Phase 9 (§12) : même nommage que la carte de chat
                        // (IdentityChoiceCard) — avant, action muette.
                        .semantics(mergeDescendants = true) {
                            contentDescription = "Choisir l'avatar $label"
                            selected = identity.avatar_preset == preset &&
                                identity.avatar_artifact_id == null
                        }
                        .clickable {
                            // Choisir le personnage « Nova » alors que le nom
                            // est encore le défaut « Axonys » : le nom suit
                            // le personnage (retour captures 17/12 — le nom
                            // affiché partout restait « Axonys »). Un nom
                            // personnalisé n'est jamais écrasé.
                            viewModel.updateIdentity(
                                identity.copy(
                                    name = if (identity.name.isBlank() ||
                                        identity.name == "Axonys") {
                                        label
                                    } else {
                                        identity.name
                                    },
                                    avatar_preset = preset,
                                    avatar_artifact_id = null
                                )
                            )
                        }
                        .padding(8.dp)
                ) {
                    com.axonys.ai.ui.components.ChoiceAvatar(
                        preset = preset,
                        selected = identity.avatar_preset == preset &&
                            identity.avatar_artifact_id == null,
                        size = 52.dp
                    )
                    Text(label, style = MaterialTheme.typography.labelSmall)
                }
            }
        }
        Spacer(Modifier.height(AxonysSpacing.sm))
    }

    Text("Avatar généré", style = MaterialTheme.typography.labelLarge)
    AxonysCaption(
        text = "Décris l'avatar que tu imagines : quatre propositions peuvent être générées (quota quotidien), puis tu choisis."
    )
    OutlinedTextField(
        value = descriptionDraft,
        onValueChange = { descriptionDraft = it.take(300) },
        label = { Text("Description (ex. un petit robot souriant turquoise)") },
        modifier = Modifier.fillMaxWidth(),
        minLines = 2,
        maxLines = 3
    )
    viewModel.avatarError?.let { error ->
        Text(
            error,
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.error
        )
    }
    AxonysPrimaryButton(
        text = if (viewModel.avatarGenerating) "Génération en cours…" else "Générer des options",
        onClick = { viewModel.generateAvatar(descriptionDraft) },
        enabled = !viewModel.avatarGenerating && descriptionDraft.trim().length >= 3,
        modifier = Modifier.fillMaxWidth()
    )
    if (viewModel.avatarOptions.isNotEmpty()) {
        Text("Tes options générées", style = MaterialTheme.typography.labelLarge)
        Row(horizontalArrangement = Arrangement.spacedBy(AxonysSpacing.sm)) {
            viewModel.avatarOptions.takeLast(4).forEach { artifactId ->
                val bytes = viewModel.avatarBytesById[artifactId]
                val selected = identity.avatar_artifact_id == artifactId
                Box(
                    Modifier
                        .size(72.dp)
                        .clip(CircleShape)
                        .border(
                            if (selected) 3.dp else 1.dp,
                            if (selected) MaterialTheme.colorScheme.primary
                            else MaterialTheme.colorScheme.outlineVariant,
                            CircleShape
                        )
                        .semantics(mergeDescendants = true) {
                            contentDescription = "Choisir cet avatar généré"
                            this.selected = selected
                        }
                        .clickable {
                            viewModel.updateIdentity(
                                identity.copy(avatar_artifact_id = artifactId)
                            )
                        }
                ) {
                    GeneratedAvatarImage(bytes = bytes)
                }
            }
        }
        AxonysCaption(text = "Tape une option pour l'activer partout. Les anciennes générations sont élaguées (8 conservées).")
    }
    // Poses de travail (lot avatar v20+) : la famille d'états du personnage
    // actif (écouteurs à l'ordinateur, écoute, réflexion…), générée une
    // fois depuis la même description, puis affichée selon l'état réel.
    if (identity.avatar_artifact_id != null) {
        val missingPoses = com.axonys.ai.ui.components.AVATAR_VARIANT_STATES
            .filter { identity.avatar_variants[it].isNullOrBlank() }
        if (missingPoses.isNotEmpty()) {
            AxonysCaption(
                text = "Poses manquantes : ${missingPoses.size}. Génère-les une fois " +
                    "avec la description ci-dessus : ton assistant les portera " +
                    "quand il travaille, écoute ou réfléchit."
            )
            AxonysPrimaryButton(
                text = if (viewModel.avatarVariantsGenerating) "Génération des poses…"
                else "Générer les poses de ton assistant",
                onClick = { viewModel.generateAvatarVariants(descriptionDraft) },
                enabled = !viewModel.avatarVariantsGenerating &&
                    descriptionDraft.trim().length >= 3,
                modifier = Modifier.fillMaxWidth()
            )
        } else {
            AxonysCaption(text = "Toutes les poses de ton assistant sont générées.")
        }
    }
    IdentityPresencePreview(viewModel)
    }

    AgentPanelDisclosure(
        label = "Thème",
        expanded = themeExpanded,
        summary = themeModeFromIdentity(identity.theme_mode)?.label ?: identity.theme_mode,
        onToggle = { themeExpanded = !themeExpanded }
    )
    if (themeExpanded) {
    AxonysCaption(text = "Synchronisé à ton compte : le même thème sur tous tes appareils.")
    Row(
        horizontalArrangement = Arrangement.spacedBy(AxonysSpacing.xs),
        modifier = Modifier.fillMaxWidth()
    ) {
        ThemeMode.entries.chunked(4).forEach { rowModes ->
            // Rendu en lignes de 4 dans la colonne parente via une colonne interne.
            Column(
                verticalArrangement = Arrangement.spacedBy(AxonysSpacing.xs),
                modifier = Modifier.weight(1f)
            ) {
                rowModes.forEach { mode ->
                    FilterChip(
                        selected = viewModel.themeMode == mode,
                        onClick = { viewModel.updateThemeMode(mode) },
                        label = { Text(mode.label, maxLines = 1) },
                        modifier = Modifier.fillMaxWidth()
                    )
                }
            }
        }
    }

    }
    AgentPanelDisclosure(
        label = "Voix",
        expanded = voiceExpanded,
        summary = if (identity.voice_name == null) {
            "Voix par défaut de l'appareil"
        } else {
            "Voix personnalisée"
        },
        onToggle = { voiceExpanded = !voiceExpanded }
    )
    if (voiceExpanded) {
        VoiceIdentitySection(viewModel)
    }

    // Niveau Avancé explicite (S2) : quota, clés BYOK et routage — jamais
    // dans le parcours principal, jamais dans l'onboarding.
    AgentPanelDisclosure(
        label = "Avancé",
        expanded = advancedExpanded,
        summary = "Clés fournisseur, routage, quota",
        onToggle = { advancedExpanded = !advancedExpanded }
    )
    if (advancedExpanded) {
        AxonysCaption(
            text = "Génération d'avatar : quota quotidien du compte, signalé " +
                "seulement quand il bloque. Les réglages fins de la voix " +
                "(curseurs) vivent dans la section Voix, en Avancé."
        )
        SettingsByokSection(
            keys = viewModel.providerKeys,
            routing = viewModel.byokRouting,
            enabled = viewModel.byokEnabled,
            busy = viewModel.byokBusy,
            message = viewModel.byokMessage,
            usage = viewModel.byokUsageToday,
            onSaveKey = viewModel::saveProviderKey,
            onTestKey = viewModel::testProviderKey,
            onRevokeKey = viewModel::revokeProviderKey,
            onRoutingChange = viewModel::updateByokRouting
        )
    }

    IdentityHistorySection(viewModel)
}

/** Aperçu vivant : l'avatar (prédéfini ou généré) dans ses états de présence,
 *  plus une phrase d'exemple dans le ton Soul actuellement réglé. */
@Composable
private fun IdentityPresencePreview(viewModel: MainViewModel) {
    val identity = viewModel.identity
    val states = listOf(
        com.axonys.ai.ui.components.AvatarPresenceState.IDLE to "Prêt",
        com.axonys.ai.ui.components.AvatarPresenceState.LISTENING to "Écoute",
        com.axonys.ai.ui.components.AvatarPresenceState.THINKING to "Réfléchit",
        com.axonys.ai.ui.components.AvatarPresenceState.SPEAKING to "Parle",
        com.axonys.ai.ui.components.AvatarPresenceState.ACTION to "Agit",
        com.axonys.ai.ui.components.AvatarPresenceState.WAITING_DECISION to "Attend",
        com.axonys.ai.ui.components.AvatarPresenceState.PAUSED to "Pause",
        com.axonys.ai.ui.components.AvatarPresenceState.ERROR to "Erreur",
        com.axonys.ai.ui.components.AvatarPresenceState.OBSERVATION to "Observe"
    )
    var selected by rememberSaveable { mutableStateOf(states.first().first.name) }
    Text("Aperçu de présence", style = MaterialTheme.typography.labelLarge)
    AxonysCaption(
        text = "Choisis un état pour voir la pose de ton assistant."
    )
    val presence = states.firstOrNull { it.first.name == selected }?.first ?: states.first().first
    Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
        AxonysAvatar(
            identity = identity,
            presence = presence,
            size = 96.dp,
            bitmapBytes = com.axonys.ai.ui.components.avatarArtifactForPresence(identity, presence)
                ?.let { viewModel.avatarBytesById[it] }
        )
    }
    states.chunked(3).forEach { row ->
        Row(horizontalArrangement = Arrangement.spacedBy(AxonysSpacing.sm)) {
            row.forEach { (state, label) ->
                FilterChip(
                    selected = selected == state.name,
                    onClick = { selected = state.name },
                    label = { Text(label) }
                )
            }
        }
    }
    Text(
        "« ${soulToneExample(viewModel.agentSoul.tone)} »",
        style = MaterialTheme.typography.bodyMedium
    )
}

/** Identités précédentes : retour arrière en un tap (le profil courant est
 *  alors archivé à son tour par le serveur). */
@Composable
private fun IdentityHistorySection(viewModel: MainViewModel) {
    Text("Identités précédentes", style = MaterialTheme.typography.labelLarge)
    if (viewModel.identityHistory.isEmpty()) {
        AxonysCaption(
            text = "Aucun retour arrière pour le moment : ton identité actuelle " +
                "sera archivée ici dès le premier changement."
        )
        return
    }
    val presetLabels = mapOf(
        "nova" to "Nova", "bibo" to "Bibo", "zephyr" to "Zéphyr", "miette" to "Miette",
        "felix" to "Félix", "brume" to "Brume"
    )
    viewModel.identityHistory.forEach { entry ->
        val themeLabel = themeModeFromIdentity(entry.theme_mode)?.label ?: entry.theme_mode
        val presetLabel = presetLabels[entry.avatar_preset] ?: entry.avatar_preset
        val archived = entry.archived_at.takeIf { it.isNotBlank() }
            ?.let { " · archivée le ${TaskDeadlineCodec.display(it)}" } ?: ""
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier.fillMaxWidth()
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(entry.displayName, style = MaterialTheme.typography.bodyMedium)
                Text(
                    "$presetLabel · $themeLabel$archived",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            TextButton(
                onClick = { viewModel.updateIdentity(entry.toProfile()) },
                modifier = Modifier.heightIn(min = 48.dp)
            ) { Text("Revenir") }
        }
    }
}

@Composable
private fun GeneratedAvatarImage(bytes: ByteArray?) {
    val targetPx = with(LocalDensity.current) { 72.dp.roundToPx() }
    val bitmap = key(bytes, targetPx) {
        produceState<androidx.compose.ui.graphics.ImageBitmap?>(null) {
            value = withContext(Dispatchers.IO) {
                bytes?.let { raw ->
                    runCatching { com.axonys.ai.ui.components.decodeBytesAtSize(raw, targetPx) }
                        .getOrNull()?.takeUnless { it.isVisuallyEmptyAvatar() }?.asImageBitmap()
                }
            }
        }.value
    }
    if (bitmap != null) {
        Image(
            bitmap = bitmap,
            contentDescription = null,
            contentScale = ContentScale.Crop,
            modifier = Modifier
                .fillMaxSize()
                .clip(CircleShape)
        )
    } else {
        Box(
            Modifier
                .fillMaxSize()
                .background(MaterialTheme.colorScheme.surfaceContainerHigh),
            contentAlignment = Alignment.Center
        ) {
            Text("…", style = MaterialTheme.typography.titleMedium)
        }
    }
}

/** Voix du système : liste réelle de l'appareil, aperçu, débit/hauteur persistés au compte. */
@Composable
private fun VoiceIdentitySection(viewModel: MainViewModel) {
    val context = LocalContext.current
    val identity = viewModel.identity
    // Toutes les voix de l'appareil (plus de limite arbitraire) : françaises
    // d'abord, puis les autres par locale/nom. Le catalogue synchronisé au
    // compte sert au choix « prends la voix… » en conversation.
    var voices by remember { mutableStateOf<List<VoiceCatalogItem>>(emptyList()) }
    var tts by remember { mutableStateOf<TextToSpeech?>(null) }
    DisposableEffect(Unit) {
        var engine: TextToSpeech? = null
        engine = TextToSpeech(context) { status ->
            if (status == TextToSpeech.SUCCESS) {
                voices = engine?.voices
                    ?.map { voice ->
                        VoiceCatalogItem(
                            name = voice.name,
                            locale = voice.locale?.toLanguageTag().orEmpty(),
                            label = voice.name
                        )
                    }
                    ?.let { sortedVoiceCatalog(it) }
                    ?: emptyList()
            }
        }
        tts = engine
        onDispose { engine?.shutdown() }
    }
    LaunchedEffect(voices) {
        if (voices.isNotEmpty()) viewModel.syncVoiceCatalog(voices)
    }
    Text("Voix", style = MaterialTheme.typography.labelLarge)
    AxonysCaption(text = "Toutes les voix de cet appareil (françaises d'abord), synchronisées à ton compte pour le choix en conversation.")
    if (voices.isEmpty()) {
        Text(
            "Aucune voix détectée sur cet appareil.",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
    } else {
        LazyColumn(
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(max = 240.dp)
        ) {
            items(voices, key = { it.name }) { voice ->
                val selected = identity.voice_name == voice.name
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 48.dp)
                        .clickable {
                            viewModel.updateIdentity(
                                identity.copy(voice_name = voice.name)
                            )
                        }
                        .padding(vertical = 2.dp)
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            voice.name,
                            style = MaterialTheme.typography.bodyMedium,
                            maxLines = 1
                        )
                        if (voice.locale.isNotBlank()) {
                            Text(
                                voice.locale,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 1
                            )
                        }
                    }
                    AxonysRadio(
                        selected = selected,
                        onClick = {
                            viewModel.updateIdentity(
                                identity.copy(voice_name = voice.name)
                            )
                        }
                    )
                }
            }
        }
    }
    // Débit/hauteur en mots d'abord (S2) : trois positions parlées, réglage
    // fin par curseurs uniquement en Avancé ci-dessous.
    Text("Débit de la voix", style = MaterialTheme.typography.labelLarge)
    Row(horizontalArrangement = Arrangement.spacedBy(AxonysSpacing.xs)) {
        listOf(0.8 to "Plus lente", 1.0 to "Normale", 1.3 to "Plus rapide").forEach { (value, label) ->
            FilterChip(
                selected = kotlin.math.abs(identity.voice_rate - value) < 0.08,
                onClick = { viewModel.updateIdentity(identity.copy(voice_rate = value)) },
                label = { Text(label) },
                modifier = Modifier.weight(1f)
            )
        }
    }
    Text("Hauteur de la voix", style = MaterialTheme.typography.labelLarge)
    Row(horizontalArrangement = Arrangement.spacedBy(AxonysSpacing.xs)) {
        listOf(0.85 to "Plus grave", 1.0 to "Normale", 1.15 to "Plus aiguë").forEach { (value, label) ->
            FilterChip(
                selected = kotlin.math.abs(identity.voice_pitch - value) < 0.08,
                onClick = { viewModel.updateIdentity(identity.copy(voice_pitch = value)) },
                label = { Text(label) },
                modifier = Modifier.weight(1f)
            )
        }
    }
    var voiceAdvancedExpanded by rememberSaveable { mutableStateOf(false) }
    AgentPanelDisclosure(
        label = "Avancé — réglage fin de la voix",
        expanded = voiceAdvancedExpanded,
        summary = "Débit ${"%.1f".format(identity.voice_rate)} · hauteur ${"%.1f".format(identity.voice_pitch)}",
        onToggle = { voiceAdvancedExpanded = !voiceAdvancedExpanded }
    )
    if (voiceAdvancedExpanded) {
        // Brouillons locaux pendant le glissement : un seul envoi à la fin,
        // jamais une rafale de PUT identité par tick de curseur.
        var rateDraft by remember(identity.voice_rate) { mutableStateOf(identity.voice_rate) }
        var pitchDraft by remember(identity.voice_pitch) { mutableStateOf(identity.voice_pitch) }
        Text("Débit : ${"%.1f".format(rateDraft)}", style = MaterialTheme.typography.bodySmall)
        Slider(
            value = rateDraft.toFloat(),
            onValueChange = { rateDraft = it.toDouble() },
            onValueChangeFinished = {
                if (rateDraft != identity.voice_rate) {
                    viewModel.updateIdentity(identity.copy(voice_rate = rateDraft))
                }
            },
            valueRange = 0.5f..2f,
            enabled = true
        )
        Text("Hauteur : ${"%.1f".format(pitchDraft)}", style = MaterialTheme.typography.bodySmall)
        Slider(
            value = pitchDraft.toFloat(),
            onValueChange = { pitchDraft = it.toDouble() },
            onValueChangeFinished = {
                if (pitchDraft != identity.voice_pitch) {
                    viewModel.updateIdentity(identity.copy(voice_pitch = pitchDraft))
                }
            },
            valueRange = 0.5f..2f,
            enabled = true
        )
    }
    TextButton(
        onClick = {
            val engine = tts ?: return@TextButton
            val voice = identity.voice_name?.let { wanted ->
                engine.voices?.firstOrNull { it.name == wanted }
            }
            if (voice != null) engine.voice = voice
            engine.setSpeechRate(identity.voice_rate.toFloat())
            engine.setPitch(identity.voice_pitch.toFloat())
            engine.setLanguage(Locale.FRENCH)
            engine.speak(
                "Bonjour, je suis ${identity.displayName}. Voici ma voix.",
                TextToSpeech.QUEUE_FLUSH, null, "identity_preview"
            )
        },
        modifier = Modifier.heightIn(min = 48.dp)
    ) { Text("Écouter un aperçu") }
    AxonysStatusChip(
        text = if (identity.voice_name == null) "Voix par défaut de l'appareil" else "Voix personnalisée",
        tone = if (identity.voice_name == null) AxonysTone.Neutral else AxonysTone.Info
    )
}
