package com.axonys.ai

// Modèles de données communs

import java.util.UUID
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.TimeZone

enum class ThemeMode {
    SYSTEM,
    LIGHT,
    DARK,
    BLUE,
    VIOLET,
    GREEN,
    TURQUOISE,
    ROSE
}

/** Libellé d'un thème dans les réglages (ordre d'affichage = ordre enum). */
val ThemeMode.label: String
    get() = when (this) {
        ThemeMode.SYSTEM -> "Thème Système"
        ThemeMode.LIGHT -> "Mode Clair"
        ThemeMode.DARK -> "Mode Sombre"
        ThemeMode.BLUE -> "Bleu nuit"
        ThemeMode.VIOLET -> "Violet"
        ThemeMode.GREEN -> "Vert clair"
        ThemeMode.TURQUOISE -> "Turquoise"
        ThemeMode.ROSE -> "Rose clair"
    }

data class AxonysChatMessage(
    val text: String = "", 
    val isUser: Boolean = false, 
    val isError: Boolean = false,
    val isThinking: Boolean = false,
    val isToolRunning: Boolean = false,
    val currentTool: String? = null,
    val isNew: Boolean = false,
    val imageResult: String? = null,
    val id: String? = UUID.randomUUID().toString(),
    val serverId: Int? = null,
    val isAgentProposal: Boolean = false,
    val isAxonProposal: Boolean = false,
    val agentProposalId: String? = null,
    val agentProposalType: String? = null,
    val agentProposalExpiresAt: String? = null,
    val agentProposalArguments: Map<String, Any?> = emptyMap(),
    val agentProposalStatus: String? = null,
    val agentProposalResultSummary: String? = null,
    val agentProposalReversible: Boolean? = null,
    // ISO création serveur (ancrage chronologique F4b uniquement, hors
    // equals/hashCode comme sentAt).
    val agentProposalCreatedAt: String? = null,
    val canConfirmAgentProposal: Boolean = false,
    val isProposalConfirming: Boolean = false,
    val preparedPlan: List<String>? = null,
    val preparedDraft: String? = null,
    val isProposalPreparing: Boolean = false,
    // ISO serveur d'origine (affichage uniquement, hors equals/hashCode).
    val sentAt: String? = null,
    // Création locale en millis (Room `timestamp` au round-trip, hors
    // equals/hashCode comme sentAt) : ancre les échanges 100 % locaux
    // (réponse locale, offline jamais synchronisé) dans l'ordre du fil.
    // Null = tout frais (fin de fil, comportement historique).
    val localCreatedAt: Long? = null,
    // File d'envoi visible : message en attente de connexion (transitoire,
    // persisté pour survivre au redémarrage, jamais envoyé deux fois).
    val pendingSend: Boolean = false
) {
    override fun equals(other: Any?): Boolean {
        if (this === other) return true
        if (other !is AxonysChatMessage) return false

        val thisText = (text as String?) ?: ""
        val otherText = (other.text as String?) ?: ""
        if (thisText != otherText) return false

        if (isUser != other.isUser) return false
        if (isError != other.isError) return false
        if (isThinking != other.isThinking) return false
        if (isToolRunning != other.isToolRunning) return false
        if (currentTool != other.currentTool) return false
        if (isNew != other.isNew) return false
        if (imageResult != other.imageResult) return false
        if (id != other.id) return false
        if (serverId != other.serverId) return false
        if (isAgentProposal != other.isAgentProposal) return false
        if (isAxonProposal != other.isAxonProposal) return false
        if (agentProposalId != other.agentProposalId) return false
        if (agentProposalType != other.agentProposalType) return false
        if (agentProposalExpiresAt != other.agentProposalExpiresAt) return false
        if (agentProposalStatus != other.agentProposalStatus) return false
        if (agentProposalResultSummary != other.agentProposalResultSummary) return false
        if (agentProposalReversible != other.agentProposalReversible) return false
        if (canConfirmAgentProposal != other.canConfirmAgentProposal) return false
        if (isProposalConfirming != other.isProposalConfirming) return false

        if (agentProposalArguments != other.agentProposalArguments) return false

        if (preparedPlan != other.preparedPlan) return false
        if (preparedDraft != other.preparedDraft) return false
        if (isProposalPreparing != other.isProposalPreparing) return false

        return true
    }

    override fun hashCode(): Int {
        val safeText = (text as String?) ?: ""
        var result = safeText.hashCode()
        result = 31 * result + isUser.hashCode()
        result = 31 * result + isError.hashCode()
        result = 31 * result + isThinking.hashCode()
        result = 31 * result + isToolRunning.hashCode()
        result = 31 * result + (currentTool?.hashCode() ?: 0)
        result = 31 * result + isNew.hashCode()
        result = 31 * result + (imageResult?.hashCode() ?: 0)
        result = 31 * result + (id?.hashCode() ?: 0)
        result = 31 * result + (serverId?.hashCode() ?: 0)
        result = 31 * result + isAgentProposal.hashCode()
        result = 31 * result + isAxonProposal.hashCode()
        result = 31 * result + (agentProposalId?.hashCode() ?: 0)
        result = 31 * result + (agentProposalType?.hashCode() ?: 0)
        result = 31 * result + (agentProposalExpiresAt?.hashCode() ?: 0)
        result = 31 * result + (agentProposalStatus?.hashCode() ?: 0)
        result = 31 * result + (agentProposalResultSummary?.hashCode() ?: 0)
        result = 31 * result + (agentProposalReversible?.hashCode() ?: 0)
        result = 31 * result + canConfirmAgentProposal.hashCode()
        result = 31 * result + isProposalConfirming.hashCode()
        result = 31 * result + agentProposalArguments.hashCode()
        result = 31 * result + (preparedPlan?.hashCode() ?: 0)
        result = 31 * result + (preparedDraft?.hashCode() ?: 0)
        result = 31 * result + isProposalPreparing.hashCode()
        return result
    }
}

fun AxonysChatMessage.sanitize(): AxonysChatMessage {
    val rawText = text as String?
    @Suppress("UNCHECKED_CAST")
    val rawArgs = agentProposalArguments as Map<String, Any?>?
    val needsFix = rawText == null || rawArgs == null || id == null
    return if (needsFix) {
        copy(
            text = rawText ?: "",
            agentProposalArguments = rawArgs ?: emptyMap(),
            id = id?.takeIf { it.isNotBlank() } ?: UUID.randomUUID().toString()
        )
    } else this
}

@JvmName("sanitizeChatMessages")
fun List<AxonysChatMessage>.sanitize(): List<AxonysChatMessage> = map { it.sanitize() }

/**
 * Fusion sûre d'un historique distant avec la copie locale.
 *
 * Règle de fiabilité : un distant vide ne prouve jamais que le thread est vide
 * (mauvaise clé d'identité, suppression serveur, incident réseau). Dans ce cas on
 * conserve la copie locale telle quelle et l'appelant ne doit ni vider Room ni
 * réécrire le cache prefs.
 *
 * Sinon on garde l'ordre serveur puis on entrelace les messages locaux non
 * synchronisés (sans serverId, hors états transitoires) à leur place
 * chronologique (instant serveur, sinon création locale, sinon fin), sans
 * doublon. Avant : les locaux 100 % locaux restaient collés en fin de fil,
 * même plus anciens que l'historique synchronisé ensuite.
 */
fun mergeThreadHistories(
    local: List<AxonysChatMessage>,
    remote: List<AxonysChatMessage>,
    pendingDeletedServerIds: Set<Int> = emptySet()
): List<AxonysChatMessage> {
    val effectiveRemote = if (pendingDeletedServerIds.isEmpty()) remote
        else remote.filter { it.serverId == null || it.serverId !in pendingDeletedServerIds }
    if (effectiveRemote.isEmpty() && remote.isNotEmpty() && pendingDeletedServerIds.isNotEmpty()) {
        // Le remote entier était composé de messages supprimés en attente de purge serveur.
        // On conserve les locaux non synchronisés.
        return local.filter { msg ->
            !msg.isError && !msg.isThinking && !msg.isToolRunning &&
                msg.serverId == null &&
                (msg.text as String?).orEmpty().isNotBlank()
        }
    }
    if (effectiveRemote.isEmpty()) return local
    val remoteKeys = effectiveRemote.map { it.serverId?.toString() ?: it.id }.toSet()
    val unsynced = local.filter { msg ->
        !msg.isError && !msg.isThinking && !msg.isToolRunning &&
            msg.serverId == null &&
            (msg.id !in remoteKeys) &&
            (msg.text as String?).orEmpty().isNotBlank()
    }
    if (unsynced.isEmpty()) return effectiveRemote
    val merged = effectiveRemote.toMutableList()
    for (msg in unsynced) {
        val instant = chatMessageOrderInstant(msg)
        val at = merged.indexOfFirst { chatMessageOrderInstant(it) > instant }
            .takeIf { it >= 0 } ?: merged.size
        merged.add(at, msg)
    }
    return merged
}

/** Nombre de briefings distincts conservés dans le fil local « briefing ». */
const val BRIEFING_HISTORY_LIMIT = 14

/** Clé de comparaison d'un briefing : les copies injectées au clic portent
 *  « 🔔 **titre** » devant le même contenu que la copie propre du worker.
 *  On neutralise ces marqueurs pour reconnaître les doublons exacts. */
