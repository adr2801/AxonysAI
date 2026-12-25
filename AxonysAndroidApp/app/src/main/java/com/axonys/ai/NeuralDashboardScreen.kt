package com.axonys.ai

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ChevronRight
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.*
import com.axonys.ai.ui.components.AxonysTone
import com.axonys.ai.ui.components.toneContainer
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.compose.runtime.saveable.rememberSaveable
import com.axonys.ai.ui.components.AxonysCaption
import com.axonys.ai.ui.components.AxonysCard
import com.axonys.ai.ui.components.AxonysDialog
import com.axonys.ai.ui.components.AxonysEmptyState
import com.axonys.ai.ui.components.AxonysRow
import com.axonys.ai.ui.components.AxonysSection
import com.axonys.ai.ui.components.AxonysMenuButton
import com.axonys.ai.ui.components.AxonysSpacing
import com.axonys.ai.ui.components.AxonysStatusChip
import com.axonys.ai.ui.components.AgentPresence
import com.axonys.ai.ui.components.proposalStatusLabel
import com.axonys.ai.ui.components.proposalStatusTone
import kotlinx.coroutines.delay
import java.util.Calendar

private val featureLabels = arrayOf(
    "TIME_S", "TIME_C", "DAY_S", "DAY_C", "HOME", "WORK", "TRANSIT", "OTHER_LOC",
    "SPEED", "NOTIF_1M", "NOTIF_5M", "NOTIF_15M", "NOTIF_COMPLEXITY", "XR_CONNECTED", "XR_BATTERY", "RESERVED_15",
    "STATIONARY", "RESERVED_17", "CALENDAR_PROXIMITY", "LIGHT_LEVEL", "SCREEN_INTERACTIVE", "MUSIC_ACTIVE", "RESERVED_22", "BATTERY_VOLTAGE",
    "RESERVED_24", "ACCEL_Z", "WIFI_CONNECTED", "BLUETOOTH_ENABLED", "CELLULAR_CONNECTED", "AIRPLANE_MODE", "NETWORK_BANDWIDTH", "MEMORY_USED",
    "STORAGE_AVAILABLE", "BATTERY_TEMPERATURE", "RESERVED_34", "UPTIME_DAYS", "MAGNETOMETER_X", "MAGNETOMETER_Y", "MAGNETOMETER_Z", "GYROSCOPE_X",
    "GYROSCOPE_Y", "GYROSCOPE_Z", "PRESSURE", "RESERVED_43", "RESERVED_44", "RESERVED_45", "FOREGROUND_APP_ID", "FOREGROUND_APP_USAGE",
    "RESERVED_48", "RESERVED_49", "RESERVED_50", "MISSED_CALLS", "UNREAD_SMS", "RESERVED_53", "RESERVED_54", "RESERVED_55",
    "ALARM_PROXIMITY", "RESERVED_57", "RESERVED_58", "RESERVED_59", "RESERVED_60", "LAST_ACTION_SUCCESS", "TIME_SINCE_AXONYS", "RESERVED_63"
)

