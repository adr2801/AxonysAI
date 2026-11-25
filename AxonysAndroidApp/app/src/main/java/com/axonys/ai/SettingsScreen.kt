package com.axonys.ai

import android.app.TimePickerDialog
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
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Download
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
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
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import kotlin.math.roundToInt
import kotlinx.coroutines.delay
import com.axonys.ai.ui.components.AxonysCaption
import com.axonys.ai.ui.components.AxonysCard
import com.axonys.ai.ui.components.AxonysDangerTextButton
import com.axonys.ai.ui.components.AxonysDialog
import com.axonys.ai.ui.components.AxonysDivider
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
    agentPanel: @Composable () -> Unit = {},
    themeMode: ThemeMode,
    isBriefingEnabled: Boolean,
    taskRemindersEnabled: Boolean = false,
    calendarPreparationEnabled: Boolean = false,
    onCloudScenarioToggle: (String, Boolean) -> Unit = { _, _ -> },
    accountUsage: UsageBudget? = null,
    adsConfigured: Boolean = false,
    settingsAdsEnabled: Boolean = false,
    onRequestAdsConsent: () -> Unit = {},
    onPurchaseProduct: (String) -> Unit = {},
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
    onThemeChange: (ThemeMode) -> Unit,
    onBriefingToggle: (Boolean) -> Unit,
    onIslandToggle: (Boolean) -> Unit = {},
    onDownloadModel: () -> Unit = {},
    onGoogleSignIn: () -> Unit,
    onGoogleSignOut: () -> Unit,
    onWorkspaceConnect: () -> Unit = {},
    onWorkspaceDisconnect: () -> Unit = {},
    isWorkspaceDriveGranted: Boolean = false,
    onWorkspaceDriveConnect: () -> Unit = {},
    onWorkspaceDrivePurge: () -> Unit = {},
    onRequestNotifPermission: () -> Unit,
    onRequestNotifAccess: () -> Unit,
    briefingHour: Int,
    briefingMinute: Int,
    onBriefingTimeChange: (Int, Int) -> Unit,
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
    anticipationBackgroundEnabled: Boolean = true,
    onAnticipationBackgroundToggle: (Boolean) -> Unit = {},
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
    onMcpClearError: () -> Unit = {}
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

    if (showMobileDataWarning) {
        AxonysDialog(
            title = "Téléchargement sur réseau mobile",
            message = "Le modèle sélectionné peut dépasser 2,5 Go. Voulez-vous utiliser vos données mobiles ?",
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
        Row(verticalAlignment = Alignment.CenterVertically) {
            AxonysScreenTitle(
                title = "Paramètres",
                subtitle = "Compte, agent, données.",
                modifier = Modifier.weight(1f)
            )
            TextButton(onClick = { showAdvancedSettings = !showAdvancedSettings }) {
                Text(if (showAdvancedSettings) "Simple" else "Avancé")
            }
        }

        SettingsBudgetSection(
            usage = accountUsage,
            adsConfigured = adsConfigured,
            adsEnabled = settingsAdsEnabled,
            onRequestAdsConsent = onRequestAdsConsent,
            onPurchaseProduct = onPurchaseProduct,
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
            onWorkspaceDrivePurge = onWorkspaceDrivePurge
        )
        AxonysCaption(
            text = "Version ${BuildConfig.VERSION_NAME}",
            modifier = Modifier.align(Alignment.End)
        )

        SettingsAgentSection(
            agentPanel = agentPanel,
            isIslandEnabled = isIslandEnabled,
            onIslandToggle = onIslandToggle,
            isBriefingEnabled = isBriefingEnabled,
            onBriefingToggle = onBriefingToggle,
            taskRemindersEnabled = taskRemindersEnabled,
            calendarPreparationEnabled = calendarPreparationEnabled,
            isWorkspaceCloudConnected = isWorkspaceCloudConnected,
            onCloudScenarioToggle = onCloudScenarioToggle,
            onRequestNotifPermission = onRequestNotifPermission,
            onPickBriefingTime = {
                TimePickerDialog(
                    context,
                    { _, h, m -> onBriefingTimeChange(h, m) },
                    briefingHour, briefingMinute, true
                ).show()
            },
            briefingHour = briefingHour,
            briefingMinute = briefingMinute,
            anticipationBackgroundEnabled = anticipationBackgroundEnabled,
            onAnticipationBackgroundToggle = onAnticipationBackgroundToggle,
            googleAccount = googleAccount,
            onRequestNotifAccess = onRequestNotifAccess
        )

        SettingsMemoireSection(
            onExploreMemory = onExploreMemory,
            onExportData = onExportData,
            dataExportPending = dataExportPending,
            canWipe = canWipeData,
            wipeResult = wipeResult,
            onDeleteConfirmed = { showSnap = true }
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
        }

        SettingsApparenceSection(themeMode = themeMode, onThemeChange = onThemeChange)
    }
        if (showSnap) {
            ThanosSnapOverlay(
                onSnap = onDeleteAllData,
                wipeResult = { wipeResult },
                onDone = { showSnap = false }
            )
        }
    }
}

