package com.axonys.ai.ui.components

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.net.Uri
import android.os.Build
import androidx.compose.animation.*
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.*
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.blur
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.compositeOver
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.sp
import coil.compose.AsyncImage
import coil.request.ImageRequest
import com.axonys.ai.AgentResponsibility
import com.axonys.ai.AxonysChatMessage
import com.axonys.ai.IdentityProfileItem
import com.axonys.ai.PrepareCalendarEventResponse
import com.axonys.ai.WorkspaceDraftItem
import com.axonys.ai.formatRelativeTimestamp
import com.axonys.ai.formatMessageTimestamp
import com.axonys.ai.incompleteResponseLabel
import com.axonys.ai.TaskDeadlineCodec
import com.axonys.ai.calendarConfirmBlockedReason
import com.axonys.ai.chatMessageListItemIndex
import com.axonys.ai.proactiveMessageIndex
import com.axonys.ai.proactiveSourceLabel
import com.axonys.ai.proposalBilanText
import com.axonys.ai.proposalDisplayTitle
import com.axonys.ai.terminalPlanLinesFromArgs
import com.axonys.ai.proposalList
import com.axonys.ai.proposalText
import com.axonys.ai.proposalReceiptText
import com.axonys.ai.proposalSpokenText
import com.axonys.ai.responsibilityStatusLabel
import com.axonys.ai.taskConfirmBlockedReason

// Phase 4 Identité : état vide Discussion avec orbe + phrase + chips
import com.axonys.ai.ui.components.ChatEmptyState

