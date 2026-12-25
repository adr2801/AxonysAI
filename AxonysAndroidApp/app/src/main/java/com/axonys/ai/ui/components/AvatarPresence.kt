package com.axonys.ai.ui.components

import android.util.Log
import com.axonys.ai.AgentRunItem
import com.axonys.ai.IdentityProfileItem

/**
 * Présence multimodale unique : voix, îlot, notifications, XR et PWA racontent
 * le même état. Les états sans variante générée sont dérivés par animation
 * d'interface ; la famille de variantes d'état est générée UNE fois à la
 * création du personnage (backend) puis mise en cache — jamais régénérée
 * pendant une tâche.
 */
enum class AvatarPresenceState {
    ERROR,
    WAITING_DECISION,
    LISTENING,
    ACTION,
    THINKING,
    SPEAKING,
    PAUSED,
    OBSERVATION,
    IDLE
}

/**
 * État de variante correspondant à une présence (clé backend fermée) ;
 * `null` = image de base (repos/observation : pas de variante dédiée).
 * ACTION (travail de fond en cours) -> « working » : le personnage aux
 * écouteurs devant son ordinateur, pendant que la conversation continue.
 */
fun avatarVariantStateFor(presence: AvatarPresenceState): String? = when (presence) {
    AvatarPresenceState.ACTION -> "working"
    AvatarPresenceState.LISTENING -> "listening"
    AvatarPresenceState.THINKING -> "thinking"
    AvatarPresenceState.SPEAKING -> "speaking"
    AvatarPresenceState.WAITING_DECISION -> "waiting"
    AvatarPresenceState.PAUSED -> "paused"
    AvatarPresenceState.ERROR -> "error"
    AvatarPresenceState.OBSERVATION, AvatarPresenceState.IDLE -> null
}

/**
 * Artefact à afficher pour une présence : variante d'état si elle existe
 * dans l'identité, sinon l'avatar de base (repli honnête, jamais d'image
 * d'un autre état affichée par erreur).
 */
fun avatarArtifactForPresence(
    identity: IdentityProfileItem,
    presence: AvatarPresenceState
): String? {
    val state = avatarVariantStateFor(presence)
    val variant = state?.let { identity.avatar_variants[it] }
    return variant?.takeIf { it.isNotBlank() } ?: identity.avatar_artifact_id
}

/**
 * Présences de démonstration pour les avatars PROPOSÉS au choix : les
 * candidats se montrent vivants (écoute, réflexion, parole, attente) au
 * lieu d'une vignette figée au repos. Déterministe par preset + tick :
 * chaque candidat démarre sur un état différent et les cycle en douceur.
 */
val CHOICE_DEMO_PRESENCES: List<AvatarPresenceState> = listOf(
    AvatarPresenceState.LISTENING,
    AvatarPresenceState.THINKING,
    AvatarPresenceState.SPEAKING,
    AvatarPresenceState.WAITING_DECISION
)

/**
 * État de démo d'un candidat à un tick donné. Animations système réduites
 * = repos fixe (jamais de cycle forcé contre le réglage de l'utilisateur).
 */
fun choiceDemoPresence(preset: String, tick: Int, reduceMotion: Boolean): AvatarPresenceState {
    if (reduceMotion) return AvatarPresenceState.IDLE
    val offset = Math.floorMod(preset.hashCode(), CHOICE_DEMO_PRESENCES.size)
    val index = Math.floorMod(offset + tick, CHOICE_DEMO_PRESENCES.size)
    return CHOICE_DEMO_PRESENCES[index]
}

/**
 * Boucle vidéo d'un preset pour une présence.
 */
fun presetVideoKindFor(presence: AvatarPresenceState): String =
    when (presence) {
        AvatarPresenceState.ACTION -> "working"
        AvatarPresenceState.LISTENING -> "listening"
        AvatarPresenceState.THINKING -> "thinking"
        AvatarPresenceState.SPEAKING -> "speaking"
        AvatarPresenceState.WAITING_DECISION -> "waiting"
        AvatarPresenceState.PAUSED -> "paused"
        AvatarPresenceState.ERROR -> "error"
        AvatarPresenceState.OBSERVATION -> "observation"
        else -> "idle"
    }