fun briefingTextKey(value: Any?): String = (value as? String).orEmpty()
    .replace("🔔", " ")
    .replace("**", " ")
    .replace(Regex("\\s+"), " ")
    .trim()

private val INJECTED_BRIEFING = Regex(
    "^\\s*🔔\\s*\\*\\*(.*?)\\*\\*\\s*\\n?(.*)$",
    RegexOption.DOT_MATCHES_ALL
)

/** Retire l'habillage « 🔔 **titre** » des anciennes copies injectées pour
 *  retrouver le texte d'un briefing cloud (« titre », ligne vide, corps). */
fun cleanBriefingText(value: String): String {
    val match = INJECTED_BRIEFING.find(value) ?: return value
    val title = match.groupValues[1].trim()
    val body = match.groupValues[2].trim()
    return if (body.isBlank()) title else "$title\n\n$body"
}

/**
 * Ne garde qu'une copie par texte de briefing (la plus récente) et borne
 * l'historique aux [keep] derniers messages. Les messages utilisateur sont
 * conservés tels quels. Les copies « 🔔 » cèdent leur place au texte propre
 * quand il existe, sans changer la position du message le plus récent.
 */
fun dedupeBriefingMessages(
    messages: List<AxonysChatMessage>,
    keep: Int = BRIEFING_HISTORY_LIMIT
): List<AxonysChatMessage> {
    if (messages.isEmpty()) return messages
    val lastIndexByKey = LinkedHashMap<String, Int>()
    val cleanTextByKey = HashMap<String, String>()
    messages.forEachIndexed { index, message ->
        if (message.isUser) return@forEachIndexed
        val text = (message.text as? String).orEmpty()
        val key = briefingTextKey(text)
        if (key.isBlank()) return@forEachIndexed
        lastIndexByKey[key] = index
        if (!text.trimStart().startsWith("🔔")) cleanTextByKey[key] = text
    }
    val deduped = messages.mapIndexedNotNull { index, message ->
        if (message.isUser) return@mapIndexedNotNull message
        val text = (message.text as? String).orEmpty()
        val key = briefingTextKey(text)
        if (key.isBlank() || lastIndexByKey[key] != index) return@mapIndexedNotNull null
        val clean = cleanTextByKey[key] ?: cleanBriefingText(text)
        if (clean != text) message.copy(text = clean) else message
    }
    return if (keep > 0 && deduped.size > keep) deduped.takeLast(keep) else deduped
}

/** Instant d'ordre d'un message : serveur, sinon création locale, sinon
 *  fin de fil (comportement historique pour les tout frais). */
fun chatMessageOrderInstant(message: AxonysChatMessage): java.time.Instant {
    chatMessageInstant(message)?.let { return it }
    message.localCreatedAt?.let {
        return runCatching { java.time.Instant.ofEpochMilli(it) }
            .getOrDefault(java.time.Instant.MAX)
    }
    return java.time.Instant.MAX
}

/** Instant d'ancrage d'un message : sentAt serveur pour la conversation,
 *  created_at serveur pour les cartes de décision. Null si absent ou non
 *  ISO (locaux Room/prefs non synchronisés) : l'appelant conserve alors
 *  l'ordre d'origine. Jamais d'exception. */
fun chatMessageInstant(message: AxonysChatMessage): java.time.Instant? {
    val raw = (if (message.isAgentProposal) message.agentProposalCreatedAt else message.sentAt)
        ?.trim().orEmpty()
    if (raw.isEmpty()) return null
    return runCatching { java.time.Instant.parse(raw) }.getOrNull()
}

/** Ancre d'ordre d'un message conversationnel : sentAt serveur, sinon
 *  création locale (Room/prefs legacy). Null = aucune date fiable. */
private fun messageAnchor(message: AxonysChatMessage): java.time.Instant? {
    chatMessageInstant(message)?.let { return it }
    if (message.isAgentProposal) return null
    return message.localCreatedAt?.let {
        runCatching { java.time.Instant.ofEpochMilli(it) }.getOrNull()
    }
}

/**
 * Ancrage chronologique F4b/E1 : cartes intercalées à leur date de création
 * parmi les messages, au lieu du bloc en bas. Tri stable : à instant égal,
 * messages avant cartes, puis ordre d'entrée (le pré-tri triage des cartes
 * sert de tiebreak entre elles).
 *
 * Barrière E1 : si un message n'a aucune date fiable, l'ordre est
 * indécidable — les cartes restent alors toutes en queue (jamais au-dessus
 * d'une conversation qu'on ne sait pas situer). Sans ça, une salle legacy
 * (sentAt NULL) place toutes les cartes datées au-dessus de TOUT le fil :
 * le « mur de propositions » en haut.
 */
fun mergeChatChronological(
    messages: List<AxonysChatMessage>,
    cards: List<AxonysChatMessage>
): List<AxonysChatMessage> {
    if (cards.isEmpty()) return messages
    if (messages.isEmpty()) return cards
    if (messages.any { messageAnchor(it) == null }) return messages + cards
    val max = java.time.Instant.MAX
    val items: List<Triple<java.time.Instant, Int, AxonysChatMessage>> =
        messages.map { Triple(messageAnchor(it) ?: max, 0, it) } +
            cards.map { Triple(chatMessageInstant(it) ?: max, 1, it) }
    return items.sortedWith(compareBy({ it.first }, { it.second })).map { it.third }
}


data class TaskItem(
    val due_at: String? = null,
    val id: Int? = null,
    @Transient val localId: String = UUID.randomUUID().toString(),
    val name: String? = "Sans titre",
    val score: Double? = 0.0,
    val status: String? = "pending",
    val urgency: Int = 5,
    val importance: Int = 5,
    val duration: Int = 5,
    val envy: Int = 5,
    val energy: Int = 5,
    val reminder_minutes_before: Int = 15,
    val repeat_rule: String? = null,
    val repeat_until: String? = null
) {
    override fun equals(other: Any?): Boolean {
        if (this === other) return true
        if (other !is TaskItem) return false
        if (id != other.id) return false
        val thisLocalId = (localId as String?) ?: ""
        val otherLocalId = (other.localId as String?) ?: ""
        if (thisLocalId != otherLocalId) return false
        if (name != other.name) return false
        if (due_at != other.due_at) return false
        if (status != other.status) return false
        return true
    }

    override fun hashCode(): Int {
        var result = id?.hashCode() ?: 0
        val safeLocalId = (localId as String?) ?: ""
        result = 31 * result + safeLocalId.hashCode()
        result = 31 * result + (name?.hashCode() ?: 0)
        result = 31 * result + (due_at?.hashCode() ?: 0)
        result = 31 * result + (status?.hashCode() ?: 0)
        return result
    }
}

fun TaskItem.sanitize(): TaskItem {
    val rawLocalId = localId as String?
    val needsFix = rawLocalId == null || name == null || status == null
    return if (needsFix) {
        copy(
            localId = rawLocalId ?: UUID.randomUUID().toString(),
            name = name ?: "Sans titre",
            status = status ?: "pending"
        )
    } else this
}

@JvmName("sanitizeTaskItems")
fun List<TaskItem>.sanitize(): List<TaskItem> = map { it.sanitize() }

data class ThreadResponse(val threads: List<String>)

/**
 * Navigation temporelle : le retour suit l'historique réel des écrans
 * visités (comme un navigateur), pas une hiérarchie fixe. Retourne la page
 * cible, ou -1 pour quitter (double appui géré par l'appelant).
 */
fun backNavigationTarget(visited: List<Int>, current: Int, home: Int = 1): Int {
    if (current == home) return -1
    val trimmed = visited.dropLastWhile { it == current }
    return trimmed.lastOrNull() ?: home
}

/**
 * Métadonnées locales d'un canal : titre affiché, personnalisé ou non.
 * `titled` = le modèle a déjà proposé un titre (une seule demande par canal) ;
 * `custom` = renommé par l'utilisateur (jamais écrasé ensuite).
 */
data class ThreadMeta(
    val title: String = "Nouveau canal",
    val custom: Boolean = false,
    val titled: Boolean = false
)

/** Nom affiché d'un canal : titre IA/personnalisé, sinon identifiant lisible. */
fun resolveThreadDisplayName(threadId: String, metas: Map<String, ThreadMeta>): String {
    if (threadId == "main") return "Axonys"
    metas[threadId]?.title?.takeIf { it.isNotBlank() }?.let { return it }
    return threadId.replace("_", " ").replaceFirstChar { it.uppercase() }
}

data class SuggestThreadTitleRequest(val text: String)
data class SuggestThreadTitleResponse(val title: String)

data class AxonysNotification(val title: String, val message: String, val timestamp: String? = null, val id: Int? = null)

data class NotificationResponse(val notifications: List<AxonysNotification>)

data class AgentNotificationItem(
    val id: String,
    val type: String,
    val title: String,
    val message: String,
    val created_at: String? = null,
    val responsibility_id: String? = null
)