@Composable
private fun SettingsBudgetSection(
    usage: UsageBudget?,
    adsConfigured: Boolean,
    adsEnabled: Boolean,
    onRequestAdsConsent: () -> Unit,
    onPurchaseProduct: (String) -> Unit,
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
            AxonysCaption("Reste ${usage.budget_available.roundToInt()} % disponibles")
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
                    AxonysCaption("Le budget se renouvelle chaque mois. Les crédits achetés s'ajoutent à ton compte.")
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
                AxonysCaption("Choisis une formule. Le paiement est confirmé par Google Play puis validé par Axonys.")
                AxonysOutlinedButton(text = "Starter · 100 %", onClick = { onPurchaseProduct("axonys_credits_small") })
                AxonysOutlinedButton(text = "Pro · 300 %", onClick = { onPurchaseProduct("axonys_credits_medium") })
                AxonysOutlinedButton(text = "Max · 750 %", onClick = { onPurchaseProduct("axonys_credits_large") })
                AxonysOutlinedButton(text = "Axonys Plus · abonnement", onClick = { onPurchaseProduct("axonys_plus_monthly") })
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
    onWorkspaceDrivePurge: () -> Unit
) {
    AxonysSection(title = "Compte") {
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
                AxonysCaption(text = "Liez votre compte pour Gmail et Calendrier.")
                Spacer(modifier = Modifier.height(AxonysSpacing.sm))
                AxonysPrimaryButton(
                    text = "Se connecter avec Google",
                    onClick = onGoogleSignIn,
                    modifier = Modifier.fillMaxWidth()
                )
            }

            // Contexte OS local : agenda du téléphone relayé au backend,
            // fonctionne sans compte Google connecté.
            val owner = axonysUserId?.takeIf { it.isNotBlank() }
                ?: AgentSettingsOutbox.owner(LocalContext.current)
            val prefsLocal = PrefsManager.getEncryptedPrefs(LocalContext.current)
            val localCount = prefsLocal.getInt("local_context_last_count_$owner", 0)
            val localSync = prefsLocal.getLong("local_context_last_sync_$owner", 0L)
            if (localCount > 0 || localSync > 0) {
                Spacer(modifier = Modifier.height(AxonysSpacing.md))
                AxonysDivider()
                Spacer(modifier = Modifier.height(AxonysSpacing.md))
                AxonysCaption(text = "Contexte OS local")
                val syncLabel = if (localSync > 0L) {
                    java.time.Instant.ofEpochMilli(localSync)
                        .atZone(java.time.ZoneId.systemDefault())
                        .toLocalDateTime()
                        .toString().take(16)
                } else "jamais"
                AxonysCaption(
                    text = "$localCount événement(s) du calendrier téléphone "
                        + "relayé(s) au backend • dernière sync : $syncLabel"
                )
            }
        }
    }
}

