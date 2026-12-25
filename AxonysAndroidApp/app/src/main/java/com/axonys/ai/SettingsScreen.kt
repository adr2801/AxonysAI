package com.axonys.ai

import android.app.TimePickerDialog
import android.content.Intent
import android.net.ConnectivityManager
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Download
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import com.axonys.ai.ui.components.AxonysColors
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import kotlin.math.roundToInt
import kotlinx.coroutines.delay
import com.axonys.ai.ui.components.AxonysCaption
import com.axonys.ai.ui.components.AxonysCard
import com.axonys.ai.ui.components.AxonysDangerTextButton
import com.axonys.ai.ui.components.AxonysDialog
import com.axonys.ai.ui.components.LegalDocument
import com.axonys.ai.ui.components.LegalDocumentScreen
import com.axonys.ai.ui.components.AxonysDivider
import com.axonys.ai.ui.components.AxonysMenuButton
import com.axonys.ai.ui.components.AxonysOutlinedButton
import com.axonys.ai.ui.components.AxonysPrimaryButton
import com.axonys.ai.ui.components.AxonysRadio
import com.axonys.ai.ui.components.AxonysRow
import com.axonys.ai.ui.components.AxonysSwitch
import com.axonys.ai.ui.components.AxonysScreenTitle
import com.axonys.ai.ui.components.AxonysSection
import com.axonys.ai.ui.components.AxonysSpacing
import com.google.android.gms.auth.api.signin.GoogleSignInAccount
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch

/**
 * Écran paramètres réorganisé : Compte → Assistant cloud → Notifications →
 * Mémoire et données → Intelligence locale → Apparence.
 * 100 % système de design (AxonysSection/Card/Row/Divider/Caption/Boutons) :
 * aucun rayon, espacement ni petit texte ad hoc. Aucun comportement modifié :
 * mêmes callbacks, mêmes gardes. Les sections sont des composables purs
 * (captures Paparazzi directes, sans ViewModel).
 */