@Composable
fun NeuralDashboardScreen(
    features: FloatArray,
    viewModel: MainViewModel = viewModel(),
    onNavigateToPage: (Int) -> Unit = {},
    onOpenBriefing: () -> Unit = {},
    onOpenCalendarEvent: (LocalCalendarEvent) -> Unit = {}
) {
    var showHelp by remember { mutableStateOf(false) }
    // Détails bruts repliés par défaut : un utilisateur n'a pas à lire 64
    // valeurs de capteurs ; un résumé suffit, le reste est à la demande.
    var showSignals by remember { mutableStateOf(false) }
    val activeCount = features.count { Math.abs(it) > 0.05f }
    val accentColor = MaterialTheme.colorScheme.primary
    val hour = Calendar.getInstance().get(Calendar.HOUR_OF_DAY)
    val dateLabel = remember {
        java.text.SimpleDateFormat("EEEE d MMMM", java.util.Locale.FRENCH)
            .format(java.util.Date()).replaceFirstChar { it.uppercase() }
    }

    // Pas de fond opaque ici : le dégradé de la page mère doit traverser
    // (sinon couture de deux tons visible autour de la barre flottante).
    // Colonne défilante : le contenu (signaux, activité) dépasse l'écran.
    Box(modifier = Modifier.fillMaxSize()) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(24.dp)
                .statusBarsPadding()
        ) {
            // Bouton tiroir en haut à gauche, seul sur sa ligne : le titre
            // reste pleine largeur et aligné au bord gauche, comme les
            // sections en dessous (retour appareil 18/12).
            AxonysMenuButton(onClick = { viewModel.showSidebar = true })
            Spacer(modifier = Modifier.height(AxonysSpacing.sm))
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column {
                    Text(
                        dateLabel,
                        style = MaterialTheme.typography.displaySmall,
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.onSurface,
                        letterSpacing = -0.5.sp
                    )
                    Spacer(modifier = Modifier.height(AxonysSpacing.xs))
                    Text(
                        dayGreeting(hour),
                        style = MaterialTheme.typography.headlineMedium,
                        fontWeight = FontWeight.Medium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }

                Row {
                    IconButton(onClick = { showHelp = true }) {
                        Icon(Icons.Default.Info, contentDescription = "Aide", tint = accentColor)
                    }
                }
            }

            // État agent visible : pastille + libellé + échéance, cible 48 dp
            Spacer(modifier = Modifier.height(AxonysSpacing.xs))
            AgentPresence(viewModel = viewModel, onClick = { viewModel.openOverlay(AxonysOverlay.AGENT) })

            // Première proposition réelle d'abord (onboarding valeur-d'abord,
            // contrôle v11) : dès qu'une proposition attend, elle est visible
            // dès l'accueil, avant tout questionnaire résiduel.
            var proposalBannerDismissed by rememberSaveable { mutableStateOf(false) }
            val pendingProposals = viewModel.agentProposals.count { it.status == "awaiting_confirmation" }
            if (pendingProposals > 0 && !proposalBannerDismissed) {
                Spacer(modifier = Modifier.height(AxonysSpacing.sm))
                AxonysCard {
                    Column(modifier = Modifier.padding(AxonysSpacing.md)) {
                        Text(
                            if (pendingProposals == 1) "Tu as 1 proposition à décider"
                            else "Tu as $pendingProposals propositions à décider",
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.SemiBold,
                            color = MaterialTheme.colorScheme.onSurface,
                        )
                        AxonysCaption(text = "Préparée par Axonys — à confirmer ou ignorer dans Décisions.")
                        Row {
                            TextButton(onClick = { viewModel.openDecisionsPage() }) {
                                Text("Voir la proposition")
                            }
                            TextButton(onClick = { proposalBannerDismissed = true }) {
                                Text("Plus tard")
                            }
                        }
                    }
                }
            }

            Spacer(modifier = Modifier.height(24.dp))

            TodayCard(
                viewModel = viewModel,
                onNavigateToPage = onNavigateToPage,
                onOpenBriefing = onOpenBriefing,
                onOpenCalendarEvent = onOpenCalendarEvent
            )

            ProjectStatusCard(viewModel)

            Spacer(modifier = Modifier.height(24.dp))

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    "$activeCount signaux actifs sur ${features.size}",
                    style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                TextButton(onClick = { showSignals = !showSignals }) {
                    Text(if (showSignals) "Masquer" else "Détails techniques")
                }
            }
            Spacer(modifier = Modifier.height(8.dp))

            // Grille des features : à la demande uniquement, avec assez de
            // marge basse pour ne jamais finir sous la barre de navigation.
            if (showSignals) {
                LazyVerticalGrid(
                    modifier = Modifier.weight(1f),
                    columns = GridCells.Adaptive(minSize = 88.dp),
                    contentPadding = PaddingValues(bottom = 96.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    itemsIndexed(features.toList()) { index, value ->
                        FeatureNode(index, value)
                    }
                }
            }
        }

        if (showHelp) {
            AxonysDialog(
                title = "Comment Axonys fonctionne ?",
                message = "",
                confirmLabel = "Compris",
                onConfirm = { showHelp = false },
                dismissLabel = "Fermer",
                onDismiss = { showHelp = false },
                messageContent = {
                    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                        Text(
                            "Axonys utilise une architecture hybride unique :",
                            style = MaterialTheme.typography.bodyMedium,
                            fontWeight = FontWeight.Bold
                        )
                        Text(
                            "• Cerveau Local (MLP) : Un réseau de neurones de 115 000 paramètres qui analyse 64 capteurs (heure, lieu, mouvement, batterie...) toutes les 30 secondes directement sur ton téléphone.",
                            style = MaterialTheme.typography.bodySmall
                        )
                        Text(
                            "• Anticipation : Si le MLP détecte un contexte pertinent, il 'réveille' Axonys pour vérifier vos notifications ou proposer une action.",
                            style = MaterialTheme.typography.bodySmall
                        )
                        Text(
                            "• Intelligence Cloud (LLM) : Pour les tâches complexes, le MLP délègue la réflexion à un modèle de langage plus puissant dans le cloud.",
                            style = MaterialTheme.typography.bodySmall
                        )
                        Text(
                            "Cette approche garantit une réactivité instantanée et protège ta vie privée en filtrant les données localement.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.primary,
                            fontWeight = FontWeight.Medium
                        )
                    }
                }
            )
        }
    }
}