data class AgentNotificationsResponse(val notifications: List<AgentNotificationItem>)
data class AgentProposalItem(
    val id: String,
    val type: String,
    val arguments: Map<String, Any?> = emptyMap(),
    val status: String,
    val prepared_steps: List<String> = emptyList(),
    val result_summary: String? = null,
    val result_task_count: Int? = null,
    val reversible: Boolean? = null,
    val expires_at: String? = null,
    val created_at: String? = null
)
data class AgentProposalsResponse(
    val proposals: List<AgentProposalItem> = emptyList(),
    val actions_enabled: Boolean = false
)
data class AgentProposalFeedbackRequest(val label: String)
data class LocalTriageDecisionRequest(val decision: String, val score: Float)
data class EmailCandidate(
    val id: String,
    val title: String = "",
    val content: String = "",
    val source: String = "gmail",
    val source_reference: String? = null,
    val confidence: Float = 0f,
    val related_refs: List<String> = emptyList()
)
data class EmailCandidatesResponse(val candidates: List<EmailCandidate> = emptyList())
data class EmailCandidateDecisionRequest(val decision: String, val score: Float)
data class SnoozeProposalRequest(val duration_minutes: Int)
data class AgentProposalFeedbackCount(val source: String, val label: String, val count: Int)
data class DismissAllProposalsResponse(val status: String = "dismissed", val count: Int = 0)

/**
 * AXON Framework — Actions dynamiques inventées par le modèle.
 */

data class AxonProposal(
    val id: String,
    val action_type_id: String,
    val arguments: Map<String, Any?> = emptyMap(),
    val title: String? = null,
    val summary: String? = null,
    val reason: String? = null,
    val status: String,           // awaiting_confirmation, executed, failed, rejected, expired
    val expires_at: String?,
    val created_at: String?,
    val executed_at: String? = null,
    val result: Map<String, Any?>? = null,
    val error: String? = null,
    val ui_schema: AxonUiSchema? = null
)

data class AxonUiSchema(
    val action_type_id: String,
    val type_key: String,
    val version: Int,
    val title: String,
    val description: String,
    val schema: Any,  // Use Any to avoid KAPT issues with Map generics
    val ui_hints: AxonUiHints,
    val handler: String,
    val handler_caps: AxonHandlerCaps
)

data class AxonUiHints(
    val fields: List<AxonUiField>
)

data class AxonUiField(
    val name: String,
    val widget: String,           // text, textarea, select, date, datetime, checkbox, chips, email, number
    val label: String,
    val options: List<AxonSelectOption>? = null,
    val placeholder: String? = null,
    val required: Boolean = false,
    val helper_text: String? = null
)

data class AxonSelectOption(
    val value: String,
    val label: String
)

data class AxonHandlerCaps(
    val capability: String,
    val description: String
)

data class AxonProposalsResponse(
    val proposals: List<AxonProposal> = emptyList(),
    val actions_enabled: Boolean = false
)

data class AxonActionType(
    val action_type_id: String,
    val type_key: String,
    val version: Int,
    val scope: String,            // user_custom, global
    val schema: Any,  // Use Any to avoid KAPT issues with Map generics
    val ui_hints: AxonUiHints,
    val handler: String,
    val handler_config: AxonHandlerConfig? = null,
    val created_by_model: String,
    val created_at: String
)

data class AxonHandlerConfig(
    val capability: String,
    val description: String,
    val params_schema: Any  // Use Any to avoid KAPT issues
)

data class AxonTypesResponse(
    val types: List<AxonActionType>
)

data class AxonUiSchemaResponse(
    val action_type_id: String,
    val type_key: String,
    val version: Int,
    val title: String,
    val description: String,
    val schema: Any,  // Use Any to avoid KAPT issues
    val ui_hints: AxonUiHints,
    val handler: String,
    val handler_caps: AxonHandlerCaps
)

data class AxonConfirmRequest(
    val arguments: Map<String, Any?>
)

data class AxonSnoozeRequest(
    val duration_minutes: Int
)

data class AxonFeedbackRequest(
    val label: String
)

data class AxonExecutionResult(
    val status: String,           // success, error
    val result: Any? = null,
    val error: String? = null
)

/**
 * AXON : le modèle invente le type d'action et ses arguments. L'application
 * réutilise le modèle de proposition existant — aucun écran ni composant
 * dédié : `proposalDisplayTitle` lit déjà `arguments["title"]`.
 */
fun AxonProposal.toAgentProposalItem(): AgentProposalItem {
    // Le titre/résumé sont des champs d'affichage côté serveur : on les
    // ajoute à la copie d'affichage, jamais aux arguments envoyés au confirm.
    val displayArguments = buildMap<String, Any?> {
        putAll(arguments)
        title?.takeIf { it.isNotBlank() }?.let { put("title", it) }
        summary?.takeIf { it.isNotBlank() }?.let { put("summary", it) }
        reason?.takeIf { it.isNotBlank() }?.let { put("reason", it) }
        result?.get("task_id")?.let { put("result_task_id", it) }
    }
    return AgentProposalItem(
        id = id,
        type = action_type_id,
        arguments = displayArguments,
        // Vocabulaire commun avec les propositions historiques : un seul
        // rendu, donc un seul jeu de statuts.
        status = when (status) {
            "executed" -> "completed"
            "dismissed" -> "rejected"
            else -> status
        },
        result_summary = when (status) {
            "executed" -> axonResultSummary(result)
            "failed" -> error?.takeIf { it.isNotBlank() } ?: "Action non réalisée."
            "execution_unknown" -> "Résultat à vérifier avant toute nouvelle tentative."
            else -> null
        },
        expires_at = expires_at,
        created_at = created_at
    )
}

/** Compte uniquement les décisions réellement présentes dans le fil affiché. */
fun awaitingDecisionCount(visibleMessages: List<AxonysChatMessage>): Int =
    visibleMessages.count {
        it.isAgentProposal && it.agentProposalStatus == "awaiting_confirmation"
    }

/** Dernière décision affichée dans le fil, pour un saut depuis le résumé. */
fun latestPendingDecisionId(visibleMessages: List<AxonysChatMessage>): String? =
    visibleMessages.lastOrNull {
        it.isAgentProposal && it.agentProposalStatus == "awaiting_confirmation"
    }?.agentProposalId

/** Résultat humain d'une action AXON. Les identifiants restent des liens internes. */
fun axonResultSummary(result: Map<String, Any?>? = null): String = when {
    result?.containsKey("task_id") == true -> "Tâche créée dans Priorités."
    result?.containsKey("event_id") == true -> "Événement créé dans le calendrier."
    result?.containsKey("draft_id") == true -> "Brouillon créé."
    result?.containsKey("fact_id") == true -> "Mémoire mise à jour."
    result?.containsKey("results") == true -> "Résultats de recherche prêts."
    else -> "Action réalisée."
}

fun Any?.asAxonResultMap(): Map<String, Any?>? =
    (this as? Map<*, *>)?.entries?.mapNotNull { (key, value) ->
        (key as? String)?.let { it to value }
    }?.toMap()

/**
 * Titre humain d'une proposition par type (chat compact + inbox partagent
 * le même libellé). Inconnu = générique.
 */
fun agentProposalTitle(type: String, args: Map<String, Any?> = emptyMap()): String {
    if (type == "event_suggestion" && args.proposalText("email_action") == "newsletter_digest") {
        return "Bilan newsletter"
    }
    if (type == "event_suggestion" && args.proposalText("email_action") == "newsletter_followup") {
        return "Action suite newsletter"
    }
    return when (type) {
        "task_breakdown" -> "Découper une tâche"
        "calendar_agenda_prep" -> "Préparer un rendez-vous"
        "email_follow_up" -> "Suivi d’un e-mail"
        "commitment_follow_up" -> "Promesse à vérifier"
        "skill_preview" -> "Routine proposée"
        "web_digest" -> "Comparatif web"
        "day_replan" -> "Plan du jour"
        "workspace_draft" -> "Brouillon proposé"
        "event_suggestion" -> "Suggestion"
        "routine_tuning" -> "Réglage proposé"
        else -> "Suggestion Axonys"
    }
}

/**
 * Titre affiché d'une proposition : le contenu d'abord (sujet, routine,
 * tâche, question), le type en repli. Déterministe (jamais inventé par le
 * modèle) : chaque carte se distingue dans le fil et l'inbox.
 */
/**
 * Extrait une liste de strings depuis un champ JSON dans les arguments de proposition.
 * Retourne liste vide si le champ est absent, null ou invalide.
 */
fun Map<String, Any?>.proposalList(key: String): List<String> {
    val value = this[key]
    return when (value) {
        is String -> try {
            val parsed = com.google.gson.Gson().fromJson(value, Array<String>::class.java)
            parsed.toList()
        } catch (e: Exception) {
            emptyList()
        }
        is List<*> -> value.mapNotNull { it as? String }
        else -> emptyList()
    }
}

fun Map<String, Any?>.proposalText(key: String): String? =
    when (val value = this[key]) {
        is String -> value
        is Number -> value.toString().removeSuffix(".0")
        is Boolean -> value.toString()
        else -> null
    }

fun proposalDisplayTitle(type: String, args: Map<String, Any?> = emptyMap()): String {
    args.proposalText("title")?.takeIf { it.isNotBlank() }?.let { return it.take(80) }
    args.proposalText("subject")?.takeIf { it.isNotBlank() }?.let { return it.take(80) }
    args.proposalText("skill_name")?.takeIf { it.isNotBlank() }?.let { return it.take(80) }
    args.proposalText("task_title")?.takeIf { it.isNotBlank() }?.let { return it.take(80) }
    args.proposalText("question")?.takeIf { it.isNotBlank() }?.let { return it.take(80) }
    return agentProposalTitle(type, args)
}

/**
 * E1 — l'agent parle : complément d'action par type pour la phrase de
 * proposition du fil (« je te propose … »). Déterministe, jamais inventé
 * par le modèle ; l'élision de/d’ est portée ici, pas dans la phrase.
 */
