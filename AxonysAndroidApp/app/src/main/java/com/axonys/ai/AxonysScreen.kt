package com.axonys.ai

import androidx.compose.ui.zIndex

import android.graphics.Color as AndroidColor
import android.Manifest
import android.content.pm.PackageManager
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.core.content.ContextCompat
import android.util.Log
import androidx.compose.animation.*
import androidx.compose.animation.core.*
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.graphics.*
import androidx.compose.ui.graphics.layer.drawLayer
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.zIndex
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.platform.LocalContext
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.Assessment

import androidx.compose.material.icons.automirrored.filled.Chat
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Description
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.ExpandLess
import androidx.compose.material.icons.filled.ExpandMore
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.Language
import androidx.compose.material.icons.filled.LightbulbCircle
import androidx.compose.material.icons.filled.Notifications
import androidx.compose.material.icons.filled.Person
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Settings
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.axonys.ai.ui.components.*
import androidx.lifecycle.viewmodel.compose.viewModel
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/** Ligne d'état agent : libellé + compteur, navigation vers la gestion. */
@Composable
fun SidebarAgentRow(
    label: String,
    countText: String,
    accent: androidx.compose.ui.graphics.Color,
    onClick: () -> Unit
) {
    AxonysRow(
        title = label,
        onClick = onClick,
        trailing = {
            Text(
                countText,
                style = MaterialTheme.typography.bodySmall,
                color = accent,
                maxLines = 1
            )
        }
    )
}

/** Ligne de destination du menu global : icône + libellé + pastille d’alerte. */
@Composable
fun SidebarDestinationRow(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    label: String,
    selected: Boolean,
    badgeCount: Int,
    accent: androidx.compose.ui.graphics.Color,
    onClick: () -> Unit
) {
    Surface(
        onClick = onClick,
        shape = RoundedCornerShape(AxonysRadii.row),
        color = if (selected) MaterialTheme.colorScheme.surfaceVariant else Color.Transparent,
        border = if (selected) androidx.compose.foundation.BorderStroke(1.dp, MaterialTheme.colorScheme.outline) else null,
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 1.dp)
            // Même contrat TalkBack que la barre du bas : rôle d'onglet +
            // état sélectionné annoncé (Phase 9 reste).
            .semantics(mergeDescendants = true) {
                role = Role.Tab
                this.selected = selected
                contentDescription = if (badgeCount > 0) {
                    "$label, $badgeCount en attente"
                } else {
                    label
                }
            }
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 7.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Surface(
                shape = RoundedCornerShape(AxonysRadii.chip),
                color = accent.copy(alpha = 0.12f),
                modifier = Modifier.size(32.dp)
            ) {
                Box(contentAlignment = Alignment.Center) {
                    Icon(
                        imageVector = icon,
                        contentDescription = null,
                        tint = accent,
                        modifier = Modifier.size(17.dp)
                    )
                }
            }
            Spacer(modifier = Modifier.width(AxonysSpacing.sm))
            Text(
                label,
                softWrap = true,
                fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
                color = if (selected) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.onSurfaceVariant,
                style = MaterialTheme.typography.bodySmall,
                modifier = Modifier.weight(1f)
            )
            if (badgeCount > 0) {
                Surface(
                    shape = RoundedCornerShape(4.dp),
                    color = MaterialTheme.colorScheme.primaryContainer,
                    border = androidx.compose.foundation.BorderStroke(1.dp, MaterialTheme.colorScheme.outline)
                ) {
                    Text(
                        badgeCount.coerceAtMost(99).toString(),
                        modifier = Modifier.padding(horizontal = 5.dp, vertical = 1.dp),
                        style = MaterialTheme.typography.labelSmall.copy(
                            fontFamily = androidx.compose.ui.text.font.FontFamily.Monospace,
                            fontWeight = FontWeight.Bold
                        ),
                        color = MaterialTheme.colorScheme.onPrimaryContainer
                    )
                }
            }
        }
    }
}

/** En-tête de section repliable du tiroir : libellé + compteur + chevron. */
@Composable
fun SidebarSectionHeader(
    label: String,
    badgeText: String? = null,
    expanded: Boolean,
    onToggle: () -> Unit
) {
    Surface(
        onClick = onToggle,
        shape = RoundedCornerShape(AxonysRadii.row),
        color = Color.Transparent,
        modifier = Modifier.fillMaxWidth()
    ) {
        Row(
            modifier = Modifier.padding(horizontal = AxonysSpacing.md, vertical = AxonysSpacing.sm),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                label,
                style = MaterialTheme.typography.labelLarge,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.weight(1f)
            )
            badgeText?.let {
                Text(
                    it,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.padding(end = AxonysSpacing.xs)
                )
            }
            Icon(
                imageVector = if (expanded) Icons.Filled.ExpandLess else Icons.Filled.ExpandMore,
                contentDescription = if (expanded) "Replier" else "Déplier",
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.size(20.dp)
            )
        }
    }
}

/**
 * Fournisseur de CETTE conversation : puce compacte sous le nom, menu
 * déroulant fermé. Le choix est persisté côté serveur pour ce fil seul
 * (jamais pour les autres conversations ni les tâches de fond).
 */