/**
 * Phase 4 (plan v21) : la présence dit l'état réel des travaux serveur, pas
 * seulement les outils du chat. Un sous-agent `running` fait passer l'avatar
 * en ACTION (working) sur l'en-tête, la vitrine, la carte de tâche et l'îlot.
 */
fun isAgentRunActiveStatus(status: String?): Boolean =
    status?.trim()?.lowercase() == "running"

fun hasActiveAgentRun(runs: List<AgentRunItem>): Boolean =
    runs.any { isAgentRunActiveStatus(it.status) }

/** Présence de l'avatar d'une responsabilité selon son état serveur réel. */
fun avatarPresenceForResponsibilityStatus(status: String?): AvatarPresenceState =
    when (status?.trim()?.lowercase()) {
        "planning", "active" -> AvatarPresenceState.ACTION
        "waiting_for_user" -> AvatarPresenceState.WAITING_DECISION
        "failed" -> AvatarPresenceState.ERROR
        "paused" -> AvatarPresenceState.PAUSED
        else -> AvatarPresenceState.IDLE
    }

/** Présence de l'avatar d'un sous-agent borné selon l'état réel du run. */
fun avatarPresenceForAgentRunStatus(status: String?): AvatarPresenceState =
    when (status?.trim()?.lowercase()) {
        "running" -> AvatarPresenceState.ACTION
        "blocked", "decision_required" -> AvatarPresenceState.WAITING_DECISION
        "failed" -> AvatarPresenceState.ERROR
        else -> AvatarPresenceState.IDLE
    }

/**
 * Garde de taille de la boucle vidéo (phase 2 du contrôle v21) : à partir de
 * 40 dp, le mouvement d'un clip 720×720 est lisible et justifie un décodeur.
 * En dessous (messages 28 dp, îlot 24–26 dp), l'image fixe animée par
 * l'interface suffit — un décodeur vidéo y serait invisible et coûteux.
 * Le seuil est inclusif : l'en-tête du chat, surface d'identité principale,
 * fait exactement 40 dp et garde sa boucle.
 */
const val AVATAR_VIDEO_MIN_SIZE_DP = 40

fun avatarVideoAllowedForSize(sizeDp: Float): Boolean =
    sizeDp >= AVATAR_VIDEO_MIN_SIZE_DP

/**
 * Facteur d'échantillonnage (puissance de deux, comme [BitmapFactory]) pour
 * décoder une image source à la taille d'affichage sans jamais sous-
 * échantillonner sous la cible : 512 px vers une pastille de 120 px donne 4
 * (128 px décodés), pas 8 (64 px flous).
 */
fun avatarDecodeSampleSize(sourcePx: Int, targetPx: Int): Int {
    if (sourcePx <= 0 || targetPx <= 0) return 1
    var sample = 1
    while (sourcePx / (sample * 2) >= targetPx) {
        sample *= 2
    }
    return sample
}

/**
 * Image fixe de référence affichée sous la boucle vidéo (repli si le
 * décodeur échoue). La correspondance exacte de la pose est prioritaire.
 */
fun presetStillAssetFor(preset: String, kind: String, assetNames: List<String>): String? {
    if (kind in setOf("working", "listening", "thinking", "speaking", "waiting",
            "paused", "error", "observation")) {
        assetNames.firstOrNull { it == "$preset-$kind.jpg" }?.let { return it }
    }
    return assetNames.firstOrNull { it == "$preset.jpg" }
        ?: assetNames.firstOrNull { it.startsWith("$preset.") }
}

/**
 * Choisit le clip versionné d'un preset dans les assets (`videos/`) :
 * `{preset}-{état}-v{N}.mp4` (document « Prompt avatar ultra précis » du
 * 16/12/2026). La version la plus haute gagne, le MP4 (H.264) prime sur le
 * WebM à version égale ; repli compatible sur l'ancien nom sans version.
 * `null` = aucun clip → l'image fixe animée par l'interface prend le relais.
 */