fun proposalSpokenAction(type: String, args: Map<String, Any?> = emptyMap()): String {
    if (type == "event_suggestion" && args.proposalText("email_action") == "newsletter_digest") {
        return "de consulter ce bilan d'articles"
    }
    if (type == "event_suggestion" && args.proposalText("email_action") == "newsletter_followup") {
        return "d'envisager cette action"
    }
    return when (type) {
        "task_breakdown" -> "de découper cette tâche en étapes"
        "calendar_agenda_prep" -> "de préparer ce rendez-vous"
        "email_follow_up" -> "de préparer une réponse"
        "commitment_follow_up" -> "de vérifier cette promesse"
        "skill_preview" -> "d'activer cette routine"
        "web_digest" -> "de résumer ce que j’ai trouvé"
        "day_replan" -> "de replanifier ta journée"
        "workspace_draft" -> "de préparer ce brouillon"
        "event_suggestion" -> "d'en tenir compte"
        "routine_tuning" -> "d'appliquer ce réglage"
        else -> "d'en tenir compte"
    }
}

/** Sujet réel (args seulement) : null = le type n'a pas de contenu propre,
 *  on ne quote donc jamais un libellé générique « Découper une tâche ». */
private fun proposalSpokenSubject(args: Map<String, Any?>): String? =
    listOf("title", "subject", "skill_name", "task_title", "question")
        .firstNotNullOfOrNull { key -> args.proposalText(key)?.trim()?.takeIf { it.isNotBlank() }?.take(80) }

/**
 * E1 — phrase de conversation d'une proposition (bulle d'assistant du fil).
 * Consultative par construction : la phrase propose, les boutons tranchent.
 * Format : sujet ? sujet entre guillemets, puis la phrase d'action et la raison.
 */
fun proposalSpokenText(type: String, args: Map<String, Any?> = emptyMap()): String {
    // Newsletter / articles : l'agent présente le bilan directement avec sujets et articles
    if (type == "event_suggestion" && args.proposalText("email_action") == "newsletter_digest") {
        val title = args.proposalText("title") ?: "Newsletter"
        val summary = args.proposalText("summary")?.trim()?.takeIf { it.isNotBlank() }
        val topics = args.proposalList("topics")
        val articles = args.proposalList("article_titles")
        val actions = args.proposalList("suggested_actions")
        return buildString {
            append("« ").append(title).append(" » — ")
            append("je te propose de consulter ce bilan d'articles.")
            if (summary != null) append(' ').append(summary.take(400))
            if (topics.isNotEmpty()) append(" Thèmes : ").append(topics.joinToString(", "))
            if (articles.isNotEmpty()) append(" Articles : ").append(articles.joinToString("; "))
            if (actions.isNotEmpty()) append(" Actions suggérées : ").append(actions.joinToString(", "))
        }
    }
    // Action de suivi newsletter
    if (type == "event_suggestion" && args.proposalText("email_action") == "newsletter_followup") {
        val suggestedAction = args.proposalText("suggested_action") ?: ""
        val parentTitle = args.proposalText("title") ?: ""
        return buildString {
            append("« ").append(parentTitle).append(" » — ")
            append("je te propose d'envisager cette action : ").append(suggestedAction.take(300))
        }
    }
    // E-mail en compte-rendu (report) : le texte rédigé côté serveur EST le
    // message de l'agent dans le fil — pas une « proposition » à reformuler.
    if (type == "event_suggestion") {
        args.proposalText("summary")?.trim()?.takeIf { it.isNotBlank() }?.let { return it.take(600) }
    }
    val subject = proposalSpokenSubject(args)
    val reason = args.proposalText("reason")?.trim()?.takeIf { it.isNotBlank() }
    return buildString {
        if (subject != null) append("« ").append(subject).append(" » — ")
        append("je te propose ").append(proposalSpokenAction(type, args)).append('.')
        if (reason != null) {
            append(' ').append(reason)
            if (!reason.endsWith(".") && !reason.endsWith("!") && !reason.endsWith("?")) append('.')
        }
    }
}

/**
 * E1 — une ligne de reçu pour une décision tranchée : le fil garde la
 * trace (« fait ✓ »), la carte complète vit dans l'écran Décisions.
 */
fun proposalReceiptText(
    type: String,
    args: Map<String, Any?> = emptyMap(),
    status: String,
    resultSummary: String? = null
): String {
    val title = proposalDisplayTitle(type, args)
    val outcome = when (status) {
        "awaiting_confirmation" -> "à décider"
        "accepted" -> "en cours"
        "completed" -> "fait"
        "failed" -> "échoué"
        "rejected", "dismissed" -> "refusé"
        "expired" -> "expiré"
        "undone" -> "annulé"
        "snoozed" -> "reporté"
        else -> status
    }
    val summary = resultSummary?.trim()?.takeIf { it.isNotBlank() }
    return if (summary != null) "$title · $outcome — $summary" else "$title · $outcome"
}

/**
 * E1 — une proposition expirée (statut serveur, ou échéance dépassée en
 * attente depuis le cache) ne doit pas encombrer le fil ; l'historique
 * complet reste consultable dans l'écran Décisions.
 */
fun proposalFeedVisible(
    proposal: AgentProposalItem,
    now: java.time.Instant = java.time.Instant.now()
): Boolean {
    // E1 (durci) : le fil ne porte que les décisions EN ATTENTE — tranchées
    // (acceptée, refusée, ignorée, exécutée) ou expirées sortent du fil pour
    // ne plus le polluer ; leur trace reste dans l'écran Décisions.
    if (proposal.status == "expired") return false
    if (proposal.status != "awaiting_confirmation") return false
    val expires = proposal.expires_at?.trim()?.takeIf { it.isNotEmpty() }
        ?.let { runCatching { java.time.Instant.parse(it) }.getOrNull() } ?: return true
    return expires.isAfter(now)
}

/** Renvoie le lien de discussion du dernier résultat d'une veille seulement s'il est encore visible. */
fun latestVisibleWebWatchProposalId(
    watchId: String,
    proposals: List<AgentProposalItem>,
    now: java.time.Instant = java.time.Instant.now()
): String? {
    if (watchId.isBlank()) return null
    val latestResult = proposals.firstOrNull {
        it.type == "web_digest" && it.arguments.proposalText("watch_id") == watchId
    } ?: return null
    return latestResult.takeIf { proposalFeedVisible(it, now) }?.id
}

/** Index d'un message dans la LazyColumn du chat (en-têtes et espaces inclus). */
fun chatMessageListItemIndex(
    messageIndex: Int,
    messageCount: Int,
    hasUndoCard: Boolean,
    isLoading: Boolean
): Int? {
    if (messageIndex !in 0 until messageCount) return null
    val leadingItems = 1 + (if (hasUndoCard) 1 else 0) +
        (if (messageCount <= 3 && !isLoading) 1 else 0)
    return leadingItems + messageIndex
}

/**
 * Libellés humains des retours : jamais d'identifiants techniques
 * (email_follow_up, wrong_source…) face à l'utilisateur. Inconnu = tel quel.
 */
fun agentFeedbackSourceLabel(source: String): String = when (source) {
    "axonys" -> "Tâches Axonys"
    "google_calendar" -> "Google Calendar"
    "gmail" -> "Gmail"
    "google_drive" -> "Google Drive"
    "morning_briefing" -> "Briefing du matin"
    "task_breakdown" -> "Découpage de tâche"
    "calendar_agenda_prep" -> "Préparation de rendez-vous"
    "email_follow_up" -> "Suivi d’e-mail"
    "commitment_follow_up" -> "Suivi de promesse"
    "event_suggestion" -> "Suggestions d’événements"
    "day_replan" -> "Plan du jour"
    "skill_preview" -> "Routines"
    "routine_tuning" -> "Ajustements proposés"
    else -> source
}

fun agentFeedbackCounterLabel(label: String): String = when (label) {
    "useful" -> "Utile"
    "irrelevant" -> "Pas pertinent"
    "too_early" -> "Trop tôt"
    "already_done" -> "Déjà fait"
    "wrong_source" -> "Mauvaise source"
    "wrong_urgency" -> "Urgence incorrecte"
    else -> label
}

fun agentProposalOutcomeLabel(status: String): String = when (status) {
    "accepted" -> "Acceptées"
    "rejected", "dismissed" -> "Refusées/ignorées"
    "expired" -> "Expirées"
    "completed" -> "Terminées"
    "failed" -> "Échouées"
    else -> status
}

/** Statut de responsabilité en mots simples (carte de suivi du chat). */
fun responsibilityStatusLabel(status: String): String = when (status) {
    "planning" -> "Préparation"
    "active" -> "En cours"
    "paused" -> "En pause"
    "waiting_for_user" -> "En attente de toi"
    "completed" -> "Terminée"
    "failed" -> "À relancer"
    "cancelled" -> "Annulée"
    "expired" -> "Échue"
    else -> status
}

/**
 * Pourquoi la confirmation est impossible, en mots simples (jamais de bouton
 * mort sans explication). null = confirmable. Le cas le plus fréquent en
 * bêta : le flag serveur AGENT_MCP_ACTIONS_ENABLED resté à false.
 */