@Composable
private fun ProjectStatusCard(viewModel: MainViewModel) {
    var query by remember { mutableStateOf("") }
    val result = viewModel.projectStatus
    AxonysCard {
        AxonysSection(title = "Vue projet") {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(
                    value = query,
                    onValueChange = { query = it.take(80) },
                    modifier = Modifier.fillMaxWidth(),
                    singleLine = true,
                    label = { Text("Projet ou sujet") },
                    placeholder = { Text("Ex. lancement produit") },
                    trailingIcon = {
                        TextButton(onClick = { viewModel.loadProjectStatus(query) }, enabled = query.isNotBlank()) {
                            Text("Chercher")
                        }
                    }
                )
                if (result != null) {
                    ProjectStatusResults(result)
                } else {
                    Text("Relie tâches, mémoire, agenda, Gmail et Drive sur un même sujet.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
        }
    }
}

/**
 * Résultats de la vue projet : synthèse chiffrée PUIS le contenu lié par
 * source (tâches, mémoire, agenda, Gmail, Drive), lacunes en fin. Le serveur
 * renvoie déjà des extraits bornés — jamais de corps complet ici.
 * Données pures (capturable), séparées du champ de recherche.
 */
@Composable
fun ProjectStatusResults(result: ProjectStatusResponse) {
    val total = result.tasks.size + result.facts.size + result.calendar.size +
        result.gmail.size + result.drive.size
    Text(
        if (total == 0) "Aucun élément trouvé dans les sources consultées."
        else "$total éléments reliés à « ${result.query} »",
        style = MaterialTheme.typography.bodyMedium
    )
    ProjectSourceSection("Tâches", result.tasks) { item ->
        (projectItemText(item, "name") ?: "Sans titre") to
            projectItemText(item, "due_at")?.let { TaskDeadlineCodec.display(it) }
    }
    ProjectSourceSection("Mémoire", result.facts) { item ->
        val title = projectItemText(item, "title") ?: "Sans titre"
        title to projectItemText(item, "content")?.let(::clipProjectSnippet)
    }
    ProjectSourceSection("Agenda", result.calendar) { item ->
        (projectItemText(item, "summary") ?: "Sans titre") to
            projectItemText(item, "start")?.let { TaskDeadlineCodec.display(it) }
    }
    ProjectSourceSection("Gmail", result.gmail) { item ->
        val subject = projectItemText(item, "subject") ?: "Sans objet"
        val from = projectItemText(item, "from")
        val snippet = projectItemText(item, "snippet")?.let(::clipProjectSnippet)
        subject to listOfNotNull(from, snippet)
            .joinToString(" — ").takeIf { it.isNotEmpty() }
    }
    ProjectSourceSection("Drive", result.drive) { item ->
        (projectItemText(item, "name") ?: "Sans nom") to
            projectItemText(item, "mime_type")
    }
    result.gaps.take(3).forEach { gap ->
        Text("Lacune : $gap", style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

/** Champ texte sûr d'une source (les valeurs non textuelles sont ignorées). */
private fun projectItemText(item: Map<String, Any?>, key: String): String? =
    (item[key] as? String)?.takeIf { it.isNotBlank() }

/** Borne un extrait pour le sous-titre, façon snippets serveur (≤ 140). */
private fun clipProjectSnippet(text: String): String =
    if (text.length > 140) text.take(140) + "…" else text

/**
 * Une source de la vue projet : titre avec compteur puis le contenu lié
 * ligne à ligne (le serveur renvoie déjà extraits bornés — pas de corps complet).
 */
@Composable
private fun ProjectSourceSection(
    title: String,
    items: List<Map<String, Any?>>,
    label: (Map<String, Any?>) -> Pair<String, String?>
) {
    if (items.isEmpty()) return
    AxonysSection(title = title, count = items.size) {
        Column(verticalArrangement = Arrangement.spacedBy(AxonysSpacing.xs)) {
            items.forEach { item ->
                val (headline, detail) = label(item)
                AxonysRow(title = headline, subtitle = detail)
            }
        }
    }
}

/**
 * Phase D — « Aujourd'hui » en bento : briefing vedette, tuiles Décisions /
 * Veilles / Urgente / Suivis agent. Chaque tuile mène à son écran ;
 * vide = rassure. Données pures (capturable), calculées par TodayCard.
 */
@Composable
fun BonjourBento(
    briefingText: String,
    urgentTasks: List<TaskItem>,
    awaitingProposals: Int,
    activeFollowUps: Int,
    activeWatches: Int,
    onOpenBriefing: () -> Unit,
    onOpenPriorities: (String?) -> Unit,
    // F4c : les décisions vivent dans le fil Discussion, plus de boîte.
    onOpenDecisions: () -> Unit,
    onOpenFollowUps: () -> Unit,
    onOpenSuivis: () -> Unit,
    upcomingEvent: LocalCalendarEvent? = null,
    calendarReadState: LocalCalendarReadState = LocalCalendarReadState.NOT_ENABLED,
    onOpenCalendarEvent: (LocalCalendarEvent) -> Unit = {},
    proactiveStatus: String? = null,
    onOpenAgentSettings: (() -> Unit)? = null
) {
    val allCalm = briefingText.isBlank() && urgentTasks.isEmpty() && awaitingProposals == 0 &&
        activeFollowUps == 0 && activeWatches == 0 && upcomingEvent == null &&
        calendarReadState != LocalCalendarReadState.READING &&
        calendarReadState != LocalCalendarReadState.UNAVAILABLE
    AxonysSection(title = "Aujourd’hui") {
        if (allCalm) {
            Column(verticalArrangement = Arrangement.spacedBy(AxonysSpacing.sm)) {
                AxonysCard {
                    AxonysEmptyState(
                        title = "Rien d’urgent",
                        subtitle = "Rien ne demande ton attention pour le moment."
                    )
                }
                proactiveStatus?.let {
                    AxonysRow(
                        title = "Activité proactive",
                        subtitle = it,
                        onClick = onOpenAgentSettings
                    )
                }
            }
            return@AxonysSection
        }
        Column(verticalArrangement = Arrangement.spacedBy(AxonysSpacing.sm)) {
            // Vedette : le briefing, en grand, chip d'état.
            AxonysCard(onClick = onOpenBriefing) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            "Briefing",
                            style = MaterialTheme.typography.labelLarge,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        Text(
                            if (briefingText.isBlank()) "Pas encore arrivé — il vient le matin."
                            else briefingText.take(140),
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.SemiBold,
                            maxLines = 3,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                    Spacer(modifier = Modifier.width(AxonysSpacing.sm))
                    AxonysStatusChip(
                        text = if (briefingText.isBlank()) "En attente" else "Reçu",
                        tone = if (briefingText.isBlank()) AxonysTone.Neutral else AxonysTone.Success
                    )
                }
            }
            upcomingEvent?.let { event ->
                AxonysCard(onClick = { onOpenCalendarEvent(event) }) {
                    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        Text(
                            "Prochain rendez-vous · agenda de cet appareil",
                            style = MaterialTheme.typography.labelLarge,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        Text(
                            event.title,
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.SemiBold,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis
                        )
                        Text(
                            localCalendarEventTime(event.start),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            }
            if (calendarReadState == LocalCalendarReadState.READING) {
                AxonysRow(title = "Lecture de l’agenda local…", subtitle = "Aucun événement n’est transmis.")
            } else if (calendarReadState == LocalCalendarReadState.UNAVAILABLE) {
                AxonysRow(title = "Agenda local indisponible", subtitle = "Aucune disponibilité n’est déduite.")
            }
            Row(horizontalArrangement = Arrangement.spacedBy(AxonysSpacing.sm)) {
                if (awaitingProposals > 0) {
                    BentoTile(
                        number = awaitingProposals.toString(),
                        label = if (awaitingProposals == 1) "décision" else "décisions",
                        tone = AxonysTone.Warning,
                        onClick = onOpenDecisions,
                        modifier = Modifier.weight(1f)
                    )
                }
                if (activeWatches > 0) {
                    BentoTile(
                        number = activeWatches.toString(),
                        label = if (activeWatches == 1) "veille" else "veilles",
                        tone = AxonysTone.Info,
                        onClick = onOpenSuivis,
                        modifier = Modifier.weight(1f)
                    )
                }
            }
            urgentTasks.firstOrNull()?.let { top ->
                BentoTile(
                    // Échelle explicite (audit UI v14) : un score sans bornes
                    // ne dit rien — /100 comme dans l'écran Priorités.
                    number = "${(top.score ?: 0.0).toInt()}/100",
                    label = (top.name ?: "Sans titre") + " — priorité la plus haute",
                    tone = if (top.urgency >= 8) AxonysTone.Error else AxonysTone.Neutral,
                    onClick = { onOpenPriorities(top.id?.toString()) },
                    modifier = Modifier.fillMaxWidth()
                )
            }
            if (activeFollowUps > 0) {
                AxonysRow(
                    title = if (activeFollowUps == 1) "1 suivi en cours" else "$activeFollowUps suivis en cours",
                    subtitle = "Pilotables en dialogue",
                    onClick = onOpenFollowUps
                )
            }
            proactiveStatus?.let {
                AxonysRow(
                    title = "Activité proactive",
                    subtitle = it,
                    onClick = onOpenAgentSettings
                )
            }
        }
    }
}

private fun localCalendarEventTime(timestamp: Long): String {
    val eventCalendar = Calendar.getInstance().apply { timeInMillis = timestamp }
    val nowCalendar = Calendar.getInstance()
    val tomorrowCalendar = Calendar.getInstance().apply {
        add(Calendar.DAY_OF_YEAR, 1)
    }
    val dayLabel = when {
        eventCalendar.get(Calendar.YEAR) == nowCalendar.get(Calendar.YEAR) &&
            eventCalendar.get(Calendar.DAY_OF_YEAR) == nowCalendar.get(Calendar.DAY_OF_YEAR) -> "Aujourd’hui"
        eventCalendar.get(Calendar.YEAR) == tomorrowCalendar.get(Calendar.YEAR) &&
            eventCalendar.get(Calendar.DAY_OF_YEAR) == tomorrowCalendar.get(Calendar.DAY_OF_YEAR) -> "Demain"
        else -> java.text.SimpleDateFormat("EEE d MMM", java.util.Locale.FRENCH)
            .format(java.util.Date(timestamp))
    }
    val time = java.text.DateFormat.getTimeInstance(
        java.text.DateFormat.SHORT,
        java.util.Locale.FRENCH
    ).format(java.util.Date(timestamp))
    return "$dayLabel · $time"
}

/** Tuile bento : un chiffre, un libellé, une pastille de sens. */
@Composable
fun BentoTile(
    number: String,
    label: String,
    tone: AxonysTone,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    AxonysCard(onClick = onClick, modifier = modifier) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    number,
                    style = MaterialTheme.typography.headlineSmall,
                    fontWeight = FontWeight.Bold,
                    maxLines = 1
                )
                Text(
                    label,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
            }
            // Icône chevron au lieu du chip redondant (Phase 4 Identité)
            Icon(
                imageVector = Icons.Default.ChevronRight,
                contentDescription = "Ouvrir",
                tint = toneContainer(tone),
                modifier = Modifier.size(20.dp).padding(end = 8.dp)
            )
        }
    }
}

/**
 * Phase D — carte « Aujourd'hui » : calcule depuis le ViewModel, délègue
 * le rendu au bento pur.
 */
@Composable
private fun TodayCard(
    viewModel: MainViewModel,
    onNavigateToPage: (Int) -> Unit,
    onOpenBriefing: () -> Unit,
    onOpenCalendarEvent: (LocalCalendarEvent) -> Unit
) {
    val briefingText = (viewModel.threadMessages["briefing"]?.lastOrNull { !it.isUser }?.text
        as String?)?.trim().orEmpty()
    val urgentTasks = viewModel.prioritizedTasks
        .filter { it.status == "pending" }
        .sortedWith(compareByDescending<TaskItem> { it.urgency }.thenByDescending { it.score ?: 0.0 })
        .take(3)
    val mainChatMessages = viewModel.mainChatDisplayMessages
    val awaitingProposals = awaitingDecisionCount(mainChatMessages)
    val activeFollowUps = viewModel.agentResponsibilities.count {
        it.status == "active" || it.status == "waiting_for_user" || it.status == "planning"
    }
    val activeWatches = viewModel.webWatches.count { it.status == "active" }
    val readiness = viewModel.agentReadiness
    val proactiveJob = viewModel.agentActivity.jobs.firstOrNull { it.type == "proactive_reasoning" }
    val proactiveUpdatedAt = proactiveJob?.updated_at?.let(TaskDeadlineCodec::display)
    val proactiveStatus = when {
        !viewModel.agentSettingsLoaded -> "État de l’agent non confirmé."
        !viewModel.cloudAgentEnabled -> "Agent en pause. Active-le dans les Réglages pour recevoir des initiatives."
        viewModel.agentStatusMessage?.startsWith("Activité indisponible") == true -> "Activité de l’agent indisponible. Réessaie après reconnexion."
        readiness == null -> "État du service cloud non confirmé ; prochaine analyse inconnue."
        !readiness.delivery_enabled -> "Le service cloud est en pause globale."
        !readiness.background_enabled -> "Les tâches de fond sont désactivées sur le serveur."
        !readiness.proactive_reasoning_enabled -> "L’analyse proactive est désactivée sur le serveur."
        readiness.shadow_mode -> proactiveJob?.takeIf { it.shadow == "true" }?.reason
            ?.takeIf(String::isNotBlank)?.let { "Observation sans publication : $it" }
            ?: "Serveur en observation : les analyses ne publient pas de suggestion."
        proactiveJob == null -> "Analyse activée, mais aucune vérification n’est enregistrée pour ce compte. Google est facultatif."
        proactiveJob.status == "pending" || proactiveJob.status == "retry" -> "Analyse en attente."
        proactiveJob.status == "running" -> "Analyse en cours."
        proactiveJob.status == "dead" -> "La dernière analyse a échoué. Consulte l’activité de l’agent dans les Réglages."
        proactiveJob.skip_reason != null -> AgentRuntimePolicy.skipExplanation(proactiveJob.skip_reason)
        proactiveJob.shadow == "true" -> "Observation, sans publication : ${proactiveJob.reason?.takeIf(String::isNotBlank) ?: "aucune suggestion n’a été envoyée"}."
        (proactiveJob.proposals_created?.toIntOrNull() ?: 0) > 0 -> {
            val count = proactiveJob.proposals_created?.toIntOrNull() ?: 0
            "$count suggestion${if (count == 1) "" else "s"} créée${if (count == 1) "" else "s"}${proactiveJob.reason?.takeIf(String::isNotBlank)?.let { " : $it" } ?: "."}"
        }
        proactiveJob.status == "completed" -> "Dernière analyse : ${proactiveJob.reason?.takeIf(String::isNotBlank) ?: "aucune suggestion pertinente"}."
        else -> "Dernière analyse : ${AgentRuntimePolicy.statusLabel(proactiveJob.status)}."
    }
    val proactiveStatusWithTime = buildList {
        add(proactiveStatus)
        if (proactiveUpdatedAt != null) add("Dernière mise à jour : $proactiveUpdatedAt")
        if (viewModel.cloudAgentEnabled) readiness?.next_proactive_window_at
            ?.let(TaskDeadlineCodec::display)?.let {
            add("Prochaine fenêtre estimée : $it")
        }
    }.joinToString(" · ")

    BonjourBento(
        briefingText = briefingText,
        urgentTasks = urgentTasks,
        awaitingProposals = awaitingProposals,
        activeFollowUps = activeFollowUps,
        activeWatches = activeWatches,
        upcomingEvent = viewModel.upcomingLocalCalendarEvent,
        calendarReadState = viewModel.localCalendarReadState,
        proactiveStatus = proactiveStatusWithTime,
        onOpenAgentSettings = if (!viewModel.cloudAgentEnabled) {
            { viewModel.openOverlay(AxonysOverlay.AGENT) }
        } else null,
        onOpenBriefing = onOpenBriefing,
        onOpenPriorities = { taskId ->
            taskId?.let(viewModel::focusTask)
            onNavigateToPage(2)
        },
        // Les décisions et responsabilités sont pilotées dans la Discussion,
        // toujours depuis le fil principal (pas depuis les Réglages).
        onOpenDecisions = {
            val proposalId = latestPendingDecisionId(mainChatMessages)
            if (proposalId != null) viewModel.focusProposalInMainChat(proposalId)
            else viewModel.loadThreadHistory("main")
            onNavigateToPage(1)
        },
        onOpenFollowUps = {
            viewModel.loadThreadHistory("main")
            onNavigateToPage(1)
        },
        onOpenSuivis = { viewModel.openOverlay(AxonysOverlay.SUIVIS, segment = 1) },
        onOpenCalendarEvent = onOpenCalendarEvent
    )
}

@Composable
fun FeatureNode(index: Int, value: Float) {
    val name = featureLabels.getOrElse(index) { "FEATURE_$index" }
    val isActive = Math.abs(value) > 0.05f
    val accentColor = MaterialTheme.colorScheme.primary
    val color = if (isActive) accentColor else Color.Gray.copy(alpha = 0.2f)
    
    Surface(
        modifier = Modifier
            .aspectRatio(1f)
            .clip(RoundedCornerShape(10.dp)),
        color = if (isActive) MaterialTheme.colorScheme.surfaceContainerHigh else MaterialTheme.colorScheme.surfaceContainerLow,
        border = BorderStroke(0.5.dp, if (isActive) color.copy(alpha = 0.55f) else MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.35f))
    ) {
        Column(
            modifier = Modifier.padding(2.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center
        ) {
            Text(
                text = name,
                fontSize = 8.sp,
                fontWeight = FontWeight.Bold,
                fontFamily = FontFamily.Monospace,
                color = if (isActive) color else MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
                textAlign = TextAlign.Center
            )
            Text(
                text = String.format("%.2f", value),
                fontSize = 11.sp,
                fontWeight = FontWeight.Black,
                fontFamily = FontFamily.Monospace,
                color = if (isActive) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.onSurfaceVariant
            )
            
            if (isActive) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth(0.5f)
                        .height(1.dp)
                        .background(color.copy(alpha = 0.5f))
                )
            }
        }
    }
}