private fun copyTextToClipboard(context: Context, text: String) {
    val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager ?: return
    clipboard.setPrimaryClip(ClipData.newPlainText("Axonys", text))
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
fun AxonysMessageList(
    messages: List<AxonysChatMessage>,
    listState: LazyListState,
    threadColor: Color,
    isLoading: Boolean,
    isModelLoading: Boolean,
    isModelLaunching: Boolean,
    isOptimizing: Boolean,
    isToolRunning: Boolean,
    isListening: Boolean,
    isSpeaking: Boolean,
    runningToolName: String?,
    sentimentColor: Color,
    onDeleteMessage: (AxonysChatMessage) -> Unit,
    onEditMessage: (AxonysChatMessage) -> Unit = {},
    deletedMessageForUndo: AxonysChatMessage? = null,
    onUndoDeletedMessage: () -> Unit = {},
    onPrepareProposal: (String) -> Unit,
    onRegenerateProposal: (String) -> Unit = {},
    onConfirmProposal: (String) -> Unit,
    onDismissProposal: (String) -> Unit,
    onAlreadyDoneProposal: (String) -> Unit = {},
    onEditProposal: (String) -> Unit = {},
    onSnoozeProposal: (String, Int) -> Unit,
    onFeedbackProposal: (String, String) -> Unit,
    proposalFeedbackPending: String?,
    proposalFeedbackRecorded: Set<String>,
    onUndoProposal: (String) -> Unit = {},
    onTypewriterComplete: (AxonysChatMessage) -> Unit,
    // Appui long « Confier à Axonys » (messages utilisateur) + palier 1 agenda.
    onEntrustMessage: (AxonysChatMessage) -> Unit = {},
    // États pour expliquer un bouton confirmer indisponible (jamais muet).
    mcpActionsEnabled: Boolean = false,
    cloudAgentEnabled: Boolean = false,
    taskRemindersEnabled: Boolean = false,
    calendarPreparationEnabled: Boolean = false,
    // Fusion agent/chat (2e tranche) : responsabilités suivies affichées dans
    // le fil, gestion lourde (annuler, détails) restant dans les réglages.
    trackedResponsibilities: List<AgentResponsibility> = emptyList(),
    onPauseResponsibility: (String) -> Unit = {},
    onResumeResponsibility: (String) -> Unit = {},
    onCancelResponsibility: (String) -> Unit = {},
    responsibilityActionPending: Boolean = false,
    preparedCalendarEvents: Map<String, PrepareCalendarEventResponse> = emptyMap(),
    onPrepareCalendarEvent: (String, String, String, String, String?) -> Unit = { _, _, _, _, _ -> },
    onConfirmCalendarEvent: (String) -> Unit = {},
    // F4c — brouillons Gmail ancrés sous leur proposition (source_id) dans le
    // fil ; orphelins regroupés en fin de liste. Callbacks ViewModel directs.
    workspaceDrafts: List<WorkspaceDraftItem> = emptyList(),
    draftPendingId: String? = null,
    onConfirmDraft: (String) -> Unit = {},
    onEditDraft: (String, String, String, String?) -> Unit = { _, _, _, _ -> },
    onDiscardDraft: (String) -> Unit = {},
    onPushDraft: (String) -> Unit = {},
    onSendDraft: (String) -> Unit = {},
    // File d'envoi visible : tap sur un message en attente = réessayer.
    onRetryPending: () -> Unit = {},
    onContinueMessage: (AxonysChatMessage) -> Unit = {},
    // Phase 1 : avatar de l'assistant à côté du premier message de chaque
    // bloc (null = aucune avatar, aperçus/tests inchangés).
    identity: IdentityProfileItem? = null,
    avatarBytes: ByteArray? = null,
    // Grille des options d'avatar générées (Phase 1) : octets par artefact
    // et callbacks de chargement/choix (défauts neutres pour les aperçus).
    avatarBytesById: Map<String, ByteArray> = emptyMap(),
    onLoadAvatarOption: (String) -> Unit = {},
    onChooseAvatarOption: (Int, String) -> Unit = { _, _ -> },
    // Phase 4 : rendre muet un type de proposition depuis sa carte.
    onMuteProposalType: (String) -> Unit = {},
    targetProposalId: String? = null,
    onTargetProposalShown: (String) -> Unit = {},
    targetProactiveId: String? = null,
    onTargetProactiveShown: (String) -> Unit = {},
    // Dégagement initial sous la barre givrée du chat (0 par défaut :
    // aperçus inchangés) — la liste défile dessous en transparence.
    topContentPadding: Dp = 0.dp
) {
    var showActionsFor by remember { mutableStateOf<AxonysChatMessage?>(null) }
    // Dialogue de saisie de l'événement relu (palier 1) : date + heures système.
    var eventFormFor by remember { mutableStateOf<String?>(null) }
    // Brouillons ancrés : un seul état d'expansion (rotation = replié, comme
    // les cartes propositions de la boîte avant elles).
    var expandedDraftIds by remember { mutableStateOf(setOf<String>()) }
    // E1 : par défaut tout est compact (bulle parlée + barre de décision,
    // ou reçu d'une ligne) ; la carte complète n'apparaît qu'en détail.
    var expandedProposalIds by remember { mutableStateOf(setOf<String>()) }
    var highlightedTargetProposalId by remember { mutableStateOf<String?>(null) }
    var highlightedTargetProactiveId by remember { mutableStateOf<String?>(null) }
    var eventFormSummary by remember { mutableStateOf("") }
    var eventFormReschedule by remember { mutableStateOf<String?>(null) }
    var eventFormStart by remember { mutableStateOf<String?>(null) }
    var eventFormEnd by remember { mutableStateOf<String?>(null) }
    val clipboardContext = LocalContext.current

    LaunchedEffect(targetProposalId, messages, deletedMessageForUndo, isLoading) {
        val targetId = targetProposalId ?: return@LaunchedEffect
        val messageIndex = messages.indexOfFirst { it.agentProposalId == targetId }
        val itemIndex = chatMessageListItemIndex(
            messageIndex = messageIndex,
            messageCount = messages.size,
            hasUndoCard = deletedMessageForUndo != null,
            isLoading = isLoading
        ) ?: return@LaunchedEffect
        repeat(30) {
            if (listState.layoutInfo.totalItemsCount > itemIndex) {
                highlightedTargetProposalId = targetId
                val scrolled = runCatching { listState.animateScrollToItem(itemIndex) }.isSuccess
                if (scrolled) {
                    kotlinx.coroutines.delay(1800)
                    if (highlightedTargetProposalId == targetId) highlightedTargetProposalId = null
                    onTargetProposalShown(targetId)
                }
                return@LaunchedEffect
            }
            kotlinx.coroutines.delay(50)
        }
    }
    LaunchedEffect(targetProactiveId, messages, deletedMessageForUndo, isLoading) {
        val targetId = targetProactiveId ?: return@LaunchedEffect
        val messageIndex = proactiveMessageIndex(messages, targetId) ?: return@LaunchedEffect
        val itemIndex = chatMessageListItemIndex(
            messageIndex = messageIndex,
            messageCount = messages.size,
            hasUndoCard = deletedMessageForUndo != null,
            isLoading = isLoading
        ) ?: return@LaunchedEffect
        repeat(30) {
            if (listState.layoutInfo.totalItemsCount > itemIndex) {
                highlightedTargetProactiveId = targetId
                val scrolled = runCatching { listState.animateScrollToItem(itemIndex) }.isSuccess
                if (scrolled) {
                    kotlinx.coroutines.delay(1800)
                    if (highlightedTargetProactiveId == targetId) {
                        highlightedTargetProactiveId = null
                    }
                    onTargetProactiveShown(targetId)
                }
                return@LaunchedEffect
            }
            kotlinx.coroutines.delay(50)
        }
    }

    Box(Modifier.fillMaxSize()) {
      LazyColumn(
        state = listState,
        modifier = Modifier.fillMaxSize().padding(horizontal = 16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
        contentPadding = PaddingValues(top = topContentPadding, bottom = 24.dp)
      ) {
        item { Spacer(modifier = Modifier.height(8.dp)) }
        deletedMessageForUndo?.let { deleted ->
            item(key = "deleted-message-undo") {
                DeletedMessageUndoCard(message = deleted, onUndo = onUndoDeletedMessage)
            }
        }
        // État vide Discussion : orbe 56dp + phrase + 3-4 chips (Phase 4 Identité)
        if (messages.isEmpty() && !isLoading) {
            item(key = "empty-state") {
                ChatEmptyState(
                    threadColor = threadColor,
                    identity = identity,
                    avatarBytes = identity?.let {
                        avatarArtifactForPresence(it, AvatarPresenceState.IDLE)
                            ?.let { artifactId -> avatarBytesById[artifactId] } ?: avatarBytes
                    },
                    onSuggestionClick = { suggestion ->
                        onEntrustMessage(AxonysChatMessage(text = suggestion, isUser = true))
                    }
                )
            }
        } else {
            // Liste courte : contenu ancré en bas, comme un vrai chat —
            // fini l'océan de vide entre le dernier message et la saisie.
            // (Le filtrage des décisions traitées est fait en amont, côté ViewModel,
            // pour rester cohérent avec l'auto-scroll.)
            if (messages.size <= 3 && !isLoading) {
                item { Spacer(modifier = Modifier.fillParentMaxHeight(0.55f)) }
            }
        }
        val visibleResponsibilities = trackedResponsibilities.filter {
            it.status != "cancelled" &&
                (it.status != "completed" || !it.verified_result.isNullOrBlank())
        }
        itemsIndexed(
            items = messages,
            // Les historiques locaux et distants peuvent temporairement
            // contenir le même message deux fois pendant une synchronisation.
            // Le serverId reste la base de la clé, mais l'index garantit que
            // Compose ne plante jamais sur une clé dupliquée.
            key = { index, msg ->
                val stableId = msg.serverId?.let { "server-$it" }
                    ?: msg.id?.takeIf { it.isNotBlank() }
                    ?: "legacy-${runCatching { msg.hashCode() }.getOrDefault(0)}"
                stableId
            }
        ) { index, msg ->
            val align = if (msg.isUser) Alignment.CenterEnd else Alignment.CenterStart
            val bubbleColor = if (msg.isUser) {
                MaterialTheme.colorScheme.surfaceVariant
            } else {
                MaterialTheme.colorScheme.surface
            }
            val textColor = MaterialTheme.colorScheme.onSurface

            Box(modifier = Modifier.fillMaxWidth(), contentAlignment = align) {
                // E1 — l'agent parle : en attente = bulle conversationnelle +
                // barre compacte. Les tranchées quittent le fil (filtre
                // proposalFeedVisible) ; le reçu ci-dessous n'est qu'un
                // garde-fou si une carte décidée arrive encore ici (course
                // décision/refresh). La carte complète (F4a) n'apparaît
                // qu'en détail, repliable.
                // Le brouillon Gmail reste ancré sous sa proposition (source_id).
                if (msg.isAgentProposal) {
                    val proposalId = msg.agentProposalId
                    val proposalExpanded =
                        proposalId != null && expandedProposalIds.contains(proposalId)
                    Column(
                        modifier = Modifier.fillMaxWidth(0.92f).then(
                            if (proposalId != null && proposalId == highlightedTargetProposalId) {
                                Modifier.border(
                                    2.dp,
                                    MaterialTheme.colorScheme.primary,
                                    RoundedCornerShape(AxonysSpacing.md)
                                ).padding(AxonysSpacing.xs)
                            } else Modifier
                        ),
                        verticalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        if (!proposalExpanded) {
                            if (msg.agentProposalStatus == "awaiting_confirmation") {
                                AgentProposalInline(
                                    message = msg,
                                    accent = threadColor,
                                    onPrepare = onPrepareProposal,
                                    onConfirm = onConfirmProposal,
                                    onConfirmCalendarEvent = onConfirmCalendarEvent,
                                    preparedCalendarEvent = proposalId?.let { preparedCalendarEvents[it] },
                                    onSnooze = onSnoozeProposal,
                                    onDismiss = onDismissProposal,
                                    onEventForm = { pid, initialSummary, rescheduleId, initialStart, initialEnd ->
                                        eventFormSummary = initialSummary
                                        eventFormReschedule = rescheduleId
                                        eventFormStart = initialStart
                                        eventFormEnd = initialEnd
                                        eventFormFor = pid
                                    },
                                    onToggleDetail = {
                                        if (proposalId != null) {
                                            expandedProposalIds = expandedProposalIds + proposalId
                                        }
                                    }
                                )
                            } else {
                                AgentProposalReceipt(
                                    message = msg,
                                    onClick = {
                                        if (proposalId != null) {
                                            expandedProposalIds = expandedProposalIds + proposalId
                                        }
                                    },
                                    onUndo = onUndoProposal
                                )
                            }
                        } else {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(
                                    text = if (msg.agentProposalStatus == "awaiting_confirmation") {
                                        "Proposition"
                                    } else {
                                        "Décision"
                                    },
                                    style = MaterialTheme.typography.labelMedium,
                                    color = threadColor
                                )
                                TextButton(
                                    onClick = {
                                        if (proposalId != null) {
                                            expandedProposalIds = expandedProposalIds - proposalId
                                        }
                                    },
                                    contentPadding = PaddingValues(horizontal = 8.dp)
                                ) { Text("Replier") }
                            }
                            AgentProposalChatCard(
                                message = msg,
                                accent = threadColor,
                                onPrepare = onPrepareProposal,
                                onRegenerate = onRegenerateProposal,
                                onConfirm = onConfirmProposal,
                                mcpActionsEnabled = mcpActionsEnabled,
                                cloudAgentEnabled = cloudAgentEnabled,
                                taskRemindersEnabled = taskRemindersEnabled,
                                calendarPreparationEnabled = calendarPreparationEnabled,
                                onDismiss = onDismissProposal,
                                onAlreadyDone = onAlreadyDoneProposal,
                                onEdit = onEditProposal,
                                onSnooze = onSnoozeProposal,
                                onFeedback = onFeedbackProposal,
                                feedbackPending = proposalFeedbackPending,
                                feedbackRecorded = proposalFeedbackRecorded,
                                onUndo = onUndoProposal,
                                preparedCalendarEvent = proposalId?.let { preparedCalendarEvents[it] },
                                onEventForm = { pid, initialSummary, rescheduleId, initialStart, initialEnd ->
                                    eventFormSummary = initialSummary
                                    eventFormReschedule = rescheduleId
                                    eventFormStart = initialStart
                                    eventFormEnd = initialEnd
                                    eventFormFor = pid
                                },
                                onConfirmCalendarEvent = onConfirmCalendarEvent,
                                onMuteProposalType = onMuteProposalType
                            )
                        }
                        if (proposalId != null) {
                            workspaceDrafts.filter { it.source_id == proposalId && it.status != "discarded" }.forEach { draft ->
                                DraftCard(
                                    draft = draft,
                                    expanded = expandedDraftIds.contains(draft.id),
                                    busy = draftPendingId == draft.id,
                                    onToggle = {
                                        expandedDraftIds = if (expandedDraftIds.contains(draft.id))
                                            expandedDraftIds - draft.id else expandedDraftIds + draft.id
                                    },
                                    onCopy = { copyTextToClipboard(clipboardContext, draft.body) },
                                    onConfirm = { onConfirmDraft(draft.id) },
                                    onEdit = { subject, body, recipient ->
                                        onEditDraft(draft.id, subject, body, recipient)
                                    },
                                    onDiscard = { onDiscardDraft(draft.id) },
                                    onPushGmail = { onPushDraft(draft.id) },
                                    onSendGmail = { onSendDraft(draft.id) }
                                )
                            }
                        }
                    }
                } else if (msg.isUser) {
                    // Bulle utilisateur compacte : fond mat sobre, bordure fine 1px
                    Box(
                        modifier = Modifier.widthIn(max = 340.dp)
                            .padding(vertical = 4.dp)
                            .background(
                                color = if (msg.pendingSend) bubbleColor.copy(alpha = 0.55f) else bubbleColor,
                                shape = RoundedCornerShape(12.dp)
                            )
                            .border(
                                width = 1.dp,
                                color = MaterialTheme.colorScheme.outline,
                                shape = RoundedCornerShape(12.dp)
                            )
                            .combinedClickable(
                                onLongClick = { showActionsFor = msg },
                                onClick = { if (msg.pendingSend) onRetryPending() }
                            )
                    ) {
                        Column {
                            FormattedMessage(
                                text = (msg.text as String?) ?: "",
                                isUser = true,
                                color = textColor,
                                imageResult = msg.imageResult,
                                fileResult = msg.fileResult,
                                innerPadding = PaddingValues(horizontal = 14.dp, vertical = 8.dp),
                                onLongPress = { showActionsFor = msg }
                            )
                            if (msg.pendingSend) {
                                AxonysPendingCaption(
                                    text = "En attente de connexion — toucher pour réessayer",
                                    modifier = Modifier.align(Alignment.End)
                                        .padding(end = 12.dp, bottom = 6.dp)
                                )
                            }
                            Row(
                                modifier = Modifier
                                    .align(Alignment.End)
                                    .padding(end = 6.dp, bottom = 4.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(4.dp)
                            ) {
                                formatRelativeTimestamp(msg.sentAt)?.let {
                                    Text(
                                        it,
                                        fontSize = 9.sp,
                                        color = textColor.copy(alpha = 0.55f)
                                    )
                                }
                                IconButton(
                                    onClick = {
                                        copyTextToClipboard(clipboardContext, msg.text)
                                    },
                                    modifier = Modifier.size(22.dp)
                                ) {
                                    Icon(
                                        imageVector = Icons.Filled.ContentCopy,
                                        contentDescription = "Copier",
                                        tint = textColor.copy(alpha = 0.6f),
                                        modifier = Modifier.size(13.dp)
                                    )
                                }
                            }
                        }
                    }

                } else {
                    // Réponse IA pleine largeur, sans bulle : texte seul sur fond
                    // d'écran (style ChatGPT/Gemini), marges resserrées, bouton
                    // copier explicite (le markdown brut est copié, pas le rendu).
                    // Phase 1 : l'avatar de l'assistant ouvre le premier
                    // message de chaque bloc (après un message utilisateur,
                    // une proposition ou en tête de fil).
                    val previousMessage = messages.getOrNull(index - 1)
                    val showAssistantAvatar = identity != null && !msg.isThinking &&
                        (previousMessage == null || previousMessage.isUser ||
                            previousMessage.isAgentProposal)
                    Row(
                        modifier = Modifier.fillMaxWidth().padding(vertical = 2.dp).then(
                            if (msg.proactiveId != null &&
                                msg.proactiveId == highlightedTargetProactiveId) {
                                Modifier.border(
                                    2.dp,
                                    MaterialTheme.colorScheme.primary,
                                    RoundedCornerShape(AxonysSpacing.md)
                                ).padding(AxonysSpacing.xs)
                            } else Modifier
                        )
                    ) {
                        if (showAssistantAvatar) {
                            AxonysAvatar(
                                identity = identity,
                                presence = AvatarPresenceState.IDLE,
                                size = 28.dp,
                                bitmapBytes = avatarBytes
                            )
                            Spacer(modifier = Modifier.width(8.dp))
                        }
                    Column(modifier = Modifier.weight(1f)) {
                        Box(
                            modifier = Modifier.fillMaxWidth()
                                .combinedClickable(onLongClick = { showActionsFor = msg }, onClick = {})
                        ) {
                            FormattedMessage(
                                text = (msg.text as String?) ?: "",
                                isUser = false,
                                color = textColor,
                                imageResult = msg.imageResult,
                                fileResult = msg.fileResult,
                                innerPadding = PaddingValues(horizontal = 4.dp, vertical = 2.dp),
                                onLongPress = { showActionsFor = msg }
                            )
                        }
                        proactiveSourceLabel(msg.proactiveSource)?.let { source ->
                            val signalTime = formatMessageTimestamp(msg.proactiveSignalAt)
                            Text(
                                text = if (signalTime == null) source else "$source · $signalTime",
                                modifier = Modifier.padding(start = 4.dp, top = 3.dp),
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                            msg.proactiveReason?.trim()?.takeIf { it.isNotEmpty() }?.let { reason ->
                                Text(
                                    text = reason,
                                    modifier = Modifier.padding(start = 4.dp, top = 2.dp),
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }
                        // Phase 1 : options d'avatar générées en grille dans
                        // le fil (un tap choisit, confirmation ensuite).
                        msg.avatarOptions?.takeIf { it.isNotBlank() }?.let { optionsJson ->
                            AvatarOptionsCard(
                                avatarOptionsJson = optionsJson,
                                bytesById = avatarBytesById,
                                onLoadOption = onLoadAvatarOption,
                                onChoose = onChooseAvatarOption
                            )
                        }
                        if (!msg.isThinking) {
                            CopyMessageButton(
                                text = (msg.text as String?) ?: "",
                                sentAt = msg.sentAt
                            )
                        }
                        msg.incompleteResponseLabel()?.let { statusLabel ->
                            Row(
                                modifier = Modifier.fillMaxWidth().padding(start = 4.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(
                                    text = statusLabel,
                                    modifier = Modifier.weight(1f),
                                    style = MaterialTheme.typography.labelMedium,
                                    color = MaterialTheme.colorScheme.error
                                )
                                TextButton(
                                    onClick = { onContinueMessage(msg) },
                                    modifier = Modifier.heightIn(min = 48.dp),
                                    enabled = (msg.text as String?).orEmpty().isNotBlank()
                                ) {
                                    Text("Continuer")
                                }
                            }
                        }
                    }
                    }
                }
                }
        }

        // Fusion agent/chat : responsabilités actives et résultats terminés
        // restent visibles dans le fil. L’annulation reste dans les réglages.
        if (visibleResponsibilities.isNotEmpty()) {
            item {
                ResponsibilityTrackerCard(
                    responsibilities = visibleResponsibilities,
                    accent = threadColor,
                    onPause = onPauseResponsibility,
                    onResume = onResumeResponsibility,
                    busy = responsibilityActionPending,
                    identity = identity,
                    avatarBytesById = avatarBytesById,
                    onCancel = onCancelResponsibility
                )
            }
        }
        // Brouillons orphelins (proposition masquée par le triage ou sortie de
        // la fenêtre 7 jours) : regroupés ici plutôt que perdus avec la boîte.
        val anchoredIds = messages.mapNotNullTo(mutableSetOf()) { it.agentProposalId }
        val orphanDrafts = workspaceDrafts.filter { it.source_id !in anchoredIds && it.status != "discarded" }
        if (orphanDrafts.isNotEmpty()) {
            item {
                Text(
                    "Brouillons Gmail en attente",
                    style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            items(orphanDrafts, key = { "orphan-draft-${it.id}" }) { draft ->
                DraftCard(
                    draft = draft,
                    expanded = expandedDraftIds.contains(draft.id),
                    busy = draftPendingId == draft.id,
                    onToggle = {
                        expandedDraftIds = if (expandedDraftIds.contains(draft.id))
                            expandedDraftIds - draft.id else expandedDraftIds + draft.id
                    },
                    onCopy = { copyTextToClipboard(clipboardContext, draft.body) },
                    onConfirm = { onConfirmDraft(draft.id) },
                    onEdit = { subject, body, recipient ->
                        onEditDraft(draft.id, subject, body, recipient)
                    },
                    onDiscard = { onDiscardDraft(draft.id) },
                    onPushGmail = { onPushDraft(draft.id) },
                    onSendGmail = { onSendDraft(draft.id) }
                )
            }
        }
        if (isLoading) {
            item {
                // Un seul état de chargement : orbe + statut éventuel, avec
                // temps écoulé pendant les longs silences (tours d'outils)
                // pour que l'attente reste lisible plutôt que figée.
                var elapsedSeconds by remember(isLoading) { mutableIntStateOf(0) }
                LaunchedEffect(isLoading) {
                    elapsedSeconds = 0
                    while (isLoading) {
                        kotlinx.coroutines.delay(1000)
                        elapsedSeconds++
                    }
                }
                val baseStatus = when {
                    isToolRunning -> runningToolName?.let { "${friendlyToolLabel(it)} en cours…" }
                    isModelLoading || isOptimizing -> "Chargement du modèle…"
                    isModelLaunching -> "Démarrage…"
                    isListening -> "Écoute…"
                    isSpeaking -> "Lecture…"
                    else -> null
                }
                val status = baseStatus
                    ?: if (elapsedSeconds >= 5) "Réflexion en cours… ($elapsedSeconds s)" else null
                AxonysThinkingIndicator(
                    status = status,
                    color = threadColor,
                    fast = isToolRunning || isListening || isSpeaking,
                    identity = identity,
                    avatarBytes = avatarBytes,
                    size = if (isListening || isSpeaking) 96.dp else 56.dp,
                    avatarPresence = deriveAvatarPresence(
                        isListening = isListening,
                        isThinking = true,
                        isToolRunning = isToolRunning,
                        isSpeaking = isSpeaking
                    )
                )
            }
        }
        item { Spacer(modifier = Modifier.height(8.dp)) }
      }
      showActionsFor?.let { target ->
          DropdownMenu(expanded = true, onDismissRequest = { showActionsFor = null }) {
              DropdownMenuItem(text = { Text("Copier") }, onClick = {
                  copyTextToClipboard(clipboardContext, target.text)
                  showActionsFor = null
                  showActionsFor = null
              })
              if (target.isUser) {
                  DropdownMenuItem(text = { Text("Modifier / Reprendre") }, onClick = {
                      onEditMessage(target)
                      showActionsFor = null
                  })
              }
              // Appui long « Confier à Axonys » : le modèle rédige un brouillon
              // d'objectif depuis ce message, puis la création explicite suit.
              val targetText = (target.text as String?).orEmpty()
              if (target.isUser && targetText.trim().length >= 20) {
                  DropdownMenuItem(text = { Text("Confier à Axonys") }, onClick = {
                      onEntrustMessage(target)
                      showActionsFor = null
                  })
              }
              DropdownMenuItem(text = { Text("Supprimer", color = MaterialTheme.colorScheme.error) }, onClick = {
                  onDeleteMessage(target)
                  showActionsFor = null
              })
          }
      }
      eventFormFor?.let { proposalId ->
          CalendarEventFormDialog(
              initialSummary = eventFormSummary,
              initialStartIso = eventFormStart,
              initialEndIso = eventFormEnd,
              rescheduleEventId = eventFormReschedule,
              onDismiss = { eventFormFor = null; eventFormReschedule = null; eventFormStart = null; eventFormEnd = null },
              onConfirm = { summary, startIso, endIso, rescheduleId ->
                  onPrepareCalendarEvent(proposalId, summary, startIso, endIso, rescheduleId)
                  eventFormFor = null
                  eventFormReschedule = null
                  eventFormStart = null
                  eventFormEnd = null
              }
          )
      }
    }
}

@Composable
private fun DeletedMessageUndoCard(message: AxonysChatMessage, onUndo: () -> Unit) {
    AxonysUndoBar(
        actionTitle = "Message supprimé : ${(message.text as String?).orEmpty().trim().take(72)}",
        onUndo = onUndo
    )
}

/**
 * Saisie de l'événement relu (palier 1) : titre + début/fin via les sélecteurs
 * système. L'aperçu exact affiché ensuite est ce qui sera créé après confirmation.
 */
/** Horaire connu d'une proposition (prepared_event prioritaire, sinon champs directs ISO). */
internal fun calendarArgIso(args: Map<String, Any?>, vararg keys: String): String? {
    val prepared = args["prepared_event"] as? Map<*, *>
    for (key in keys) {
        (prepared?.get(key) as? String)?.takeIf { it.isNotBlank() }?.let { return it }
        args.proposalText(key)?.takeIf { it.isNotBlank() }?.let { return it }
    }
    return null
}

@Composable
internal fun CalendarEventFormDialog(
    initialSummary: String,
    initialStartIso: String? = null,
    initialEndIso: String? = null,
    rescheduleEventId: String? = null,
    onDismiss: () -> Unit,
    onConfirm: (String, String, String, String?) -> Unit
) {
    val context = LocalContext.current
    var summary by remember(initialSummary) { mutableStateOf(initialSummary) }
    val zone = java.util.TimeZone.getDefault()
    fun parseIsoOrNull(iso: String?): java.util.Calendar? = iso?.let {
        runCatching {
            java.util.Calendar.getInstance(zone).apply {
                timeInMillis = java.time.Instant.parse(it).toEpochMilli()
            }
        }.getOrNull()
    }
    // Horaires connus de la proposition d'abord : jamais repartir de
    // « maintenant + 1 h » quand l'agent connaît déjà le moment visé.
    val startCal = remember(initialStartIso) {
        parseIsoOrNull(initialStartIso)
            ?: java.util.Calendar.getInstance(zone).apply { add(java.util.Calendar.HOUR_OF_DAY, 1) }
    }
    val endCal = remember(initialEndIso, startCal) {
        parseIsoOrNull(initialEndIso)
            ?: (startCal.clone() as java.util.Calendar).apply { add(java.util.Calendar.HOUR_OF_DAY, 1) }
    }
    var startLabel by remember { mutableStateOf(formatEventMoment(startCal)) }
    var endLabel by remember { mutableStateOf(formatEventMoment(endCal)) }

    fun pickMoment(target: java.util.Calendar, onPicked: () -> Unit) {
        android.app.DatePickerDialog(
            context,
            { _, year, month, day ->
                target.set(java.util.Calendar.YEAR, year)
                target.set(java.util.Calendar.MONTH, month)
                target.set(java.util.Calendar.DAY_OF_MONTH, day)
                android.app.TimePickerDialog(
                    context,
                    { _, hour, minute ->
                        target.set(java.util.Calendar.HOUR_OF_DAY, hour)
                        target.set(java.util.Calendar.MINUTE, minute)
                        target.set(java.util.Calendar.SECOND, 0)
                        target.set(java.util.Calendar.MILLISECOND, 0)
                        if (!endCal.after(startCal)) {
                            endCal.timeInMillis = startCal.timeInMillis + 30 * 60 * 1000L
                            endLabel = formatEventMoment(endCal)
                        }
                        startLabel = formatEventMoment(startCal)
                        onPicked()
                    },
                    target.get(java.util.Calendar.HOUR_OF_DAY),
                    target.get(java.util.Calendar.MINUTE),
                    true
                ).show()
            },
            target.get(java.util.Calendar.YEAR),
            target.get(java.util.Calendar.MONTH),
            target.get(java.util.Calendar.DAY_OF_MONTH)
        ).show()
    }

    AxonysDialog(
        title = if (rescheduleEventId != null) "Déplacer le rendez-vous" else "Renseigner l’événement",
        message = "",
        confirmLabel = "Relire",
        onConfirm = {
            onConfirm(summary.trim(), formatEventIso(startCal), formatEventIso(endCal), rescheduleEventId)
        },
        confirmEnabled = summary.trim().isNotEmpty() && endCal.after(startCal),
        dismissLabel = "Annuler",
        onDismiss = onDismiss,
        messageContent = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(
                    value = summary,
                    onValueChange = { summary = it.take(160) },
                    label = { Text("Titre") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                AxonysOutlinedButton(
                    text = "Début : $startLabel",
                    onClick = { pickMoment(startCal) {} },
                    modifier = Modifier.fillMaxWidth()
                )
                AxonysOutlinedButton(
                    text = "Fin : $endLabel",
                    onClick = { pickMoment(endCal) {} },
                    modifier = Modifier.fillMaxWidth()
                )
                AxonysCaption(
                    text = if (rescheduleEventId != null) "Relis bien : l’événement existant sera déplacé exactement à ces horaires après ta confirmation."
                    else "Relis bien : c’est exactement ce qui sera créé après ta confirmation."
                )
            }
        }
    )
}

private fun formatEventMoment(cal: java.util.Calendar): String {
    val date = java.text.SimpleDateFormat("EEE d MMM HH:mm", java.util.Locale.getDefault())
    date.timeZone = cal.timeZone
    return date.format(cal.time)
}

private fun formatEventIso(cal: java.util.Calendar): String {
    val iso = java.text.SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ssXXX", java.util.Locale.getDefault())
    iso.timeZone = cal.timeZone
    return iso.format(cal.time)
}

/**
 * Suivi des responsabilités dans le fil (fusion agent/chat, 2e tranche) :
 * titre + progression + pause/reprise. Lecture seule pour le reste ;
 * l'annulation et le détail restent dans les réglages.
 */
@Composable
private fun ResponsibilityTrackerCard(
    responsibilities: List<AgentResponsibility>,
    accent: Color,
    onPause: (String) -> Unit,
    onResume: (String) -> Unit,
    busy: Boolean = false,
    // Phase 4 (plan v21) : carte de tâche incarnée — avatar selon l'état
    // réel (working/attente/pause/erreur), nom choisi, annulation confirmée.
    identity: IdentityProfileItem? = null,
    avatarBytesById: Map<String, ByteArray> = emptyMap(),
    onCancel: (String) -> Unit = {}
) {
    var cancelTarget by remember { mutableStateOf<AgentResponsibility?>(null) }
    Card(
        modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp),
        colors = CardDefaults.cardColors(containerColor = accent.copy(alpha = 0.10f)),
        border = BorderStroke(1.dp, accent.copy(alpha = 0.30f))
    ) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(
                "Suivi ${identity?.displayName?.takeIf { it.isNotBlank() } ?: "Axonys"}",
                color = accent, style = MaterialTheme.typography.labelLarge
            )
            responsibilities.take(3).forEach { responsibility ->
                val total = responsibility.steps.size
                val done = responsibility.steps.count { it.completed }
                val presence = avatarPresenceForResponsibilityStatus(responsibility.status)
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                identity?.let { profile ->
                    AxonysAvatar(
                        identity = profile,
                        presence = presence,
                        size = 56.dp,
                        bitmapBytes = avatarArtifactForPresence(profile, presence)
                            ?.let { artifactId -> avatarBytesById[artifactId] }
                    )
                }
                Column(
                    modifier = Modifier.weight(1f),
                    verticalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    Text(
                        responsibility.title,
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis
                    )
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        LinearProgressIndicator(
                            progress = { if (total == 0) 0f else done.toFloat() / total },
                            modifier = Modifier.weight(1f),
                            color = accent,
                            trackColor = MaterialTheme.colorScheme.surfaceVariant
                        )
                        Spacer(modifier = Modifier.width(8.dp))
                        Text(
                            when {
                                responsibility.status == "completed" -> "Terminé"
                                total == 0 -> responsibilityStatusLabel(responsibility.status)
                                else -> "$done/$total"
                            },
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1
                        )
                    }
                    responsibility.verified_result?.takeIf {
                        responsibility.status == "completed" && it.isNotBlank()
                    }?.let { result ->
                        Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                            Text("Résultat obtenu", color = accent,
                                style = MaterialTheme.typography.labelSmall)
                            Text(result, style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 3, overflow = TextOverflow.Ellipsis)
                        }
                    }
                    responsibility.waiting_reason?.takeIf {
                        responsibility.status == "waiting_for_user" && it.isNotBlank()
                    }?.let { reason ->
                        Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                            Text("Pour continuer", color = accent,
                                style = MaterialTheme.typography.labelSmall)
                            Text(reason, style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 3, overflow = TextOverflow.Ellipsis)
                        }
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                        // Désactivés pendant la mutation en cours (le ViewModel
                        // ignore les taps concurrents) au lieu d'un bouton
                        // actif qui ne répondrait pas.
                        if (responsibility.status in setOf("planning", "active", "waiting_for_user")) {
                            TextButton(
                                onClick = { onPause(responsibility.id) },
                                enabled = !busy,
                                modifier = Modifier.heightIn(min = 48.dp)
                            ) { Text("Pause", maxLines = 1) }
                        }
                        if (responsibility.status in setOf("paused", "failed", "expired")) {
                            TextButton(
                                onClick = { onResume(responsibility.id) },
                                enabled = !busy,
                                modifier = Modifier.heightIn(min = 48.dp)
                            ) { Text("Reprendre", maxLines = 1) }
                        }
                        if (responsibility.status !in setOf("completed", "cancelled")) {
                            TextButton(
                                onClick = { cancelTarget = responsibility },
                                enabled = !busy,
                                modifier = Modifier.heightIn(min = 48.dp)
                            ) { Text("Annuler", maxLines = 1) }
                        }
                    }
                }
                }
                if (responsibility != responsibilities.take(3).last()) {
                    HorizontalDivider()
                }
            }
            if (responsibilities.size > 3) {
                Text(
                    "+${responsibilities.size - 3} autre(s) dans les réglages.",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
    }
    cancelTarget?.let { target ->
        AlertDialog(
            onDismissRequest = { cancelTarget = null },
            title = { Text("Annuler ce travail ?") },
            text = { Text("« ${target.title} » sera arrêté côté serveur ; tu pourras le relancer plus tard.") },
            confirmButton = {
                TextButton(
                    onClick = {
                        cancelTarget = null
                        onCancel(target.id)
                    },
                    enabled = !busy
                ) { Text("Annuler le travail") }
            },
            dismissButton = {
                TextButton(onClick = { cancelTarget = null }) { Text("Continuer") }
            }
        )
    }
}

@Composable
private fun CopyMessageButton(text: String, sentAt: String? = null) {
    val context = LocalContext.current
    var copied by remember { mutableStateOf(false) }
    if (copied) {
        LaunchedEffect(Unit) {
            kotlinx.coroutines.delay(1200)
            copied = false
        }
    }
    Row(
        modifier = Modifier.fillMaxWidth().padding(top = 2.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        val stamp = formatRelativeTimestamp(sentAt)
        if (stamp != null) {
            Text(
                stamp,
                fontSize = 9.sp,
                color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.55f)
            )
        } else {
            Spacer(modifier = Modifier.width(1.dp))
        }
        IconButton(
            onClick = {
                copyTextToClipboard(context, text)
                copied = true
            },
            modifier = Modifier.size(32.dp)
        ) {
            Icon(
                imageVector = if (copied) Icons.Filled.Check else Icons.Filled.ContentCopy,
                contentDescription = if (copied) "Copié" else "Copier le message",
                tint = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.7f),
                modifier = Modifier.size(16.dp)
            )
        }
    }
}

/** Brouillon Gmail : livrable d'un suivi e-mail confirmé (copie manuelle,
 *  validation ou abandon — jamais d'envoi). Rapatriée de la boîte
 *  Propositions supprimée (F4c) : mêmes gestes, ancrée sous sa proposition. */
@Composable
internal fun DraftCard(
    draft: WorkspaceDraftItem,
    expanded: Boolean,
    busy: Boolean,
    onToggle: () -> Unit,
    onCopy: () -> Unit,
    onConfirm: () -> Unit,
    onEdit: (String, String, String?) -> Unit = { _, _, _ -> },
    onDiscard: () -> Unit,
    onPushGmail: () -> Unit,
    onSendGmail: () -> Unit
) {
    var copied by remember { mutableStateOf(false) }
    var showEdit by remember(draft.id) { mutableStateOf(false) }
    if (copied) {
        LaunchedEffect(Unit) {
            kotlinx.coroutines.delay(1200)
            copied = false
        }
    }
    Surface(
        onClick = onToggle,
        shape = RoundedCornerShape(12.dp),
        color = MaterialTheme.colorScheme.surfaceContainerLow,
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp)) {
            Text(
                draft.subject ?: "Sans objet",
                style = MaterialTheme.typography.bodyMedium,
                fontWeight = FontWeight.Medium,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            draft.summary?.takeIf { it.isNotBlank() }?.let {
                Text(
                    it,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            draft.recipient?.takeIf { it.isNotBlank() }?.let {
                Text(
                    "Pour : $it",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
            if (expanded) {
                Spacer(modifier = Modifier.height(4.dp))
                Text(draft.body, style = MaterialTheme.typography.bodySmall)
                if (!draft.external_draft_id.isNullOrBlank()) {
                    Spacer(modifier = Modifier.height(4.dp))
                    Text(
                        if (!draft.sent_at.isNullOrBlank()) "Envoyé depuis Gmail."
                        else "Dans Gmail — à relire et envoyer depuis Gmail (aucun envoi automatique).",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                Spacer(modifier = Modifier.height(8.dp))
                if (draft.status == "prepared") {
                    OutlinedButton(
                        onClick = { showEdit = true },
                        enabled = !busy,
                        modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp)
                    ) { Text("Modifier le brouillon") }
                    Spacer(modifier = Modifier.height(8.dp))
                }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedButton(
                        onClick = {
                            onCopy()
                            copied = true
                        },
                        enabled = !busy,
                        modifier = Modifier.weight(1f)
                    ) { Text(if (copied) "Copié" else "Copier") }
                    if (draft.status == "prepared") {
                        OutlinedButton(
                            onClick = onConfirm,
                            enabled = !busy,
                            modifier = Modifier.weight(1f)
                        ) { Text("Valider") }
                    }
                    if (draft.status == "confirmed" && draft.external_draft_id.isNullOrBlank()) {
                        OutlinedButton(
                            onClick = onPushGmail,
                            enabled = !busy,
                            modifier = Modifier.weight(1f)
                        ) { Text("Créer dans Gmail") }
                    }
                    if (draft.status == "confirmed" && !draft.external_draft_id.isNullOrBlank()
                        && draft.sent_at.isNullOrBlank()) {
                        OutlinedButton(
                            onClick = onSendGmail,
                            enabled = !busy,
                            modifier = Modifier.weight(1f)
                        ) { Text("Envoyer") }
                    }
                    TextButton(
                        onClick = onDiscard,
                        enabled = !busy,
                        modifier = Modifier.weight(1f)
                    ) { Text("Abandonner", color = MaterialTheme.colorScheme.error) }
                }
            }
        }
    }
    if (showEdit) {
        DraftEditDialog(
            draft = draft,
            onDismiss = { showEdit = false },
            onSave = { subject, body, recipient ->
                onEdit(subject, body, recipient)
                showEdit = false
            }
        )
    }
}

@Composable
private fun DraftEditDialog(
    draft: WorkspaceDraftItem,
    onDismiss: () -> Unit,
    onSave: (String, String, String?) -> Unit
) {
    var subject by remember(draft.id, draft.subject) { mutableStateOf(draft.subject.orEmpty()) }
    var body by remember(draft.id, draft.body) { mutableStateOf(draft.body) }
    var recipient by remember(draft.id, draft.recipient) {
        mutableStateOf(draft.recipient.orEmpty())
    }
    AxonysDialog(
        title = "Modifier le brouillon",
        message = "",
        confirmLabel = "Enregistrer",
        onConfirm = {
            onSave(subject.trim(), body.trim(), recipient.trim().ifBlank { null })
        },
        confirmEnabled = body.trim().isNotBlank(),
        dismissLabel = "Annuler",
        onDismiss = onDismiss,
        messageContent = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(
                    value = recipient,
                    onValueChange = { recipient = it },
                    label = { Text("Pour") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                OutlinedTextField(
                    value = subject,
                    onValueChange = { subject = it.take(300) },
                    label = { Text("Objet") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                OutlinedTextField(
                    value = body,
                    onValueChange = { body = it.take(8000) },
                    label = { Text("Message") },
                    minLines = 4,
                    maxLines = 10,
                    modifier = Modifier.fillMaxWidth()
                )
            }
        }
    )
}

/**
 * E1 — proposition en conversation : bulle parlée (texte déterministe du
 * type + args, jamais inventé) + barre de décision compacte (primaire,
 * Plus tard, Non). La carte complète (options, feedback, brouillon,
 * formulaire agenda) n'apparaît qu'en détail. Contrat serveur inchangé :
 * la phrase est consultative, seuls les boutons tranchent.
 */
@Composable
internal fun AgentProposalInline(
    message: AxonysChatMessage,
    accent: Color,
    onPrepare: (String) -> Unit,
    onConfirm: (String) -> Unit,
    onConfirmCalendarEvent: (String) -> Unit,
    preparedCalendarEvent: PrepareCalendarEventResponse?,
    onSnooze: (String, Int) -> Unit,
    onDismiss: (String) -> Unit,
    onEventForm: (String, String, String?, String?, String?) -> Unit,
    onToggleDetail: () -> Unit
) {
    val proposalId = message.agentProposalId ?: return
    val type = message.agentProposalType.orEmpty()
    val args = message.agentProposalArguments
    val primary = primaryInlineAction(
        message = message,
        type = type,
        args = args,
        preparedCalendarEvent = preparedCalendarEvent,
        onPrepare = onPrepare,
        onConfirm = onConfirm,
        onConfirmCalendarEvent = onConfirmCalendarEvent,
        onEventForm = onEventForm
    )

    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Box(
            modifier = Modifier.fillMaxWidth(),
            contentAlignment = Alignment.CenterStart
        ) {
            Box(
                modifier = Modifier
                    .widthIn(max = 340.dp)
                    .border(1.dp, accent.copy(alpha = 0.35f), RoundedCornerShape(12.dp))
                    .background(
                        color = MaterialTheme.colorScheme.surface,
                        shape = RoundedCornerShape(12.dp)
                    )
            ) {
                Text(
                    text = proposalSpokenText(type, args),
                    color = MaterialTheme.colorScheme.onSurface,
                    style = MaterialTheme.typography.bodyMedium,
                    modifier = Modifier.padding(horizontal = 14.dp, vertical = 9.dp)
                )
            }
        }
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(4.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            if (primary != null) {
                Button(
                    onClick = primary.onClick,
                    enabled = primary.enabled,
                    modifier = Modifier.weight(1f),
                    contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp)
                ) {
                    Text(primary.label, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
            }
            TextButton(
                onClick = { onSnooze(proposalId, 60) },
                contentPadding = PaddingValues(horizontal = 10.dp, vertical = 6.dp)
            ) { Text("Reporter 1 h", maxLines = 1) }
            TextButton(
                onClick = { onDismiss(proposalId) },
                contentPadding = PaddingValues(horizontal = 10.dp, vertical = 6.dp)
            ) { Text("Ignorer", maxLines = 1) }
        }
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Text(
                text = message.agentProposalExpiresAt
                    ?.let { "Expire ${TaskDeadlineCodec.display(it)}" }
                    .orEmpty(),
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            TextButton(onClick = onToggleDetail, contentPadding = PaddingValues(horizontal = 8.dp)) {
                Text("Détail", style = MaterialTheme.typography.labelMedium)
            }
        }
    }
}

private class InlineProposalAction(
    val label: String,
    val enabled: Boolean,
    val onClick: () -> Unit
)

/** Primaire de la barre compacte, en miroir exact des chemins de la carte. */
private fun primaryInlineAction(
    message: AxonysChatMessage,
    type: String,
    args: Map<String, Any?>,
    preparedCalendarEvent: PrepareCalendarEventResponse?,
    onPrepare: (String) -> Unit,
    onConfirm: (String) -> Unit,
    onConfirmCalendarEvent: (String) -> Unit,
    onEventForm: (String, String, String?, String?, String?) -> Unit
): InlineProposalAction? {
    val id = message.agentProposalId ?: return null
    val confirmEnabled = message.canConfirmAgentProposal && !message.isProposalConfirming
    val preparedDraft = message.preparedDraft?.takeIf { it.isNotBlank() }
    return when {
        type == "calendar_agenda_prep" && preparedCalendarEvent != null ->
            InlineProposalAction(
                label = if (preparedCalendarEvent.reschedule_event_id != null) {
                    "Déplacer l’événement"
                } else {
                    "Créer l’événement"
                },
                enabled = confirmEnabled
            ) { onConfirmCalendarEvent(id) }

        type == "calendar_agenda_prep" -> {
            val subject = (args.proposalText("task_title") ?: args.proposalText("event_title")
                ?: args.proposalText("subject"))
                ?.takeIf { it.isNotBlank() }.orEmpty()
            val rescheduleId = args.proposalText("event_id")?.takeIf { it.isNotBlank() }
            InlineProposalAction(
                label = if (rescheduleId != null) "Déplacer le rendez-vous" else "Renseigner la date",
                enabled = !message.isProposalPreparing
            ) { onEventForm(id, subject, rescheduleId, calendarArgIso(args, "start", "start_time"), calendarArgIso(args, "end", "end_time")) }
        }

        type == "terminal_plan" ->
            InlineProposalAction("Exécuter le plan", confirmEnabled) { onConfirm(id) }

        type == "task_breakdown" && message.preparedPlan != null ->
            InlineProposalAction("Ajouter ces tâches", confirmEnabled) { onConfirm(id) }

        type == "email_follow_up" && preparedDraft != null ->
            InlineProposalAction("Créer le brouillon", confirmEnabled) { onConfirm(id) }

        type == "commitment_follow_up" ->
            InlineProposalAction("C’est fait", confirmEnabled) { onConfirm(id) }

        type == "skill_preview" ->
            InlineProposalAction("Activer la routine", confirmEnabled) { onConfirm(id) }

        type in setOf("task_breakdown", "email_follow_up") ->
            InlineProposalAction(
                label = if (type == "task_breakdown") "Préparer les étapes" else "Préparer une réponse",
                enabled = !message.isProposalPreparing
            ) { onPrepare(id) }

        // Types consultatifs : pas de primaire, la barre reste
        // Plus tard / Non / Détail (« ignorer » ne déclenle rien).
        else -> null
    }
}

/**
 * E1 — décision tranchée : une ligne honnête (« fait », « refusé »…) au
 * lieu d'une carte complète. Tap = détail (résultat, annulation si
 * réversible, options) ; l'historique complet vit dans l'écran Décisions.
 */
@Composable
internal fun AgentProposalReceipt(
    message: AxonysChatMessage,
    onClick: () -> Unit,
    onUndo: (String) -> Unit
) {
    val proposalId = message.agentProposalId ?: return
    val type = message.agentProposalType.orEmpty()
    val args = message.agentProposalArguments
    val status = message.agentProposalStatus.orEmpty()
    val canUndo = (status == "completed"
        || ((type == "commitment_follow_up" || type == "skill_preview") && status == "accepted"))
        && (message.agentProposalReversible
            ?: (type == "task_breakdown" || type == "day_replan" || type == "commitment_follow_up"
                || type == "routine_tuning" || type == "skill_preview" || type == "email_follow_up"))

    Surface(
        shape = RoundedCornerShape(10.dp),
        color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.6f),
        modifier = Modifier.fillMaxWidth().clickable(onClick = onClick)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 10.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            Text(
                text = proposalReceiptText(type, args, status, message.agentProposalResultSummary),
                modifier = Modifier.weight(1f),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis
            )
            if (canUndo) {
                TextButton(
                    onClick = { onUndo(proposalId) },
                    enabled = !message.isProposalConfirming,
                    contentPadding = PaddingValues(horizontal = 8.dp, vertical = 0.dp)
                ) { Text("Annuler", style = MaterialTheme.typography.labelMedium) }
            }
        }
    }
}

/** Décision compacte : le contenu reste conversationnel, seuls les gestes
 * natifs sont persistants sous le message. Le contrat de proposition ne change pas. */
@Composable
internal fun AgentProposalChatCard(
    message: AxonysChatMessage,
    accent: Color,
    onPrepare: (String) -> Unit,
    onRegenerate: (String) -> Unit = {},
    onConfirm: (String) -> Unit,
    mcpActionsEnabled: Boolean = false,
    cloudAgentEnabled: Boolean = false,
    taskRemindersEnabled: Boolean = false,
    calendarPreparationEnabled: Boolean = false,
    onDismiss: (String) -> Unit,
    onSnooze: (String, Int) -> Unit,
    onFeedback: (String, String) -> Unit,
    feedbackPending: String?,
    feedbackRecorded: Set<String>,
    onUndo: (String) -> Unit = {},
    onAlreadyDone: (String) -> Unit = {},
    onEdit: (String) -> Unit = {},
    onMuteProposalType: (String) -> Unit = {},
    preparedCalendarEvent: PrepareCalendarEventResponse? = null,
    onEventForm: (String, String, String?, String?, String?) -> Unit = { _, _, _, _, _ -> },
    onConfirmCalendarEvent: (String) -> Unit = {}
) {
    val proposalId = message.agentProposalId ?: return
    val type = message.agentProposalType.orEmpty()
    val args = message.agentProposalArguments
    val title = proposalDisplayTitle(type, args)
    val reason = args.proposalText("reason")?.takeIf { it.isNotBlank() }
    val summary = args.proposalText("summary")?.takeIf { it.isNotBlank() }
    val webDigestBody = args.proposalText("body")?.takeIf { type == "web_digest" && it.isNotBlank() }
    var showWebDigestReport by remember(proposalId) { mutableStateOf(false) }
    val pending = message.agentProposalStatus == "awaiting_confirmation"
    val confirmableType = type in setOf(
        "task_breakdown", "calendar_agenda_prep", "email_follow_up",
        "commitment_follow_up", "skill_preview", "routine_tuning", "terminal_plan",
        "identity_rename", "identity_patch"
    ) || message.isAxonProposal
    val confirmEnabled = message.canConfirmAgentProposal && !message.isProposalConfirming
    if (showWebDigestReport && webDigestBody != null) {
        WebDigestReaderDialog(
            title = title,
            body = webDigestBody,
            sourceUrls = args.proposalList("urls"),
            onDismiss = { showWebDigestReport = false }
        )
    }
    val blockedReason = if (confirmableType && !message.canConfirmAgentProposal) {
        if (message.isAxonProposal) {
            "Les actions proposées par Axonys sont indisponibles pour le moment."
        } else when (type) {
            "task_breakdown" ->
                taskConfirmBlockedReason(mcpActionsEnabled, cloudAgentEnabled, taskRemindersEnabled)
            "calendar_agenda_prep" -> calendarConfirmBlockedReason(
                mcpActionsEnabled, cloudAgentEnabled, calendarPreparationEnabled)
            else -> when {
                // Renommage/réglage d'identité : préférence interne du
                // compte, le flag MCP (services externes) ne le concerne pas.
                type in setOf("identity_rename", "identity_patch") -> if (!cloudAgentEnabled) {
                    "Agent cloud en pause : réactive-le pour confirmer."
                } else {
                    "Confirmation indisponible."
                }
                !cloudAgentEnabled -> "Agent cloud en pause : réactive-le pour confirmer."
                !mcpActionsEnabled -> "Actions désactivées côté serveur : mets " +
                    "AGENT_MCP_ACTIONS_ENABLED=true puis redémarre l’API."
                else -> "Confirmation indisponible."
            }
        }
    } else null

    if (showWebDigestReport && webDigestBody != null) {
        WebDigestReaderDialog(
            title = title,
            body = webDigestBody,
            sourceUrls = args.proposalList("urls"),
            onDismiss = { showWebDigestReport = false }
        )
    }
    ProposalCard(
        title = title,
        text = args.proposalText("proposal_text")
            ?: if (type == "web_digest") "La lecture de la veille « $title » est prête." else summary,
        reason = reason,
        status = message.agentProposalStatus,
        pending = pending,
        confirmable = confirmableType,
        isAxon = message.isAxonProposal,
        confirmEnabled = confirmEnabled,
        confirming = message.isProposalConfirming,
        onConfirm = { onConfirm(proposalId) },
        preparedPlan = if (type == "terminal_plan") terminalPlanLinesFromArgs(args) else emptyList(),
        preparedScript = if (type == "terminal_plan") {
            args.proposalText("script_preview")?.takeIf { it.isNotBlank() }?.take(8192)
        } else null,
        preparedBilan = proposalBilanText(args),
        onSnooze = { onSnooze(proposalId, 60) },
        onDismiss = { onDismiss(proposalId) },
        onAlreadyDone = if (message.isAxonProposal) null else ({ onAlreadyDone(proposalId) }),
        onMuteType = if (type in com.axonys.ai.MUTABLE_PROPOSAL_TYPE_KEYS) {
            { onMuteProposalType(type) }
        } else null,
        onEdit = if (type == "calendar_agenda_prep" || type == "terminal_plan" ||
            type == "identity_rename" || type == "identity_patch" ||
            com.axonys.ai.isConsultativeProposalType(type)) {
            // Lecture seule / plan immuable : aucun formulaire (404 AXON du
            // 13/12 soir sur les digests de veille).
            null
        } else ({ onEdit(proposalId) }),
        resultSummary = message.agentProposalResultSummary,
        blockedReason = blockedReason,
        footer = {
            if (type == "web_digest") {
                Text(
                    "Lecture seule sur les sources autorisées ; aucune action externe ne sera lancée.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                if (webDigestBody != null) {
                    TextButton(onClick = { showWebDigestReport = true }) {
                        Text("Consulter le rapport complet")
                    }
                } else {
                    Text(
                        "Le contenu du résultat n’est pas disponible dans cette proposition.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.error,
                    )
                }
            }
        },
    )
}

@Composable
fun AxonysInputCapsule(
    input: String,
    onInputChange: (String) -> Unit,
    selectedImageUri: Uri?,
    onRemoveImage: () -> Unit,
    onSend: () -> Unit,
    isLoading: Boolean,
    threadColor: Color,
    currentThreadId: String,
    onPickImage: () -> Unit,
    onTakePhoto: () -> Unit = {},
    onAttachDocument: () -> Unit = {},
    onStop: () -> Unit = {},
    onMicClick: () -> Unit,
    isAutoReadEnabled: Boolean,
    onAutoReadToggle: (Boolean) -> Unit,
    // Phase 7 : état vocal pour le micro (arrêt dictée / interruption lecture).
    isListening: Boolean = false,
    isSpeaking: Boolean = false,
    // Document joint (surface au-dessus de la capsule) : un envoi avec
    // pièce jointe seule doit être possible, comme pour une photo (17/12).
    hasDocument: Boolean = false
) {
    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 12.dp, vertical = 8.dp),
        shape = RoundedCornerShape(12.dp),
        color = MaterialTheme.colorScheme.surfaceContainerLow,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline)
    ) {
        Column(modifier = Modifier.padding(8.dp)) {
            AnimatedVisibility(
                visible = selectedImageUri != null,
                enter = expandVertically() + fadeIn(),
                exit = shrinkVertically() + fadeOut()
            ) {
                Box(modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp).size(90.dp)) {
                    Surface(
                        shape = RoundedCornerShape(8.dp),
                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline)
                    ) {
                        AsyncImage(
                            model = ImageRequest.Builder(LocalContext.current)
                                .data(selectedImageUri)
                                .crossfade(true)
                                .build(),
                            contentDescription = "Aperçu image",
                            modifier = Modifier.fillMaxSize(),
                            contentScale = ContentScale.Crop
                        )
                    }
                    IconButton(
                        onClick = onRemoveImage,
                        modifier = Modifier.align(Alignment.TopEnd).offset(x = 6.dp, y = (-6).dp).size(20.dp).background(MaterialTheme.colorScheme.error, CircleShape)
                    ) {
                        Icon(Icons.Default.Close, contentDescription = "Supprimer", tint = Color.White, modifier = Modifier.size(14.dp))
                    }
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically
            ) {
                var showTools by remember { mutableStateOf(false) }
                IconButton(
                    onClick = { showTools = !showTools },
                    modifier = Modifier.size(48.dp)
                ) {
                    Icon(
                        imageVector = if (showTools) Icons.Default.Close else Icons.Default.Add,
                        contentDescription = "Outils",
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.size(24.dp)
                    )
                }

                AnimatedVisibility(
                    visible = showTools,
                    enter = fadeIn() + expandHorizontally(),
                    exit = fadeOut() + shrinkHorizontally()
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(2.dp)
                    ) {
                        IconButton(
                            onClick = { showTools = false; onAttachDocument() },
                            modifier = Modifier.size(48.dp)
                        ) {
                            Icon(Icons.Default.AttachFile, contentDescription = "Joindre un document", tint = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.size(24.dp))
                        }
                        IconButton(
                            onClick = { showTools = false; onTakePhoto() },
                            modifier = Modifier.size(48.dp)
                        ) {
                            Icon(Icons.Default.PhotoCamera, contentDescription = "Prendre une photo", tint = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.size(24.dp))
                        }
                        IconButton(
                            onClick = {
                                showTools = false
                                onPickImage()
                            },
                            modifier = Modifier.size(48.dp)
                        ) {
                            Box {
                                Icon(Icons.Default.Image, contentDescription = "Choisir une image", tint = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.size(24.dp))
                                if (selectedImageUri != null) {
                                    Surface(
                                        modifier = Modifier.size(6.dp).align(Alignment.TopEnd),
                                        shape = CircleShape,
                                        color = Color(0xFF10B981)
                                    ) {}
                                }
                            }
                        }
                        IconButton(
                            onClick = { showTools = false; onMicClick() },
                            modifier = Modifier.size(48.dp)
                        ) {
                            Icon(
                                Icons.Default.Mic,
                                contentDescription = when {
                                    isListening -> "Arrêter la dictée"
                                    isSpeaking -> "Arrêter la lecture et dicter"
                                    else -> "Dicter"
                                },
                                tint = if (isListening || isSpeaking) {
                                    MaterialTheme.colorScheme.primary
                                } else {
                                    MaterialTheme.colorScheme.onSurfaceVariant
                                },
                                modifier = Modifier.size(24.dp)
                            )
                        }
                        IconButton(
                            onClick = { onAutoReadToggle(!isAutoReadEnabled) },
                            modifier = Modifier.size(48.dp)
                        ) {
                            Icon(
                                imageVector = if (isAutoReadEnabled) Icons.AutoMirrored.Filled.VolumeUp else Icons.AutoMirrored.Filled.VolumeOff,
                                contentDescription = "Lecture automatique",
                                tint = if (isAutoReadEnabled) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.5f),
                                modifier = Modifier.size(24.dp)
                            )
                        }
                        Spacer(modifier = Modifier.width(4.dp))
                    }
                }

                OutlinedTextField(
                    value = input,
                    onValueChange = onInputChange,
                    modifier = Modifier.weight(1f),
                    placeholder = {
                        Text(
                            if (currentThreadId == "main") "Poser une question ou assigner une tâche…"
                            else "Message dans ${currentThreadId.replace("_", " ")}…",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.6f)
                        )
                    },
                    shape = RoundedCornerShape(8.dp),
                    colors = OutlinedTextFieldDefaults.colors(
                        focusedContainerColor = Color.Transparent,
                        unfocusedContainerColor = Color.Transparent,
                        unfocusedBorderColor = Color.Transparent,
                        focusedBorderColor = Color.Transparent
                    ),
                    maxLines = 6,
                    trailingIcon = {
                        if (isLoading) {
                            Surface(
                                modifier = Modifier
                                    .size(48.dp)
                                    .clickable { onStop() },
                                shape = RoundedCornerShape(6.dp),
                                color = MaterialTheme.colorScheme.errorContainer
                            ) {
                                Box(contentAlignment = Alignment.Center) {
                                    Icon(
                                        imageVector = Icons.Filled.Stop,
                                        contentDescription = "Arrêter la génération",
                                        tint = MaterialTheme.colorScheme.onErrorContainer,
                                        modifier = Modifier.size(24.dp)
                                    )
                                }
                            }
                        } else {
                        val canSend = input.isNotBlank() ||
                            selectedImageUri != null || hasDocument
                        Surface(
                            modifier = Modifier
                                .size(34.dp)
                                .clickable(enabled = canSend) { onSend() },
                            shape = RoundedCornerShape(6.dp),
                            color = if (canSend) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.surfaceVariant
                        ) {
                            Box(contentAlignment = Alignment.Center) {
                                Icon(
                                    imageVector = Icons.AutoMirrored.Filled.Send,
                                    contentDescription = "Envoyer",
                                    tint = if (canSend) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.4f),
                                    modifier = Modifier.size(16.dp)
                                )
                            }
                        }
                        }
                    }
                )
            }
        }
    }
}