fun taskConfirmBlockedReason(
    mcpActionsEnabled: Boolean,
    cloudEnabled: Boolean,
    remindersEnabled: Boolean
): String? {
    if (!cloudEnabled) return "Agent cloud en pause : réactive-le pour confirmer."
    if (!remindersEnabled) return "Rappels de tâche désactivés : active-les dans les réglages."
    if (!mcpActionsEnabled) {
        return "Actions désactivées côté serveur : mets AGENT_MCP_ACTIONS_ENABLED=true " +
            "puis redémarre l’API."
    }
    return null
}

fun calendarConfirmBlockedReason(
    mcpActionsEnabled: Boolean,
    cloudEnabled: Boolean,
    calendarEnabled: Boolean
): String? {
    if (!cloudEnabled) return "Agent cloud en pause : réactive-le pour confirmer."
    if (!calendarEnabled) return "Préparation d’agenda désactivée : active-la dans les réglages."
    if (!mcpActionsEnabled) {
        return "Actions désactivées côté serveur : mets AGENT_MCP_ACTIONS_ENABLED=true " +
            "puis redémarre l’API."
    }
    return null
}
data class AgentProposalOutcomeCount(val status: String, val count: Int)
data class AgentEventEvaluationMetrics(
    val jobs: Int = 0,
    val failed: Int = 0,
    val events: Int = 0,
    val proposed: Int = 0,
    val shadow_jobs: Int = 0
)
data class AccountMetricsResponse(
    val period_days: Int = 30,
    val proposals: Map<String, Int> = emptyMap(),
    val feedback: Map<String, Int> = emptyMap(),
    val skill_runs: Map<String, Int> = emptyMap(),
    val sandbox: Map<String, Any?> = emptyMap(),
    val responsibilities: Map<String, Int> = emptyMap(),
    val jobs: Map<String, Int> = emptyMap(),
    val notifications: Map<String, Int> = emptyMap()
)
// T16b : profil de travail observé (compteurs déterministes, jamais d'inférence opaque).
data class WorkingProfileResponse(val profile: Map<String, Any?> = emptyMap())
data class AgentProposalFeedbackSummaryResponse(
    val period_days: Int = 30,
    val items: List<AgentProposalFeedbackCount> = emptyList(),
    val proposal_outcomes: List<AgentProposalOutcomeCount> = emptyList(),
    val event_evaluations: AgentEventEvaluationMetrics = AgentEventEvaluationMetrics()
)
data class AgentActionConfirmResponse(val status: String, val job_id: String)
data class PrepareCalendarEventRequest(
    val summary: String,
    val start: String,
    val end: String,
    val description: String = "",
    val reschedule_event_id: String? = null
)
data class PrepareCalendarEventResponse(
    val status: String,
    val summary: String,
    val start: String,
    val end: String,
    val reschedule_event_id: String? = null
)
data class SuggestResponsibilityRequest(val text: String)
data class SuggestResponsibilityResponse(val title: String, val outcome: String)

private val triageLabels = setOf(
    "useful", "irrelevant", "too_early", "already_done", "wrong_source", "wrong_urgency"
)

/**
 * Construit un échantillon d'apprentissage local (mini-modèle urgent/utile) :
 * labeling validé, titre borné, domaine expéditeur extrait ou vide. null si
 * inexploitable. Pur et testé : aucune dépendance Android ni réseau.
 */
fun buildTriageSample(
    userId: String,
    label: String,
    title: String,
    source: String,
    sender: String = "",
    hourOfDay: Int,
    dayOfWeek: Int
): TriageSampleEntity? {
    if (userId.isBlank() || label !in triageLabels) return null
    val cleanTitle = title.trim().take(160)
    if (cleanTitle.isEmpty()) return null
    val cleanSource = source.trim().take(64).ifEmpty { return null }
    if (hourOfDay !in 0..23 || dayOfWeek !in 1..7) return null
    val domain = sender.substringAfterLast("@", "")
        .takeWhile { it.isLetterOrDigit() || it == '.' || it == '-' }
        .trim().take(128)
    return TriageSampleEntity(
        id = java.util.UUID.randomUUID().toString(),
        userId = userId,
        label = label,
        title = cleanTitle,
        source = cleanSource,
        senderDomain = domain,
        hourOfDay = hourOfDay,
        dayOfWeek = dayOfWeek
    )
}
data class GenerateTaskStepsRequest(val proposal_id: String)
data class GenerateTaskStepsResponse(
    val steps: List<String> = emptyList(),
    val draft_preview: String? = null
)
data class AgentSettingsResponse(val settings: AgentSettings)
data class UsageBudgetResponse(val usage: UsageBudget)
data class UsageBudget(
    val budget_limit: Double = 100.0,
    val purchased_budget: Double = 0.0,
    val bonus_budget: Double = 0.0,
    val budget_reserved: Double = 0.0,
    val budget_consumed: Double = 0.0,
    val purchased_consumed: Double = 0.0,
    val budget_available: Double = 100.0,
    val usage_percent: Double = 0.0,
    val period_start: String = "",
    val period_end: String = "",
    val pricing_version: String = "v1",
    val plan: String = "free",
    val plan_expires_at: String? = null
)
data class AdRewardNonceResponse(val nonce: String, val expires_in_seconds: Int = 600)
data class AdRewardConsumeResponse(val reward: Map<String, Any?> = emptyMap(), val usage: UsageBudget? = null)
data class GooglePlayPurchaseRequest(val product_id: String, val purchase_token: String)
data class GooglePlayPurchaseResponse(val purchase: Map<String, Any?> = emptyMap(), val usage: UsageBudget? = null)
data class AgentSettings(
    val configured: Boolean = false,
    val enabled: Boolean,
    val timezone: String,
    val quiet_hours_start: String? = null,
    val quiet_hours_end: String? = null,
    val briefing_time: String = "08:00:00",
    val daily_notification_limit: Int = 5,
    val discrete_mode: Boolean = false,
    val scenarios: List<String> = emptyList(),
    val autonomy_level: String = "consultative",
    // 044 : style de notif « c'est fait » ; défaut sobre pour les vieux serveurs sans champ.
    val notif_style: String = "sobre"
)
data class AgentSettingsPatch(
    val clear_quiet_hours: Boolean? = null,
    val enabled: Boolean? = null,
    val timezone: String? = null,
    val quiet_hours_start: String? = null,
    val quiet_hours_end: String? = null,
    val briefing_time: String? = null,
    val daily_notification_limit: Int? = null,
    val discrete_mode: Boolean? = null,
    val scenarios: List<String>? = null,
    val autonomy_level: String? = null,
    val notif_style: String? = null
)
data class PushTokenRequest(val token: String, val platform: String = "android")
data class AgentActivityResponse(val jobs: List<AgentJobItem> = emptyList(), val notifications: List<AgentHistoryItem> = emptyList())
data class AgentResponsibilitiesResponse(val responsibilities: List<AgentResponsibility> = emptyList())
data class AgentResponsibilityResponse(val responsibility: AgentResponsibility)
data class CreateResponsibilityRequest(
    val title: String,
    val expected_outcome: String,
    val due_at: String? = null,
    val idempotency_key: String
)
data class ResponsibilityStepUpdateRequest(val completed: Boolean)
data class ResponsibilityAnswerRequest(val answer: String)
data class AgentResponsibility(
    val id: String,
    val title: String,
    val expected_outcome: String,
    val due_at: String? = null,
    val status: String,
    val plan_revision: Int = 1,
    val steps: List<AgentResponsibilityStep> = emptyList(),
    val failure_code: String? = null,
    val created_at: String? = null,
    val updated_at: String? = null,
    val completed_at: String? = null,
    val events: List<AgentResponsibilityEvent> = emptyList(),
    val verified_result: String? = null,
    val waiting_reason: String? = null
)
data class AgentResponsibilityStep(val id: String, val text: String, val completed: Boolean = false)
data class AgentResponsibilityEvent(val type: String, val summary: String, val created_at: String? = null)
data class AgentReadinessResponse(val status: String, val background_enabled: Boolean,
    val shadow_mode: Boolean, val delivery_enabled: Boolean,
    val proactive_reasoning_enabled: Boolean = false,
    val proactive_reasoning_interval_hours: Int = 2,
    val next_proactive_window_at: String? = null)
data class AgentJobItem(val id: String, val type: String, val status: String, val attempts: Int,
    val error_code: String? = null, val updated_at: String? = null, val skip_reason: String? = null,
    val shadow: String? = null, val reason: String? = null, val proposals_created: String? = null)
data class AgentHistoryItem(val id: String, val type: String, val title: String, val message: String,
    val status: String, val created_at: String? = null)
data class GoogleOAuthStartResponse(val authorization_url: String)
data class GoogleOAuthStatusResponse(val connected: Boolean, val scopes: List<String> = emptyList(), val sources: Map<String, OAuthSourceStatus>? = null)

data class OAuthSourceStatus(
    val granted: Boolean = false,
    val cursor_set: Boolean = false,
    val can_compose: Boolean = false,
    val can_write: Boolean = false
)

data class StreamChunk(
    val chunk: String? = null,
    val sentiment: String? = null,
    val tool_use: String? = null,
    val image_result: String? = null,
    val error: String? = null,
    val done: Boolean = false,
    val message_id: Int? = null,
    val user_message_id: Int? = null
)