@Composable
fun SettingsScreen(
    onOpenControlCenter: (() -> Unit)? = null,
    // Lien profond vers l'onglet Identité du centre de contrôle (thème,
    // nom, avatar, voix y sont réglés une seule fois) ; null = ligne non
    // cliquable (aperçus/tests).
    onOpenIdentityTab: (() -> Unit)? = null,
    onOpenProfileEditor: () -> Unit = {},
    themeMode: ThemeMode,
    accountUsage: UsageBudget? = null,
    adsConfigured: Boolean = false,
    settingsAdsEnabled: Boolean = false,
    onRequestAdsConsent: () -> Unit = {},
    onPurchaseProduct: (String) -> Unit = {},
    productPrices: Map<String, String> = emptyMap(),
    onRewardedBudgetAd: () -> Unit = {},
    rewardedAdInProgress: Boolean = false,
    rewardedAdMessage: String? = null,
    budgetMessage: String? = null,
    isIslandEnabled: Boolean = true,
    isModelInstalled: Boolean = false,
    isDownloadingModel: Boolean = false,
    modelDownloadProgress: Float = 0f,
    recommendedLocalModelName: String? = null,
    canDownloadLocalModel: Boolean = true,
    modelDownloadError: String? = null,
    isWorkspaceCloudConnected: Boolean = false,
    onDeleteLocalModels: () -> Unit = {},
    googleAccount: GoogleSignInAccount?,
    // Identité Axonys active (clé des conversations/historiques). Affichée pour
    // lever toute ambiguïté de compte ; null = masquée.
    axonysUserId: String? = null,
    onIslandToggle: (Boolean) -> Unit = {},
    onDownloadModel: () -> Unit = {},
    onGoogleSignIn: () -> Unit,
    onGoogleSignOut: () -> Unit,
    onWorkspaceConnect: () -> Unit = {},
    onWorkspaceDisconnect: () -> Unit = {},
    isWorkspaceDriveGranted: Boolean = false,
    onWorkspaceDriveConnect: () -> Unit = {},
    onWorkspaceDrivePurge: () -> Unit = {},
    onExploreMemory: () -> Unit,
    dataExportJson: String? = null,
    dataExportPending: Boolean = false,
    onExportData: () -> Unit = {},
    onExportConsumed: () -> Unit = {},
    onDeleteAllData: () -> Unit = {},
    // Thanos : désactivé sans compte (rien à effacer), résultat honnête
    // affiché sous le bouton + dans l'overlay (null = jamais lancé).
    canWipeData: Boolean = true,
    wipeResult: Boolean? = null,
    // Serveurs MCP (admin uniquement, masqué sinon) : props + callbacks,
    // section pure affichée dans « Avancé ».
    isAdmin: Boolean = false,
    mcpServers: List<McpServerItem> = emptyList(),
    mcpDiscoveredTools: List<McpToolInfo> = emptyList(),
    mcpDiscovering: Boolean = false,
    mcpAdminError: String? = null,
    mcpOAuthStarting: Boolean = false,
    onMcpDiscover: (String, String) -> Unit = { _, _ -> },
    onMcpRegister: (String, String, List<String>) -> Unit = { _, _, _ -> },
    onMcpToggleStatus: (String, Boolean) -> Unit = { _, _ -> },
    onMcpDelete: (String) -> Unit = {},
    onMcpSetAuth: (String, String) -> Unit = { _, _ -> },
    onMcpClearAuth: (String) -> Unit = {},
    onMcpOAuthConnect: (String) -> Unit = {},
    onMcpRefresh: () -> Unit = {},
    onMcpClearError: () -> Unit = {},
    // Machines (avancé) : profils de serveurs Axonys, section pure.
    serverProfiles: List<ServerProfile> = emptyList(),
    currentServerUrl: String = "",
    machineProbeStates: Map<String, MachineProbeState> = emptyMap(),
    machineSwitchingId: String? = null,
    onProbeMachine: (ServerProfile) -> Unit = {},
    onSwitchMachine: (ServerProfile) -> Unit = {},
    onAddMachine: (String, String) -> Unit = { _, _ -> },
    onRemoveMachine: (String) -> Unit = {},
    // PC distant (phase 5) : appareils desktop appairés + ordres, section pure.
    desktopDevices: List<DesktopDevice> = emptyList(),
    desktopDevicesMessage: String? = null,
    desktopOrderStatus: String? = null,
    desktopBusy: Boolean = false,
    onLoadDesktopDevices: () -> Unit = {},
    onPairDesktop: (String) -> Unit = {},
    onRevokeDesktop: (String) -> Unit = {},
    onSendDesktopOrder: (String, String, String) -> Unit = { _, _, _ -> },
    onRefreshDesktopOrder: () -> Unit = {},
    // Types de propositions mis en silence (Phase 4) : réactivation explicite.
    mutedProposalTypes: Map<String, String> = emptyMap(),
    onReactivateProposalType: (String) -> Unit = {},
    // Bouton tiroir en haut à gauche (retour appareil 18/12), même place
    // que toutes les pages ; défaut neutre pour les aperçus/tests.
    onOpenMenu: () -> Unit = {},
    // BYOK (avancé) : état masqué + routage sémantique, section pure.
) {
    val context = LocalContext.current
    val ioScope = rememberCoroutineScope()
    // Export « Télécharger mes données » : le JSON assemblé par le ViewModel
    // est proposé en fichier via le sélecteur système, jamais affiché en clair.
    // Écriture sur IO (jamais d'ANR sur Main) et consommation unique : une
    // rotation ne rouvre pas le sélecteur.
    var lastExportLaunched by remember { mutableStateOf<String?>(null) }
    val exportLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.CreateDocument("application/json")
    ) { uri ->
        val json = dataExportJson
        if (uri != null && json != null) {
            ioScope.launch(Dispatchers.IO) {
                try {
                    context.contentResolver.openOutputStream(uri)?.use { stream ->
                        stream.write(json.toByteArray())
                    }
                } catch (_: Exception) {
                }
            }
        }
        onExportConsumed()
    }
    LaunchedEffect(dataExportJson) {
        if (dataExportJson != null && dataExportJson != lastExportLaunched) {
            lastExportLaunched = dataExportJson
            exportLauncher.launch("axonys-donnees.json")
        }
    }
    val connectivityManager = remember {
        context.getSystemService(ConnectivityManager::class.java)
    }
    var showMobileDataWarning by remember { mutableStateOf(false) }
    var showDeleteModelConfirmation by remember { mutableStateOf(false) }
    // Survit à la rotation (sinon la section avancée disparaît au pivot).
    var showAdvancedSettings by rememberSaveable { mutableStateOf(false) }
    // Snap Thanos plein écran : l'overlay vit à la racine (Box), pas dans la
    // colonne scrollable (sinon fillMaxSize = taille du contenu, pas l'écran).
    var showSnap by remember { mutableStateOf(false) }
    // Textes légaux dans l'app (viewer intégré), jamais le navigateur externe.
    var legalDocument by remember { mutableStateOf<LegalDocument?>(null) }

    if (showMobileDataWarning) {
        AxonysDialog(
            title = "Téléchargement sur réseau mobile",
            message = "Le modèle sélectionné peut dépasser 2,5 Go. Tu veux utiliser tes données mobiles ?",
            confirmLabel = "Continuer",
            onConfirm = {
                showMobileDataWarning = false
                onDownloadModel()
            },
            dismissLabel = "Annuler",
            onDismiss = { showMobileDataWarning = false }
        )
    }

    if (showDeleteModelConfirmation) {
        AxonysDialog(
            title = "Supprimer le modèle local ?",
            message = "Le fichier téléchargé sera supprimé de cet appareil. Il faudra le télécharger à nouveau pour utiliser l’IA locale.",
            confirmLabel = "Supprimer",
            onConfirm = {
                showDeleteModelConfirmation = false
                onDeleteLocalModels()
            },
            dismissLabel = "Annuler",
            onDismiss = { showDeleteModelConfirmation = false },
            danger = true
        )
    }

    Box(modifier = Modifier.fillMaxSize()) {
    Column(
        modifier = Modifier.fillMaxSize().padding(AxonysSpacing.lg)
            .verticalScroll(rememberScrollState()),
        verticalArrangement = Arrangement.spacedBy(AxonysSpacing.xl)
    ) {
        // Bouton tiroir en haut à gauche, seul sur sa ligne (même place
        // sur toutes les pages, retour appareil 18/12) : le titre reste
        // aligné au bord gauche avec le contenu dessous.
        AxonysMenuButton(onClick = onOpenMenu)
        Spacer(modifier = Modifier.height(12.dp))
        Row(verticalAlignment = Alignment.CenterVertically) {
            AxonysScreenTitle(
                title = "Paramètres",
                subtitle = "Compte, agent, données.",
                modifier = Modifier.weight(1f)
            )
            SettingsModeButton(
                showAdvancedSettings = showAdvancedSettings,
                onToggle = { showAdvancedSettings = !showAdvancedSettings }
            )
        }

        SettingsBudgetSection(
            usage = accountUsage,
            adsConfigured = adsConfigured,
            adsEnabled = settingsAdsEnabled,
            onRequestAdsConsent = onRequestAdsConsent,
            onPurchaseProduct = onPurchaseProduct,
            productPrices = productPrices,
            onRewardedBudgetAd = onRewardedBudgetAd,
            rewardedAdInProgress = rewardedAdInProgress,
            rewardedAdMessage = rewardedAdMessage,
            budgetMessage = budgetMessage
        )

        SettingsCompteSection(
            googleAccount = googleAccount,
            axonysUserId = axonysUserId,
            isWorkspaceCloudConnected = isWorkspaceCloudConnected,
            isWorkspaceDriveGranted = isWorkspaceDriveGranted,
            onGoogleSignIn = onGoogleSignIn,
            onGoogleSignOut = onGoogleSignOut,
            onWorkspaceConnect = onWorkspaceConnect,
            onWorkspaceDisconnect = onWorkspaceDisconnect,
            onWorkspaceDriveConnect = onWorkspaceDriveConnect,
            onWorkspaceDrivePurge = onWorkspaceDrivePurge,
            onOpenProfileEditor = onOpenProfileEditor
        )
        // Phase 0 (14/12) : version + numéro de build visibles (incrémentés à
        // chaque tranche) et diagnostic partageable en un tap — la preuve du
        // build installé à joindre à toute capture d'écran.
        val settingsContext = LocalContext.current
        AxonysCaption(
            text = BuildIdentity.current().label(),
            modifier = Modifier.align(Alignment.End)
        )
        TextButton(
            onClick = {
                val sendIntent = Intent(Intent.ACTION_SEND).apply {
                    type = "text/plain"
                    putExtra(Intent.EXTRA_SUBJECT, "AxonysAI — diagnostic du build")
                    putExtra(Intent.EXTRA_TEXT, BuildIdentity.current().diagnosticText())
                }
                settingsContext.startActivity(
                    Intent.createChooser(sendIntent, "Partager le diagnostic du build")
                )
            },
            modifier = Modifier.align(Alignment.End)
        ) { Text("Partager le diagnostic du build") }
        TextButton(
            onClick = { legalDocument = LegalDocument.PRIVACY },
            modifier = Modifier.align(Alignment.End)
        ) { Text("Politique de confidentialité") }
        TextButton(
            onClick = { legalDocument = LegalDocument.TERMS },
            modifier = Modifier.align(Alignment.End)
        ) { Text("Conditions générales d'utilisation") }

        if (onOpenControlCenter != null) {
            AxonysSection(title = "Agent") {
                AxonysCard {
                    AxonysRow(
                        title = "Centre de contrôle",
                        subtitle = "Pilotage complet de l’agent : état, attention, mémoire, Soul et arrêt d’urgence.",
                        onClick = onOpenControlCenter
                    )
                }
                // Règles de silence (Phase 4) : visibles et réversibles ici.
                mutedProposalTypes.entries
                    .filter { it.value == "mute" || it.value == "block" }
                    .sortedBy { it.key }
                    .forEach { (type, _) ->
                        Spacer(Modifier.height(8.dp))
                        AxonysRow(
                            title = agentProposalTitle(type),
                            subtitle = "Silence actif : plus de propositions de ce type",
                            trailing = {
                                TextButton(onClick = { onReactivateProposalType(type) }) {
                                    Text("Réactiver")
                                }
                            }
                        )
                    }
            }
        }


        SettingsMemoireSection(
            onExploreMemory = onExploreMemory,
            onExportData = onExportData,
            dataExportPending = dataExportPending,
            canWipe = canWipeData,
            wipeResult = wipeResult,
            onDeleteConfirmed = { showSnap = true }
        )

        // PC distant : toujours visible (pas derrière « Avancé ») — c'est
        // une action fréquente, pas un réglage d'expert. Hors ViewModel :
        // la section pure ne fait qu'appeler les callbacks.
        SettingsDevicesSection(
            devices = desktopDevices,
            message = desktopDevicesMessage,
            orderStatus = desktopOrderStatus,
            desktopBusy = desktopBusy,
            onLoad = onLoadDesktopDevices,
            onPair = onPairDesktop,
            onRevoke = onRevokeDesktop,
            onSendOrder = onSendDesktopOrder,
            onRefreshOrder = onRefreshDesktopOrder
        )

        if (showAdvancedSettings) {
            SettingsIntelligenceLocaleSection(
                isModelInstalled = isModelInstalled,
                isDownloadingModel = isDownloadingModel,
                modelDownloadProgress = modelDownloadProgress,
                recommendedLocalModelName = recommendedLocalModelName,
                canDownloadLocalModel = canDownloadLocalModel,
                modelDownloadError = modelDownloadError,
                onDownloadRequest = {
                    if (connectivityManager?.isActiveNetworkMetered == true) {
                        showMobileDataWarning = true
                    } else {
                        onDownloadModel()
                    }
                },
                onDeleteRequest = { showDeleteModelConfirmation = true }
            )
            if (isAdmin) {
                SettingsMcpAdminSection(
                    servers = mcpServers,
                    discoveredTools = mcpDiscoveredTools,
                    discovering = mcpDiscovering,
                    error = mcpAdminError,
                    oauthStarting = mcpOAuthStarting,
                    onDiscover = onMcpDiscover,
                    onRegister = onMcpRegister,
                    onToggleStatus = onMcpToggleStatus,
                    onDelete = onMcpDelete,
                    onSetAuth = onMcpSetAuth,
                    onClearAuth = onMcpClearAuth,
                    onOAuthConnect = onMcpOAuthConnect,
                    onRefresh = onMcpRefresh,
                    onClearError = onMcpClearError
                )
            }
            SettingsMachinesSection(
                profiles = serverProfiles,
                currentServerUrl = currentServerUrl,
                probeStates = machineProbeStates,
                switchingId = machineSwitchingId,
                onProbe = onProbeMachine,
                onSwitch = onSwitchMachine,
                onAdd = onAddMachine,
                onRemove = onRemoveMachine
            )
        }

        SettingsApparenceSection(
            themeMode = themeMode,
            onOpenIdentityTab = onOpenIdentityTab,
            isIslandEnabled = isIslandEnabled,
            onIslandToggle = onIslandToggle
        )
    }
        if (showSnap) {
            ThanosSnapOverlay(
                onSnap = onDeleteAllData,
                wipeResult = { wipeResult },
                onDone = { showSnap = false }
            )
        }
        legalDocument?.let { document ->
            LegalDocumentScreen(document, onClose = { legalDocument = null })
        }
    }
}