/** Agent : tout le pilotable au même endroit (une seule section). */
@Composable
fun SettingsAgentSection(
    agentPanel: @Composable () -> Unit,
    isIslandEnabled: Boolean,
    onIslandToggle: (Boolean) -> Unit,
    isBriefingEnabled: Boolean,
    onBriefingToggle: (Boolean) -> Unit,
    taskRemindersEnabled: Boolean,
    calendarPreparationEnabled: Boolean,
    isWorkspaceCloudConnected: Boolean,
    onCloudScenarioToggle: (String, Boolean) -> Unit,
    onRequestNotifPermission: () -> Unit,
    onPickBriefingTime: () -> Unit,
    briefingHour: Int,
    briefingMinute: Int,
    anticipationBackgroundEnabled: Boolean,
    onAnticipationBackgroundToggle: (Boolean) -> Unit,
    onRequestNotifAccess: () -> Unit,
    googleAccount: GoogleSignInAccount? = null
) {
    val context = LocalContext.current
    val notificationOwner = googleAccount?.id
    var notificationCaptureEnabled by remember(notificationOwner) {
        mutableStateOf(
            notificationOwner?.let { NotificationService.isCaptureEnabled(context, it) } ?: false
        )
    }

    AxonysSection(title = "Agent") {
        AxonysCard {
            agentPanel()
            AxonysRow(
                title = "Île Dynamique Axonys",
                subtitle = "Affiche Axonys en superposition sur les autres apps.",
                trailing = { AxonysSwitch(checked = isIslandEnabled, onCheckedChange = onIslandToggle) }
            )
            AxonysDivider()
            AxonysRow(
                title = "Morning Briefing",
                subtitle = "Axonys résume ta journée à ${briefingHour.toString().padStart(2, '0')}:${briefingMinute.toString().padStart(2, '0')}",
                onClick = onPickBriefingTime,
                trailing = {
                    AxonysSwitch(
                        checked = isBriefingEnabled,
                        onCheckedChange = {
                            onBriefingToggle(it)
                            if (it) onRequestNotifPermission()
                        }
                    )
                }
            )
            AxonysRow(
                title = "Rappels des échéances cloud",
                subtitle = "Notifications avant l’échéance de tes tâches.",
                trailing = {
                    AxonysSwitch(
                        checked = taskRemindersEnabled,
                        onCheckedChange = {
                            onCloudScenarioToggle("task_due", it)
                            if (it) onRequestNotifPermission()
                        }
                    )
                }
            )
            AxonysRow(
                title = "Préparation de l’agenda Google",
                subtitle = if (isWorkspaceCloudConnected) "Résumé avant chaque rendez-vous."
                else "Nécessite Workspace cloud connecté.",
                trailing = {
                    AxonysSwitch(
                        checked = calendarPreparationEnabled,
                        enabled = isWorkspaceCloudConnected,
                        onCheckedChange = {
                            onCloudScenarioToggle("calendar_prep", it)
                            if (it) onRequestNotifPermission()
                        }
                    )
                }
            )
            AxonysDivider()
            AxonysRow(
                title = "Anticipation en arrière-plan",
                subtitle = "Moteur, capteurs et GPS continuent hors premier plan (plus de batterie).",
                trailing = {
                    AxonysSwitch(
                        checked = anticipationBackgroundEnabled,
                        onCheckedChange = onAnticipationBackgroundToggle
                    )
                }
            )
            AxonysDivider()
            AxonysRow(
                title = "Lire les notifications du téléphone",
                subtitle = if (notificationOwner == null) {
                    "Connecte un compte Google pour activer la capture."
                } else {
                    "Capture chiffrée sur l’appareil, jusqu’à 50 notifications."
                },
                trailing = {
                    AxonysSwitch(
                        checked = notificationCaptureEnabled,
                        enabled = notificationOwner != null,
                        onCheckedChange = { enabled ->
                            notificationOwner?.let { owner ->
                                NotificationService.setCaptureEnabled(context, owner, enabled)
                                notificationCaptureEnabled = enabled
                            }
                        }
                    )
                }
            )
            Spacer(modifier = Modifier.height(AxonysSpacing.md))
            AxonysPrimaryButton(
                text = "Configurer l’accès Android",
                onClick = onRequestNotifAccess,
                modifier = Modifier.fillMaxWidth()
            )
        }
    }
}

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
                onClick = { showFirstConfirm = true },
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
        AxonysDialog(
            title = "Tout supprimer ?",
            message = "Toutes les données de ce compte (cloud + conversations locales + mémoire + réglages) seront définitivement effacées. Cette action est irréversible.",
            confirmLabel = "Effacer tout",
            onConfirm = {
                showFirstConfirm = false
                onDeleteConfirmed()
            },
            dismissLabel = "Annuler",
            onDismiss = { showFirstConfirm = false },
            danger = true
        )
    }
}

/** Scène snap pure (déterministe, capturable) : phase 0 = mains écartées,
 *  1 = snap (flash), 2 = poussière si succès, mains écartées si échec. */
@Composable
fun ThanosSnapScene(phase: Int, success: Boolean) {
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
            drawCircle(
                color = Color(0xFFE8C07A),
                radius = 46.dp.toPx(),
                center = androidx.compose.ui.geometry.Offset(cx - gap, cy)
            )
            drawCircle(
                color = Color(0xFFD9A85E),
                radius = 46.dp.toPx(),
                center = androidx.compose.ui.geometry.Offset(cx + gap, cy)
            )
            if (phase >= 1 && success) {
                // Flash + poussière : 24 particules déterministes (testable).
                drawCircle(color = Color.White.copy(alpha = 0.85f), radius = 90.dp.toPx(),
                    center = androidx.compose.ui.geometry.Offset(cx, cy))
                repeat(24) { i ->
                    val angle = (i * 15f) * Math.PI / 180.0
                    val dist = 120.dp.toPx() + (i % 4) * 28.dp.toPx()
                    drawCircle(
                        color = Color(0xFFB0B0B0).copy(alpha = 0.9f - i * 0.02f),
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

/** Apparence : en dernier, réglage le moins critique. Tous les thèmes
 *  (sombre/clair/bleu/violet) partagent statuts et langue : seul le fond
 *  et l'accent changent, jamais le sens des couleurs. */
@Composable
fun SettingsApparenceSection(themeMode: ThemeMode, onThemeChange: (ThemeMode) -> Unit) {
    AxonysSection(title = "Apparence", count = ThemeMode.entries.size) {
        AxonysCard {
            ThemeMode.entries.forEach { mode ->
                AxonysRow(
                    title = mode.label,
                    onClick = { onThemeChange(mode) },
                    trailing = {
                        AxonysRadio(
                            selected = themeMode == mode,
                            onClick = { onThemeChange(mode) }
                        )
                    }
                )
            }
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