data class ChatRequest(
    val prompt: String,
    val google_token: String? = null,
    val user_id: String,
    val user_name: String? = null,
    val lat: Double? = null,
    val lng: Double? = null,
    val thread_id: String? = "main",
    val mode: String? = null,
    val image_base64: String? = null,
    val timezone: String? = TimeZone.getDefault().id,
    val local_time: String? = SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.getDefault()).format(Date())
)

data class BackendToolRequest(
    val name: String,
    val arguments: Map<String, Any?> = emptyMap(),
    val google_token: String? = null
)

data class BackendToolResponse(val result: String)

data class ChatResponse(val response: String?, val text: String?, val image_result: String? = null, val sentiment: String? = "CALM")
data class GithubRelease(val tag_name: String, val html_url: String)

/**
 * Comparaison sémantique de versions ("v1.10.2" > "1.9.0").
 * Retourne true si [latestTag] est strictement plus récente que [current].
 * Inconnu/invalide = false (jamais de fausse alerte de mise à jour).
 */
fun isUpdateAvailable(latestTag: String, current: String): Boolean {
    fun parts(version: String): List<Int>? {
        val clean = version.trim().removePrefix("v").removePrefix("V").split("-", "+")[0]
        if (clean.isBlank()) return null
        val numbers = clean.split(".")
        if (numbers.isEmpty() || numbers.size > 4) return null
        return numbers.map { it.toIntOrNull() ?: return null }
    }
    val latest = parts(latestTag) ?: return false
    val installed = parts(current) ?: return false
    val width = maxOf(latest.size, installed.size)
    for (i in 0 until width) {
        val left = latest.getOrElse(i) { 0 }
        val right = installed.getOrElse(i) { 0 }
        if (left != right) return left > right
    }
    return false
}
data class HistoryItem(val text: String, val isUser: Boolean, val id: Int? = null, val timestamp: String? = null)
data class HistoryResponse(val history: List<HistoryItem>)

/**
 * Formate un timestamp ISO serveur pour l'affichage (« 17:45 » le jour même,
 * « 04/10 17:45 » sinon). null si absent ou illisible : on masque, on n'invente pas.
 */
private fun parseIsoToMillis(iso: String?): Long? {
    if (iso.isNullOrBlank()) return null
    val cleaned = iso.trim().replace(Regex("(\\.\\d+)(?=[+-]\\d{2}:?\\d{2}$|Z$)"), "")
    val normalized = if (cleaned.endsWith("Z")) cleaned.dropLast(1) + "+00:00" else cleaned
    return try {
        val parser = java.text.SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ssXXX", java.util.Locale.US)
        parser.isLenient = false
        parser.parse(normalized)?.time
    } catch (_: Exception) {
        null
    }
}

fun formatMessageTimestamp(iso: String?): String? {
    val millis = parseIsoToMillis(iso) ?: return null
    val instant = java.util.Date(millis)
    val now = java.util.Calendar.getInstance()
    val day = java.util.Calendar.getInstance().apply { time = instant }
    val sameDay = now.get(java.util.Calendar.YEAR) == day.get(java.util.Calendar.YEAR) &&
        now.get(java.util.Calendar.DAY_OF_YEAR) == day.get(java.util.Calendar.DAY_OF_YEAR)
    val pattern = if (sameDay) "HH:mm" else "dd/MM HH:mm"
    return java.text.SimpleDateFormat(pattern, java.util.Locale.getDefault()).format(instant)
}

/**
 * Salutation selon l'heure (« Bonjour », « Bon après-midi », « Bonsoir »)
 * pour l'en-tête du tableau de bord. Testée en unitaire.
 */
fun dayGreeting(hourOfDay: Int): String = when (hourOfDay.coerceIn(0, 23)) {
    in 6..12 -> "Bonjour"
    in 13..18 -> "Bon après-midi"
    else -> "Bonsoir"
}

/**
 * Horodatage discret (« à l'instant », « il y a 5 min », « hier 14:02 »),
 * date absolue au-delà. Même parsing strict : illisible = null (masqué).
 */
fun formatRelativeTimestamp(iso: String?, nowMillis: Long = System.currentTimeMillis()): String? {
    val millis = parseIsoToMillis(iso) ?: return null
    val diffMinutes = (nowMillis - millis) / 60_000
    if (diffMinutes < 0) return formatMessageTimestamp(iso)
    if (diffMinutes < 1) return "à l’instant"
    if (diffMinutes < 60) return "il y a $diffMinutes min"
    val day = java.util.Calendar.getInstance().apply { timeInMillis = millis }
    val today = java.util.Calendar.getInstance().apply { timeInMillis = nowMillis }
    val yesterday = (today.clone() as java.util.Calendar).apply { add(java.util.Calendar.DAY_OF_YEAR, -1) }
    fun timeOf(m: Long) = java.text.SimpleDateFormat("HH:mm", java.util.Locale.getDefault())
        .format(java.util.Date(m))
    if (day.get(java.util.Calendar.YEAR) == today.get(java.util.Calendar.YEAR) &&
        day.get(java.util.Calendar.DAY_OF_YEAR) == today.get(java.util.Calendar.DAY_OF_YEAR)) {
        return timeOf(millis)
    }
    if (day.get(java.util.Calendar.YEAR) == yesterday.get(java.util.Calendar.YEAR) &&
        day.get(java.util.Calendar.DAY_OF_YEAR) == yesterday.get(java.util.Calendar.DAY_OF_YEAR)) {
        return "hier ${timeOf(millis)}"
    }
    return formatMessageTimestamp(iso)
}

/** Prochaine exécution : délai futur lisible ; date invalide masquée, échéance passée signalée. */
fun formatNextRunTimestamp(iso: String?, nowMillis: Long = System.currentTimeMillis()): String? {
    val targetMillis = parseIsoToMillis(iso) ?: return null
    val remainingMillis = targetMillis - nowMillis
    if (remainingMillis < 0) return "horaire dépassé"
    val remainingMinutes = ((remainingMillis + 59_999) / 60_000).toInt()
    if (remainingMinutes < 1) return "dans moins d’une min"
    if (remainingMinutes < 60) return "dans $remainingMinutes min"
    if (remainingMinutes < 24 * 60) {
        val hours = remainingMinutes / 60
        val minutes = remainingMinutes % 60
        return if (minutes == 0) "dans $hours h" else "dans $hours h $minutes"
    }
    val target = java.util.Calendar.getInstance().apply { timeInMillis = targetMillis }
    val today = java.util.Calendar.getInstance().apply { timeInMillis = nowMillis }
    val tomorrow = (today.clone() as java.util.Calendar).apply {
        add(java.util.Calendar.DAY_OF_YEAR, 1)
    }
    val sameDate = { first: java.util.Calendar, second: java.util.Calendar ->
        first.get(java.util.Calendar.YEAR) == second.get(java.util.Calendar.YEAR) &&
            first.get(java.util.Calendar.DAY_OF_YEAR) == second.get(java.util.Calendar.DAY_OF_YEAR)
    }
    if (sameDate(target, tomorrow)) {
        val time = java.text.SimpleDateFormat("HH:mm", java.util.Locale.getDefault())
            .format(java.util.Date(targetMillis))
        return "demain à $time"
    }
    return formatMessageTimestamp(iso)
}

data class MemoryFact(val fact: String, val timestamp: String? = null)
data class MemoryResponse(val facts: List<MemoryFact>)
data class DeleteMemoryRequest(val fact: String, val user_id: String)
data class PreferencesResponse(val preferences: Map<String, String>)
data class SetPreferenceRequest(val preference_key: String, val preference_value: String)
data class AxonysMode(val id: Int, val name: String, val instruction: String, val icon: String?, val color: String?)
data class ModeRequest(val name: String, val instruction: String, val icon: String?, val color: String?)
data class ModeResponse(val modes: List<AxonysMode>)

data class TaskRequest(
    val name: String,
    val urgency: Int,
    val importance: Int,
    val duration: Int,
    val envy: Int,
    val energy: Int,
    val score: Double,
    val status: String = "pending",
    val due_at: String? = null,
    val reminder_minutes_before: Int = 15,
    val repeat_rule: String? = null,
    val repeat_until: String? = null
)

data class TaskDeadlineRequest(val due_at: String)

// A2 : modification du rappel J0 et/ou de la répétition (039).
// Champs omis = conservés ; repeat_rule null explicite = arrêt.
// Gson omet les null par défaut côté client sauf si sérialisés : on
// construit le JSON à la main dans le repository pour garder le null.
data class TaskReminderRepeatRequest(
    val reminder_minutes_before: Int? = null,
    val repeat_rule: String? = null,
    val repeat_until: String? = null
)

// Phase 8 : mémoire situationnelle + brouillons Workspace (draft uniquement, jamais d'envoi auto)
data class SituationFactItem(
    val id: String,
    val entity_type: String,
    val title: String,
    val content: String,
    val source: String,
    val source_reference: String? = null,
    val confidence: Double = 1.0,
    val valid_until: String? = null,
    val created_at: String? = null,
    val updated_at: String? = null,
    // Nullable : Gson laisse null quand un vieux serveur ne renvoie pas le champ.
    val status: String? = null,
    val confirmed_at: String? = null
) {
    // Statut effectif : un fait sans statut explicite est un fait actif.
    fun effectiveStatus(): String = status?.takeIf { it.isNotBlank() } ?: "active"
    fun isConfirmed(): Boolean = effectiveStatus() == "confirmed"
}
data class SituationFactsResponse(val facts: List<SituationFactItem> = emptyList())
data class CaptureItem(
    val id: String,
    val kind: String,
    val raw_text: String,
    val status: String,
    val converted_task_id: Int? = null,
    val created_at: String? = null,
    val updated_at: String? = null
)
data class CaptureItemsResponse(val items: List<CaptureItem> = emptyList())
data class CaptureCreateRequest(val kind: String = "note", val raw_text: String)
data class CaptureCreateResponse(val item: CaptureItem)