@Composable
internal fun ThreadProviderChip(
    currentProvider: String?,
    onSelect: (String?) -> Unit
) {
    var expanded by remember { mutableStateOf(false) }
    Box {
        TextButton(onClick = { expanded = true }) {
            Text(
                "Fournisseur : ${threadProviderLabel(currentProvider)}",
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Icon(
                Icons.Filled.KeyboardArrowDown,
                contentDescription = "Choisir le fournisseur de cette conversation",
                tint = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
        DropdownMenu(expanded = expanded, onDismissRequest = { expanded = false }) {
            threadProviderOptions().forEach { (value, label) ->
                DropdownMenuItem(
                    text = { Text(if (value == currentProvider) "$label ✓" else label) },
                    onClick = {
                        expanded = false
                        onSelect(value)
                    }
                )
            }
        }
    }
}

@OptIn(
    ExperimentalMaterial3Api::class,
    ExperimentalFoundationApi::class
)
@Composable
fun AxonysScreen(
    viewModel: MainViewModel = viewModel(),
    onPickImage: ((Uri) -> Unit) -> Unit,
    onTakePhoto: ((Uri) -> Unit) -> Unit = {},
    onPickDocument: () -> Unit = {},
    modifier: Modifier = Modifier,
    // Navigation globale : la sidebar pilote le pager parent (plus de barre basse).
    onNavigateToPage: (Int) -> Unit = {}
) {
    var input by remember { mutableStateOf("") }
    var selectedImageUri by remember { mutableStateOf<Uri?>(null) }
    var selectedDocument by remember { mutableStateOf<ImportedDocument?>(null) }

    var editingEmailDraft by remember { mutableStateOf<Pair<String, String>?>(null) }

    editingEmailDraft?.let { (proposalId, initialText) ->
        com.axonys.ai.ui.components.EmailDraftEditDialog(
            initialText = initialText,
            onDismiss = { editingEmailDraft = null },
            onSave = { text ->
                viewModel.performProposalAction(
                    proposalId, "edit", mapOf("draft_preview" to text))
                editingEmailDraft = null
            }
        )
    }

    LaunchedEffect(viewModel.pendingImportedDocument) {
        viewModel.pendingImportedDocument?.let { document ->
            selectedDocument = document
            viewModel.consumePendingImportedDocument()
        }
    }
    
    val context = LocalContext.current
    val listState = rememberLazyListState()

    LaunchedEffect(viewModel.pendingSharedCapturePrompt) {
        viewModel.pendingSharedCapturePrompt?.let { draft ->
            input = draft
            viewModel.clearPendingSharedCapturePrompt()
        }
    }

    LaunchedEffect(viewModel.currentThreadId) {
        if (viewModel.currentThreadId == "main") viewModel.refreshAgentActivity()
    }

    var isSpeaking by remember { mutableStateOf(false) }
    var isListening by remember { mutableStateOf(false) }

    val voiceAssistant = remember {
        VoiceAssistant(
            context = context,
            onSpeakStatusChanged = { isSpeaking = it },
            onListeningStatusChanged = { isListening = it },
            onResult = { recognizedText -> input = recognizedText },
            onPartialResult = { recognizedText -> input = recognizedText }
        )
    }

    // Voix de l'identité du compte (plan ambitieux) : appliquée dès qu'elle
    // change, avec repli propre sur la voix système par défaut.
    LaunchedEffect(viewModel.identity) {
        voiceAssistant.applyVoice(
            viewModel.identity.voice_name,
            viewModel.identity.voice_rate.toFloat(),
            viewModel.identity.voice_pitch.toFloat()
        )
    }

    val micPermissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { granted ->
        if (granted) voiceAssistant.startListening()
    }

    DisposableEffect(Unit) { onDispose { voiceAssistant.destroy() } }

    // Tiroir global : état piloté par le ViewModel (ouvrable depuis toutes
    // les pages, rendu au niveau MainScreen). Le dialogue de renommage vit
    // avec le panneau du tiroir plus bas.

    // Suivi de conversation : pendant l'envoi/le streaming, au premier
    // chargement et au changement de canal, on ancre en bas (petite attente
    // pour laisser la mise en page intégrer les nouveaux éléments : c'était
    // le saut manquant). Hors envoi, un remplacement d'historique ne déplace
    // l'écran que si tu lis déjà en bas — fini les allers-retours.
    val threadId = viewModel.currentThreadId
    val lastMessageLength = viewModel.chatVisibleMessages.lastOrNull()?.text?.length ?: 0
    var lastKnownSize by remember { mutableStateOf(0) }
    var lastThread by remember { mutableStateOf(threadId) }
    // Verrou : tant qu'on n'a jamais réussi à ancrer en bas pour ce fil,
    // chaque relance réessaie (listes longues, mise en page lente, distant
    // de même taille que le cache). Fini le blocage en haut.
    var arrivedAtBottom by remember { mutableStateOf(false) }
    // Déclencheur explicite de scroll forcé lors d'un envoi de message
    var userSendTrigger by remember { mutableStateOf(0L) }

    LaunchedEffect(userSendTrigger) {
        if (userSendTrigger > 0) {
            // Forcer le défilement en bas sur plusieurs frames pour encaisser
            // l'apparition du clavier virtuel et la mesure de l'élément ajouté.
            for (attempt in 0 until 10) {
                val total = listState.layoutInfo.totalItemsCount
                if (total > 0) {
                    runCatching { listState.scrollToItem(total - 1) }
                }
                delay(60)
            }
        }
    }

    LaunchedEffect(
        threadId,
        viewModel.chatVisibleMessages.size,
        lastMessageLength
    ) {
        val messages = viewModel.chatVisibleMessages
        if (viewModel.pendingChatProposalFocusId != null ||
            viewModel.pendingChatProactiveFocusId != null) {
            lastKnownSize = messages.size
            lastThread = threadId
            arrivedAtBottom = true
            return@LaunchedEffect
        }
        if (messages.isEmpty()) {
            lastKnownSize = 0
            lastThread = threadId
            arrivedAtBottom = false
            return@LaunchedEffect
        }
        val threadChanged = lastThread != threadId
        if (threadChanged) arrivedAtBottom = false
        val firstArrival = lastKnownSize == 0 || threadChanged
        val grew = messages.size > lastKnownSize
        lastKnownSize = messages.size
        lastThread = threadId

        if (listState.isScrollInProgress && !grew) {
            return@LaunchedEffect
        }

        if (firstArrival || !arrivedAtBottom) {
            // Ouverture de fil : boucle patiente jusqu'à l'ancrage réel.
            for (attempt in 0 until 50) {
                if (listState.isScrollInProgress) break
                delay(100)
                val total = listState.layoutInfo.totalItemsCount
                if (total >= messages.size && total > 0) {
                    val anchored = runCatching { listState.scrollToItem(total - 1) }.isSuccess
                    if (anchored) {
                        arrivedAtBottom = true
                        break
                    }
                }
            }
        } else {
            // Suivi en continu (envoi, streaming) : ancrage direct dès que
            // la liste grandit ou que l'on lit vers le bas.
            for (attempt in 0 until 5) {
                val layout = listState.layoutInfo
                val total = layout.totalItemsCount
                if (total > 0) {
                    val lastVisible = layout.visibleItemsInfo.lastOrNull()?.index ?: 0
                    if (grew || lastVisible >= total - 4) {
                        runCatching { listState.scrollToItem(total - 1) }
                        break
                    }
                }
                delay(50)
            }
        }
    }

    // Bouton « descendre » infaillible : visible dès qu'on n'est pas en bas.
    // Parade multi-appareils (ex. Honor où l'auto-suivi ne part pas) : geste
    // explicite, aucune temporisation, aucun état à synchroniser.
    val scope = rememberCoroutineScope()
    var showJumpToBottom by remember { mutableStateOf(false) }
    LaunchedEffect(listState) {
        // Signaux observables uniquement (index/offset de scroll + taille des
        // messages, tous des State) : layoutInfo seul ne notifie jamais, le
        // bouton restait invisible. La lecture de layoutInfo se fait à
        // chaque émission, donc sur des infos fraîches.
        snapshotFlow {
            Triple(
                listState.firstVisibleItemIndex,
                listState.firstVisibleItemScrollOffset,
                viewModel.chatDisplayMessages.size
            )
        }.collect {
            val info = listState.layoutInfo
            val lastVisible = info.visibleItemsInfo.lastOrNull()?.index ?: -1
            val total = info.totalItemsCount
            showJumpToBottom = total > 3 && lastVisible >= 0 && lastVisible < total - 3
        }
    }

    val threadColor = viewModel.threadColor
    val messageLayer = rememberGraphicsLayer()
    val blurLayer = rememberGraphicsLayer()
    val density = LocalDensity.current
    var headerHeight by remember { mutableIntStateOf(0) }
    var slotHeight by remember { mutableIntStateOf(0) }
    var headerPosition by remember { mutableStateOf(Offset.Zero) }
    var listPosition by remember { mutableStateOf(Offset.Zero) }
    val blurRadius = with(density) { 24.dp.toPx() }
    val fadeHeight = with(density) { 48.dp.toPx() }
    val blurEffect = remember(blurRadius) { BlurEffect(blurRadius, blurRadius, TileMode.Decal) }
    val headerTint = MaterialTheme.colorScheme.background
    SideEffect { blurLayer.renderEffect = blurEffect }

    // Fond figé (ex-dérive 40 s) : même halo, zéro recomposition par frame.

    Box(modifier = modifier.fillMaxSize().background(MaterialTheme.colorScheme.background)) {
        Column(modifier = Modifier.fillMaxSize()) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .statusBarsPadding()
                    .zIndex(1f)
                    .onSizeChanged { headerHeight = it.height }
                    .onGloballyPositioned { headerPosition = it.positionInRoot() }
                    .drawWithContent {
                        // Le flou et la teinte s’estompent sur les derniers 48 dp.
                        // Le contenu du bandeau reste net au-dessus du fondu.
                        val fadeStart = (size.height - fadeHeight).coerceAtLeast(0f)
                        if (size.height > 0f) {
                            if (blurLayer.size.width > 0) {
                                val canvas = drawContext.canvas
                                canvas.saveLayer(Rect(Offset.Zero, size), Paint())
                                clipRect { drawLayer(blurLayer) }
                                drawRect(
                                    brush = Brush.verticalGradient(
                                        colors = listOf(Color.White, Color.Transparent),
                                        startY = fadeStart,
                                        endY = size.height
                                    ),
                                    blendMode = BlendMode.DstIn
                                )
                                canvas.restore()
                            }
                            drawRect(
                                brush = Brush.verticalGradient(
                                    colors = listOf(headerTint.copy(alpha = 0.76f), Color.Transparent),
                                    startY = fadeStart,
                                    endY = size.height
                                )
                            )
                        }
                        drawContent()
                    }
                    // La barre consomme ses taps : pas de clic invisible sur
                    // un message fantôme dessous (les boutons internes
                    // gardent les leurs, consommation la plus interne).
                    .clickable(
                        interactionSource = remember { MutableInteractionSource() },
                        indication = null
                    ) { }
                    .padding(horizontal = 16.dp, vertical = 6.dp)
                    .padding(bottom = 24.dp)
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    // Bouton tiroir en haut à gauche, intégré à l'en-tête —
                    // même place sur toutes les pages (retour appareil
                    // 18/12 : l'opérateur veut le bouton en haut, comme ici,
                    // pas en flottant en bas des autres pages).
                    AxonysMenuButton(
                        onClick = { viewModel.showSidebar = !viewModel.showSidebar },
                        open = !viewModel.showSidebar
                    )
                    Spacer(modifier = Modifier.width(AxonysSpacing.md))
                    // En-tête : avatar central et nom centré (pas de badge posé
                    // à gauche du nom, pas de sous-titre de statut). Le tap sur
                    // l'avatar ouvre le centre de contrôle (affordance discrète
                    // via le curseur et l'état du personnage). Retour appareil
                    // 16/12 : "pas central", "sous-titre décalé", "disque dur".
                    Column(
                        modifier = Modifier.weight(1f),
                        horizontalAlignment = Alignment.CenterHorizontally
                    ) {
                        // Présence incarnée (plan ambitieux) : l'avatar de
                        // l'identité du compte, animé par l'état réel ;
                        // variante d'état générée si elle existe (ex.
                        // « working » aux écouteurs pendant un run).
                        val headerPresence = com.axonys.ai.ui.components.deriveAvatarPresence(
                            isListening = isListening,
                            isThinking = viewModel.isLoading || viewModel.isModelLaunching ||
                                viewModel.isOptimizing,
                            isToolRunning = viewModel.isToolRunning,
                            // Phase 4 (plan v21) : un run serveur actif (sous-agent
                            // ou responsabilité en cours) allume aussi « working ».
                            isAgentRunActive = com.axonys.ai.ui.components.hasActiveAgentRun(
                                viewModel.agentRuns
                            ) || viewModel.agentResponsibilities.any {
                                it.status in setOf("planning", "active")
                            },
                            isSpeaking = isSpeaking,
                            isWaitingDecision = viewModel.agentProposals.any {
                                it.status == "awaiting_confirmation"
                            } || viewModel.agentResponsibilities.any {
                                it.status == "waiting_for_user"
                            } || viewModel.agentRuns.any {
                                it.status in setOf("blocked", "decision_required")
                            },
                            isPaused = !viewModel.cloudAgentEnabled
                        )
                        // Avatar central, nom dessous ; réduction douce au
                        // défilement (17/12 : bloc énorme permanent avant).
                        // 68 dp au repos, 44 dp dès que le fil a défilé.
                        val headerCompact by remember(listState) {
                            derivedStateOf {
                                listState.firstVisibleItemIndex > 0 ||
                                    listState.firstVisibleItemScrollOffset > 120
                            }
                        }
                        val headerAvatarSize by animateDpAsState(
                            targetValue = if (headerCompact) 44.dp else 68.dp,
                            animationSpec = tween(240),
                            label = "avatarEnTete"
                        )
                        Box(
                            modifier = Modifier
                                .size(headerAvatarSize)
                                .clickable { viewModel.openOverlay(AxonysOverlay.AGENT) },
                            contentAlignment = Alignment.Center
                        ) {
                            com.axonys.ai.ui.components.AxonysAvatar(
                                identity = viewModel.identity,
                                presence = headerPresence,
                                size = headerAvatarSize,
                                bitmapBytes = com.axonys.ai.ui.components.avatarArtifactForPresence(
                                    viewModel.identity, headerPresence
                                )?.let { viewModel.avatarBytesById[it] }
                            )
                        }
                        Spacer(modifier = Modifier.height(AxonysSpacing.xs))
                        Text(
                            // Phase 1 : le nom choisi est le nom partout —
                            // sur le fil principal il remplace le titre
                            // technique du fil.
                            viewModel.identity.displayName,
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.SemiBold,
                            color = MaterialTheme.colorScheme.onSurface,
                            maxLines = 1,
                            overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis,
                            textAlign = androidx.compose.ui.text.style.TextAlign.Center
                        )
                        ThreadProviderChip(
                            currentProvider = viewModel.threadProvider,
                            onSelect = viewModel::chooseThreadProvider
                        )
                    }
                    if (viewModel.currentThreadId != "main") {
                        IconButton(onClick = { viewModel.loadThreadHistory("main") }) {
                            Icon(
                                Icons.Filled.Close,
                                contentDescription = "Revenir au fil principal",
                                tint = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                    // Pas de pastille AgentPresence en doublon ici : l'état se
                    // lit sur l'avatar (à gauche), et le tap sur l'avatar
                    // ouvre le centre de contrôle (voir Box clickable ci-dessus).
                }
            }

            // Phase 1 : choix d'identité proposé dans la discussion tant
            // qu'elle est encore au défaut, jamais reproposé avant 3 jours
            // après un « Plus tard ».
            if (shouldShowIdentityChoiceCard(
                    identity = viewModel.identity,
                    identityLoaded = viewModel.identityLoaded,
                    dismissedAtMs = viewModel.identityChoiceDismissedAtMs,
                    nowMs = System.currentTimeMillis(),
                    onMainThread = viewModel.currentThreadId == "main"
                )
            ) {
                Surface(
                    color = MaterialTheme.colorScheme.background,
                    modifier = Modifier.fillMaxWidth().zIndex(1f)
                ) {
                    IdentityChoiceCard(
                        onChoose = viewModel::applyIdentityChoice,
                        onLater = viewModel::dismissIdentityChoiceCard,
                        modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp)
                    )
                }
            }

            // Session expirée (401 systématiques) : bannière + reconnexion exigée,
            // jamais de rejouement silencieux du jeton mort.
            if (viewModel.needsReauth) {
                Surface(
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp),
                    shape = RoundedCornerShape(12.dp),
                    color = MaterialTheme.colorScheme.errorContainer
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            "Session expirée : reconnecte ton compte Google.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onErrorContainer,
                            modifier = Modifier.weight(1f)
                        )
                        TextButton(onClick = { onNavigateToPage(4) }) { Text("Réglages") }
                        TextButton(onClick = { viewModel.dismissAuthAlert() }) { Text("Ignorer") }
                    }
                }
            }

            viewModel.agentStatusMessage?.let { status ->
                Surface(
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp),
                    shape = RoundedCornerShape(12.dp),
                    color = MaterialTheme.colorScheme.secondaryContainer
                ) {
                    Text(
                        status,
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSecondaryContainer
                    )
                }
            }

            // Sync d'historique : fine barre discrète, pas de spinner bloquant.
            if (viewModel.isSyncingHistory) {
                LinearProgressIndicator(
                    modifier = Modifier.fillMaxWidth().height(2.dp),
                    color = threadColor,
                    trackColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.4f)
                )
            }

            val featuredProposal = remember(
                viewModel.agentProposals, viewModel.chatVisibleMessages
            ) {
                featuredChatProposal(
                    viewModel.agentProposals,
                    viewModel.chatVisibleMessages.mapNotNull { it.agentProposalId }.toSet(),
                    java.time.Instant.now().toString()
                )
            }
            Column(modifier = Modifier.weight(1f)) {
                featuredProposal?.let { featured ->
                    ProposalCard(
                        title = proposalDisplayTitle(featured.type, featured.arguments),
                        text = featured.arguments.proposalText("proposal_text")
                            ?: featured.arguments.proposalText("summary"),
                        reason = featured.arguments.proposalText("reason"),
                        status = featured.status,
                        pending = true,
                        // Approbation directe seulement si le contenu est déjà
                        // préparé côté serveur ; sinon « Modifier » prépare.
                        confirmable = featured.hasPreparedContent(),
                        isAxon = false,
                        confirmEnabled = true,
                        confirming = viewModel.confirmingActionProposalFor == featured.id,
                        onConfirm = { viewModel.performProposalAction(featured.id, "confirm") },
                        onEdit = when {
                            // Consultatifs et plan terminal : pas de formulaire
                            // AXON (404 du 13/12 soir) ; e-mail : dialogue dédié.
                            featured.type == "terminal_plan" ||
                                isConsultativeProposalType(featured.type) -> null
                            featured.type == "email_follow_up" -> ({
                                editingEmailDraft = featured.id to
                                    (featured.arguments.proposalText("draft_preview").orEmpty())
                            })
                            else -> null
                        },
                        onSnooze = { viewModel.snoozeAgentProposal(featured.id, 60) },
                        onDismiss = { viewModel.dismissAgentProposal(featured.id) },
                        onAlreadyDone = { viewModel.performProposalAction(featured.id, "already_done") },
                        resultSummary = featured.result_summary,
                        source = proposalSourceLabel(featured.type, featured.arguments),
                        createdAt = featured.created_at,
                        expiresAt = featured.expires_at,
                        reversible = featured.reversible,
                        triageNote = viewModel.proposalTriageNote(featured),
                        preparedPlan = if (featured.type == "terminal_plan") {
                            featured.terminalPlanLines()
                        } else featured.prepared_steps,
                        preparedDraft = featured.arguments.proposalText("draft_preview"),
                        preparedScript = featured.terminalScriptPreview(),
                        preparedBilan = proposalBilanText(featured.arguments),
                        feedbackRecorded = featured.id in viewModel.proposalFeedbackRecorded,
                        feedbackPending = viewModel.proposalFeedbackPending == featured.id,
                        onFeedback = { label -> viewModel.sendProposalFeedback(featured.id, label) },
                        confirmLabel = proposalConfirmLabel(
                            featured.type,
                            false,
                            featured.prepared_steps.isNotEmpty(),
                            !featured.arguments.proposalText("draft_preview").isNullOrBlank()
                        ),
                        arguments = featured.arguments,
                        compact = true,
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp)
                    )
                }
                // Le fil s’étend sous le bandeau. Sa marge initiale garde le
                // premier message lisible au repos.
                Box(modifier = Modifier.weight(1f).onSizeChanged { slotHeight = it.height }) {
                    val extendedHeight = with(density) { (slotHeight + headerHeight).toDp() }
                    val clearance = with(density) { headerHeight.toDp() }
                    Box(
                        modifier = Modifier.fillMaxWidth()
                            .wrapContentHeight(Alignment.Top, unbounded = true)
                            .height(extendedHeight)
                            .offset(y = -clearance)
                            .onGloballyPositioned { listPosition = it.positionInRoot() }
                            .drawWithContent {
                                messageLayer.record { this@drawWithContent.drawContent() }
                                if (headerHeight > 0 && size.width >= 1f) {
                                    val dx = headerPosition.x - listPosition.x
                                    val dy = headerPosition.y - listPosition.y
                                    blurLayer.record(size = IntSize(size.width.toInt(), headerHeight)) {
                                        translate(left = -dx, top = -dy) { drawLayer(messageLayer) }
                                    }
                                }
                                drawLayer(messageLayer)
                            }
                    ) {
                    AxonysMessageList(
                        messages = viewModel.chatVisibleMessages, listState = listState, threadColor = threadColor,
                        isLoading = viewModel.isLoading, isModelLoading = false, isModelLaunching = viewModel.isModelLaunching,
                        isOptimizing = viewModel.isOptimizing, isToolRunning = viewModel.isToolRunning, isListening = isListening,
                        isSpeaking = isSpeaking, runningToolName = viewModel.runningToolName, sentimentColor = viewModel.sentimentColor,
                        onDeleteMessage = { viewModel.deleteMessage(it) },
                        onEditMessage = { msg ->
                            input = msg.text
                            viewModel.deleteMessage(msg)
                        },
                        deletedMessageForUndo = viewModel.deletedMessageForUndo?.message,
                        onUndoDeletedMessage = viewModel::restoreDeletedMessage,
                        onPrepareProposal = { viewModel.generateStepsForProposal(it) },
                        onRegenerateProposal = viewModel::regenerateStepsForProposal,
                        onConfirmProposal = { proposalId ->
                            val axonProposal = viewModel.axonProposals.firstOrNull { it.id == proposalId }
                            if (axonProposal != null && axonProposal.hasPreparedArguments()) {
                                viewModel.confirmAxonProposal(proposalId, emptyMap())
                            } else if (axonProposal != null) {
                                viewModel.openAxonConfirmForm(axonProposal)
                            } else {
                                viewModel.confirmTaskBreakdownProposal(proposalId)
                            }
                        },
                        onDismissProposal = { proposalId ->
                            if (viewModel.axonProposals.any { it.id == proposalId }) viewModel.dismissAxonProposal(proposalId)
                            else viewModel.dismissAgentProposal(proposalId)
                        },
                        onEditProposal = { proposalId ->
                            val message = viewModel.chatVisibleMessages
                                .firstOrNull { it.agentProposalId == proposalId }
                            val proposal = (viewModel.agentProposals + viewModel.axonProposals)
                                .firstOrNull { it.id == proposalId }
                            if (message?.agentProposalType == "email_follow_up" ||
                                proposal?.type == "email_follow_up") {
                                val initial = message?.preparedDraft
                                    ?: proposal?.arguments?.proposalText("draft_preview").orEmpty()
                                editingEmailDraft = proposalId to initial
                            } else if (proposal != null) {
                                viewModel.openAxonConfirmForm(proposal)
                            }
                        },
                        onAlreadyDoneProposal = { proposalId ->
                            if (viewModel.axonProposals.any { it.id == proposalId }) {
                                viewModel.feedbackAxonProposal(proposalId, "already_done")
                            } else {
                                viewModel.performProposalAction(proposalId, "already_done")
                            }
                        },
                        onSnoozeProposal = { proposalId, minutes ->
                            if (viewModel.axonProposals.any { it.id == proposalId }) viewModel.snoozeAxonProposal(proposalId, minutes)
                            else viewModel.snoozeAgentProposal(proposalId, minutes)
                        },
                        onFeedbackProposal = { proposalId, label ->
                            if (viewModel.axonProposals.any { it.id == proposalId }) viewModel.feedbackAxonProposal(proposalId, label)
                            else viewModel.sendProposalFeedback(proposalId, label)
                        },
                        proposalFeedbackPending = viewModel.proposalFeedbackPending,
                        proposalFeedbackRecorded = viewModel.proposalFeedbackRecorded,
                        onUndoProposal = viewModel::undoAgentProposal,
                        onTypewriterComplete = { viewModel.markMessageAsRead(it) },
                        trackedResponsibilities = viewModel.agentResponsibilities,
                        onPauseResponsibility = { viewModel.transitionResponsibility(it, "pause") },
                        onResumeResponsibility = { viewModel.transitionResponsibility(it, "resume") },
                        onCancelResponsibility = { viewModel.transitionResponsibility(it, "cancel") },
                        responsibilityActionPending = viewModel.responsibilityPendingId != null,
                        mcpActionsEnabled = viewModel.agentMcpActionsEnabled,
                        cloudAgentEnabled = viewModel.cloudAgentEnabled,
                        taskRemindersEnabled = viewModel.taskRemindersEnabled,
                        calendarPreparationEnabled = viewModel.calendarPreparationEnabled,
                        onEntrustMessage = { viewModel.suggestAndCreateResponsibility((it.text as String?) ?: "") },
                        preparedCalendarEvents = viewModel.preparedCalendarEvents,
                        onPrepareCalendarEvent = { id, summary, start, end, rescheduleId ->
                            viewModel.prepareCalendarEvent(id, summary, start, end, rescheduleEventId = rescheduleId)
                        },
                        onConfirmCalendarEvent = viewModel::confirmCalendarEvent,
                        workspaceDrafts = viewModel.workspaceDrafts,
                        draftPendingId = viewModel.draftPendingId,
                        onConfirmDraft = viewModel::confirmWorkspaceDraft,
                        onEditDraft = viewModel::updateWorkspaceDraft,
                        onDiscardDraft = viewModel::discardWorkspaceDraft,
                        onPushDraft = viewModel::pushGmailDraft,
                        onSendDraft = viewModel::sendGmailDraft,
                        onRetryPending = viewModel::flushPendingMessages,
                        onContinueMessage = viewModel::continueInterruptedResponse,
                        identity = viewModel.identity,
                        avatarBytes = viewModel.identity.avatar_artifact_id
                            ?.let { viewModel.avatarBytesById[it] },
                        avatarBytesById = viewModel.avatarBytesById,
                        onLoadAvatarOption = viewModel::loadAvatarBytes,
                        onChooseAvatarOption = { _, artifactId ->
                            // Un tap sur une miniature = activation immédiate
                            // (même geste que l'onglet Identité) : le tour suivant
                            // ne connaîtrait pas l'identifiant, les résultats
                            // d'outils n'étant pas persistés dans l'historique
                            // (recette 15/12 : le modèle redemandait la référence).
                            viewModel.updateIdentity(
                                viewModel.identity.copy(avatar_artifact_id = artifactId)
                            )
                        },
                        onMuteProposalType = { scope ->
                            viewModel.applyFeedbackRule(scope, "mute")
                        },
                        targetProposalId = viewModel.pendingChatProposalFocusId,
                        onTargetProposalShown = viewModel::clearFocusedChatProposal,
                        targetProactiveId = viewModel.pendingChatProactiveFocusId,
                        onTargetProactiveShown = viewModel::markProactiveMessageShown,
                        topContentPadding = clearance
                    )
                }
                }
            }

            viewModel.lastUndoableAction?.let { undoAction ->
                AxonysUndoBar(
                    actionTitle = undoAction.title,
                    onUndo = viewModel::executeUndo
                )
            }

            // Compté sur la liste affichée (E1) : le saut et le compteur ne
            // peuvent plus désigner une carte expirée masquée du fil.
            val awaitingProposals = viewModel.chatVisibleMessages.count {
                it.agentProposalStatus == "awaiting_confirmation"
            }
            if (awaitingProposals > 0) {
                Surface(
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp)
                        .clickable {
                            val first = viewModel.chatVisibleMessages.indexOfFirst {
                                it.agentProposalId != null && it.agentProposalStatus == "awaiting_confirmation"
                            }
                            if (first >= 0) {
                                scope.launch { listState.animateScrollToItem((first + 1).coerceAtLeast(0)) }
                            }
                        },
                    shape = RoundedCornerShape(10.dp),
                    color = threadColor.copy(alpha = 0.14f),
                    border = androidx.compose.foundation.BorderStroke(1.dp, threadColor.copy(alpha = 0.35f))
                ) {
                    Text(
                        text = "$awaitingProposals à décider · toucher pour voir",
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 7.dp),
                        style = MaterialTheme.typography.labelMedium,
                        color = threadColor
                    )
                }
            }

            selectedDocument?.let { document ->
                Surface(
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp),
                    shape = RoundedCornerShape(12.dp),
                    color = MaterialTheme.colorScheme.surfaceContainerLow,
                    border = androidx.compose.foundation.BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier.padding(start = 12.dp)
                    ) {
                        Icon(
                            Icons.Filled.Description,
                            contentDescription = null,
                            tint = threadColor,
                            modifier = Modifier.size(24.dp)
                        )
                        Spacer(Modifier.width(8.dp))
                        Column(modifier = Modifier.weight(1f)) {
                            Text(document.name, style = MaterialTheme.typography.bodyMedium, maxLines = 1)
                            Text(
                                "${document.mime} · ${(document.sizeBytes / 1024).coerceAtLeast(1)} Ko",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        IconButton(
                            onClick = { selectedDocument = null },
                            modifier = Modifier.size(48.dp)
                        ) {
                            Icon(Icons.Filled.Close, contentDescription = "Retirer le document")
                        }
                    }
                }
            }

            AxonysInputCapsule(
                input = input, onInputChange = { input = it },
                selectedImageUri = selectedImageUri, onRemoveImage = { selectedImageUri = null },
                isLoading = viewModel.isLoading, threadColor = threadColor, currentThreadId = viewModel.currentThreadId,
                onPickImage = { onPickImage { uri -> selectedImageUri = uri } },
                onTakePhoto = { onTakePhoto { uri -> selectedImageUri = uri } },
                onAttachDocument = onPickDocument,
                onStop = viewModel::cancelGeneration,
                onMicClick = {
                    // Phase 7 : tap pendant la dictée = couper ; pendant la
                    // lecture = l'interrompre et dicter (barge-in).
                    if (isListening) {
                        voiceAssistant.stopListening()
                    } else if (ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED) {
                        voiceAssistant.startListening()
                    } else {
                        micPermissionLauncher.launch(Manifest.permission.RECORD_AUDIO)
                    }
                },
                isListening = isListening,
                isSpeaking = isSpeaking,
                isAutoReadEnabled = viewModel.isAutoReadEnabled, onAutoReadToggle = { viewModel.updateAutoReadEnabled(it) },
                hasDocument = selectedDocument != null,
                onSend = {
                    // Photo seule = envoi valide (17/12 : avant, un envoi
                    // sans texte était silencieusement ignoré et la photo
                    // n'arrivait jamais) : consigne par défaut explicite.
                    val hasAttachment = selectedImageUri != null || selectedDocument != null
                    if ((input.isNotBlank() || hasAttachment) && !viewModel.isLoading) {
                        val text = input.ifBlank {
                            when {
                                selectedDocument?.mime?.startsWith("image/") == true ||
                                    selectedImageUri != null -> "Décris cette photo."
                                selectedDocument != null -> "Lis ce document joint."
                                else -> input
                            }
                        }
                        userSendTrigger = System.currentTimeMillis()
                        viewModel.sendMessage(text, selectedImageUri, importedDocument = selectedDocument) { fullText ->
                            if (viewModel.isAutoReadEnabled) voiceAssistant.speak(fullText)
                        }
                        input = ""
                        selectedImageUri = null
                        selectedDocument = null
                    }
                }
            )
        }

        // Bouton « descendre » : visible dès qu'on n'est pas en bas, geste
        // explicite au-dessus de la saisie. Infaillible par construction.
        if (showJumpToBottom) {
            FloatingActionButton(
                onClick = {
                    scope.launch {
                        runCatching {
                            listState.scrollToItem(
                                maxOf(0, listState.layoutInfo.totalItemsCount - 1)
                            )
                        }
                    }
                },
                modifier = Modifier.align(Alignment.BottomEnd).padding(end = 16.dp, bottom = 96.dp),
                containerColor = threadColor,
                contentColor = Color.White
            ) {
                Icon(
                    imageVector = Icons.Filled.KeyboardArrowDown,
                    contentDescription = "Aller en bas"
                )
            }
        }
    }
    AxonProposalConfirmDialog(viewModel)
}