/**
 * Barre d'action avec annulation (Undo) dans l'esprit Dots / Grok Bot :
 * notification compacte, non bloquante, avec compte à rebours discret et
 * action d'annulation immédiate.
 */
@Composable
fun AxonysUndoBar(
    actionTitle: String,
    onUndo: () -> Unit,
    modifier: Modifier = Modifier
) {
    Surface(
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = AxonysSpacing.md, vertical = AxonysSpacing.xs),
        shape = RoundedCornerShape(AxonysRadii.button),
        // Thème courant (pas de zinc codé : cassé en clair avant).
        color = MaterialTheme.colorScheme.surfaceContainerHighest,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
    ) {
        Row(
            modifier = Modifier.padding(horizontal = AxonysSpacing.md, vertical = AxonysSpacing.xs),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                modifier = Modifier.weight(1f)
            ) {
                Box(
                    modifier = Modifier
                        .size(6.dp)
                        .background(AxonysColors.Emerald, CircleShape)
                )
                Text(
                    text = actionTitle,
                    style = MaterialTheme.typography.bodySmall.copy(fontFamily = androidx.compose.ui.text.font.FontFamily.Monospace),
                    color = MaterialTheme.colorScheme.onSurface,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
            TextButton(
                onClick = onUndo,
                contentPadding = PaddingValues(horizontal = 8.dp, vertical = 0.dp),
                modifier = Modifier.height(28.dp)
            ) {
                Text(
                    text = "ANNULER",
                    style = MaterialTheme.typography.labelSmall.copy(
                        fontFamily = androidx.compose.ui.text.font.FontFamily.Monospace,
                        fontWeight = FontWeight.Bold
                    ),
                    color = AxonysColors.Emerald
                )
            }
        }
    }
}