// Navigation supervisée Sand : un tap = un appel audité, aucune séquence auto.
// T5 : la séquence de lecture rejoue des refs visibles, jamais du modèle.
data class BrowserRefItem(
    val id: String,
    val kind: String = "",
    val label: String = ""
)
data class BrowserSnapshotResponse(
    val url: String = "",
    val title: String = "",
    val refs: List<BrowserRefItem> = emptyList()
)
data class BrowseOpenRequest(val url: String)
data class BrowseActRequest(val url: String, val ref: String, val action: String)
data class BrowseActResponse(
    val ok: Boolean = false,
    val url: String = "",
    val refs: List<BrowserRefItem> = emptyList(),
    val text: String? = null
)
data class BrowseRunStep(val action: String, val ref: String)
data class BrowseRunRequest(val url: String, val intents: List<BrowseRunStep>)
data class BrowseRunStepResult(
    val ok: Boolean = false,
    val action: String = "",
    val target_ref: String = "",
    val text: String? = null,
    val error: String? = null
)
data class BrowseRunResponse(
    val url: String = "",
    val steps: List<BrowseRunStepResult> = emptyList(),
    val completed: Boolean = false,
    val refs: List<BrowserRefItem> = emptyList()
)
// T10 : mission à intents modèle + sessions assistées (takeover).
data class BrowseMissionRequest(val url: String, val goal: String, val max_steps: Int = 3, val domains: List<String> = emptyList())
data class BrowseMissionResponse(
    val url: String = "",
    val goal: String = "",
    val steps: List<BrowseRunStepResult> = emptyList(),
    val completed: Boolean = false,
    val stopped_reason: String? = null,
    val refs: List<BrowserRefItem> = emptyList()
)
data class AssistedOpenRequest(val url: String)
data class AssistedActRequest(val ref: String, val action: String)
data class SandboxDomainsResponse(val domains: List<String> = emptyList())
// T10d : capture à la demande (jamais stockée, jamais au modèle).
// T10e : viewport pour mettre les taps à l'échelle de la page.
data class BrowseShotRequest(val url: String)
data class ShotViewport(val width: Int = 800, val height: Int = 600)
data class BrowseShotResponse(val url: String = "", val image_base64: String = "",
                              val viewport: ShotViewport? = null)
data class AssistedTapRequest(val x: Int, val y: Int)
data class AssistedTapResponse(
    val ok: Boolean = false,
    val url: String = "",
    val tapped_ref: String = "",
    val viewport: ShotViewport? = null,
    val refs: List<BrowserRefItem> = emptyList()
)
data class SituationFactCreateRequest(
    val entity_type: String,
    val title: String,
    val content: String,
    val source: String = "user_input",
    val source_reference: String? = null,
    val confidence: Double = 1.0,
    val valid_until: String? = null,
    val related_refs: List<String> = emptyList()
)
data class WorkspaceDraftItem(
    val id: String,
    val draft_type: String,
    val source_id: String? = null,
    val recipient: String? = null,
    val subject: String? = null,
    val body: String,
    val status: String,
    val created_at: String? = null,
    val updated_at: String? = null,
    val external_draft_id: String? = null,
    val sent_at: String? = null,
    val summary: String? = null
)
data class WorkspaceDraftsResponse(val drafts: List<WorkspaceDraftItem> = emptyList())
data class WorkspaceDraftResponse(val draft: WorkspaceDraftItem)
data class ProjectStatusSource(val source: String, val count: Int)
data class ProjectStatusResponse(
    val query: String = "",
    val tasks: List<Map<String, Any?>> = emptyList(),
    val facts: List<Map<String, Any?>> = emptyList(),
    val calendar: List<Map<String, Any?>> = emptyList(),
    val gmail: List<Map<String, Any?>> = emptyList(),
    val drive: List<Map<String, Any?>> = emptyList(),
    val consulted: List<ProjectStatusSource> = emptyList(),
    val gaps: List<String> = emptyList()
)

// T13a/T13i/T13k : serveurs MCP déclarés (admin uniquement côté UI). Le Bearer
// et les jetons OAuth ne sont jamais relus : auth_type dit seulement le mode
// de connexion ("none" / "bearer" / "oauth").
data class McpServerItem(
    val id: String = "",
    val name: String = "",
    val base_url: String = "",
    val allowed_tools: List<String> = emptyList(),
    val status: String = "active",
    val has_auth: Boolean = false,
    val auth_type: String = "none"
)
data class McpServersResponse(val servers: List<McpServerItem> = emptyList())
data class McpToolInfo(val name: String = "", val description: String = "")
data class McpDiscoverResponse(
    val tools: List<McpToolInfo> = emptyList(),
    // T13k : "oauth" (connexion navigateur, non prise en charge) ou "bearer"
    // (clé requise) quand le serveur répond 401 ; null quand ouvert.
    val auth_required: String? = null
)
data class McpRegisterRequest(val name: String, val base_url: String, val allowed_tools: List<String>)
data class McpRegisterResponse(val server: McpServerItem = McpServerItem())
data class McpStatusRequest(val status: String)
data class McpAuthRequest(val auth_type: String = "bearer", val token: String)
data class McpAuthResponse(val server_id: String = "", val auth: String = "")
// T13k : prépare la connexion OAuth d'un serveur (l'URL de consentement est
// ouverte dans le navigateur, jamais utilisée par le modèle).
data class McpOAuthStartResponse(val authorization_url: String = "")
data class AdminStatusResponse(val admin: Boolean = false)

// Phase 9 : skills personnalisées + planificateur vivant (dry-run + kill-switch)
data class UserSkill(
    val id: String,
    val name: String,
    val description: String,
    val trigger_type: String,
    val trigger_spec: Map<String, Any?> = emptyMap(),
    val sources: List<String> = emptyList(),
    val actions: List<String> = emptyList(),
    val stopping_condition: String,
    val status: String,
    val dry_run: Boolean = true,
    val last_run_at: String? = null,
    val next_run_at: String? = null,
    val created_at: String? = null,
    val updated_at: String? = null
)
data class UserSkillsResponse(val skills: List<UserSkill> = emptyList())
data class UserSkillResponse(val skill: UserSkill, val dry_run_required: Boolean = false)
data class CreateSkillRequest(
    val description: String,
    val name: String? = null,
    val trigger_type: String? = null,
    val trigger_spec: Map<String, Any?>? = null,
    val sources: List<String>? = null,
    val actions: List<String>? = null,
    val stopping_condition: String? = null,
    val next_run_at: String? = null
)
data class SkillStatusRequest(val status: String)
data class SkillRunItem(
    val id: String,
    val skill_id: String,
    val dry_run: Boolean,
    val status: String,
    val summary: String,
    val created_at: String? = null
)
data class SkillRunsResponse(val runs: List<SkillRunItem> = emptyList())
data class SkillDryRunResponse(val status: String, val preview: String, val next_run_at: String? = null)
data class StopAllSkillsResponse(val status: String, val disabled: Int = 0)

// Étape 1/2 : veilles web récurrentes (lecture seule). Statuts serveur :
// draft (création, jamais exécutée), active, paused.
data class WebWatch(
    val id: String,
    val urls: List<String> = emptyList(),
    val topic: String = "",
    val question: String = "",
    val schedule_kind: String = "daily",
    val hour: Int = 8,
    val minute: Int = 0,
    val weekday: Int? = null,
    val timezone: String = "Europe/Paris",
    val status: String = "draft",
    val next_run_at: String? = null,
    val last_run_at: String? = null,
    val created_at: String? = null,
    val updated_at: String? = null
)
data class WebWatchesResponse(val watches: List<WebWatch> = emptyList())
data class WebWatchCreateRequest(
    val urls: List<String>,
    val topic: String = "",
    val question: String = "",
    val schedule_kind: String = "daily",
    val hour: Int = 8,
    val minute: Int = 0,
    val weekday: Int? = null,
    val timezone: String = "Europe/Paris"
)
data class WebWatchCreateResponse(val watch_id: String, val status: String, val next_run_at: String? = null)
data class WebWatchStatusRequest(val status: String)
data class WebWatchStatusResponse(val watch_id: String, val status: String)

// T7b : moniteurs personnels (filtres Gmail, veille Drive) dans l'évaluation commune.
data class MonitorSpec(
    val from_contains: String? = null,
    val subject_contains: String? = null,
    val name_contains: String? = null,
    val urls: List<String> = emptyList(),
    val topic: String = "",
    val question: String = "",
    val feed_url: String? = null,
    val interval_minutes: Int = 120
)
data class MonitorItem(
    val id: String,
    val kind: String = "gmail",
    val status: String = "active",
    val spec: MonitorSpec = MonitorSpec()
)
data class MonitorsResponse(val monitors: List<MonitorItem> = emptyList())
data class MonitorCreateRequest(
    val kind: String,
    val from_contains: String? = null,
    val subject_contains: String? = null,
    val name_contains: String? = null,
    val urls: List<String> = emptyList(),
    val topic: String = "",
    val question: String = "",
    val feed_url: String? = null,
    val interval_minutes: Int = 120
)
data class MonitorStatusRequest(val status: String)
data class MonitorResponse(val monitor: MonitorItem)