fun presetVideoAssetFor(preset: String, kind: String, assetNames: List<String>): String? {
    val prefix = "$preset-$kind-v"
    var bestVersion = -1
    var bestPriority = -1
    var bestName: String? = null
    for (name in assetNames) {
        if (!name.startsWith(prefix)) continue
        val rest = name.removePrefix(prefix)
        val dot = rest.lastIndexOf('.')
        if (dot <= 0) continue
        val version = rest.substring(0, dot).toIntOrNull() ?: continue
        val priority = when (rest.substring(dot + 1).lowercase()) {
            "mp4" -> 1
            "webm" -> 0
            else -> -1
        }
        if (priority < 0) continue
        if (version > bestVersion || (version == bestVersion && priority > bestPriority)) {
            bestVersion = version
            bestPriority = priority
            bestName = name
        }
    }
    if (bestName != null) return bestName
    return listOf("$preset-$kind.mp4", "$preset-$kind.webm")
        .firstOrNull { it in assetNames }
}

/** États de la famille complète (pour l'UI de génération : restants à générer). */
val AVATAR_VARIANT_STATES: List<String> = listOf(
    "working", "listening", "thinking", "speaking", "waiting", "paused", "error"
)

/** Candidat statique retenu pour l'avatar économique (aucune génération par état). */
const val AVATAR_CANDIDATE_ID = "candidat_a"

/** Tag du diagnostic de présence, partagé avec les surfaces qui l'affichent. */
private const val PRESENCE_DIAG_TAG = "AxonysPresence"

/**
 * Dérivation déterministe avec priorité explicite : une erreur visible prime
 * sur tout, puis le travail réel (working / ACTION) — un run serveur ou un
 * outil en cours doit s'afficher avant toute attente, sinon l'état « working »
 * est masqué indéfiniment par une proposition en attente ou une écoute.
 * Viennent ensuite la décision en attente, l'écoute, la réflexion, la parole ;
 * la pause et l'observation ne s'affichent qu'au repos.
 *
 * Le résultat dérivé, les signaux sources et l'horodatage sont journalisés
 * pour le diagnostic partageable (problème v22 : états invisibles).
 */
fun deriveAvatarPresence(
    isError: Boolean = false,
    isWaitingDecision: Boolean = false,
    isListening: Boolean = false,
    isThinking: Boolean = false,
    isToolRunning: Boolean = false,
    isAgentRunActive: Boolean = false,
    isSpeaking: Boolean = false,
    isPaused: Boolean = false,
    isObservation: Boolean = false
): AvatarPresenceState {
    val state = when {
        isError -> AvatarPresenceState.ERROR
        isToolRunning || isAgentRunActive -> AvatarPresenceState.ACTION
        isWaitingDecision -> AvatarPresenceState.WAITING_DECISION
        isListening -> AvatarPresenceState.LISTENING
        isThinking -> AvatarPresenceState.THINKING
        isSpeaking -> AvatarPresenceState.SPEAKING
        isPaused -> AvatarPresenceState.PAUSED
        isObservation -> AvatarPresenceState.OBSERVATION
        else -> AvatarPresenceState.IDLE
    }
    // Journal du signal de présence (diagnostic partageable) : état dérivé,
    // signaux sources, horodatage. Permet de vérifier sur appareil que
    // working (ACTION) s'affiche quand un travail de fond est réel.
    // runCatching : cette fonction pure est exercée en test JVM unitaire,
    // où le stub android.util.Log lève UnsatisfiedLinkError (17/12).
    runCatching {
        Log.d(
            PRESENCE_DIAG_TAG,
            "presence=${state.name} " +
                "sources={error=$isError, tool=$isToolRunning, run=$isAgentRunActive, " +
                "waiting=$isWaitingDecision, listening=$isListening, thinking=$isThinking, " +
                "speaking=$isSpeaking, paused=$isPaused, observation=$isObservation} " +
                "ts=${System.currentTimeMillis()}"
        )
    }
    return state
}

/** État serveur du centre de contrôle traduit dans la même présence. */
fun avatarPresenceForServer(
    deliveryEnabled: Boolean?,
    shadowMode: Boolean,
    agentEnabled: Boolean,
    backgroundEnabled: Boolean?
): AvatarPresenceState = when {
    deliveryEnabled == false || !agentEnabled -> AvatarPresenceState.PAUSED
    shadowMode -> AvatarPresenceState.OBSERVATION
    backgroundEnabled == false -> AvatarPresenceState.PAUSED
    else -> AvatarPresenceState.IDLE
}

