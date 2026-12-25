package com.axonys.ai

import android.Manifest
import android.app.TimePickerDialog
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Person
import androidx.compose.material.icons.filled.Shield
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.material3.MaterialTheme
import android.util.Log
import androidx.compose.ui.platform.LocalContext
import androidx.core.content.ContextCompat
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import com.axonys.ai.ui.components.AxonysAvatar
import com.axonys.ai.ui.components.AxonysSwitch
import com.axonys.ai.ui.components.avatarArtifactForPresence
import com.axonys.ai.ui.components.avatarPresenceLabel
import com.axonys.ai.ui.components.deriveAvatarPresence
import com.axonys.ai.ui.components.hasActiveAgentRun
import com.axonys.ai.ui.components.IdeasScreen
import java.util.Locale

/**
 * Refonte — hôte d'overlay unique : UN SEUL écran par-dessus la base à la
 * fois, jamais d'empilement. Le retour système le referme (géré dans
 * MainScreen avant le tiroir et le journal de navigation).
 */
enum class AxonysOverlay { AGENT, SUIVIS, MEMORY, CONNECTEURS, IDEES }

@Composable
fun AxonysOverlayHost(
    viewModel: MainViewModel,
    currentUserId: String,
    onOpenPriorities: (String?) -> Unit,
    // Réglages = page directe du pager (accès direct restauré le 17/12,
    // distinct du centre ouvert par l'avatar) ; Décisions = page 3.
    onOpenSettings: () -> Unit = {},
    onOpenDecisions: () -> Unit = {},
    onOpenChatProposal: (String) -> Unit = {},
    onAnalyzeCapture: (String) -> Unit = {},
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
            // L'overlay consomme tous les taps, y compris sur ses zones
            // vides (bandes de padding système, espaces entre cartes) :
            // sans cela, le tap traverse jusqu'à la page en dessous —
            // p. ex. le bouton tiroir de l'en-tête du chat sous le centre
            // de contrôle (retour appareil 18/12). Les enfants cliquables
            // gardent leurs taps (consommation la plus interne d'abord).
            .clickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = null
            ) { }
            .then(contentModifier)
    ) {
        when (overlay) {
            AxonysOverlay.AGENT -> ControlCenterHome(
                viewModel = viewModel,
                onClose = viewModel::closeOverlay,
                onOpenSettings = onOpenSettings,
                onOpenDecisions = onOpenDecisions
            )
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
                            .status.equals("deleted", ignoreCase = true)
                    } catch (e: Exception) {
                        Log.e("MemoryDelete", "Error: ${e.message}")
                        false
                    }
                },
                onUpdateFact = { original, updated ->
                    // On utilise l'identité courante pour l'appel API
                    val token = AuthManager.getFreshIdentityToken(context) ?: ""
                    try {
                        repository.updateMemoryFact(token, original.fact, updated.fact)
                            .status.equals("updated", ignoreCase = true)
                    } catch (e: Exception) {
                        Log.e("MemoryUpdate", "Error: ${e.message}")
                        false
                    }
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
            AxonysOverlay.IDEES -> Column(
                modifier = Modifier
                    .fillMaxSize()
                    .background(MaterialTheme.colorScheme.background)
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 12.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        "Idées / Rêves",
                        style = MaterialTheme.typography.headlineSmall,
                        modifier = Modifier.weight(1f)
                    )
                    IconButton(onClick = viewModel::closeOverlay) {
                        Icon(
                            imageVector = Icons.Filled.Close,
                            contentDescription = "Fermer les idées et les rêves"
                        )
                    }
                }
                Box(modifier = Modifier.weight(1f)) {
                    IdeasScreen(viewModel = viewModel)
                }
            }
            // Spotlight et Focus restent volontairement dormants (décision
            // opérateur 11/12) : écrans présents dans le code, aucun accès.
        }
    }
}

/** Pages internes du centre de contrôle (ouvert par le tap avatar). */
internal enum class CentrePage { HOME, IDENTITY, TRUST, ADVANCED }

/**
 * Lien profond historique du panneau (`openOverlay(AGENT, segment)`) :
 * 2 = Identité, 3 = Autonomie/Confiance, 5 = Réglages/Avancé. Pur, testé.
 */
internal fun centrePageForPanelTab(tab: Int): CentrePage = when (tab) {
    2 -> CentrePage.IDENTITY
    3 -> CentrePage.TRUST
    5 -> CentrePage.ADVANCED
    else -> CentrePage.HOME
}

