package com.axonys.ai

import com.axonys.ai.ui.components.AvatarPresenceState
import com.axonys.ai.ui.components.avatarGeneratedFallbackLabel
import com.axonys.ai.ui.components.avatarPresenceForServer
import com.axonys.ai.ui.components.isVisuallyEmptyAvatarPixels
import com.axonys.ai.ui.components.IDENTITY_CHOICE_PRESETS
import com.axonys.ai.ui.components.assortedThemeForPreset
import com.axonys.ai.ui.components.avatarPresenceLabel
import com.axonys.ai.ui.components.avatarVariantKey
import com.axonys.ai.ui.components.deriveAvatarPresence
import com.axonys.ai.ui.components.avatarArtifactForPresence
import com.axonys.ai.ui.components.avatarVariantStateFor
import com.axonys.ai.ui.components.presetStillAssetFor
import com.axonys.ai.ui.components.presetVideoAssetFor
import com.axonys.ai.ui.components.presetVideoKindFor
import com.axonys.ai.ui.components.avatarVideoAllowedForSize
import com.axonys.ai.ui.components.avatarDecodeSampleSize
import com.axonys.ai.ui.components.avatarDecodeBucket
import com.axonys.ai.ui.components.avatarPresenceForAgentRunStatus
import com.axonys.ai.ui.components.avatarPresenceForResponsibilityStatus
import com.axonys.ai.ui.components.hasActiveAgentRun
import com.axonys.ai.ui.components.isAgentRunActiveStatus
import com.axonys.ai.ui.components.CHOICE_DEMO_PRESENCES
import com.axonys.ai.ui.components.choiceDemoPresence
import com.axonys.ai.ui.components.shouldShowIdentityChoiceCard
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class AvatarPresenceTest {
    @Test
    fun decodeSizeStaysStableDuringAnimatedResizing() {
        assertEquals(128, avatarDecodeBucket(91))
        assertEquals(128, avatarDecodeBucket(127))
        assertEquals(256, avatarDecodeBucket(129))
        assertEquals(1200, avatarDecodeBucket(1200))
    }

    @Test
    fun priorityIsErrorThenDecisionThenListeningThenAction() {
        assertEquals(
            AvatarPresenceState.ERROR,
            deriveAvatarPresence(isError = true, isListening = true, isThinking = true)
        )
        assertEquals(
            AvatarPresenceState.WAITING_DECISION,
            deriveAvatarPresence(isWaitingDecision = true, isListening = true)
        )
        // Priorité documentée (v22) : le travail réel (ACTION) prime sur
        // l'écoute — sinon « working » est masqué indéfiniment.
        assertEquals(
            AvatarPresenceState.ACTION,
            deriveAvatarPresence(isListening = true, isToolRunning = true, isThinking = true)
        )
        assertEquals(
            AvatarPresenceState.LISTENING,
            deriveAvatarPresence(isListening = true, isThinking = true)
        )
        assertEquals(
            AvatarPresenceState.ACTION,
            deriveAvatarPresence(isToolRunning = true, isThinking = true, isSpeaking = true)
        )
        assertEquals(
            AvatarPresenceState.THINKING,
            deriveAvatarPresence(isThinking = true, isSpeaking = true)
        )
        assertEquals(
            AvatarPresenceState.SPEAKING,
            deriveAvatarPresence(isSpeaking = true, isPaused = true)
        )
    }

    @Test
    fun pauseAndObservationOnlyApplyAtRest() {
        assertEquals(AvatarPresenceState.PAUSED, deriveAvatarPresence(isPaused = true))
        assertEquals(
            AvatarPresenceState.OBSERVATION,
            deriveAvatarPresence(isObservation = true)
        )
        assertEquals(AvatarPresenceState.PAUSED, deriveAvatarPresence(isPaused = true, isObservation = true))
        assertEquals(AvatarPresenceState.IDLE, deriveAvatarPresence())
    }

    @Test
    fun variantKeysAreDeterministicFromTheStaticCandidate() {
        assertEquals(
            "candidat_a/thinking",
            avatarVariantKey(AvatarPresenceState.THINKING)
        )
        assertEquals(
            avatarVariantKey(AvatarPresenceState.LISTENING),
            avatarVariantKey(AvatarPresenceState.LISTENING)
        )
        AvatarPresenceState.values().forEach { state ->
            assertTrue(avatarVariantKey(state).startsWith("candidat_a/"))
            assertTrue(avatarPresenceLabel(state).startsWith("Axonys"))
        }
    }

    @Test
    fun presenceLabelUsesChosenName() {
        // Retour captures 17/12 : « Axonys est prêt » codé en dur alors que
        // l'assistant choisi s'appelle Nova — le nom choisi partout.
        AvatarPresenceState.values().forEach { state ->
            assertTrue(avatarPresenceLabel(state, "Nova").startsWith("Nova"))
        }
        assertEquals("Nova est prêt", avatarPresenceLabel(AvatarPresenceState.IDLE, "Nova"))
        // Repli : nom blanc = défaut historique.
        assertEquals("Axonys est prêt", avatarPresenceLabel(AvatarPresenceState.IDLE, "  "))
    }

    @Test
    fun imageGenereeVideOuUnieEstDetectee() {
        // Phase 0 : une image transparente ou bloc uni masquait le prédéfini.
        assertTrue(isVisuallyEmptyAvatarPixels(intArrayOf()))
        // Tous transparents, RGB différents : invisible quoi qu'il arrive.
        assertTrue(isVisuallyEmptyAvatarPixels(intArrayOf(0x00112233, 0x00FFFFFF, 0x00000000)))
        // Bloc uni opaque (blanc cassé de génération ratée).
        assertTrue(isVisuallyEmptyAvatarPixels(intArrayOf(-1, -1, -1)))
        // Image réelle : pixels variés et opaques → utilisable.
        assertTrue(
            !isVisuallyEmptyAvatarPixels(
                intArrayOf(0xFF8B5CF6.toInt(), 0xFFFFFFFF.toInt(), 0xFF14B8A6.toInt())
            )
        )
    }

    @Test
    fun repliDitEnLangageHumain() {
        val label = avatarGeneratedFallbackLabel(AvatarPresenceState.IDLE)
        assertTrue(label.contains("personnage de repli"))
        assertTrue(label.contains("Image générée illisible"))
    }

    @Test
    fun carteIdentiteSeulementAuDefautJamaisPersonnalise() {
        val now = 1_000_000_000_000L
        fun show(
            identity: IdentityProfileItem = IdentityProfileItem(),
            loaded: Boolean = true,
            dismissedAt: Long? = null,
            main: Boolean = true
        ) = shouldShowIdentityChoiceCard(identity, loaded, dismissedAt, now, main)

        assertTrue(show())
        // Jamais sur un autre fil, ni avant chargement.
        assertTrue(!show(main = false))
        assertTrue(!show(loaded = false))
        // Nom changé, prédéfini changé ou avatar généré : déjà personnalisé.
        assertTrue(!show(IdentityProfileItem(name = "Alfred")))
        assertTrue(!show(IdentityProfileItem(avatar_preset = "bibo")))
        assertTrue(
            !show(
                IdentityProfileItem(
                    avatar_artifact_id = "11111111-1111-1111-1111-111111111111"
                )
            )
        )
        // « Plus tard » : rien pendant 3 jours, reproposée ensuite.
        assertTrue(!show(dismissedAt = now - 2L * 24 * 3600 * 1000))
        assertTrue(show(dismissedAt = now - 4L * 24 * 3600 * 1000))
    }

    @Test
    fun sixPredfinisAvecThemeAssorti() {
        assertEquals(6, IDENTITY_CHOICE_PRESETS.size)
        assertEquals("violet" to "Violet", assortedThemeForPreset("nova"))
        assertEquals("rose" to "Rose clair", assortedThemeForPreset("felix"))
        assertEquals("turquoise" to "Turquoise", assortedThemeForPreset("bibo"))
    }

    @Test
    fun variantesEtatResoluesDepuisIdentiteAvecRepliBase() {
        // ACTION (travail de fond) -> pose « working » aux écouteurs.
        assertEquals("working", avatarVariantStateFor(AvatarPresenceState.ACTION))
        assertEquals("listening", avatarVariantStateFor(AvatarPresenceState.LISTENING))
        assertEquals("thinking", avatarVariantStateFor(AvatarPresenceState.THINKING))
        assertEquals("speaking", avatarVariantStateFor(AvatarPresenceState.SPEAKING))
        assertEquals("waiting", avatarVariantStateFor(AvatarPresenceState.WAITING_DECISION))
        assertEquals("paused", avatarVariantStateFor(AvatarPresenceState.PAUSED))
        assertEquals("error", avatarVariantStateFor(AvatarPresenceState.ERROR))
        assertEquals(null, avatarVariantStateFor(AvatarPresenceState.IDLE))
        assertEquals(null, avatarVariantStateFor(AvatarPresenceState.OBSERVATION))

        val identity = IdentityProfileItem(
            avatar_artifact_id = "base-id",
            avatar_variants = mapOf("working" to "work-id", "thinking" to "think-id")
        )
        assertEquals("work-id", avatarArtifactForPresence(identity, AvatarPresenceState.ACTION))
        assertEquals("think-id", avatarArtifactForPresence(identity, AvatarPresenceState.THINKING))
        // État sans variante générée (ou repos) : image de base, jamais une
        // pose d'un autre état.
        assertEquals("base-id", avatarArtifactForPresence(identity, AvatarPresenceState.SPEAKING))
        assertEquals("base-id", avatarArtifactForPresence(identity, AvatarPresenceState.IDLE))
        // Sans avatar généré : preset seul.
        assertEquals(null, avatarArtifactForPresence(IdentityProfileItem(), AvatarPresenceState.ACTION))
    }

    @Test
    fun boucleVideoCorrespondALaPresence() {
        assertEquals("working", presetVideoKindFor(AvatarPresenceState.ACTION))
        assertEquals("idle", presetVideoKindFor(AvatarPresenceState.IDLE))
        assertEquals("listening", presetVideoKindFor(AvatarPresenceState.LISTENING))
        assertEquals("thinking", presetVideoKindFor(AvatarPresenceState.THINKING))
        assertEquals("speaking", presetVideoKindFor(AvatarPresenceState.SPEAKING))
        assertEquals("waiting", presetVideoKindFor(AvatarPresenceState.WAITING_DECISION))
        assertEquals("error", presetVideoKindFor(AvatarPresenceState.ERROR))
        assertEquals("paused", presetVideoKindFor(AvatarPresenceState.PAUSED))
        assertEquals("observation", presetVideoKindFor(AvatarPresenceState.OBSERVATION))
    }

    @Test
    fun imageFixeDeRepliSuitLEtat() {
        val files = listOf("nova.jpg", "nova-working.jpg", "bibo.jpg", "brume-working.jpg")
        assertEquals("nova-working.jpg", presetStillAssetFor("nova", "working", files))
        assertEquals("nova.jpg", presetStillAssetFor("nova", "idle", files))
        assertEquals("nova-thinking.jpg", presetStillAssetFor(
            "nova", "thinking", files + "nova-thinking.jpg"
        ))
        // Pose de travail absente : repli sur le repos, jamais le préfixe.
        assertEquals("bibo.jpg", presetStillAssetFor("bibo", "working", files))
        // Un autre preset ne fournit jamais l'image (même préfixe partiel).
        assertEquals(null, presetStillAssetFor("brume", "idle", files))
        assertEquals(
            "brume-working.jpg",
            presetStillAssetFor("brume", "working", listOf("brume-working.jpg", "brume.jpg"))
        )
    }

    @Test
    fun boucleVideoVersionneeLaPlusHautePrioritaire() {
        val files = listOf(
            "nova-idle-v1.mp4",
            "nova-idle-v2.mp4",
            "nova-idle-v10.mp4",
            "nova-working-v1.mp4",
            "nova-working-v2.mp4",
            "miette-idle-v1.webm",
            "miette-working-v2.mp4",
            "bibo-working-v1.mp4"
        )
        // Version la plus haute, y compris au-delà de 9 (comparaison numérique).
        assertEquals("nova-idle-v10.mp4", presetVideoAssetFor("nova", "idle", files))
        assertEquals("nova-working-v2.mp4", presetVideoAssetFor("nova", "working", files))
        assertEquals("miette-working-v2.mp4", presetVideoAssetFor("miette", "working", files))
        // Une version plus haute prime sur l'extension ; à version égale MP4 gagne.
        assertEquals(
            "nova-idle-v3.webm",
            presetVideoAssetFor("nova", "idle", listOf("nova-idle-v2.mp4", "nova-idle-v3.webm"))
        )
        assertEquals(
            "nova-idle-v2.mp4",
            presetVideoAssetFor("nova", "idle", listOf("nova-idle-v2.webm", "nova-idle-v2.mp4"))
        )
        // État ou preset absents : null (repli image fixe animée par l'interface).
        assertEquals(null, presetVideoAssetFor("bibo", "idle", files))
        assertEquals(null, presetVideoAssetFor("zephyr", "working", files))
        // Un état ne doit jamais être servi par le clip de l'autre état.
        assertEquals(null, presetVideoAssetFor("nova", "idle", listOf("nova-working-v1.mp4")))
        // Compatibilité ancien nom non versionné.
        assertEquals(
            "miette-idle.mp4",
            presetVideoAssetFor("miette", "idle", listOf("miette-idle.mp4"))
        )
    }

    @Test
    fun gardeTailleVideoAQuaranteDp() {
        // Phase 2 (contrôle v21) : aucun décodeur sous 40 dp ; l'en-tête
        // (40 dp) et les grandes surfaces gardent leur boucle.
        assertTrue(!avatarVideoAllowedForSize(24f))
        assertTrue(!avatarVideoAllowedForSize(26f))
        assertTrue(!avatarVideoAllowedForSize(28f))
        assertTrue(!avatarVideoAllowedForSize(39.9f))
        assertTrue(avatarVideoAllowedForSize(40f))
        assertTrue(avatarVideoAllowedForSize(52f))
        assertTrue(avatarVideoAllowedForSize(96f))
    }

    @Test
    fun decodageBitmapBorneSansSousEchantillonner() {
        // Puissance de deux, jamais plus petite que la cible (pas de flou).
        assertEquals(1, avatarDecodeSampleSize(512, 512))
        assertEquals(1, avatarDecodeSampleSize(512, 300))
        assertEquals(2, avatarDecodeSampleSize(512, 200))
        assertEquals(4, avatarDecodeSampleSize(512, 120))
        assertEquals(8, avatarDecodeSampleSize(1024, 120))
        // Entrées dégénérées : pas de division par zéro, pas de crash.
        assertEquals(1, avatarDecodeSampleSize(0, 120))
        assertEquals(1, avatarDecodeSampleSize(512, 0))
    }

    @Test
    fun choixAvatarsAnimesCycleEtRepli() {
        // Animations système réduites : repos fixe, jamais de cycle forcé.
        assertEquals(
            AvatarPresenceState.IDLE,
            choiceDemoPresence("nova", tick = 3, reduceMotion = true)
        )
        // Déterministe : même preset + même tick = même état.
        assertEquals(
            choiceDemoPresence("bibo", tick = 2, reduceMotion = false),
            choiceDemoPresence("bibo", tick = 2, reduceMotion = false)
        )
        // Le cycle parcourt les quatre états vivants sur 4 ticks.
        val seen = (0 until CHOICE_DEMO_PRESENCES.size)
            .map { choiceDemoPresence("zephyr", tick = it, reduceMotion = false) }
            .toSet()
        assertEquals(CHOICE_DEMO_PRESENCES.toSet(), seen)
        assertTrue(CHOICE_DEMO_PRESENCES.none { it == AvatarPresenceState.IDLE })
    }

    @Test
    fun serverStatesMapToTheSamePresence() {
        assertEquals(
            AvatarPresenceState.PAUSED,
            avatarPresenceForServer(deliveryEnabled = false, shadowMode = false, agentEnabled = true, backgroundEnabled = true)
        )
        assertEquals(
            AvatarPresenceState.OBSERVATION,
            avatarPresenceForServer(deliveryEnabled = true, shadowMode = true, agentEnabled = true, backgroundEnabled = true)
        )
        assertEquals(
            AvatarPresenceState.IDLE,
            avatarPresenceForServer(deliveryEnabled = true, shadowMode = false, agentEnabled = true, backgroundEnabled = true)
        )
    }

    @Test
    fun presenceDeduiteDesRunsServeurEtDesTachesDeFond() {
        // Phase 4 (plan v21) : un run serveur actif allume « working » sur
        // les surfaces, pas seulement un outil du chat ; l'écoute et la
        // décision gardent leur priorité.
        assertEquals(
            AvatarPresenceState.ACTION,
            deriveAvatarPresence(isAgentRunActive = true)
        )
        // Même priorité v22 : un run actif (ACTION) prime sur l'écoute et
        // sur la décision en attente.
        assertEquals(
            AvatarPresenceState.ACTION,
            deriveAvatarPresence(isListening = true, isAgentRunActive = true)
        )
        assertEquals(
            AvatarPresenceState.ACTION,
            deriveAvatarPresence(isWaitingDecision = true, isAgentRunActive = true)
        )
        assertEquals(
            AvatarPresenceState.LISTENING,
            deriveAvatarPresence(isListening = true)
        )
        assertTrue(isAgentRunActiveStatus("running"))
        assertTrue(isAgentRunActiveStatus(" RUNNING "))
        assertTrue(!isAgentRunActiveStatus("completed_verified"))
        assertTrue(!isAgentRunActiveStatus(null))
        assertTrue(hasActiveAgentRun(listOf(
            AgentRunItem(id = "r1", status = "running"),
            AgentRunItem(id = "r2", status = "completed_verified")
        )))
        assertTrue(!hasActiveAgentRun(listOf(
            AgentRunItem(id = "r1", status = "cancelled")
        )))
        // Tâche/responsabilité : l'avatar dit vrai à chaque état.
        assertEquals(AvatarPresenceState.ACTION, avatarPresenceForResponsibilityStatus("planning"))
        assertEquals(AvatarPresenceState.ACTION, avatarPresenceForResponsibilityStatus("active"))
        assertEquals(
            AvatarPresenceState.WAITING_DECISION,
            avatarPresenceForResponsibilityStatus("waiting_for_user")
        )
        assertEquals(AvatarPresenceState.ERROR, avatarPresenceForResponsibilityStatus("failed"))
        assertEquals(AvatarPresenceState.PAUSED, avatarPresenceForResponsibilityStatus("paused"))
        assertEquals(AvatarPresenceState.IDLE, avatarPresenceForResponsibilityStatus("completed"))
        assertEquals(AvatarPresenceState.IDLE, avatarPresenceForResponsibilityStatus("cancelled"))
        // Sous-agent : running = working, décision bloquée = attente, échec = erreur.
        assertEquals(AvatarPresenceState.ACTION, avatarPresenceForAgentRunStatus("running"))
        assertEquals(
            AvatarPresenceState.WAITING_DECISION,
            avatarPresenceForAgentRunStatus("decision_required")
        )
        assertEquals(
            AvatarPresenceState.WAITING_DECISION,
            avatarPresenceForAgentRunStatus("blocked")
        )
        assertEquals(AvatarPresenceState.ERROR, avatarPresenceForAgentRunStatus("failed"))
        assertEquals(
            AvatarPresenceState.IDLE,
            avatarPresenceForAgentRunStatus("completed_verified")
        )
    }
}