// Sand : détection d'accueil agents (llms.txt) + ajout opérateur à l'allowlist.
data class SandboxCheckRequest(val domain: String)
data class SandboxCheckResponse(
    val host: String = "",
    val has_llms_txt: Boolean = false,
    val bytes: Int = 0,
    val headline: String? = null,
    val reason: String? = null
)
data class AddSandboxDomainResponse(val status: String)

/** Libellé humain du rythme d'une veille (testé en unitaire). */
fun webWatchScheduleSummary(kind: String, hour: Int, minute: Int, weekday: Int?): String {
    val time = "%02d:%02d".format(hour.coerceIn(0, 23), minute.coerceIn(0, 59))
    if (kind != "weekly") return "Chaque jour à $time"
    val day = listOf("lundi", "mardi", "mercredi", "jeudi", "vendredi", "samedi", "dimanche")
        .getOrElse(weekday ?: -1) { "?" }
    return "Chaque $day à $time"
}

/** Statut bref du dernier résultat d'une veille ; statut inconnu masqué. */
fun webWatchResultStatusLabel(status: String?): String? = when (status) {
    "awaiting_confirmation" -> "À examiner"
    "accepted" -> "Confirmée"
    "completed", "executed" -> "Traitée"
    "failed" -> "Échec du traitement"
    "rejected", "dismissed" -> "Écartée"
    "snoozed" -> "Reportée"
    "expired" -> "Expirée"
    "undone" -> "Annulée"
    else -> null
}
data class DayPlanRebuildRequest(
    val reason: String,
    val freed_start: String? = null,
    val freed_minutes: Int? = null
)
data class DayPlanRebuildResponse(val job_id: String, val status: String)

data class TaskResponse(val tasks: List<TaskItem>)
data class TaskStatusRequest(val status: String)
data class AnticipateResponse(val status: String, val notifications: List<AxonysNotification>? = null)
data class GenericResponse(
    val status: String,
    val message: String? = null,
    val cancelled_tasks: Int? = null,
    val already_undone: Boolean? = null
)

// Passerelle : intégrations et connecteurs. Page ouverte à tous les
// utilisateurs authentifiés, pas de quota de connecteurs par compte.
// Le consentement worker est par serveur (lecture seule, pas d'écriture).
data class IntegrationItem(
    val id: String = "",
    val kind: String = "mcp",
    val name: String = "",
    val status: String = "disconnected", // connected / pending / paused / error / disconnected
    val auth_type: String = "none", // none / bearer / oauth
    val tool_count: Int = 0,
    val connected: Boolean = false,
    val worker_enabled: Boolean = false,
    val last_call_at: String? = null,
    val last_error: String? = null,
    val action_required: Boolean = false,
    val catalog_entry: Map<String, Any?>? = null,
    val icon_res_id: Int? = null // icône de placeholder si null (initiale du nom)
)
data class IntegrationsResponse(val integrations: List<IntegrationItem> = emptyList())
data class CapabilitiesResponse(
    val workspace_connected: Boolean = false,
    val mcp_oauth_enabled: Boolean = false,
    val mcp_worker_enabled: Boolean = false,
    val catalog_version: Int = 1
)
data class IntegrationCatalogEntry(
    val id: String = "",
    val kind: String = "mcp",
    val name: String = "",
    val description: String = "",
    val url: String = "",
    val connector_type: String = "",
    val tools: List<String> = emptyList(),
    val oauth_required: Boolean = false,
    val available: Boolean = true,
    val catalog_version: Int = 1
)
data class IntegrationCatalogResponse(
    val catalog: List<IntegrationCatalogEntry> = emptyList(),
    val catalogVersion: Int = 1
)
data class WorkerConsentRequest(val tools: List<String>)
data class WorkerConsentResponse(
    val serverId: String = "",
    val status: String = "", // granted / revoked
    val tools: List<String> = emptyList(),
    val consentedAt: String? = null
)

// ──────────────────────────────────────────────────────────────────────
// Rêve agent (Projet Abysses) — Modèles
// ──────────────────────────────────────────────────────────────────────

data class DreamCandidate(
    val id: String,
    val job_type: String,
    val job_params: Map<String, Any?> = emptyMap(),
    val dry_run_result: Map<String, Any?> = emptyMap(),
    val score: Map<String, Double> = emptyMap(),
    val rank: Int,
    val dream_window_start: String,
    val dream_window_end: String,
    val model_used: String,
    val tokens_spent: Int,
    val created_at: String,
    val expires_at: String
)

data class DreamCandidatesResponse(
    val candidates: List<DreamCandidate> = emptyList(),
    val next_cursor: String? = null
)

data class DreamCompression(
    val id: String,
    val window_start: String,
    val window_end: String,
    val compression: Map<String, Any?> = emptyMap(),
    val model_used: String,
    val tokens_spent: Int,
    val created_at: String
)

data class DreamCompressionsResponse(
    val compressions: List<DreamCompression> = emptyList(),
    val next_cursor: String? = null
)

data class DreamHypothesis(
    val id: String,
    val hypothesis_type: String,
    val title: String,
    val description: String,
    val dry_run_result: Map<String, Any?>? = null,
    val estimated_cost_tokens: Int? = null,
    val estimated_value: String? = null,
    val status: String,
    val source_compression_id: String? = null,
    val created_at: String,
    val decided_at: String? = null,
    val decided_by: String? = null
)

data class DreamHypothesesResponse(
    val hypotheses: List<DreamHypothesis> = emptyList(),
    val next_cursor: String? = null
)

data class DreamHypothesisTestRequest(val dummy: Boolean = true)
data class DreamHypothesisAdoptRequest(val dummy: Boolean = true)
data class DreamHypothesisDismissRequest(val dummy: Boolean = true)

data class DreamDiaryEntry(
    val id: String,
    val dream_date: String,
    val phase: String,
    val content_md: String,
    val promoted_count: Int = 0,
    val merged_count: Int = 0,
    val superseded_count: Int = 0,
    val model_used: String,
    val tokens_spent: Int,
    val created_at: String
)

data class DreamDiaryResponse(
    val entries: List<DreamDiaryEntry> = emptyList(),
    val next_cursor: String? = null
)

data class DreamSettings(
    val light_enabled: Boolean,
    val rem_enabled: Boolean,
    val deep_enabled: Boolean,
    val awake_enabled: Boolean,
    val global_enabled: Boolean,
    val budget_pct: Int,
    val min_score: Double,
    val min_recall: Int,
    val min_queries: Int,
    val error_adoption_threshold: Double,
    val error_window_days: Int,
    val recurring_error_count: Int,
    val timezone: String
)

data class DreamSettingsPatch(
    val light_enabled: Boolean? = null,
    val rem_enabled: Boolean? = null,
    val deep_enabled: Boolean? = null,
    val awake_enabled: Boolean? = null,
    val budget_pct: Int? = null,
    val min_score: Double? = null,
    val min_recall: Int? = null,
    val min_queries: Int? = null,
    val error_adoption_threshold: Double? = null,
    val error_window_days: Int? = null,
    val recurring_error_count: Int? = null,
    val timezone: String? = null
)

data class DreamSettingsResponse(
    val settings: DreamSettings
)

/** Libellé humain du statut d'une intégration (jamais d'identifiant technique). */
fun integrationStatusLabel(status: String): String = when (status) {
    "connected" -> "Connecté"
    "pending" -> "À connecter"
    "paused" -> "En pause"
    "error" -> "Erreur"
    "disconnected" -> "Déconnecté"
    else -> status
}

/** Libellé humain du type d'authentification. */
fun integrationAuthTypeLabel(authType: String): String = when (authType) {
    "oauth" -> "OAuth navigateur"
    "bearer" -> "Clé Bearer"
    "none" -> "Aucune"
    else -> authType
}

/** Clés prefs à purger lors de « Tout supprimer » (testé en unitaire) :
 *  données du compte (historique, tâches, triage, titres, cache mémoire,
 *  garde-fous briefing/notifs) + jeton push (conservé, le ré-enregistrement
 *  serait sauté après la purge serveur des abonnements). Exclus : session
 *  (tokens, user_id), préférences (thème, push, briefing, île),
 *  `agent_paused_*` (coupe-circuit engagé par la purge) et compteur global
 *  `agent_notif_id_counter` (pas une donnée de compte). */
fun localWipeKeys(allKeys: Set<String>, ids: List<String>): Set<String> {
    val direct = ids.flatMap { id ->
        listOf(
            "prioritized_tasks_$id",
            "triage_model_$id",
            "thread_metas_$id",
            "cached_facts_$id",
            "cached_prefs_$id"
        )
    }.filter { it in allKeys }.toSet()
    val swept = allKeys.filter { key ->
        ids.any { id ->
            key.startsWith("chat_history_${id}") ||
                key.startsWith("briefing_displayed_${id}_") ||
                key.startsWith("agent_notif_displayed_${id}_") ||
                key.startsWith("cached_facts_${id}") ||
                key.startsWith("cached_prefs_${id}")
        } || (key.startsWith("agent_notif_id_") && key != "agent_notif_id_counter")
    }.toSet()
    return direct + swept + setOf("axonys_registered_push_token").intersect(allKeys)
}