/**
 * Centre de contrôle (retour captures 17/12 appliqué) : DISTINCT de
 * Réglages (page directe du pager, restaurée) et ouvert par le tap
 * avatar. Chaque entrée ouvre un écran réel dont les modifications
 * persistent sur le compte — fini la vitrine à trois entrées mortes :
 * Identité = nom/avatar/thème/voix/personnalité (onglet Identité +
 * Soul existants), Confiance = autorisation de l'agent, autonomie par
 * domaine, attention mesurée et mémoire récente, Avancé = briefing,
 * horaires silencieux, notifications de cet appareil, diagnostics.
 * Les contenus déjà dans Réglages (compte, budget, données) n'y sont
 * pas dupliqués : un bouton y renvoie.
 */
@Composable
private fun ControlCenterHome(
    viewModel: MainViewModel,
    onClose: () -> Unit,
    onOpenSettings: () -> Unit = {},
    onOpenDecisions: () -> Unit = {}
) {
    var page by remember { mutableStateOf(CentrePage.HOME) }
    // Lien profond : chaque ouverture ciblée (Réglages → thème/identité,
    // notifications…) atterrit sur la page demandée, jamais sur l'accueil.
    LaunchedEffect(viewModel.agentPanelTabRequest) {
        page = centrePageForPanelTab(viewModel.agentPanelTab)
    }
    val context = LocalContext.current
    val signedIn = remember { AgentSettingsOutbox.owner(context) != null }

    when (page) {
        CentrePage.HOME -> CentreHomeContent(
            viewModel = viewModel,
            onClose = onClose,
            onOpenIdentity = { page = CentrePage.IDENTITY },
            onOpenTrust = { page = CentrePage.TRUST },
            onOpenAdvanced = { page = CentrePage.ADVANCED },
            onOpenDecisions = onOpenDecisions
        )
        CentrePage.IDENTITY -> CentreSubPage(
            title = "Identité",
            onBack = { page = CentrePage.HOME },
            onClose = onClose
        ) {
            AgentPanelIdentityContent(viewModel)
            Spacer(Modifier.height(16.dp))
            AgentPanelSoulContent(
                soul = viewModel.agentSoul,
                signedIn = signedIn,
                conflicts = viewModel.agentSoulInstructionConflicts,
                onChange = viewModel::updateAgentSoul
            )
        }
        CentrePage.TRUST -> CentreSubPage(
            title = "Confiance",
            onBack = { page = CentrePage.HOME },
            onClose = onClose
        ) {
            LaunchedEffect(Unit) {
                viewModel.syncCloudAgentSettings()
                viewModel.refreshAgentActivity()
            }
            AgentPanelOverviewContent(
                state = AgentPanelOverviewState(
                    status = when {
                        viewModel.agentSettingsPending -> "Modification locale en attente"
                        !viewModel.agentSettingsLoaded -> "État serveur non confirmé"
                        viewModel.agentReadiness == null ->
                            "Réglages chargés, exécution serveur non confirmée"
                        viewModel.agentReadiness?.delivery_enabled == false ->
                            "Serveur en pause globale"
                        viewModel.agentReadiness?.background_enabled == false ->
                            "Boucles cloud désactivées sur le serveur"
                        viewModel.agentReadiness?.shadow_mode == true ->
                            "Observation cloud · aucune notification envoyée"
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
            Spacer(Modifier.height(16.dp))
            AgentPanelAutonomyContent(
                levels = viewModel.agentAutonomyLevels,
                signedIn = signedIn && viewModel.cloudAgentEnabled,
                onLevelChange = viewModel::updateAgentAutonomyLevel,
                report = viewModel.agentAutonomyReport
            )
            Spacer(Modifier.height(16.dp))
            AgentPanelAttentionMemoryContent(
                attentionState = viewModel.agentAttentionState,
                facts = viewModel.situationFacts,
                googleConnected = viewModel.googleConnected,
                mcpServers = viewModel.mcpServers,
                journalEntries = viewModel.agentJournal,
                onRetry = { viewModel.refreshAgentActivity(force = true) }
            )
            Spacer(Modifier.height(16.dp))
            OutlinedButton(
                onClick = { viewModel.openOverlay(AxonysOverlay.MEMORY) },
                modifier = Modifier.fillMaxWidth()
            ) { Text("Examiner les souvenirs et leurs dates de validité") }
            Spacer(Modifier.height(16.dp))
            OutlinedButton(
                onClick = onOpenSettings,
                modifier = Modifier.fillMaxWidth()
            ) { Text("Compte, données et suppression : dans Réglages") }
        }
        CentrePage.ADVANCED -> CentreSubPage(
            title = "Avancé",
            onBack = { page = CentrePage.HOME },
            onClose = onClose
        ) {
            CentreAdvancedContent(viewModel, signedIn)
        }
    }
}

@Composable
private fun CentreSubPage(
    title: String,
    onBack: () -> Unit,
    onClose: () -> Unit,
    content: @Composable () -> Unit
) {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(horizontal = 16.dp, vertical = 8.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically
        ) {
            TextButton(onClick = onBack) { Text("‹ Centre") }
            Text(
                text = title,
                style = MaterialTheme.typography.titleLarge,
                fontWeight = FontWeight.Bold,
                color = MaterialTheme.colorScheme.onSurface,
                modifier = Modifier.weight(1f)
            )
            IconButton(onClick = onClose) {
                Icon(
                    imageVector = Icons.Filled.Close,
                    contentDescription = "Fermer le centre de contrôle",
                    tint = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
        Column(
            modifier = Modifier
                .weight(1f)
                .verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            content()
        }
    }
}

/** Avancé du centre : briefing, silences, notifications de cet appareil,
 *  diagnostics — tous persistés par les mêmes méthodes que le panneau. */
@Composable
private fun CentreAdvancedContent(viewModel: MainViewModel, signedIn: Boolean) {
    val context = LocalContext.current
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

    Row(verticalAlignment = Alignment.CenterVertically) {
        Column(modifier = Modifier.weight(1f)) {
            Text("Morning Briefing")
            Text(
                "Ton assistant résume ta journée chaque matin.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
        AxonysSwitch(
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
    }, enabled = signedIn) {
        Text("Heure du briefing : %02d:%02d".format(
            viewModel.briefingHour, viewModel.briefingMinute))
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
        AxonysSwitch(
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
        AxonysSwitch(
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
            Text("Horaires silencieux")
            Text(
                if (viewModel.agentQuietStart != null)
                    "Aucune notification entre ${viewModel.agentQuietStart?.take(5)} et ${viewModel.agentQuietEnd?.take(5)}."
                else "Désactivés : les notifications arrivent à tout moment.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
        AxonysSwitch(
            checked = viewModel.agentQuietStart != null,
            enabled = signedIn,
            onCheckedChange = {
                if (it) viewModel.updateAgentQuietHours("22:00:00", "08:00:00")
                else viewModel.updateAgentQuietHours(null, null)
            }
        )
    }
    if (viewModel.agentQuietStart != null) {
        Row {
            TextButton(onClick = {
                TimePickerDialog(context, { _, hour, minute ->
                    viewModel.updateAgentQuietHours(
                        String.format(Locale.US, "%02d:%02d:00", hour, minute),
                        viewModel.agentQuietEnd ?: "08:00:00")
                }, 22, 0, true).show()
            }, enabled = signedIn) { Text("Début ${viewModel.agentQuietStart?.take(5)}") }
            TextButton(onClick = {
                TimePickerDialog(context, { _, hour, minute ->
                    viewModel.updateAgentQuietHours(
                        viewModel.agentQuietStart ?: "22:00:00",
                        String.format(Locale.US, "%02d:%02d:00", hour, minute))
                }, 8, 0, true).show()
            }, enabled = signedIn) { Text("Fin ${viewModel.agentQuietEnd?.take(5)}") }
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
        AxonysSwitch(
            checked = viewModel.agentPushEnabled,
            enabled = signedIn,
            onCheckedChange = viewModel::updateAgentPushEnabled
        )
    }
    TextButton(onClick = {
        context.startActivity(
            Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS)
                .putExtra(Settings.EXTRA_APP_PACKAGE, context.packageName))
    }) { Text("Vérifier les autorisations Android") }

    Spacer(Modifier.height(16.dp))
    Text(
        "Diagnostics",
        style = MaterialTheme.typography.titleMedium,
        fontWeight = FontWeight.Bold
    )
    Text(
        BuildIdentity.current().label(),
        style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant
    )
    viewModel.agentReadiness?.let { readiness ->
        Text(
            when {
                readiness.delivery_enabled == false -> "Serveur en pause globale."
                readiness.background_enabled == false -> "Boucles cloud désactivées sur le serveur."
                readiness.shadow_mode == true -> "Observation cloud : rien n’est envoyé."
                else -> "Agent cloud actif côté serveur."
            },
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        readiness.next_proactive_window_at?.let { nextAt ->
            Text(
                "Prochaine fenêtre : ${TaskDeadlineCodec.display(nextAt)}",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
    TextButton(onClick = {
        val sendIntent = Intent(Intent.ACTION_SEND).apply {
            type = "text/plain"
            putExtra(Intent.EXTRA_SUBJECT, "AxonysAI — diagnostic du build")
            putExtra(Intent.EXTRA_TEXT, BuildIdentity.current().diagnosticText())
        }
        context.startActivity(
            Intent.createChooser(sendIntent, "Partager le diagnostic du build"))
    }) { Text("Partager le diagnostic du build") }
}

@Composable
private fun CentreHomeContent(
    viewModel: MainViewModel,
    onClose: () -> Unit,
    onOpenIdentity: () -> Unit,
    onOpenTrust: () -> Unit,
    onOpenAdvanced: () -> Unit,
    onOpenDecisions: () -> Unit
) {
    val identity = viewModel.identity
    // Nom choisi partout (17/12) : displayName retombe sur « Axonys »
    // seulement si aucun nom n'a jamais été choisi.
    val name = identity.displayName

    // Présence actuelle pour la phrase d'état et l'avatar animé.
    val currentPresence = deriveAvatarPresence(
        isListening = false,
        isThinking = viewModel.isLoading || viewModel.isModelLaunching || viewModel.isOptimizing,
        isToolRunning = viewModel.isToolRunning,
        isAgentRunActive = hasActiveAgentRun(viewModel.agentRuns) ||
            viewModel.agentResponsibilities.any { it.status in setOf("planning", "active") },
        isSpeaking = false,
        isWaitingDecision = viewModel.agentProposals.any { it.status == "awaiting_confirmation" } ||
            viewModel.agentResponsibilities.any { it.status == "waiting_for_user" },
        isPaused = !viewModel.cloudAgentEnabled
    )

    val pendingCount = viewModel.agentProposals.count { it.status == "awaiting_confirmation" }
    val activeRun = viewModel.agentRuns.firstOrNull { it.status == "running" }
    val activeResp = viewModel.agentResponsibilities.firstOrNull {
        it.status == "active" || it.status == "planning" || it.status == "waiting_for_user"
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(16.dp)
            .verticalScroll(rememberScrollState())
    ) {
        // En-tête : avatar + nom choisi + état (une seule fois, 17/12).
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Box(
                modifier = Modifier.size(72.dp),
                contentAlignment = Alignment.Center
            ) {
                AxonysAvatar(
                    identity = identity,
                    presence = currentPresence,
                    size = 72.dp,
                    bitmapBytes = avatarArtifactForPresence(identity, currentPresence)?.let {
                        viewModel.avatarBytesById[it]
                    }
                )
            }
            Spacer(modifier = Modifier.width(8.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = name,
                    style = MaterialTheme.typography.titleLarge,
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.onSurface
                )
                Text(
                    text = avatarPresenceLabel(currentPresence, name),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                if (activeResp != null) {
                    Text(
                        text = "Suivi en cours : ${activeResp.title}",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.primary,
                        maxLines = 2
                    )
                }
            }
            Spacer(modifier = Modifier.width(8.dp))
            IconButton(onClick = onClose) {
                Icon(
                    imageVector = Icons.Filled.Close,
                    contentDescription = "Fermer le centre de contrôle",
                    tint = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }

        Spacer(modifier = Modifier.height(24.dp))

        // Tâche en cours
        if (activeRun != null || activeResp != null) {
            Card(
                modifier = Modifier.fillMaxWidth().padding(top = 12.dp),
                shape = RoundedCornerShape(12.dp)
            ) {
                Column(modifier = Modifier.padding(16.dp)) {
                    Text(
                        text = "Tâche en cours",
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                    Text(
                        text = if (activeRun != null) {
                            "Travail de fond en cours (${activeRun.status}) — la conversation continue."
                        } else {
                            "Responsabilité active (${activeResp?.status ?: "inconnu"}) — résultat à venir."
                        },
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
        }

        // Décisions préparées : la carte entière mène aux Décisions.
        if (pendingCount > 0) {
            Card(
                onClick = onOpenDecisions,
                modifier = Modifier.fillMaxWidth().padding(top = 12.dp),
                shape = RoundedCornerShape(12.dp)
            ) {
                Column(modifier = Modifier.padding(16.dp)) {
                    Text(
                        text = "$pendingCount décision(s) à préparer",
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                    Text(
                        text = "Touche pour ouvrir les Décisions et trancher.",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
        }

        // État du moment quand rien n'attend : l'accueil n'est jamais un
        // trou vide sous les entrées (17/12), ces lignes sont les compteurs
        // réels déjà chargés, pas un résumé inventé.
        if (pendingCount == 0) {
            val suivisEnCours = viewModel.agentResponsibilities.count {
                it.status == "active" || it.status == "planning" ||
                    it.status == "waiting_for_user"
            }
            Card(
                modifier = Modifier.fillMaxWidth().padding(top = 12.dp),
                shape = RoundedCornerShape(12.dp)
            ) {
                Column(modifier = Modifier.padding(16.dp)) {
                    Text(
                        text = "En ce moment",
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                    Text(
                        text = if (viewModel.cloudAgentEnabled) {
                            "Agent autorisé — actif même app fermée."
                        } else {
                            "Agent en pause — réactive-le dans Confiance."
                        },
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Text(
                        text = "Décisions en attente : aucune",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Text(
                        text = "Suivis en cours : " +
                            if (suivisEnCours == 0) "aucun" else suivisEnCours.toString(),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
        }

        // Activité récente : le centre n'est pas qu'une vitrine (17/12).
        if (viewModel.agentJournal.isNotEmpty()) {
            Spacer(modifier = Modifier.height(16.dp))
            Text(
                text = "Activité récente",
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Bold,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            viewModel.agentJournal.take(3).forEach { entry ->
                Text(
                    text = "${agentJournalKindLabel(entry.kind)} · " +
                        "${agentJournalStatusLabel(entry.status)}" +
                        (entry.at?.let { " · ${TaskDeadlineCodec.display(it)}" } ?: ""),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 2,
                    modifier = Modifier.padding(top = 4.dp)
                )
            }
        }

        Spacer(modifier = Modifier.height(24.dp))

        // Entrées réelles : chacune ouvre son écran, modifications persistées.
        Text(
            text = "Entrées",
            style = MaterialTheme.typography.titleMedium,
            fontWeight = FontWeight.Bold,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(bottom = 8.dp)
        )

        ControlCenterEntry(
            icon = Icons.Filled.Person,
            title = "Identité",
            subtitle = "Nom, avatar, thème, voix, personnalité",
            onClick = onOpenIdentity
        )
        ControlCenterEntry(
            icon = Icons.Filled.Shield,
            title = "Confiance",
            subtitle = "Autoriser l'agent, autonomie par domaine, attention mesurée, mémoire récente",
            onClick = onOpenTrust
        )
        ControlCenterEntry(
            icon = Icons.Filled.Settings,
            title = "Avancé",
            subtitle = "Briefing, heures silencieuses, notifications sur cet appareil, diagnostics",
            onClick = onOpenAdvanced
        )

        Spacer(modifier = Modifier.height(16.dp))
        Text(
            text = "Compte, budget et suppression de tes données restent " +
                "dans Réglages, en accès direct dans la barre du bas.",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
    }
}

/** Entrée unique du centre de contrôle : carte entière cliquable (17/12 :
 *  avant, seul le contenu paddé répondait au tap et Avancé ne faisait rien). */
@Composable
private fun ControlCenterEntry(
    icon: ImageVector,
    title: String,
    subtitle: String,
    onClick: () -> Unit
) {
    Card(
        onClick = onClick,
        modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp),
        shape = RoundedCornerShape(12.dp),
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.surfaceContainerLow
        )
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(16.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.primary,
                modifier = Modifier.size(24.dp)
            )
            Spacer(modifier = Modifier.width(12.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = title,
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.onSurface
                )
                Text(
                    text = subtitle,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 2
                )
            }
            Spacer(modifier = Modifier.width(8.dp))
            Text(
                text = "›",
                style = MaterialTheme.typography.titleLarge,
                color = MaterialTheme.colorScheme.primary
            )
        }
    }
}
