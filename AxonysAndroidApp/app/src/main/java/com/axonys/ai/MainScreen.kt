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
import com.axonys.ai.ui.components.AxonysMenuButton
import com.axonys.ai.ui.components.IdeasScreen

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
    onThemeChange: (ThemeMode) -> Unit,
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
    currentFeatures: FloatArray,
    // Page d'ouverture : 0 = Bonjour (accueil), 1 = Discussion (tap notification).
    startPage: Int = 0
) {
    val scope = rememberCoroutineScope()
    // Pages : 0 Bonjour (accueil) · 1 Discussion · 2 Priorités · 3 Réglages · 4 Idées.
    // Connecteurs est accessible depuis le tiroir (overlay), pas du pager.
    val pagerState = rememberPagerState(initialPage = startPage.coerceIn(0, 4), pageCount = { 5 })
    val context = LocalContext.current

    // Navigation temporelle : le retour suit l'historique réel des écrans
    // visités (comme un navigateur), au lieu de quitter l'app. Sur l'accueil,
    // double appui rapproché pour quitter (jamais de sortie accidentelle).
    val navJournal = remember { mutableStateListOf(startPage) }
    LaunchedEffect(pagerState.currentPage) {
        if (navJournal.lastOrNull() != pagerState.currentPage) {
            navJournal.add(pagerState.currentPage)
            if (navJournal.size > 20) navJournal.removeAt(0)
        }
    }
    // Tap notification app ouverte : bascule sur la Discussion où le message
    // vient d'être injecté.
    LaunchedEffect(viewModel.requestChatOpen) {
        if (viewModel.requestChatOpen > 0) {
            pagerState.animateScrollToPage(1)
        }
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
                Toast.makeText(
                    context, "Appuie à nouveau pour quitter", Toast.LENGTH_SHORT
                ).show()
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

    // Barre de navigation basse supprimée : le menu latéral global
    // (AxonysScreen) porte les 4 destinations avec pastilles d'alerte.
    // Le pager + le swipe sont conservés ; seul le chrome change.
    Scaffold(
        modifier = Modifier.fillMaxSize(),
        containerColor = MaterialTheme.colorScheme.background
    ) { contentPadding ->
        // Fond figé (ex-mesh animé 60 s) : même dégradé, zéro recomposition
        // par frame — les animations infinies plein écran empêchaient le
        // repos GPU/CPU et pesaient sur la batterie, pour un décor.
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
            }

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
                                    Toast.makeText(context, "Impossible d’ouvrir l’agenda.", Toast.LENGTH_SHORT).show()
                                }
                            }
                        )
                        1 -> AxonysScreen(
                            viewModel, onPickImage,
                            onNavigateToPage = { target ->
                                scope.launch { pagerState.animateScrollToPage(target) }
                            }
                        )
                        2 -> PrioritizerScreen(
                            iaPrioriseur, prioritizedTasks, onTasksChange, onTaskComplete,
                            onImpromptuBriefing, viewModel::updateTaskDeadline, viewModel::deleteTask,
                            viewModel::updateTaskReminder, viewModel::updateTaskRepeat,
                            focusedTaskId = viewModel.focusedTaskId,
                            onFocusedTaskShown = viewModel::clearFocusedTask
                        )
                        3 -> SettingsScreen(
                            agentPanel = { AgentControlPanel(viewModel) },
                            accountUsage = viewModel.accountUsage,
                            adsConfigured = BuildConfig.ADMOB_APP_ID.isNotBlank() || BuildConfig.ADMOB_REWARDED_ID.isNotBlank(),
                            settingsAdsEnabled = (BuildConfig.ADMOB_REWARDED_ID.isNotBlank() || BuildConfig.ADMOB_SETTINGS_BANNER_ID.isNotBlank())
                                && (AdsConsentManager.canRequestAds || BuildConfig.DEBUG),
                            onRequestAdsConsent = {
                                (context as? Activity)?.let(AdsConsentManager::request)
                            },
                            onPurchaseProduct = { productId ->
                                (context as? Activity)?.let { BillingRuntime.manager?.launchProduct(it, productId) }
                            },
                            onRewardedBudgetAd = {
                                (context as? Activity)?.let(viewModel::startRewardedBudgetAd)
                            },
                            rewardedAdInProgress = viewModel.rewardedAdInProgress,
                            rewardedAdMessage = viewModel.rewardedAdMessage,
                            budgetMessage = viewModel.budgetMessage,
                            taskRemindersEnabled = viewModel.taskRemindersEnabled,
                            calendarPreparationEnabled = viewModel.calendarPreparationEnabled,
                            onCloudScenarioToggle = viewModel::updateCloudScenario,
                            themeMode = themeMode,
                            isBriefingEnabled = isBriefingEnabled,
                            isIslandEnabled = isIslandEnabled,
                            isModelInstalled = isModelInstalled,
                            isDownloadingModel = isDownloadingModel,
                            modelDownloadProgress = modelDownloadProgress,
                            recommendedLocalModelName = recommendedLocalModelName,
                            canDownloadLocalModel = canDownloadLocalModel,
                            modelDownloadError = modelDownloadError,
                            onDeleteLocalModels = onDeleteLocalModels,
                            googleAccount = googleAccount,
                            axonysUserId = googleAccount?.id,
                            isWorkspaceCloudConnected = isWorkspaceCloudConnected,
                            onThemeChange = onThemeChange,
                            onBriefingToggle = onBriefingToggle,
                            onIslandToggle = onIslandToggle,
                            onDownloadModel = onDownloadModel,
                            onGoogleSignIn = onGoogleSignIn,
                            onGoogleSignOut = onGoogleSignOut,
                            onWorkspaceConnect = onWorkspaceConnect,
                            onWorkspaceDisconnect = onWorkspaceDisconnect,
                            isWorkspaceDriveGranted = isWorkspaceDriveGranted,
                            onWorkspaceDriveConnect = onWorkspaceDriveConnect,
                            onWorkspaceDrivePurge = onWorkspaceDrivePurge,
                            onRequestNotifPermission = onRequestNotifPermission,
                            onRequestNotifAccess = onRequestNotifAccess,
                            briefingHour = briefingHour,
                            briefingMinute = briefingMinute,
                            onBriefingTimeChange = onBriefingTimeChange,
                            onExploreMemory = { viewModel.openOverlay(AxonysOverlay.MEMORY) },
                            dataExportJson = viewModel.dataExportJson,
                            dataExportPending = viewModel.dataExportPending,
                            onExportData = viewModel::prepareDataExport,
                            onExportConsumed = viewModel::consumeDataExport,
                            onDeleteAllData = viewModel::startDataWipe,
                            canWipeData = googleAccount != null || (currentUserId.isNotBlank() && currentUserId != "user_default"),
                            wipeResult = viewModel.dataWipeResult,
                            anticipationBackgroundEnabled = viewModel.anticipationBackgroundEnabled,
                            onAnticipationBackgroundToggle = viewModel::updateAnticipationBackgroundEnabled,
                            isAdmin = viewModel.isAdmin,
                            mcpServers = viewModel.mcpServers,
                            mcpDiscoveredTools = viewModel.mcpDiscoveredTools,
                            mcpDiscovering = viewModel.mcpDiscovering,
                            mcpAdminError = viewModel.mcpAdminError,
                            mcpOAuthStarting = viewModel.mcpOAuthStarting,
                            onMcpDiscover = viewModel::discoverMcpServer,
                            onMcpRegister = viewModel::registerMcpServer,
                            onMcpToggleStatus = viewModel::setMcpServerStatus,
                            onMcpDelete = viewModel::deleteMcpServer,
                            onMcpClearError = viewModel::clearMcpAdminError
                        )
                        4 -> IdeasScreen(
                            viewModel = viewModel,
                            onNavigateToPage = { target ->
                                scope.launch { pagerState.animateScrollToPage(target) }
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
                onOpenChatProposal = { proposalId ->
                    viewModel.focusProposalInMainChat(proposalId)
                    viewModel.closeOverlay()
                    scope.launch { pagerState.animateScrollToPage(1) }
                },
                onReconnect = onGoogleSignIn
            )

            // Tiroir global : mêmes destinations et canaux depuis toutes les
            // pages. Bouton flottant discret hors page discussion (qui a déjà
            // le sien dans son en-tête).
            if (viewModel.showSidebar) {
                AxonysDrawerPanel(
                    viewModel = viewModel,
                    threadColor = viewModel.threadColor,
                    onNavigateToPage = { target ->
                        scope.launch { pagerState.animateScrollToPage(target) }
                    },
                    onClose = { viewModel.showSidebar = false }
                )
            }
            // Pas de bouton menu par-dessus un overlay : il chevaucherait le
            // titre de l'écran (Suivis, Décisions, Mémoire…) désormais calé
            // sous la barre d'état.
            if (pagerState.currentPage != 1 && !viewModel.showSidebar && viewModel.overlay == null) {
                AxonysMenuButton(
                    onClick = { viewModel.showSidebar = true },
                    modifier = Modifier.align(Alignment.TopStart).statusBarsPadding()
                        .padding(12.dp)
                )
            }

            // --- DYNAMIC ISLAND (Axonys 2.0) ---
            // Supprimé d'ici car le AxonysOverlayService s'en occupe déjà au niveau système.
            // Cela évite d'avoir deux islandes l'une sur l'autre quand l'app est ouverte.
        }
    }
}