/** Clé de cache déterministe d'une variante dérivée du candidat statique. */
fun avatarVariantKey(
    state: AvatarPresenceState,
    candidateId: String = AVATAR_CANDIDATE_ID
): String = "$candidateId/${state.name.lowercase()}"

/**
 * Une image générée est visuellement vide si tous les pixels échantillonnés
 * sont transparents (leur RGB peut différer, l'image reste invisible) ou
 * strictement identiques (bloc uni : blanc, noir…).
 *
 * Phase 0 (14/12) : le décodage réussissait sur une image vide/transparente
 * et son affichage masquait le personnage prédéfini — l'en-tête du chat
 * paraissait sans avatar, en silence.
 */
fun isVisuallyEmptyAvatarPixels(pixels: IntArray): Boolean {
    if (pixels.isEmpty()) return true
    if (pixels.all { (it ushr 24) == 0 }) return true
    val first = pixels[0]
    return pixels.all { it == first }
}

/** Libellé TalkBack quand l'image générée est illisible et que le repli s'affiche. */
fun avatarGeneratedFallbackLabel(presence: AvatarPresenceState): String =
    "${avatarPresenceLabel(presence)}. Image générée illisible, " +
        "personnage de repli affiché à la place."

/**
 * Libellé français unique, réutilisé par TalkBack et les surfaces de
 * présence. Le nom est celui choisi par l'utilisateur (retour captures
 * 17/12 : « Axonys est prêt » codé en dur alors que l'assistant s'appelle
 * Nova) ; repli « Axonys » seulement si aucun nom choisi.
 */
fun avatarPresenceLabel(
    state: AvatarPresenceState,
    name: String = "Axonys"
): String {
    val who = name.trim().takeIf { it.isNotBlank() } ?: "Axonys"
    return when (state) {
        AvatarPresenceState.ERROR -> "$who est en erreur"
        AvatarPresenceState.WAITING_DECISION -> "$who attend ta décision"
        AvatarPresenceState.LISTENING -> "$who écoute"
        AvatarPresenceState.ACTION -> "$who agit"
        AvatarPresenceState.THINKING -> "$who réfléchit"
        AvatarPresenceState.SPEAKING -> "$who parle"
        AvatarPresenceState.PAUSED -> "$who est en pause"
        AvatarPresenceState.OBSERVATION -> "$who observe sans envoyer"
        AvatarPresenceState.IDLE -> "$who est prêt"
    }
}

/** Prédéfinis proposés dans la carte d'identité du chat (Phase 1). */
val IDENTITY_CHOICE_PRESETS: List<Pair<String, String>> = listOf(
    "nova" to "Nova", "bibo" to "Bibo", "zephyr" to "Zéphyr",
    "miette" to "Miette", "felix" to "Félix", "brume" to "Brume"
)

/** Thème assorti proposé pour un prédéfini (clé backend + libellé humain). */
fun assortedThemeForPreset(preset: String): Pair<String, String> = when (preset) {
    "bibo" -> "turquoise" to "Turquoise"
    "zephyr" -> "blue" to "Bleu nuit"
    "miette" -> "green" to "Vert clair"
    "felix" -> "rose" to "Rose clair"
    else -> "violet" to "Violet"
}

/**
 * Carte de choix d'identité dans la discussion (Phase 1) : proposée
 * seulement tant que l'identité est encore au défaut jamais personnalisé
 * (nom « Axonys », prédéfini nova, aucun avatar généré), et jamais reproposée
 * dans les 3 jours après un « Plus tard ».
 */
fun shouldShowIdentityChoiceCard(
    identity: IdentityProfileItem,
    identityLoaded: Boolean,
    dismissedAtMs: Long?,
    nowMs: Long,
    onMainThread: Boolean
): Boolean {
    if (!identityLoaded || !onMainThread) return false
    if (identity.name.trim() != "Axonys") return false
    if (identity.avatar_preset != "nova" || identity.avatar_artifact_id != null) return false
    if (dismissedAtMs == null) return true
    return nowMs - dismissedAtMs >= 3L * 24 * 3600 * 1000
}