/** Libellé humain d’une sonde de machine (Réglages → Machines). */
/**
 * PC distant (phase 5) : appairage du desktop Axonys et envoi d'ordres
 * depuis le téléphone. Section pure : les appels vivent dans le
 * ViewModel ; le PC confirme chaque ordre à l'écran (ou selon ses
 * règles locales) avant exécution.
 */
@Composable
internal fun SettingsDevicesSection(
    devices: List<DesktopDevice>,
    message: String?,
    orderStatus: String?,
    desktopBusy: Boolean = false,
    onLoad: () -> Unit,
    onPair: (String) -> Unit,
    onRevoke: (String) -> Unit,
    onSendOrder: (String, String, String) -> Unit,
    onRefreshOrder: () -> Unit
) {
    var code by rememberSaveable { mutableStateOf("") }
    var workspace by rememberSaveable { mutableStateOf("") }
    var command by rememberSaveable { mutableStateOf("") }
    var selectedId by rememberSaveable { mutableStateOf<String?>(null) }
    val activeDevices = devices.filter { it.status == "active" }
    val selected = activeDevices.firstOrNull { it.id == selectedId } ?: activeDevices.firstOrNull()
    AxonysSection(title = "PC distant", count = devices.size) {
        AxonysCaption(
            "Pilote ton PC Axonys Desktop depuis ici : appaire-le avec le code affiché sur le PC, " +
                "puis envoie des ordres. Le PC confirme chaque ordre à l'écran (ou selon ses règles) avant de l'exécuter."
        )
        message?.let { AxonysCaption(it) }
        OutlinedTextField(
            value = code,
            onValueChange = { code = it.filter { ch -> ch.isDigit() }.take(6) },
            label = { Text("Code d'appairage (6 chiffres, affiché sur le PC)") },
            singleLine = true,
            modifier = Modifier.fillMaxWidth().padding(vertical = AxonysSpacing.sm)
        )
        Row(horizontalArrangement = Arrangement.spacedBy(AxonysSpacing.sm)) {
            AxonysPrimaryButton(
                text = if (desktopBusy) "Appairage…" else "Appairer",
                onClick = { onPair(code) },
                enabled = isValidDesktopPairCode(code) && !desktopBusy,
                modifier = Modifier.weight(1f).heightIn(min = 48.dp)
            )
            AxonysOutlinedButton(
                text = "Actualiser",
                onClick = onLoad,
                enabled = !desktopBusy,
                modifier = Modifier.weight(1f).heightIn(min = 48.dp)
            )
        }
        devices.forEach { device ->
            AxonysCard {
                Text(
                    device.name,
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.SemiBold
                )
                AxonysCaption(
                    listOf(device.platform, device.status, device.last_seen_at?.let { "vu $it" } ?: "")
                        .filter { it.isNotBlank() }
                        .joinToString(" · ")
                )
                if (device.status == "active") {
                    Row(horizontalArrangement = Arrangement.spacedBy(AxonysSpacing.sm)) {
                        TextButton(onClick = { selectedId = device.id }) {
                            Text(if (selected?.id == device.id) "PC choisi ✓" else "Choisir ce PC")
                        }
                        TextButton(onClick = { onRevoke(device.id) }, enabled = !desktopBusy) { Text("Révoquer") }
                    }
                }
            }
            Spacer(Modifier.height(AxonysSpacing.sm))
        }
        if (activeDevices.isNotEmpty()) {
            OutlinedTextField(
                value = workspace,
                onValueChange = { workspace = it.take(512) },
                label = { Text("Dossier du PC (chemin absolu, workspace de confiance sur le PC)") },
                singleLine = true,
                modifier = Modifier.fillMaxWidth().padding(vertical = AxonysSpacing.sm)
            )
            OutlinedTextField(
                value = command,
                onValueChange = { command = it.take(4000) },
                label = { Text("Commande à exécuter sur le PC") },
                singleLine = false,
                modifier = Modifier.fillMaxWidth().padding(vertical = AxonysSpacing.sm)
            )
            Row(horizontalArrangement = Arrangement.spacedBy(AxonysSpacing.sm)) {
                AxonysPrimaryButton(
                    text = if (desktopBusy) "Envoi…" else "Envoyer l'ordre",
                    onClick = { selected?.let { onSendOrder(it.id, workspace, command) } },
                    enabled = selected != null && workspace.isNotBlank() && command.isNotBlank() && !desktopBusy,
                    modifier = Modifier.weight(1f).heightIn(min = 48.dp)
                )
                AxonysOutlinedButton(
                    text = "Vérifier l'ordre",
                    onClick = onRefreshOrder,
                    enabled = !desktopBusy,
                    modifier = Modifier.weight(1f).heightIn(min = 48.dp)
                )
            }
        }
        orderStatus?.let { AxonysCaption(it) }
    }
}

internal fun machineProbeLabel(state: MachineProbeState): String = when (state) {
    MachineProbeState.Unknown -> "Pas encore testée"
    MachineProbeState.Probing -> "Vérification…"
    is MachineProbeState.Reachable -> when (state.backgroundEnabled) {
        true -> "Joignable · agent de fond actif"
        false -> "Joignable · agent de fond inactif"
        null -> "Joignable"
    }
    MachineProbeState.Unreachable -> "Injoignable"
}

/**
 * Machines : profils de serveurs Axonys (cloud ou PC de l’utilisateur).
 * Section pure : la bascule elle-même (sonde puis repointage) vit dans le
 * ViewModel ; ici, seul le choix et la confirmation habitent l’écran.
 */
