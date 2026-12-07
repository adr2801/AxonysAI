package com.axonys.ai

import android.graphics.Color as AndroidColor
import android.net.Uri
import android.util.Log
import androidx.compose.animation.*
import androidx.compose.animation.core.*
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.*
import androidx.compose.ui.platform.LocalContext
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.Assessment

import androidx.compose.material.icons.automirrored.filled.Chat
import androidx.compose.material.icons.filled.Close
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
        modifier = Modifier.fillMaxWidth().padding(vertical = 1.dp)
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

@OptIn(
    ExperimentalMaterial3Api::class,
    ExperimentalFoundationApi::class
)
@Composable
fun AxonysScreen(
    viewModel: MainViewModel = viewModel(),
    onPickImage: ((Uri) -> Unit) -> Unit,
    modifier: Modifier = Modifier,
    // Navigation globale : la sidebar pilote le pager parent (plus de barre basse).
    onNavigateToPage: (Int) -> Unit = {}
) {
    var input by remember { mutableStateOf("") }
    var selectedImageUri by remember { mutableStateOf<Uri?>(null) }
    
    val context = LocalContext.current
    val listState = rememberLazyListState()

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
        if (viewModel.pendingChatProposalFocusId != null) {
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

    // Fond figé (ex-dérive 40 s) : même halo, zéro recomposition par frame.
    val backgroundOffset = 400f

    Box(modifier = modifier.fillMaxSize().background(MaterialTheme.colorScheme.background)) {
        Column(modifier = Modifier.fillMaxSize()) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(MaterialTheme.colorScheme.surface)
                    .statusBarsPadding()
                    // Bandeau compact : le bouton 40dp donne déjà la hauteur
                    // tactile, pas besoin de 10dp de marge en plus.
                    .padding(horizontal = 16.dp, vertical = 4.dp)
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    AxonysMenuButton(
                        onClick = { viewModel.showSidebar = !viewModel.showSidebar },
                        open = !viewModel.showSidebar
                    )
                    Spacer(modifier = Modifier.width(AxonysSpacing.md))
                    Column(modifier = Modifier.weight(1f)) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Box(
                                modifier = Modifier.size(10.dp)
                                    .background(
                                        threadColor,
                                        androidx.compose.foundation.shape.CircleShape
                                    )
                            )
                            Spacer(modifier = Modifier.width(AxonysSpacing.sm))
                            Text(
                                viewModel.displayThreadName(viewModel.currentThreadId),
                                style = MaterialTheme.typography.titleMedium,
                                fontWeight = FontWeight.SemiBold,
                                color = MaterialTheme.colorScheme.onSurface,
                                maxLines = 1,
                                overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis,
                                modifier = Modifier.weight(1f)
                            )
                        }
                        Text(
                            if (viewModel.currentThreadId == "main") "SESSION PRINCIPALE" else "CANAL SPÉCIALISÉ",
                            style = MaterialTheme.typography.labelSmall.copy(
                                fontFamily = androidx.compose.ui.text.font.FontFamily.Monospace,
                                letterSpacing = 0.5.sp
                            ),
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1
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
                }
            }
            AxonysDivider()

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
                        TextButton(onClick = { onNavigateToPage(3) }) { Text("Réglages") }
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

            Box(modifier = Modifier.weight(1f)) {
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
                        if (axonProposal != null) viewModel.openAxonConfirmForm(axonProposal)
                        else viewModel.confirmTaskBreakdownProposal(proposalId)
                    },
                    onDismissProposal = { proposalId ->
                        if (viewModel.axonProposals.any { it.id == proposalId }) viewModel.dismissAxonProposal(proposalId)
                        else viewModel.dismissAgentProposal(proposalId)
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
                    onDiscardDraft = viewModel::discardWorkspaceDraft,
                    onPushDraft = viewModel::pushGmailDraft,
                    onSendDraft = viewModel::sendGmailDraft,
                    onRetryPending = viewModel::flushPendingMessages,
                    targetProposalId = viewModel.pendingChatProposalFocusId,
                    onTargetProposalShown = viewModel::clearFocusedChatProposal
                )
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

            AxonysInputCapsule(
                input = input, onInputChange = { input = it },
                selectedImageUri = selectedImageUri, onRemoveImage = { selectedImageUri = null },
                isLoading = viewModel.isLoading, threadColor = threadColor, currentThreadId = viewModel.currentThreadId,
                onPickImage = { onPickImage { uri -> selectedImageUri = uri } },
                onMicClick = { voiceAssistant.startListening() },
                isAutoReadEnabled = viewModel.isAutoReadEnabled, onAutoReadToggle = { viewModel.updateAutoReadEnabled(it) },
                onSend = {
                    if (input.isNotBlank() && !viewModel.isLoading) {
                        userSendTrigger = System.currentTimeMillis()
                        viewModel.sendMessage(input, selectedImageUri) { fullText ->
                            if (viewModel.isAutoReadEnabled) voiceAssistant.speak(fullText)
                        }
                        input = ""
                        selectedImageUri = null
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
    onClose: () -> Unit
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
                        SidebarDestinationRow(
                            icon = Icons.Filled.Assessment,
                            label = "Vue d’ensemble",
                            selected = false,
                            badgeCount = 0,
                            accent = threadColor,
                            onClick = { onNavigateToPage(0); onClose() }
                        )
                        SidebarDestinationRow(
                            icon = Icons.AutoMirrored.Filled.Chat,
                            label = "Axonys",
                            selected = true,
                            badgeCount = awaitingProposals,
                            accent = threadColor,
                            onClick = { onNavigateToPage(1); onClose() }
                        )
                        SidebarDestinationRow(
                            icon = Icons.Filled.CheckCircle,
                            label = "Priorités",
                            selected = false,
                            badgeCount = 0,
                            accent = threadColor,
                            onClick = { onNavigateToPage(2); onClose() }
                        )
                        SidebarDestinationRow(
                            icon = Icons.Filled.Settings,
                            label = "Réglages",
                            selected = false,
                            badgeCount = 0,
                            accent = threadColor,
                            onClick = { onNavigateToPage(3); onClose() }
                        )
                        SidebarDestinationRow(
                            icon = Icons.Filled.Search,
                            label = "Suivis",
                            selected = false,
                            badgeCount = viewModel.webWatches.count { it.status == "active" } +
                                viewModel.monitors.count { it.status == "active" },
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
                            label = "Idées",
                            selected = false,
                            badgeCount = viewModel.dreamHypotheses?.hypotheses?.count { it.status == "proposed" } ?: 0,
                            accent = threadColor,
                            onClick = { onNavigateToPage(4); onClose() }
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
                                onClick = { viewModel.openOverlay(AxonysOverlay.DECISIONS); onClose() }
                            )
                            SidebarAgentRow(
                                label = "Responsabilités suivies",
                                countText = if (activeResponsibilities == 0) "aucune" else "$activeResponsibilities en cours",
                                accent = threadColor,
                                onClick = { onNavigateToPage(3); onClose() }
                            )
                            SidebarAgentRow(
                                label = "Routines actives",
                                countText = if (activeSkills == 0) "aucune" else "$activeSkills actives",
                                accent = threadColor,
                                onClick = { onNavigateToPage(3); onClose() }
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