/** Tiroir global (toutes les pages) : destinations, état agent, compte. */
@Composable
fun AxonysDrawerPanel(
    viewModel: MainViewModel,
    threadColor: Color,
    onNavigateToPage: (Int) -> Unit,
    onClose: () -> Unit,
    currentPage: Int = 1
) {
    AnimatedVisibility(visible = viewModel.showSidebar, enter = fadeIn(), exit = fadeOut()) {
        Box(modifier = Modifier.fillMaxSize().background(Color.Black.copy(alpha = 0.6f)).clickable { onClose() })
    }

    AnimatedVisibility(visible = viewModel.showSidebar, enter = slideInHorizontally() + fadeIn(), exit = slideOutHorizontally() + fadeOut()) {
            val awaitingProposals = viewModel.agentProposals.count { it.status == "awaiting_confirmation" }
            Surface(
                modifier = Modifier.width(280.dp).fillMaxHeight(),
                color = MaterialTheme.colorScheme.surface,
                border = androidx.compose.foundation.BorderStroke(1.dp, MaterialTheme.colorScheme.outline)
            ) {
                Column(modifier = Modifier.fillMaxSize().padding(14.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth().padding(bottom = 12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Surface(
                                modifier = Modifier.size(8.dp),
                                shape = RoundedCornerShape(4.dp),
                                color = Color(0xFF10B981)
                            ) {}
                            Text(
                                "AXONYS",
                                style = MaterialTheme.typography.titleMedium.copy(
                                    fontFamily = androidx.compose.ui.text.font.FontFamily.Monospace,
                                    fontWeight = FontWeight.Bold,
                                    letterSpacing = 1.sp
                                ),
                                color = MaterialTheme.colorScheme.onSurface
                            )
                        }
                        com.axonys.ai.ui.components.AxonysMenuButton(
                            onClick = onClose,
                            open = false
                        )
                    }
                    AxonysDivider(modifier = Modifier.padding(bottom = 10.dp))
                        // Destinations : remplacent la barre de navigation basse.
                        // Libellés alignés sur la barre basse ; sélection réelle
                        // (audit UI v14 : fini la sélection codée en dur) ;
                        // badges d'action seulement (les compteurs d'état — suivis
                        // actifs, propositions — vivent sur Décisions/Suivis).
                        SidebarDestinationRow(
                            icon = com.axonys.ai.ui.components.AxonysIconOverview,
                            label = "Aujourd’hui",
                            selected = currentPage == 0,
                            badgeCount = 0,
                            accent = threadColor,
                            onClick = { onNavigateToPage(0); onClose() }
                        )
                        SidebarDestinationRow(
                            icon = com.axonys.ai.ui.components.AxonysIconSpark,
                            label = viewModel.identity.displayName,
                            selected = currentPage == 1,
                            badgeCount = 0,
                            accent = threadColor,
                            onClick = { onNavigateToPage(1); onClose() }
                        )
                        SidebarDestinationRow(
                            icon = com.axonys.ai.ui.components.AxonysIconFocus,
                            label = "Priorités",
                            selected = currentPage == 2,
                            badgeCount = 0,
                            accent = threadColor,
                            onClick = { onNavigateToPage(2); onClose() }
                        )
                        SidebarDestinationRow(
                            icon = com.axonys.ai.ui.components.AxonysIconTune,
                            label = "Réglages",
                            selected = currentPage == 4,
                            badgeCount = 0,
                            accent = threadColor,
                            // Réglages = page directe (17/12), distincte du
                            // centre de contrôle ouvert par l'avatar.
                            onClick = { onNavigateToPage(4); onClose() }
                        )
                        SidebarDestinationRow(
                            icon = Icons.Filled.Settings,
                            label = "Centre de contrôle",
                            selected = false,
                            badgeCount = 0,
                            accent = threadColor,
                            onClick = { viewModel.openOverlay(AxonysOverlay.AGENT); onClose() }
                        )
                        SidebarDestinationRow(
                            icon = Icons.Filled.Search,
                            label = "Suivis",
                            selected = false,
                            badgeCount = 0,
                            accent = threadColor,
                            onClick = { viewModel.openOverlay(AxonysOverlay.SUIVIS); onClose() }
                        )
                        SidebarDestinationRow(
                            icon = Icons.Filled.Assessment,
                            label = "Connecteurs",
                            selected = false,
                            badgeCount = 0,
                            accent = threadColor,
                            onClick = { viewModel.openOverlay(AxonysOverlay.CONNECTEURS); onClose() }
                        )
                        SidebarDestinationRow(
                            icon = Icons.Filled.LightbulbCircle,
                            label = "Idées / Rêves",
                            selected = false,
                            badgeCount = viewModel.dreamHypotheses?.hypotheses?.count { it.status == "proposed" } ?: 0,
                            accent = threadColor,
                            onClick = { viewModel.openOverlay(AxonysOverlay.IDEES); onClose() }
                        )
                        Spacer(modifier = Modifier.height(12.dp))
                        // Section repliable : l'Agent dort replié avec ses compteurs.
                        val activeResponsibilities = viewModel.agentResponsibilities.count {
                            it.status == "active" || it.status == "waiting_for_user" || it.status == "planning"
                        }
                        val activeSkills = viewModel.userSkills.count { it.status == "active" }
                        var agentExpanded by remember { mutableStateOf(false) }
                        SidebarSectionHeader(
                            label = "Agent",
                            badgeText = if (activeResponsibilities + activeSkills == 0) null
                            else "${activeResponsibilities + activeSkills}",
                            expanded = agentExpanded,
                            onToggle = { agentExpanded = !agentExpanded }
                        )
                        if (agentExpanded) {
                            SidebarAgentRow(
                                label = "Décisions",
                                countText = if (awaitingProposals == 0) "historique" else "$awaitingProposals à décider",
                                accent = threadColor,
                                onClick = { viewModel.openDecisionsPage(); onClose() }
                            )
                            SidebarAgentRow(
                                label = "Responsabilités suivies",
                                countText = if (activeResponsibilities == 0) "aucune" else "$activeResponsibilities en cours",
                                accent = threadColor,
                                onClick = { viewModel.openOverlay(AxonysOverlay.AGENT); onClose() }
                            )
                            SidebarAgentRow(
                                label = "Routines actives",
                                countText = if (activeSkills == 0) "aucune" else "$activeSkills actives",
                                accent = threadColor,
                                onClick = {
                                    viewModel.openOverlay(AxonysOverlay.SUIVIS, segment = 2)
                                    onClose()
                                }
                            )
                        }
                        // Fil unique : canaux manuels supprimés (ni liste, ni
                        // création, ni renommage, ni suppression depuis le tiroir).
                        // Compte actif : l'identité des conversations et historiques.
                        val account = viewModel.googleAccount
                        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(vertical = AxonysSpacing.xs)) {
                            Icon(
                                imageVector = Icons.Filled.Person,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.size(18.dp)
                            )
                            Spacer(modifier = Modifier.width(AxonysSpacing.sm))
                            AxonysCaption(text = account?.email ?: "Compte local")
                        }
                    }
                }
            }

}
