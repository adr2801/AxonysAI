package com.axonys.ai

import android.app.Activity
import android.content.Intent
import android.net.Uri
import android.provider.CalendarContract
import android.util.Log
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.compose.animation.*
import androidx.compose.animation.core.*
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.PagerDefaults
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Assessment
import androidx.compose.material.icons.filled.Chat
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Settings
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.platform.LocalContext
import androidx.core.view.WindowCompat
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.google.android.gms.auth.api.signin.GoogleSignInAccount
import kotlinx.coroutines.launch
import com.axonys.ai.ui.components.AxonysDialog
import com.axonys.ai.ui.components.AxonysBottomNavigation
import com.axonys.ai.ui.components.AgentPresence

/** Pages du pager principal ; tout le reste (Idées/Rêves inclus) est en overlay. */
internal const val MAIN_PAGE_COUNT = 5

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun MainScreen(
    viewModel: MainViewModel,
    iaPrioriseur: MlpPrioriseur,
    themeMode: ThemeMode,
    isBriefingEnabled: Boolean,
    prioritizedTasks: List<TaskItem>,
    googleAccount: GoogleSignInAccount?,
    isWorkspaceCloudConnected: Boolean = false,
    currentUserId: String,
    onBriefingToggle: (Boolean) -> Unit,
    onTasksChange: (List<TaskItem>) -> Unit,
    onTaskComplete: (TaskItem) -> Unit = {},
    onGoogleSignIn: () -> Unit,
    onGoogleSignOut: () -> Unit,
    onWorkspaceConnect: () -> Unit = {},
    onWorkspaceDisconnect: () -> Unit = {},
    isWorkspaceDriveGranted: Boolean = false,
    onWorkspaceDriveConnect: () -> Unit = {},
    onWorkspaceDrivePurge: () -> Unit = {},
    onMcpOAuthConnect: (String) -> Unit = {},
    onRequestNotifPermission: () -> Unit,
    onRequestNotifAccess: () -> Unit,
    briefingHour: Int,
    briefingMinute: Int,
    onBriefingTimeChange: (Int, Int) -> Unit,
    onImpromptuBriefing: () -> Unit,
    isIslandEnabled: Boolean = true,
    onIslandToggle: (Boolean) -> Unit = {},
    isModelInstalled: Boolean = false,
    isDownloadingModel: Boolean = false,
    modelDownloadProgress: Float = 0f,
    recommendedLocalModelName: String? = null,
    canDownloadLocalModel: Boolean = true,
    modelDownloadError: String? = null,
    onDownloadModel: () -> Unit = {},
    onDeleteLocalModels: () -> Unit = {},
    onPickImage: ((Uri) -> Unit) -> Unit,
    onTakePhoto: ((Uri) -> Unit) -> Unit = {},
    onPickDocument: () -> Unit = {},
    currentFeatures: FloatArray,
    // Page d'ouverture : 0 = Bonjour (accueil), 1 = Discussion (tap notification).
    startPage: Int = 0
) {
    val scope = rememberCoroutineScope()
    // Pages du pager principal : 0 Aujourd'hui (Dashboard) · 1 Discussion ·
    // 2 Priorités · 3 Décisions · 4 Réglages. Réglages RESTE en accès direct
    // (correction Antoine 17/12 : l'absorption dans le centre par tap avatar
    // était une proposition non demandée, retirée) ; le centre de contrôle
    // reste distinct, ouvert par l'avatar du chat. Idées/Rêves, Suivis,
    // Connecteurs et Mémoire vivent en overlay unique.
    val pagerState = rememberPagerState(
        initialPage = startPage.coerceIn(0, MAIN_PAGE_COUNT - 1),
        pageCount = { MAIN_PAGE_COUNT }
    )
    val context = LocalContext.current

    // État sélectionné pour la barre de navigation basse (synchro bi-directionnelle
    // avec le pager : clic barre -> pager, swipe pager -> barre).
    var selectedDestination by remember { mutableStateOf(startPage.coerceIn(0, MAIN_PAGE_COUNT - 1)) }
    LaunchedEffect(pagerState.currentPage) {
        selectedDestination = pagerState.currentPage
    }

    // Navigation temporelle : le retour suit l'historique réel des écrans
    // visités (comme un navigateur), au lieu de quitter l'app. Sur l'accueil,
    // double appui rapproché pour quitter (jamais de sortie accidentelle).
    val navJournal = remember { mutableStateListOf(startPage) }
    LaunchedEffect(selectedDestination) {
        if (navJournal.lastOrNull() != selectedDestination) {
            navJournal.add(selectedDestination)
            if (navJournal.size > 20) navJournal.removeAt(0)
        }
    }
    // Tap notification app ouverte : bascule sur la Discussion où le message
    // vient d'être injecté.
    LaunchedEffect(viewModel.requestChatOpen) {
        if (viewModel.requestChatOpen > 0) {
            pagerState.animateScrollToPage(1)
            selectedDestination = 1
        }
    }
    LaunchedEffect(viewModel.requestDecisionsOpen) {
        if (viewModel.requestDecisionsOpen > 0) {
            // Décisions est la page 3 (l'ancien 4 visait hors pager).
            pagerState.animateScrollToPage(3)
            selectedDestination = 3
        }
    }
    // Réglages (page 4) : rafraîchir à l'ouverture le statut admin/MCP et
    // les prix Play, sans appel à chaque recomposition.
    LaunchedEffect(pagerState.currentPage) {
        if (pagerState.currentPage == 4) {
            viewModel.refreshAdminStatus()
            viewModel.refreshProductPrices()
        }
    }
    // Première connexion Google : proposer la fusion de l'historique local
    // anonyme (diagnostic historique 14/12) — jamais automatique ni silencieuse.
    LaunchedEffect(viewModel.googleAccount?.id) {
        viewModel.checkHistoryMergeProposal()
    }
    viewModel.historyMergeProposalCount?.let { mergeCount ->
        AlertDialog(
            onDismissRequest = { viewModel.declineHistoryMerge() },
            title = { Text("Fusionner ton historique local ?") },
            text = {
                Text(
                    if (mergeCount > 0) {
                        "$mergeCount message(s) ont été créés sans compte sur cet appareil. " +
                            "Les ajouter à ton compte Google ? Aucun message ne sera supprimé."
                    } else {
                        "Des messages créés sans compte sur cet appareil sont encore " +
                            "dans un ancien cache local. Les ajouter à ton compte Google ? " +
                            "Aucun message ne sera supprimé."
                    }
                )
            },
            confirmButton = {
                Button(onClick = { viewModel.mergeAnonymousHistory() }) { Text("Fusionner") }
            },
            dismissButton = {
                TextButton(onClick = { viewModel.declineHistoryMerge() }) { Text("Plus tard") }
            }
        )
    }
    var lastBackPress by remember { mutableStateOf(0L) }
    // Icônes des barres système lisibles quel que soit le thème (bord à bord).
    val darkBackground = MaterialTheme.colorScheme.background.luminance() <= 0.5f
    SideEffect {
        val window = (context as? Activity)?.window ?: return@SideEffect
        WindowCompat.getInsetsController(window, window.decorView).apply {
            isAppearanceLightStatusBars = !darkBackground
            isAppearanceLightNavigationBars = !darkBackground
        }
    }
    BackHandler {
        // Refonte : le retour referme d'abord l'overlay unique, puis le
        // tiroir global, jamais l'app directement.
        if (viewModel.overlay != null) {
            viewModel.closeOverlay()
            return@BackHandler
        }
        if (viewModel.showSidebar) {
            viewModel.showSidebar = false
            return@BackHandler
        }
        if (viewModel.currentThreadId != "main" && pagerState.currentPage == 1) {
            viewModel.loadThreadHistory("main")
            return@BackHandler
        }
        val target = backNavigationTarget(navJournal.toList(), pagerState.currentPage)
        if (target < 0) {
            val now = System.currentTimeMillis()
            if (now - lastBackPress < 2000) {
                (context as? Activity)?.finish()
            } else {
                lastBackPress = now
                viewModel.agentStatusMessage = "Appuie à nouveau pour quitter"
            }
        } else {
            scope.launch { pagerState.animateScrollToPage(target) }
        }
    }

    var updateUrl by remember { mutableStateOf<String?>(null) }

    // Vérification des mises à jour au démarrage. 404 = aucune release publiée
    // sur le dépôt : canal de mise à jour pas encore ouvert, pas une erreur.
    LaunchedEffect(Unit) {
        if (!viewModel.hasValidatedInternet()) return@LaunchedEffect
        try {
            val release = AxonysApiClient.githubService.getLatestRelease()
            if (isUpdateAvailable(release.tag_name, BuildConfig.VERSION_NAME)) {
                updateUrl = release.html_url
            }
        } catch (e: retrofit2.HttpException) {
            if (e.code() == 404) {
                Log.i("AxonysUpdate", "Aucune release publiée : mise à jour applicative non proposée.")
            } else {
                Log.e("AxonysUpdate", "Erreur check maj: ${e.message}")
            }
        } catch (e: Exception) {
            Log.e("AxonysUpdate", "Erreur check maj: ${e.message}")
        }
    }

    if (updateUrl != null) {
        AxonysDialog(
            title = "Mise à jour disponible",
            message = "Une nouvelle version de Axonys AI est disponible sur GitHub !",
            confirmLabel = "Mettre à jour",
            onConfirm = {
                context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(updateUrl)))
                updateUrl = null
            },
            dismissLabel = "Plus tard",
            onDismiss = { updateUrl = null }
        )
    }

    // Barre de navigation basse restaurée (audit v9 : navigation invisible) :
    // 4 destinations synchronisées avec le pager (selectedDestination suit
    // déjà la page courante), pastille des propositions en attente sur Axonys.
    // Le tiroir global reste disponible pour les overlays (Décisions, Suivis…).
    val pendingProposalsCount = viewModel.agentProposals.count { it.status == "awaiting_confirmation" } +
        viewModel.axonProposals.count { it.status == "awaiting_confirmation" }
    // Fond figé pleine surface (ex-mesh animé 60 s) : même dégradé, zéro
    // recomposition par frame. Placé derrière le Scaffold pour s'étendre
    // aussi sous la barre de navigation flottante (sinon couture visible
    // entre le dégradé du contenu et la bande plate autour de la barre).
    val meshOffset = 500f
    val baseColor = MaterialTheme.colorScheme.background
    val primaryColor = MaterialTheme.colorScheme.primary.copy(alpha = 0.10f)
    val secondaryColor = MaterialTheme.colorScheme.secondary.copy(alpha = 0.08f)
    Box(modifier = Modifier.fillMaxSize().background(baseColor)) {
        // Mesh Gradient Background (Calculé via Canvas)
        Canvas(modifier = Modifier.fillMaxSize()) {
            val w = size.width
            val h = size.height
            
            drawRect(
                brush = Brush.radialGradient(
                    colors = listOf(primaryColor, Color.Transparent),
                    center = Offset(
                        (meshOffset % w),
                        (meshOffset * 0.7f % h)
                    ),
                    radius = w * 1.5f
                )
            )
            
            drawRect(
                brush = Brush.radialGradient(
                    colors = listOf(secondaryColor, Color.Transparent),
                    center = Offset(
                        w - (meshOffset * 0.5f % w),
                        h - (meshOffset % h)
                    ),
                    radius = w * 1.2f
                )
            )

            // Fondu vertical vers le fond plat dans le bas de l'écran :
            // la zone autour de la barre flottante devient uniforme
            // (plus de différence de ton entre la bande et la page).
            drawRect(
                brush = Brush.verticalGradient(
                    colors = listOf(Color.Transparent, baseColor),
                    startY = h * 0.62f,
                    endY = h
                )
            )
        }
        Scaffold(
            modifier = Modifier.fillMaxSize(),
            containerColor = androidx.compose.ui.graphics.Color.Transparent,
            bottomBar = {
                // Masquée quand un overlay (centre de contrôle, Décisions…) ou
                // le tiroir est ouvert : sinon la barre transparaît sous ces
                // écrans pleins (visible en capture appareil, tiroir ouvert).
                if (viewModel.overlay == null && !viewModel.showSidebar) {
                    AxonysBottomNavigation(
                        // 5 destinations : les index 0..4 sont les pages du
                        // pager (3 = Décisions, 4 = Réglages en accès direct,
                        // restauré le 17/12 — le centre reste par tap avatar).
                        selectedDestination = selectedDestination,
                        onDestinationClick = { page ->
                            scope.launch { pagerState.animateScrollToPage(page) }
                        },
                        pendingProposalsCount = pendingProposalsCount
                    )
                }
            }
        ) { contentPadding ->
            Box(modifier = Modifier.fillMaxSize()) {
                // Contenu Principal avec HorizontalPager (Navigation Spatiale).
                HorizontalPager(
                    state = pagerState,
                    modifier = Modifier.fillMaxSize().padding(contentPadding),
                    // Une seule page composée à la fois : moins de travail GPU/CPU,
                    // historique et états conservés par le ViewModel de toute façon.
                    beyondViewportPageCount = 0,
                    flingBehavior = PagerDefaults.flingBehavior(
                        state = pagerState,
                        snapAnimationSpec = spring(stiffness = Spring.StiffnessLow)
                    )
                ) { page ->
                    // Effet de parallaxe/zoom discret lors du swipe
                    val pageOffset = (pagerState.currentPage - page) + pagerState.currentPageOffsetFraction
                    val scale = 1f - (Math.abs(pageOffset) * 0.15f)
                    val alpha = 1f - Math.abs(pageOffset)

                    Box(
                        modifier = Modifier
                            .fillMaxSize()
                            .graphicsLayer {
                                scaleX = scale
                                scaleY = scale
                                this.alpha = alpha
                            }
                    ) {
                        when (page) {
                            0 -> NeuralDashboardScreen(
                                currentFeatures,
                                viewModel,
                                onNavigateToPage = { target ->
                                    scope.launch { pagerState.animateScrollToPage(target) }
                                },
                                onOpenBriefing = {
                                    viewModel.loadThreadHistory("briefing")
                                    scope.launch { pagerState.animateScrollToPage(1) }
                                },
                                onOpenCalendarEvent = { event ->
                                    val intent = Intent(Intent.ACTION_VIEW, CalendarContract.CONTENT_URI).apply {
                                        putExtra(CalendarContract.EXTRA_EVENT_BEGIN_TIME, event.start)
                                        putExtra(CalendarContract.EXTRA_EVENT_END_TIME, event.end)
                                    }
                                    runCatching { context.startActivity(intent) }.onFailure {
                                        viewModel.agentStatusMessage = "Impossible d’ouvrir l’agenda."
                                    }
                                }
                            )
                            1 -> AxonysScreen(
                                viewModel, onPickImage, onTakePhoto = onTakePhoto, onPickDocument = onPickDocument,
                                onNavigateToPage = { target ->
                                    scope.launch { pagerState.animateScrollToPage(target) }
                                }
                            )
                            2 -> PrioritizerScreen(
                                iaPrioriseur, prioritizedTasks, onTasksChange, onTaskComplete,
                                onImpromptuBriefing, viewModel::updateTaskDeadline, viewModel::deleteTask,
                                viewModel::updateTaskReminder, viewModel::updateTaskRepeat,
                                focusedTaskId = viewModel.focusedTaskId,
                                onFocusedTaskShown = viewModel::clearFocusedTask,
                                onOpenMenu = { viewModel.showSidebar = true }
                            )
                            3 -> DecisionsScreen(
                                viewModel = viewModel,
                                onOpenPriorities = { taskId ->
                                    taskId?.let(viewModel::focusTask)
                                    scope.launch { pagerState.animateScrollToPage(2) }
                                },
                                onOpenChatProposal = { proposalId ->
                                    viewModel.focusProposalInMainChat(proposalId)
                                    scope.launch { pagerState.animateScrollToPage(1) }
                                },
                                onAnalyzeCapture = { rawText ->
                                    viewModel.prepareSharedCaptureForChat(rawText)
                                    scope.launch { pagerState.animateScrollToPage(1) }
                                }
                            )
                            // Réglages en accès direct (page 4, restaurée le
                            // 17/12) : tous les branchements existants, aucun
                            // contenu dupliqué avec le centre (avatar).
                            4 -> SettingsScreen(
                                onOpenControlCenter = {
                                    viewModel.openOverlay(AxonysOverlay.AGENT)
                                },
                                onOpenIdentityTab = {
                                    viewModel.openOverlay(AxonysOverlay.AGENT, segment = 2)
                                },
                                onOpenProfileEditor = {
                                    viewModel.showOnboardingEditor = true
                                },
                                themeMode = themeMode,
                                accountUsage = viewModel.accountUsage,
                                adsConfigured = BuildConfig.ADMOB_APP_ID.isNotBlank(),
                                settingsAdsEnabled = AdsConsentManager.canRequestAds,
                                onRequestAdsConsent = {
                                    (context as? Activity)?.let { activity ->
                                        AdsConsentManager.request(activity)
                                    }
                                },
                                onPurchaseProduct = { productId ->
                                    (context as? Activity)?.let { activity ->
                                        BillingRuntime.manager?.launchProduct(activity, productId)
                                    }
                                },
                                productPrices = viewModel.productPrices,
                                onRewardedBudgetAd = {
                                    (context as? Activity)?.let { activity ->
                                        viewModel.startRewardedBudgetAd(activity)
                                    }
                                },
                                rewardedAdInProgress = viewModel.rewardedAdInProgress,
                                rewardedAdMessage = viewModel.rewardedAdMessage,
                                budgetMessage = viewModel.budgetMessage,
                                isIslandEnabled = isIslandEnabled,
                                isModelInstalled = isModelInstalled,
                                isDownloadingModel = isDownloadingModel,
                                modelDownloadProgress = modelDownloadProgress,
                                recommendedLocalModelName = recommendedLocalModelName,
                                canDownloadLocalModel = canDownloadLocalModel,
                                modelDownloadError = modelDownloadError,
                                isWorkspaceCloudConnected = isWorkspaceCloudConnected,
                                onDeleteLocalModels = onDeleteLocalModels,
                                googleAccount = googleAccount,
                                axonysUserId = currentUserId,
                                onIslandToggle = onIslandToggle,
                                onDownloadModel = onDownloadModel,
                                onGoogleSignIn = onGoogleSignIn,
                                onGoogleSignOut = onGoogleSignOut,
                                onWorkspaceConnect = onWorkspaceConnect,
                                onWorkspaceDisconnect = onWorkspaceDisconnect,
                                isWorkspaceDriveGranted = isWorkspaceDriveGranted,
                                onWorkspaceDriveConnect = onWorkspaceDriveConnect,
                                onWorkspaceDrivePurge = onWorkspaceDrivePurge,
                                onExploreMemory = {
                                    viewModel.openOverlay(AxonysOverlay.MEMORY)
                                },
                                onOpenMenu = { viewModel.showSidebar = true },
                                dataExportJson = viewModel.dataExportJson,
                                dataExportPending = viewModel.dataExportPending,
                                onExportData = viewModel::prepareDataExport,
                                onExportConsumed = viewModel::consumeDataExport,
                                onDeleteAllData = viewModel::startDataWipe,
                                canWipeData = googleAccount != null,
                                wipeResult = viewModel.dataWipeResult,
                                isAdmin = viewModel.isAdmin,
                                mcpServers = viewModel.mcpServers,
                                mcpDiscoveredTools = viewModel.mcpDiscoveredTools,
                                mcpDiscovering = viewModel.mcpDiscovering,
                                mcpAdminError = viewModel.mcpAdminError,
                                mcpOAuthStarting = viewModel.mcpOAuthStarting,
                                onMcpDiscover = { url, token ->
                                    viewModel.discoverMcpServer(url, token)
                                },
                                onMcpRegister = viewModel::registerMcpServer,
                                onMcpToggleStatus = viewModel::setMcpServerStatus,
                                onMcpDelete = viewModel::deleteMcpServer,
                                onMcpSetAuth = viewModel::setMcpServerAuth,
                                onMcpClearAuth = viewModel::clearMcpServerAuth,
                                onMcpOAuthConnect = onMcpOAuthConnect,
                                onMcpRefresh = viewModel::refreshMcpServers,
                                onMcpClearError = viewModel::clearMcpAdminError,
                                serverProfiles = viewModel.serverProfiles,
                                currentServerUrl = viewModel.serverUrl,
                                machineProbeStates = viewModel.machineProbeStates,
                                machineSwitchingId = viewModel.machineSwitchingId,
                                onProbeMachine = viewModel::probeServerProfile,
                                onSwitchMachine = viewModel::switchServerProfile,
                                onAddMachine = viewModel::addServerProfile,
                                onRemoveMachine = viewModel::removeServerProfile,
                                desktopDevices = viewModel.desktopDevices,
                                desktopDevicesMessage = viewModel.desktopDevicesMessage,
                                desktopOrderStatus = viewModel.desktopOrderStatus,
                                onLoadDesktopDevices = viewModel::loadDesktopDevices,
                                onPairDesktop = viewModel::pairDesktopDevice,
                                onRevokeDesktop = viewModel::revokeDesktopDevice,
                                onSendDesktopOrder = viewModel::sendDesktopOrder,
                                onRefreshDesktopOrder = viewModel::refreshDesktopOrder,
                                desktopBusy = viewModel.desktopActionInFlight,
                                mutedProposalTypes = viewModel.approvalRules,
                                onReactivateProposalType = { type ->
                                    viewModel.applyFeedbackRule(type, "allow")
                                }
                            )
                        }
                    }
                }

                // Indicateur de pages supprimé : la navigation passe par le menu
                // latéral global (pastilles d'alerte incluses), le swipe est conservé.

                // Refonte : hôte d'overlay unique (Suivis, Mémoire, Connecteurs)
                // — un seul écran par-dessus la base, jamais d'empilement.
                AxonysOverlayHost(
                    viewModel = viewModel,
                    currentUserId = currentUserId,
                    // Mêmes marges système que le pager : sans elles, l'overlay
                    // passait sous la barre de navigation et la fin de la liste
                    // (dernier bouton) restait inaccessible au défilement.
                    contentModifier = Modifier.padding(contentPadding),
                    onOpenPriorities = { taskId ->
                        taskId?.let(viewModel::focusTask)
                        scope.launch { pagerState.animateScrollToPage(2) }
                    },
                    onOpenSettings = {
                        viewModel.closeOverlay()
                        scope.launch { pagerState.animateScrollToPage(4) }
                    },
                    onOpenDecisions = {
                        viewModel.closeOverlay()
                        scope.launch { pagerState.animateScrollToPage(3) }
                    },
                    onOpenChatProposal = { proposalId ->
                        viewModel.focusProposalInMainChat(proposalId)
                        viewModel.closeOverlay()
                        scope.launch { pagerState.animateScrollToPage(1) }
                    },
                    onAnalyzeCapture = { rawText ->
                        viewModel.prepareSharedCaptureForChat(rawText)
                        viewModel.closeOverlay()
                        scope.launch { pagerState.animateScrollToPage(1) }
                    },
                    onReconnect = onGoogleSignIn
                )

                // Bouton tiroir : intégré en haut à gauche de l'en-tête de
                // CHAQUE page (accueil, chat, priorités, décisions,
                // réglages) — plus de bouton flottant en bas (retour
                // appareil 18/12 : l'opérateur veut la place du haut,
                // comme celle du chat, partout).
                if (viewModel.showSidebar) {
                    AxonysDrawerPanel(
                        viewModel = viewModel,
                        threadColor = viewModel.threadColor,
                        currentPage = pagerState.currentPage,
                        onNavigateToPage = { target ->
                            scope.launch { pagerState.animateScrollToPage(target) }
                        },
                        onClose = { viewModel.showSidebar = false }
                    )
                }
                // --- DYNAMIC ISLAND (Axonys 2.0) ---
                // Supprimé d'ici car le AxonysOverlayService s'en occupe déjà au niveau système.
                // Cela évite d'avoir deux islandes l'une sur l'autre quand l'app est ouverte.
            }
        }
    }
    }