@Composable
internal fun SettingsMachinesSection(
    profiles: List<ServerProfile>,
    currentServerUrl: String,
    probeStates: Map<String, MachineProbeState>,
    switchingId: String?,
    onProbe: (ServerProfile) -> Unit,
    onSwitch: (ServerProfile) -> Unit,
    onAdd: (String, String) -> Unit,
    onRemove: (String) -> Unit
) {
    var showAdd by rememberSaveable { mutableStateOf(false) }
    var newName by rememberSaveable { mutableStateOf("") }
    var newUrl by rememberSaveable { mutableStateOf("") }
    var pendingSwitchId by rememberSaveable { mutableStateOf<String?>(null) }
    pendingSwitchId?.let { id ->
        profiles.firstOrNull { it.id == id }?.let { target ->
            AxonysDialog(
                title = "Basculer vers « ${target.name} » ?",
                message = "L’app sonde d’abord cette machine, puis l’utilise. " +
                    "L’historique et la mémoire servis seront ceux de cette machine ; " +
                    "rien n’est copié entre machines et les données locales du téléphone restent en place.",
                confirmLabel = "Basculer",
                onConfirm = {
                    pendingSwitchId = null
                    onSwitch(target)
                },
                dismissLabel = "Annuler",
                onDismiss = { pendingSwitchId = null }
            )
        }
    }
    AxonysSection(title = "Machines", count = profiles.size) {
        AxonysCaption(
            "Un seul serveur Axonys à la fois : ton cloud ou ton PC. Teste une machine avant de basculer ; une machine injoignable ne remplace jamais l’actuelle."
        )
        profiles.forEach { profile ->
            val isCurrent = profile.url == currentServerUrl
            val probe = probeStates[profile.id] ?: MachineProbeState.Unknown
            AxonysCard {
                Text(
                    profile.name,
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.SemiBold
                )
                Text(
                    profile.url,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                AxonysCaption(
                    if (isCurrent) "Machine active · ${machineProbeLabel(probe)}"
                    else machineProbeLabel(probe)
                )
                Row(horizontalArrangement = Arrangement.spacedBy(AxonysSpacing.sm)) {
                    AxonysOutlinedButton(
                        text = "Tester",
                        onClick = { onProbe(profile) },
                        enabled = probe != MachineProbeState.Probing && switchingId == null,
                        modifier = Modifier.weight(1f).heightIn(min = 48.dp)
                    )
                    if (!isCurrent) {
                        AxonysOutlinedButton(
                            text = if (switchingId == profile.id) "Bascule…" else "Basculer",
                            onClick = { pendingSwitchId = profile.id },
                            enabled = switchingId == null,
                            modifier = Modifier.weight(1f).heightIn(min = 48.dp)
                        )
                    }
                    if (!isCurrent && profile.id != ServerProfiles.DEFAULT_ID) {
                        TextButton(
                            onClick = { onRemove(profile.id) },
                            modifier = Modifier.heightIn(min = 48.dp)
                        ) { Text("Retirer") }
                    }
                }
            }
            Spacer(Modifier.height(AxonysSpacing.sm))
        }
        if (!showAdd) {
            TextButton(onClick = { showAdd = true }) { Text("Ajouter une machine") }
        } else {
            AxonysCard {
                Text("Nouvelle machine", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
                OutlinedTextField(
                    value = newName,
                    onValueChange = { newName = it.take(40) },
                    label = { Text("Nom (ex. Mon PC)") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth().padding(vertical = AxonysSpacing.sm)
                )
                OutlinedTextField(
                    value = newUrl,
                    onValueChange = { newUrl = it.take(300) },
                    label = { Text("Adresse https de la machine") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth().padding(vertical = AxonysSpacing.sm)
                )
                if (newUrl.isNotBlank() && !ServerProfiles.isUsableMachineUrl(newUrl)) {
                    AxonysCaption("Adresse https requise — pour ton PC, passe par exemple par Tailscale (https://…ts.net).")
                }
                val normalizedNew = ServerProfiles.normalizedMachineUrl(newUrl)
                Row(horizontalArrangement = Arrangement.spacedBy(AxonysSpacing.sm)) {
                    AxonysPrimaryButton(
                        text = "Ajouter",
                        onClick = {
                            onAdd(newName, newUrl)
                            newName = ""
                            newUrl = ""
                            showAdd = false
                        },
                        enabled = ServerProfiles.cleanName(newName).isNotBlank() &&
                            normalizedNew != null &&
                            profiles.size < ServerProfiles.MAX_PROFILES &&
                            profiles.none { it.url == normalizedNew },
                        modifier = Modifier.weight(1f).heightIn(min = 48.dp)
                    )
                    AxonysOutlinedButton(
                        text = "Annuler",
                        onClick = { showAdd = false },
                        modifier = Modifier.weight(1f).heightIn(min = 48.dp)
                    )
                }
            }
        }
    }
}

@Composable
internal fun SettingsModeButton(showAdvancedSettings: Boolean, onToggle: () -> Unit) {
    TextButton(onClick = onToggle) {
        Text(if (showAdvancedSettings) "Revenir au simple" else "Options avancées")
    }
}

@Composable
private fun SettingsBudgetSection(
    usage: UsageBudget?,
    adsConfigured: Boolean,
    adsEnabled: Boolean,
    onRequestAdsConsent: () -> Unit,
    onPurchaseProduct: (String) -> Unit,
    productPrices: Map<String, String>,
    onRewardedBudgetAd: () -> Unit,
    rewardedAdInProgress: Boolean,
    rewardedAdMessage: String?,
    budgetMessage: String?
) {
    var showPremiumCredits by rememberSaveable { mutableStateOf(false) }
    var showBudgetDetails by rememberSaveable { mutableStateOf(false) }
    AxonysSection(title = "Budget IA") {
        if (usage == null) {
            AxonysCaption("Connecte ton compte pour voir ton budget cloud.")
        } else {
            val progress = (usage.usage_percent / 100.0).toFloat().coerceIn(0f, 1f)
            Text(
                text = "${usage.usage_percent.coerceIn(0.0, 100.0).toInt()} % utilisé",
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.SemiBold
            )
            LinearProgressIndicator(
                modifier = Modifier.fillMaxWidth().semantics { contentDescription = "Budget IA utilisé" },
                progress = { progress }
            )
            val monthlyAvailable = (usage.budget_limit + usage.bonus_budget - usage.budget_reserved - usage.budget_consumed)
                .coerceAtLeast(0.0)
            val purchasedAvailable = (usage.purchased_budget - usage.purchased_consumed).coerceAtLeast(0.0)
            AxonysCaption("Budget mensuel restant : ${monthlyAvailable.roundToInt()} %")
            if (usage.purchased_budget > 0) {
                AxonysCaption("Crédits de tes packs : ${purchasedAvailable.roundToInt()} % restants")
            }
            val planLabel = if (usage.plan == "plus") "Axonys Plus · 700 % de budget par mois"
                             else "Gratuit · 100 % de budget par mois"
            AxonysCaption(planLabel)

            AxonysOutlinedButton(
                text = if (showBudgetDetails) "Masquer les détails" else "Détails",
                onClick = { showBudgetDetails = !showBudgetDetails }
            )
            if (showBudgetDetails) {
                AxonysCard {
                    val extraBudget = usage.purchased_budget + usage.bonus_budget
                    val totalBudget = usage.budget_limit + extraBudget
                    if (extraBudget > 0) {
                        val details = buildList {
                            if (usage.bonus_budget > 0) {
                                add("bonus vidéo +${usage.bonus_budget.roundToInt()} %")
                            }
                            if (usage.purchased_budget > 0) {
                                add("crédits achetés +${usage.purchased_budget.roundToInt()} %")
                            }
                        }.joinToString(" · ")
                        AxonysCaption("Plafond total ${totalBudget.roundToInt()} % ($details)")
                    }
                    val paidUntil = usage.plan_expires_at?.take(10)?.split("-")?.takeIf { it.size == 3 }
                        ?.let { "${it[2]}/${it[1]}/${it[0]}" }
                    if (usage.plan == "plus" && paidUntil != null) {
                        AxonysCaption("Période payée jusqu'au $paidUntil")
                    }
                    AxonysCaption("Le quota mensuel et les bonus vidéo se renouvellent chaque mois. Les crédits achetés persistent jusqu'à leur consommation.")
                }
            }
        }

        if (adsEnabled || adsConfigured) {
            SettingsBannerAd(modifier = Modifier.fillMaxWidth())
            AxonysOutlinedButton(
                text = if (rewardedAdInProgress) "Chargement de la vidéo..." else "Gagner du budget avec une vidéo",
                onClick = onRewardedBudgetAd,
                enabled = !rewardedAdInProgress
            )
        }
        AxonysPrimaryButton(
            text = if (showPremiumCredits) "Masquer Premium & crédits" else "Gagner des crédits",
            onClick = { showPremiumCredits = !showPremiumCredits }
        )
        if (showPremiumCredits) {
            AxonysCard {
                Text("Premium & crédits", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                AxonysCaption("Choisis une formule. Le prix affiché est celui de Google Play ; le paiement est confirmé par Google Play puis validé par Axonys.")
                // Audit v9 : jamais d'achat sans prix affiché. Sans prix Play
                // connu, le bouton reste désactivé avec la raison visible.
                fun purchaseLabel(name: String, productId: String): String =
                    productPrices[productId]?.let { "$name · $it" } ?: "$name · prix indisponible"
                AxonysOutlinedButton(
                    text = purchaseLabel("Starter · 100 %", "axonys_credits_small"),
                    onClick = { onPurchaseProduct("axonys_credits_small") },
                    enabled = productPrices.containsKey("axonys_credits_small")
                )
                AxonysOutlinedButton(
                    text = purchaseLabel("Pro · 300 %", "axonys_credits_medium"),
                    onClick = { onPurchaseProduct("axonys_credits_medium") },
                    enabled = productPrices.containsKey("axonys_credits_medium")
                )
                AxonysOutlinedButton(
                    text = purchaseLabel("Max · 750 %", "axonys_credits_large"),
                    onClick = { onPurchaseProduct("axonys_credits_large") },
                    enabled = productPrices.containsKey("axonys_credits_large")
                )
                AxonysOutlinedButton(
                    text = purchaseLabel("Axonys Plus · abonnement", "axonys_plus_monthly"),
                    onClick = { onPurchaseProduct("axonys_plus_monthly") },
                    enabled = productPrices.containsKey("axonys_plus_monthly")
                )
            }
        }
        budgetMessage?.let { AxonysCaption(it) }
        rewardedAdMessage?.let { AxonysCaption(it) }
    }
}

/** Compte : identité visible (Google + clé Axonys), Workspace + Drive. */
@Composable
fun SettingsCompteSection(
    googleAccount: GoogleSignInAccount?,
    axonysUserId: String?,
    isWorkspaceCloudConnected: Boolean,
    isWorkspaceDriveGranted: Boolean,
    onGoogleSignIn: () -> Unit,
    onGoogleSignOut: () -> Unit,
    onWorkspaceConnect: () -> Unit,
    onWorkspaceDisconnect: () -> Unit,
    onWorkspaceDriveConnect: () -> Unit,
    onWorkspaceDrivePurge: () -> Unit,
    onOpenProfileEditor: () -> Unit = {}
) {
    AxonysSection(title = "Compte") {
        // Réouverture de la fiche déclarée (Phase 0) : le « modifiable depuis
        // les Réglages » promis à l'onboarding existe enfin.
        AxonysOutlinedButton(
            text = "Ma fiche Axonys — modifier mes réponses",
            onClick = onOpenProfileEditor,
            modifier = Modifier.fillMaxWidth()
        )
        Spacer(modifier = Modifier.height(AxonysSpacing.md))
        AxonysCard {
            if (googleAccount != null) {
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    AxonysCaption(text = "Connecté en tant que :")
                    Text(
                        googleAccount.displayName ?: "Utilisateur Google",
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.SemiBold
                    )
                    Text(
                        googleAccount.email ?: "",
                        style = MaterialTheme.typography.bodyMedium
                    )
                    if (!axonysUserId.isNullOrBlank()) {
                        Spacer(modifier = Modifier.height(AxonysSpacing.xs))
                        AxonysCaption(text = "Identifiant Axonys : $axonysUserId")
                        AxonysCaption(text = "Tes conversations sont rattachées à cet identifiant.")
                    }
                    Spacer(modifier = Modifier.height(AxonysSpacing.md))
                    AxonysOutlinedButton(
                        text = "Se déconnecter",
                        destructive = true,
                        onClick = onGoogleSignOut,
                        modifier = Modifier.fillMaxWidth()
                    )
                    Spacer(modifier = Modifier.height(AxonysSpacing.md))
                    AxonysDivider()
                    Spacer(modifier = Modifier.height(AxonysSpacing.md))
                    AxonysCaption(
                        text = if (isWorkspaceCloudConnected) "Workspace cloud connecté (Gmail et Agenda en lecture pour l’agent)"
                        else "Workspace cloud non connecté"
                    )
                    Spacer(modifier = Modifier.height(AxonysSpacing.sm))
                    if (isWorkspaceCloudConnected) {
                        AxonysOutlinedButton(
                            text = "Révoquer l’accès Workspace cloud",
                            onClick = onWorkspaceDisconnect,
                            modifier = Modifier.fillMaxWidth()
                        )
                        // T4 : suivi Drive opt-in séparé (métadonnées seules,
                        // jamais d'indexation). Révocable seul sans couper Gmail/Agenda.
                        Spacer(modifier = Modifier.height(AxonysSpacing.sm))
                        AxonysCaption(
                            text = if (isWorkspaceDriveGranted) "Drive suivi (métadonnées seules, pour la vue projet)"
                            else "Drive non suivi"
                        )
                        Spacer(modifier = Modifier.height(AxonysSpacing.sm))
                        if (isWorkspaceDriveGranted) {
                            AxonysOutlinedButton(
                                text = "Oublier les données Drive",
                                onClick = onWorkspaceDrivePurge,
                                modifier = Modifier.fillMaxWidth()
                            )
                        } else {
                            AxonysOutlinedButton(
                                text = "Suivre Drive (opt-in)",
                                onClick = onWorkspaceDriveConnect,
                                modifier = Modifier.fillMaxWidth()
                            )
                        }
                    } else {
                        AxonysPrimaryButton(
                            text = "Autoriser Gmail et Agenda pour l’agent cloud",
                            onClick = onWorkspaceConnect,
                            modifier = Modifier.fillMaxWidth()
                        )
                    }
                }
            } else {
                AxonysCaption(text = "Lie ton compte pour Gmail et Calendrier.")
                Spacer(modifier = Modifier.height(AxonysSpacing.sm))
                AxonysPrimaryButton(
                    text = "Se connecter avec Google",
                    onClick = onGoogleSignIn,
                    modifier = Modifier.fillMaxWidth()
                )
            }

        }
    }
}

/** Saisie de confirmation de l'effacement total (Phase 8) : « SUPPRIMER »
 *  exact, espaces extrêmes tolérés, rien d'autre. Pur et testé. */
fun wipeTextMatches(input: String): Boolean = input.trim() == "SUPPRIMER"

/** Mémoire et données : exploration et vie privée. */
@Composable
fun SettingsMemoireSection(
    onExploreMemory: () -> Unit,
    onExportData: () -> Unit,
    dataExportPending: Boolean,
    canWipe: Boolean = true,
    wipeResult: Boolean? = null,
    onDeleteConfirmed: () -> Unit = {}
) {
    var showFirstConfirm by rememberSaveable { mutableStateOf(false) }
    var wipeTyped by rememberSaveable { mutableStateOf("") }
    AxonysSection(title = "Mémoire et données") {
        AxonysCard {
            AxonysPrimaryButton(
                text = "Explorer la mémoire",
                onClick = onExploreMemory,
                modifier = Modifier.fillMaxWidth()
            )
            Spacer(modifier = Modifier.height(AxonysSpacing.sm))
            AxonysCaption(text = "Faits, engagements et préférences utilisés par l’agent : consultables, corrigeables et effaçables.")
            Spacer(modifier = Modifier.height(AxonysSpacing.sm))
            AxonysOutlinedButton(
                text = if (dataExportPending) "Préparation…" else "Télécharger mes données (JSON)",
                onClick = onExportData,
                enabled = !dataExportPending,
                modifier = Modifier.fillMaxWidth()
            )
            Spacer(modifier = Modifier.height(AxonysSpacing.sm))
            AxonysDivider()
            Spacer(modifier = Modifier.height(AxonysSpacing.sm))
            AxonysCaption(text = "Efface le cloud ET cet appareil pour ce compte. Irréversible, sans annulation.")
            Spacer(modifier = Modifier.height(AxonysSpacing.sm))
            AxonysDangerTextButton(
                text = "Tout supprimer",
                onClick = { wipeTyped = ""; showFirstConfirm = true },
                enabled = canWipe,
                modifier = Modifier.fillMaxWidth()
            )
            // Compte rendu persistant : l'utilisateur voit ce qui s'est
            // réellement passé, même après fermeture de l'animation.
            if (!canWipe) {
                AxonysCaption(text = "Connecte ton compte (section Compte) pour gérer ses données.")
            } else if (wipeResult == true) {
                AxonysCaption(text = "Dernière suppression : tout a été effacé (cloud + cet appareil).")
            } else if (wipeResult == false) {
                AxonysCaption(text = "Dernière suppression non confirmée : rien n'a été effacé, réessaie en ligne.")
            }
        }
    }
    if (showFirstConfirm) {
        // Phase 8 : la politique de confidentialité promet « double
        // confirmation + saisie SUPPRIMER » — le code aligné ici (avant :
        // simple dialogue Annuler/Effacer tout).
        AxonysDialog(
            title = "Tout supprimer ?",
            message = "Toutes les données de ce compte (cloud + conversations locales + mémoire + réglages) seront définitivement effacées. Cette action est irréversible.",
            confirmLabel = "Effacer tout",
            onConfirm = {
                showFirstConfirm = false
                wipeTyped = ""
                onDeleteConfirmed()
            },
            dismissLabel = "Annuler",
            onDismiss = { showFirstConfirm = false; wipeTyped = "" },
            danger = true,
            confirmEnabled = wipeTextMatches(wipeTyped),
            messageContent = {
                Column {
                    Text(
                        text = "Toutes les données de ce compte (cloud + conversations locales + mémoire + réglages) seront définitivement effacées. Cette action est irréversible.",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Spacer(modifier = Modifier.height(AxonysSpacing.sm))
                    OutlinedTextField(
                        value = wipeTyped,
                        onValueChange = { wipeTyped = it },
                        label = { Text("Tape SUPPRIMER pour confirmer") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
            },
        )
    }
}

/** Scène snap pure (déterministe, capturable) : phase 0 = mains écartées,
 *  1 = snap (flash), 2 = poussière si succès, mains écartées si échec. */
@Composable
fun ThanosSnapScene(phase: Int, success: Boolean) {
    val onSurface = MaterialTheme.colorScheme.onSurface
    val onSurfaceVariant = MaterialTheme.colorScheme.onSurfaceVariant
    
    Box(
        modifier = Modifier.fillMaxSize()
            .semantics { contentDescription = "Suppression de toutes les données en cours" }
    ) {
        Canvas(modifier = Modifier.fillMaxSize()) {
            val w = size.width
            val h = size.height
            val cx = w / 2f
            val cy = h / 2f
            // 2 mains : 2 pastilles qui convergent puis flash au snap.
            val gap = when (phase) {
                0 -> w * 0.22f
                1 -> 0f
                else -> if (success) w * 0.05f else w * 0.22f
            }
            val radius1 = 46.dp.toPx()
            val radius2 = 90.dp.toPx()
            val radius3 = 28.dp.toPx()
            val radius4 = 3.dp.toPx()
            
            drawCircle(
                color = AxonysColors.Amber,
                radius = radius1,
                center = androidx.compose.ui.geometry.Offset(cx - gap, cy)
            )
            drawCircle(
                color = AxonysColors.Amber.copy(alpha = 0.8f),
                radius = radius1,
                center = androidx.compose.ui.geometry.Offset(cx + gap, cy)
            )
            if (phase >= 1 && success) {
                // Flash + poussière : 24 particules déterministes (testable).
                drawCircle(color = onSurface.copy(alpha = 0.85f), radius = radius2,
                    center = androidx.compose.ui.geometry.Offset(cx, cy))
                repeat(24) { i ->
                    val angle = (i * 15f) * Math.PI / 180.0
                    val dist = 120.dp.toPx() + (i % 4) * radius3
                    drawCircle(
                        color = onSurfaceVariant.copy(alpha = 0.9f - i * 0.02f),
                        radius = (3 + i % 3).dp.toPx(),
                        center = androidx.compose.ui.geometry.Offset(
                            cx + (Math.cos(angle) * dist).toFloat(),
                            cy + (Math.sin(angle) * dist).toFloat()
                        )
                    )
                }
            }
        }
        androidx.compose.material3.Text(
            text = when {
                phase == 0 -> "Les 2 mains se rapprochent…"
                phase == 1 -> "Snap !"
                success -> "Poussière… c’est effacé."
                else -> "Échec — rien n’a été effacé. Réessaie en ligne."
            },
            style = MaterialTheme.typography.bodyMedium,
            color = Color.White,
            modifier = Modifier.align(Alignment.BottomCenter).padding(bottom = 48.dp)
        )
    }
}

/** Overlay snap Thanos : 2 mains → claquement → verdict réel (pur Canvas,
 *  0 dépendance). Le wipe part au snap ; la phase finale attend le résultat
 *  (succès = poussière, échec = mains écartées + message honnête, jamais de
 *  faux « effacé »). Timeout 15 s, TalkBack annoncé, aucun asset externe. */
@Composable
fun ThanosSnapOverlay(
    onSnap: () -> Unit,
    wipeResult: () -> Boolean?,
    onDone: () -> Unit
) {
    var phase by remember { mutableStateOf(0) }
    var success by remember { mutableStateOf(true) }
    val currentWipeResult by rememberUpdatedState(wipeResult)
    LaunchedEffect(Unit) {
        delay(500)
        phase = 1
        onSnap()
        // Attente du verdict serveur (offline = échec rapide, jamais
        // d'attente au-delà du timeout de sécurité).
        var waited = 0
        while (currentWipeResult() == null && waited < 15000) {
            delay(300)
            waited += 300
        }
        success = currentWipeResult() == true
        phase = 2
        delay(if (success) 900 else 1600)
        onDone()
    }
    ThanosSnapScene(phase = phase, success = success)
}

/** Intelligence locale : modèle embarqué, sans cloud (avancé uniquement). */
@Composable
fun SettingsIntelligenceLocaleSection(
    isModelInstalled: Boolean,
    isDownloadingModel: Boolean,
    modelDownloadProgress: Float,
    recommendedLocalModelName: String?,
    canDownloadLocalModel: Boolean,
    modelDownloadError: String?,
    onDownloadRequest: () -> Unit,
    onDeleteRequest: () -> Unit
) {
    AxonysSection(title = "Intelligence locale") {
        AxonysCard {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(
                    imageVector = if (isModelInstalled) Icons.Filled.CheckCircle else Icons.Filled.Download,
                    contentDescription = null,
                    tint = if (isModelInstalled) MaterialTheme.colorScheme.primary
                    else MaterialTheme.colorScheme.onSurfaceVariant
                )
                Spacer(modifier = Modifier.width(AxonysSpacing.sm))
                Text(
                    if (isModelInstalled) "IA locale installée" else "IA locale non installée",
                    fontWeight = FontWeight.Bold,
                    color = if (isModelInstalled) MaterialTheme.colorScheme.primary
                    else MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            Spacer(modifier = Modifier.height(AxonysSpacing.sm))
            AxonysCaption(
                text = recommendedLocalModelName?.let { "$it permet des réponses locales sans internet." }
                    ?: "Aucun modèle local n’est recommandé pour la mémoire disponible de cet appareil."
            )

            modelDownloadError?.let {
                Spacer(modifier = Modifier.height(AxonysSpacing.xs))
                Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error)
                TextButton(onClick = onDownloadRequest) { Text("Réessayer") }
            }

            if (!isModelInstalled && !isDownloadingModel && recommendedLocalModelName != null) {
                Spacer(modifier = Modifier.height(AxonysSpacing.xs))
                AxonysCaption(text = "Wi-Fi recommandé. Prévoyez jusqu’à 6 Go libres pour le téléchargement et l’installation.")
            }

            if (!isModelInstalled && !isDownloadingModel && recommendedLocalModelName != null && !canDownloadLocalModel) {
                Spacer(modifier = Modifier.height(AxonysSpacing.xs))
                Text(
                    "Libérez de l’espace de stockage avant de télécharger ce modèle.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.error
                )
            }

            if (isDownloadingModel) {
                Spacer(modifier = Modifier.height(AxonysSpacing.sm))
                LinearProgressIndicator(
                    modifier = Modifier.fillMaxWidth(),
                    color = MaterialTheme.colorScheme.primary,
                    trackColor = MaterialTheme.colorScheme.surfaceVariant,
                    progress = { modelDownloadProgress }
                )
                Text(
                    "Téléchargement : ${(modelDownloadProgress * 100).toInt()}%",
                    style = MaterialTheme.typography.bodySmall,
                    modifier = Modifier.fillMaxWidth().padding(top = AxonysSpacing.xs),
                    textAlign = TextAlign.End
                )
            } else if (!isModelInstalled && canDownloadLocalModel && recommendedLocalModelName != null) {
                Spacer(modifier = Modifier.height(AxonysSpacing.sm))
                AxonysPrimaryButton(
                    text = "Télécharger $recommendedLocalModelName",
                    onClick = onDownloadRequest,
                    modifier = Modifier.fillMaxWidth()
                )
            } else if (isModelInstalled) {
                Spacer(modifier = Modifier.height(AxonysSpacing.sm))
                AxonysOutlinedButton(
                    text = "Supprimer le modèle téléchargé",
                    destructive = true,
                    onClick = onDeleteRequest,
                    modifier = Modifier.fillMaxWidth()
                )
            }
        }
    }
}

/** Apparence : en dernier, réglage le moins critique. Le thème se règle
 *  une seule fois, dans l'onglet Identité du centre de contrôle (même
 *  objet synchronisé au compte) : ici, seul l'état actuel est montré,
 *  avec le lien profond vers cet onglet — plus de liste dupliquée. */
@Composable
fun SettingsApparenceSection(
    themeMode: ThemeMode,
    onOpenIdentityTab: (() -> Unit)? = null,
    isIslandEnabled: Boolean = false,
    onIslandToggle: (Boolean) -> Unit = {}
) {
    AxonysSection(title = "Apparence", count = 2) {
        AxonysCard {
            AxonysRow(
                title = "Île Dynamique Axonys",
                subtitle = "Affiche Axonys en superposition sur les autres apps.",
                trailing = {
                    AxonysSwitch(checked = isIslandEnabled, onCheckedChange = onIslandToggle)
                }
            )
            AxonysDivider()
            AxonysRow(
                title = "Thème",
                subtitle = "Actuel : ${themeMode.label} — se change dans " +
                    "l'onglet Identité du centre de contrôle, synchronisé au compte.",
                onClick = onOpenIdentityTab,
                trailing = if (onOpenIdentityTab != null) {
                    {
                        Text(
                            "›",
                            style = MaterialTheme.typography.titleLarge,
                            color = MaterialTheme.colorScheme.primary
                        )
                    }
                } else {
                    null
                }
            )
        }
    }
}

/**
 * BYOK (avancé) : clé fournisseur write-only (chiffrée côté serveur, jamais
 * réaffichée), test de connexion, révocation, et routage sémantique —
 * présélection + binding par fonction. Section pure (props + callbacks) ;
 * le brouillon de clé vit ici et est effacé dès l'enregistrement.
 */
@Composable
fun SettingsByokSection(
    keys: List<ProviderKeyItem> = emptyList(),
    routing: ByokRouting = ByokRouting(),
    enabled: Boolean = false,
    busy: Boolean = false,
    message: String? = null,
    usage: ByokUsageSummary? = null,
    onSaveKey: (String, String) -> Unit = { _, _ -> },
    onTestKey: (String) -> Unit = {},
    onRevokeKey: (String) -> Unit = {},
    onRoutingChange: (ByokRouting) -> Unit = {}
) {
    AxonysSection(title = "Ta clé fournisseur (BYOK)", count = keys.size) {
        AxonysCard {
            Text(
                "Ta clé fournisseur, chiffrée côté serveur et jamais " +
                    "réaffichée. Elle sert aux fonctions réglées ci-dessous " +
                    "quand le routage la désigne.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            if (!enabled) {
                Text(
                    "BYOK désactivé côté serveur pour le moment.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                if (message != null) {
                    Text(
                        message,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.error
                    )
                }
                return@AxonysCard
            }
            keys.forEach { key ->
                AxonysRow(
                    title = "${key.provider} ••••${key.key_last4}",
                    subtitle = key.last_tested_at?.takeIf { it.isNotBlank() }
                        ?.let { "Testée le ${TaskDeadlineCodec.display(it)}" }
                        ?: "Jamais testée",
                    trailing = {
                        Row {
                            TextButton(
                                onClick = { onTestKey(key.provider) },
                                enabled = !busy,
                                modifier = Modifier.heightIn(min = 48.dp)
                            ) { Text("Tester") }
                            TextButton(
                                onClick = { onRevokeKey(key.id) },
                                enabled = !busy,
                                modifier = Modifier.heightIn(min = 48.dp)
                            ) {
                                Text(
                                    "Révoquer",
                                    color = MaterialTheme.colorScheme.error
                                )
                            }
                        }
                    }
                )
            }
            var providerDraft by remember { mutableStateOf("openrouter") }
            val providerLabels = listOf(
                "openrouter" to "OpenRouter", "openai" to "OpenAI",
                "deepseek" to "DeepSeek", "anthropic" to "Anthropic"
            )
            providerLabels.chunked(2).forEach { rowProviders ->
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    rowProviders.forEach { (value, label) ->
                        FilterChip(
                            selected = providerDraft == value,
                            enabled = !busy,
                            onClick = { providerDraft = value },
                            label = { Text(label, maxLines = 1) },
                            modifier = Modifier.weight(1f)
                        )
                    }
                }
            }
            var keyDraft by remember { mutableStateOf("") }
            OutlinedTextField(
                value = keyDraft,
                onValueChange = { keyDraft = it },
                label = {
                    Text(
                        "Clé " + (providerLabels.firstOrNull {
                            it.first == providerDraft
                        }?.second ?: providerDraft)
                    )
                },
                singleLine = true,
                enabled = !busy,
                visualTransformation = PasswordVisualTransformation(),
                modifier = Modifier.fillMaxWidth()
            )
            Row {
                TextButton(
                    onClick = {
                        onSaveKey(providerDraft, keyDraft.trim())
                        keyDraft = ""
                    },
                    enabled = !busy && keyDraft.trim().length >= 8,
                    modifier = Modifier.heightIn(min = 48.dp)
                ) { Text("Enregistrer la clé") }
                TextButton(
                    onClick = { onTestKey(providerDraft) },
                    enabled = !busy && keys.any { it.provider == providerDraft },
                    modifier = Modifier.heightIn(min = 48.dp)
                ) { Text("Tester la clé enregistrée") }
            }
            if (message != null) {
                Text(
                    message,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            AxonysDivider()
            Text("Routage par fonction", style = MaterialTheme.typography.labelLarge)
            Text(
                "Présélection d'abord, affinage par fonction ensuite. " +
                    "\"Clé\" = ta clé BYOK, \"Opérateur\" = le modèle Axonys.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            val presets = listOf(
                "auto" to "Automatique", "eco" to "Éco", "equilibre" to "Équilibré",
                "qualite" to "Qualité", "local" to "Sur cet appareil"
            )
            presets.chunked(3).forEach { rowPresets ->
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    rowPresets.forEach { (value, label) ->
                        FilterChip(
                            selected = routing.preset == value,
                            enabled = !busy,
                            onClick = { onRoutingChange(routing.copy(preset = value)) },
                            label = { Text(label, maxLines = 1) },
                            modifier = Modifier.weight(1f)
                        )
                    }
                }
            }
            // Usage du jour mesuré après appel (v18) : appels, tokens, coût estimé.
            usage?.let { today ->
                Text(
                    "Aujourd'hui avec ta clé : ${today.calls} appel(s) · " +
                        "${today.prompt_tokens + today.completion_tokens} tokens · " +
                        "~${"%.4f".format(today.cost_usd)} USD" +
                        if (today.daily_max > 0) " (plafond ${today.daily_max}/jour)" else "",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            val functionLabels = listOf(
                "chat" to "Discussion",
                "classification" to "Tri de messages",
                "extraction" to "Extraction",
                "worker" to "Tâches de fond"
            )
            val bindings = listOf(
                "auto" to "Auto", "byok" to "Clé",
                "operator" to "Opér.", "local" to "Appareil"
            )
            functionLabels.forEach { (fn, fnLabel) ->
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text(
                        fnLabel,
                        modifier = Modifier.weight(1f),
                        style = MaterialTheme.typography.bodyMedium
                    )
                    bindings.forEach { (bindingValue, bindingLabel) ->
                        FilterChip(
                            selected = (routing.functions[fn] ?: "auto") == bindingValue,
                            enabled = !busy,
                            onClick = {
                                onRoutingChange(
                                    routing.copy(
                                        functions = routing.functions + (fn to bindingValue)
                                    )
                                )
                            },
                            label = { Text(bindingLabel, maxLines = 1) }
                        )
                    }
                }
            }
            // Modèle choisi par fonction (v18) : vide = modèle par défaut du
            // fournisseur, traduit automatiquement pour OpenAI/DeepSeek/Anthropic.
            var modelDrafts by remember(routing.models) {
                mutableStateOf(routing.models)
            }
            Text(
                "Modèle par fonction (optionnel, ta clé uniquement)",
                style = MaterialTheme.typography.labelLarge
            )
            functionLabels.forEach { (fn, fnLabel) ->
                OutlinedTextField(
                    value = modelDrafts[fn].orEmpty(),
                    onValueChange = { value ->
                        modelDrafts = modelDrafts + (fn to value.take(120))
                    },
                    enabled = enabled && !busy,
                    label = { Text("$fnLabel — ex. gpt-4o-mini") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
            }
            TextButton(
                onClick = {
                    onRoutingChange(
                        routing.copy(
                            models = modelDrafts.filterValues { it.isNotBlank() }
                        )
                    )
                },
                enabled = enabled && !busy && modelDrafts != routing.models,
                modifier = Modifier.heightIn(min = 48.dp)
            ) { Text("Enregistrer les modèles") }
        }
    }
}

/** Serveurs MCP déclarés (admin uniquement) : liste, découverte, allowlist,
 *  pause/suppression, Bearer posé/retiré. Section pure (props + callbacks,
 *  état de saisie local) : chat-initié côté serveur, jamais le worker. */
@Composable
fun SettingsMcpAdminSection(
    servers: List<McpServerItem>,
    discoveredTools: List<McpToolInfo>,
    discovering: Boolean,
    error: String?,
    oauthStarting: Boolean,
    onDiscover: (String, String) -> Unit,
    onRegister: (String, String, List<String>) -> Unit,
    onToggleStatus: (String, Boolean) -> Unit,
    onDelete: (String) -> Unit,
    onSetAuth: (String, String) -> Unit,
    onClearAuth: (String) -> Unit,
    onOAuthConnect: (String) -> Unit,
    onRefresh: () -> Unit,
    onClearError: () -> Unit
) {
    var url by rememberSaveable { mutableStateOf("") }
    var name by rememberSaveable { mutableStateOf("") }
    var probeToken by rememberSaveable { mutableStateOf("") }
    var selectedTools by rememberSaveable { mutableStateOf(setOf<String>()) }
    var expandedId by rememberSaveable { mutableStateOf<String?>(null) }
    var pendingDeleteId by rememberSaveable { mutableStateOf<String?>(null) }
    var pendingClearAuthId by rememberSaveable { mutableStateOf<String?>(null) }

    if (pendingDeleteId != null) {
        AxonysDialog(
            title = "Supprimer ce serveur ?",
            message = "La déclaration et sa clé éventuelle seront effacées. Aucun appel ne partira plus vers lui.",
            confirmLabel = "Supprimer",
            onConfirm = { onDelete(pendingDeleteId ?: ""); pendingDeleteId = null },
            dismissLabel = "Annuler",
            onDismiss = { pendingDeleteId = null },
            danger = true
        )
    }
    if (pendingClearAuthId != null) {
        AxonysDialog(
            title = "Retirer la clé ?",
            message = "Les appels vers ce serveur redeviendront anonymes (ou mourront en 401).",
            confirmLabel = "Retirer",
            onConfirm = { onClearAuth(pendingClearAuthId ?: ""); pendingClearAuthId = null },
            dismissLabel = "Annuler",
            onDismiss = { pendingClearAuthId = null },
            danger = true
        )
    }

    AxonysSection(title = "Serveurs MCP", count = servers.size) {
        AxonysCaption(text = "Admin · chat uniquement, jamais le worker. Lecture d'abord.")
        if (error != null) {
            AxonysRow(
                title = error,
                trailing = {
                    AxonysOutlinedButton(text = "OK", onClick = onClearError)
                }
            )
        }
        if (servers.isEmpty()) {
            AxonysCaption(text = "Aucun serveur déclaré. Découvre une URL puis coche les outils de lecture.")
        }
        servers.forEach { server ->
            AxonysCard {
                AxonysRow(
                    title = server.name,
                    subtitle = (if (server.status == "active") "Actif" else "En pause") +
                        " · " + server.allowed_tools.size + " outil" +
                        (if (server.allowed_tools.size > 1) "s" else "") +
                        when (server.auth_type) {
                            "oauth" -> " · OAuth"
                            else -> if (server.has_auth) " · clé posée" else ""
                        },
                    onClick = { expandedId = if (expandedId == server.id) null else server.id }
                )
                if (expandedId == server.id) {
                    AxonysCaption(text = server.base_url)
                    AxonysCaption(text = "Outils : " + server.allowed_tools.joinToString(", "))
                    Row(
                        modifier = Modifier.fillMaxWidth().padding(
                            horizontal = AxonysSpacing.md, vertical = AxonysSpacing.sm
                        ),
                        horizontalArrangement = Arrangement.spacedBy(AxonysSpacing.sm)
                    ) {
                        AxonysOutlinedButton(
                            text = if (server.status == "active") "Pause" else "Réactiver",
                            onClick = { onToggleStatus(server.id, server.status == "active") }
                        )
                        AxonysOutlinedButton(
                            text = "Supprimer",
                            onClick = { pendingDeleteId = server.id },
                            destructive = true
                        )
                    }
                    var authInput by remember(server.id) { mutableStateOf("") }
                    when {
                        server.auth_type == "oauth" -> {
                            AxonysRow(
                                title = "Connecté (OAuth)",
                                subtitle = "Jeton chiffré côté serveur, jamais affiché",
                                trailing = {
                                    AxonysOutlinedButton(
                                        text = "Déconnecter",
                                        onClick = { pendingClearAuthId = server.id },
                                        destructive = true
                                    )
                                }
                            )
                        }
                        server.has_auth -> {
                            AxonysRow(
                                title = "Clé d'accès posée",
                                subtitle = "Jamais affichée, jamais journalisée",
                                trailing = {
                                    AxonysOutlinedButton(
                                        text = "Retirer",
                                        onClick = { pendingClearAuthId = server.id },
                                        destructive = true
                                    )
                                }
                            )
                        }
                        else -> {
                            OutlinedTextField(
                                value = authInput,
                                onValueChange = { authInput = it },
                                label = { Text("Clé Bearer (optionnel)") },
                                singleLine = true,
                                visualTransformation = androidx.compose.ui.text.input.PasswordVisualTransformation(),
                                modifier = Modifier.fillMaxWidth().padding(horizontal = AxonysSpacing.md)
                            )
                            Row(
                                modifier = Modifier.fillMaxWidth().padding(
                                    horizontal = AxonysSpacing.md, vertical = AxonysSpacing.sm
                                ),
                                horizontalArrangement = Arrangement.spacedBy(AxonysSpacing.sm)
                            ) {
                                AxonysOutlinedButton(
                                    text = "Poser la clé",
                                    onClick = { onSetAuth(server.id, authInput); authInput = "" },
                                    enabled = authInput.isNotBlank()
                                )
                                AxonysOutlinedButton(
                                    text = if (oauthStarting) "…" else "Se connecter (OAuth)",
                                    onClick = { onOAuthConnect(server.id) },
                                    enabled = !oauthStarting
                                )
                            }
                        }
                    }
                }
            }
        }
        AxonysCard {
            OutlinedTextField(
                value = url,
                onValueChange = { url = it },
                label = { Text("URL du serveur (https)") },
                singleLine = true,
                modifier = Modifier.fillMaxWidth().padding(
                    horizontal = AxonysSpacing.md, vertical = AxonysSpacing.sm
                )
            )
            OutlinedTextField(
                value = probeToken,
                onValueChange = { probeToken = it },
                label = { Text("Clé de découverte (si verrouillé)") },
                singleLine = true,
                visualTransformation = androidx.compose.ui.text.input.PasswordVisualTransformation(),
                modifier = Modifier.fillMaxWidth().padding(horizontal = AxonysSpacing.md)
            )
            Row(
                modifier = Modifier.fillMaxWidth().padding(
                    horizontal = AxonysSpacing.md, vertical = AxonysSpacing.sm
                ),
                horizontalArrangement = Arrangement.spacedBy(AxonysSpacing.sm)
            ) {
                AxonysOutlinedButton(
                    text = if (discovering) "…" else "Découvrir",
                    onClick = { onDiscover(url, probeToken) },
                    enabled = url.isNotBlank() && !discovering
                )
                AxonysOutlinedButton(text = "Actualiser", onClick = onRefresh)
            }
            if (discoveredTools.isNotEmpty()) {
                OutlinedTextField(
                    value = name,
                    onValueChange = { name = it },
                    label = { Text("Nom du serveur") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth().padding(horizontal = AxonysSpacing.md)
                )
                discoveredTools.forEach { tool ->
                    val picked = tool.name in selectedTools
                    AxonysRow(
                        title = tool.name,
                        subtitle = tool.description.take(120),
                        onClick = {
                            selectedTools = if (picked) selectedTools - tool.name
                            else selectedTools + tool.name
                        },
                        trailing = {
                            if (picked) Icon(
                                imageVector = Icons.Filled.CheckCircle,
                                contentDescription = "Sélectionné",
                                tint = MaterialTheme.colorScheme.primary
                            )
                        }
                    )
                }
                Row(
                    modifier = Modifier.fillMaxWidth().padding(
                        horizontal = AxonysSpacing.md, vertical = AxonysSpacing.sm
                    )
                ) {
                    AxonysPrimaryButton(
                        text = "Déclarer (" + selectedTools.size + ")",
                        onClick = {
                            onRegister(name, url, selectedTools.toList())
                            selectedTools = emptySet()
                        },
                        enabled = name.isNotBlank() && selectedTools.isNotEmpty()
                    )
                }
            }
        }
    }
}
