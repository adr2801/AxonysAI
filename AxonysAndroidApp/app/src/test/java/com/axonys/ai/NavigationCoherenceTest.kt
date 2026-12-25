package com.axonys.ai

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * Garde-fou navigation (addendum Idées/Rêves) : le pager principal a 4 pages,
 * Idées/Rêves vit en overlay — aucune destination fantôme ne doit subsister.
 */
class NavigationCoherenceTest {
    private fun source(path: String): String = File(path).readText()

    @Test
    fun pagerHasExactlyFiveTypedPagesAndNoDeadIdeasBranch() {
        // 17/12 : Réglages restauré en page directe (page 4) — l'absorption
        // dans le centre par tap avatar était une proposition non demandée.
        assertEquals(5, MAIN_PAGE_COUNT)
        val main = source("src/main/java/com/axonys/ai/MainScreen.kt")
        assertTrue(main.contains("pageCount = { MAIN_PAGE_COUNT }"))
        assertFalse(main.contains("4 -> IdeasScreen"))
        assertFalse(main.contains("IdeasScreen("))
    }

    @Test
    fun drawerOpensIdeasOverlayInsteadOfPageFour() {
        val drawer = source("src/main/java/com/axonys/ai/AxonysScreen.kt")
        // 17/12 : la page 4 existe désormais (Réglages directe) ; Idées/Rêves
        // reste un overlay, jamais une page du pager.
        assertTrue(drawer.contains("onNavigateToPage(4)"))
        assertTrue(drawer.contains("openOverlay(AxonysOverlay.IDEES)"))
        assertTrue(drawer.contains("Idées / Rêves"))
    }

    @Test
    fun notificationChannelsSeparateUrgentProposalsAndBriefing() {
        fun item(type: String, proposalId: String? = null) = AgentNotificationItem(
            id = "n1", type = type, title = "t", message = "m", proposal_id = proposalId
        )
        assertEquals(
            AgentNotificationSyncWorker.CHANNEL_PROPOSALS,
            AgentNotificationSyncWorker.channelIdFor(item("proposal", proposalId = "p1"))
        )
        assertEquals(
            AgentNotificationSyncWorker.CHANNEL_URGENT,
            AgentNotificationSyncWorker.channelIdFor(item("task_due"))
        )
        assertEquals(
            AgentNotificationSyncWorker.CHANNEL_BRIEFING,
            AgentNotificationSyncWorker.channelIdFor(item("morning_briefing"))
        )
        assertEquals(
            AgentNotificationSyncWorker.CHANNEL_PROPOSALS,
            AgentNotificationSyncWorker.channelIdFor(item("commitment_follow_up"))
        )
    }

    @Test
    fun cameraCaptureIsWiredThroughFileProvider() {
        val activity = source("src/main/java/com/axonys/ai/MainActivity.kt")
        assertTrue(activity.contains("ActivityResultContracts.TakePicture()"))
        assertTrue(activity.contains("FileProvider.getUriForFile"))
        assertTrue(activity.contains("launchCameraCapture()"))
        val capsule = source("src/main/java/com/axonys/ai/ui/components/JarvisScreenComponents.kt")
        assertTrue(capsule.contains("Icons.Default.PhotoCamera"))
        assertTrue(capsule.contains("Prendre une photo"))
    }

    @Test
    fun proposalActionsAndPhotoPipelineHaveVisibleGuards() {
        val viewModel = source("src/main/java/com/axonys/ai/MainViewModel.kt")
        // Anti-double-tap + jeton optimiste sur l'action typée unique.
        assertTrue(viewModel.contains("if (confirmingActionProposalFor != null) return"))
        assertTrue(viewModel.contains("expected_updated_at = expectedUpdatedAt"))
        assertTrue(viewModel.contains("\"stale_version\""))
        // Photo : rotation EXIF appliquée et échec d'encodage explicite.
        assertTrue(viewModel.contains("ExifInterface.TAG_ORIENTATION"))
        assertTrue(viewModel.contains("Impossible de lire ou compresser la photo jointe"))
        val activity = source("src/main/java/com/axonys/ai/MainActivity.kt")
        assertTrue(activity.contains("STATE_PENDING_CAMERA_FILE"))
        assertTrue(activity.contains("onSaveInstanceState"))
        val decisions = source("src/main/java/com/axonys/ai/DecisionsScreen.kt")
        assertTrue(decisions.contains("proposal.hasPreparedContent()"))
        val capsule = source("src/main/java/com/axonys/ai/ui/components/JarvisScreenComponents.kt")
        assertTrue(capsule.contains("Icons.Default.PhotoCamera"))
        assertFalse(capsule.contains("Modifier.size(36.dp)"))
        // Stop de génération : job local annulable + signal serveur.
        assertTrue(viewModel.contains("fun cancelGeneration()"))
        assertTrue(viewModel.contains("chunk.tool_done"))
        assertTrue(capsule.contains("Arrêter la génération"))
        val api = source("src/main/java/com/axonys/ai/AxonysApiClient.kt")
        assertTrue(api.contains("chat/{requestId}/cancel"))
    }

    @Test
    fun googleWriteScopeIsNeverRequestedByDefault() {
        // Audit v9 : l'écran annonce la lecture ; aucun scope d'écriture ou
        // d'envoi ne doit être demandé depuis l'appareil. L'envoi passe par
        // le grant serveur gouverné (dictée exacte), pas par un jeton local.
        val auth = source("src/main/java/com/axonys/ai/AuthManager.kt")
        assertFalse(auth.contains("gmail.compose"))
        assertFalse(auth.contains("gmail.modify"))
        assertFalse(auth.contains("auth/calendar.events\""))
        assertTrue(auth.contains("gmail.readonly"))
        assertTrue(auth.contains("calendar.events.readonly"))
    }

    @Test
    fun purchaseButtonsShowPlayPriceOrStayDisabled() {
        val billing = source("src/main/java/com/axonys/ai/BillingManager.kt")
        assertTrue(billing.contains("fun productPrices()"))
        assertTrue(billing.contains("formattedPrice"))
        val settings = source("src/main/java/com/axonys/ai/SettingsScreen.kt")
        assertTrue(settings.contains("prix indisponible"))
        assertTrue(settings.contains("productPrices.containsKey"))
        val viewModel = source("src/main/java/com/axonys/ai/MainViewModel.kt")
        assertTrue(viewModel.contains("fun refreshProductPrices()"))
    }

    @Test
    fun adsFailClosedWithoutConsentOrRealAdIds() {
        // Audit v9 : pub fail-open supprimée — consentement UMP en erreur =
        // pas de pub en release ; identifiants de test réservés au debug.
        val consent = source("src/main/java/com/axonys/ai/AdsConsentManager.kt")
        assertFalse(consent.contains("canRequestAds = true"))
        // v12 : plus aucun contournement DEBUG du consentement, même en debug.
        assertFalse(consent.contains("BuildConfig.DEBUG"))
        val ads = source("src/main/java/com/axonys/ai/AdsRepository.kt")
        assertFalse(ads.contains(".ifBlank { \"ca-app-pub-"))
        assertTrue(ads.contains("if (BuildConfig.DEBUG) \"ca-app-pub-3940256099942544/5224354917\""))
        val viewModel = source("src/main/java/com/axonys/ai/MainViewModel.kt")
        assertTrue(viewModel.contains("récompense non créditée"))
    }

    @Test
    fun responsibilityButtonsShareOneImmediateLock() {
        // Retour utilisateur : boutons du centre de contrôle perçus morts.
        // Le verrou anti-double-action doit être posé avant tout appel
        // asynchrone, et l'UI doit désactiver pendant la mutation en cours
        // (jamais un bouton actif dont le tap serait ignoré en silence).
        val viewModel = source("src/main/java/com/axonys/ai/MainViewModel.kt")
        assertTrue(viewModel.contains("responsibilityPendingId = responsibilityId"))
        val panel = source("src/main/java/com/axonys/ai/AgentControlPanel.kt")
        assertFalse(panel.contains("responsibilityPendingId != responsibility.id"))
        assertTrue(panel.contains("viewModel.responsibilityPendingId == null"))
        // Cases d'étapes : le serveur accepte pause/attente (reprise tracée).
        assertTrue(panel.contains("setOf(\"active\", \"paused\", \"waiting_for_user\")"))
        // Une responsabilité expirée se relance, elle n'est pas un cul-de-sac.
        assertTrue(panel.contains("setOf(\"paused\", \"failed\", \"expired\")"))
        // Sections dépliantes : cible 48 dp + état conservé à la recréation.
        assertTrue(panel.contains("heightIn(min = 48.dp)"))
        assertTrue(panel.contains("by rememberSaveable { mutableStateOf(false) }"))
        val capsule = source("src/main/java/com/axonys/ai/ui/components/JarvisScreenComponents.kt")
        assertTrue(capsule.contains("responsibilityActionPending"))
        assertTrue(capsule.contains("enabled = !busy"))
    }

    @Test
    fun calendarEditExistsInDecisionsLikeInChat() {
        // Avant : onEdit calendrier valait null dans Décisions alors que le
        // serveur sait éditer un événement préparé — bouton absent, pas mort.
        val decisions = source("src/main/java/com/axonys/ai/DecisionsScreen.kt")
        assertTrue(decisions.contains("editingCalendarProposal = proposal"))
        assertTrue(decisions.contains("CalendarEventFormDialog("))
        assertTrue(decisions.contains("prepareCalendarEvent("))
        assertTrue(decisions.contains("confirmCalendarEvent(proposal.id)"))
        assertTrue(decisions.contains("calendarPrepared"))
    }

    @Test
    fun skillsHaveARealScreenInSuivis() {
        // Avant : « Routines actives » du tiroir menait aux Réglages sans
        // liste — les routines créées (y compris par adoption de rêve)
        // étaient invisibles et non gérables depuis l'app.
        val monitors = source("src/main/java/com/axonys/ai/MonitorsScreen.kt")
        assertTrue(monitors.contains("fun SkillsSection(viewModel: MainViewModel, onOpenChatProposal: (String) -> Unit = {})"))
        assertTrue(monitors.contains("dryRunUserSkill(skill.id)"))
        assertTrue(monitors.contains("setUserSkillStatus(skill.id, \"active\")"))
        assertTrue(monitors.contains("createUserSkill(description)"))
        val suivis = source("src/main/java/com/axonys/ai/SuivisScreen.kt")
        assertTrue(suivis.contains("\"Routines\""))
        assertTrue(suivis.contains("SkillsSection(viewModel, onOpenChatProposal)"))
        val screen = source("src/main/java/com/axonys/ai/AxonysScreen.kt")
        assertTrue(screen.contains("openOverlay(AxonysOverlay.SUIVIS, segment = 2)"))
    }

    @Test
    fun spotlightAndFocusStayDormantUntilDecided() {
        // Décision opérateur (11/12) : Spotlight et Focus sont des écrans
        // dormants, inutiles pour l'instant — aucun accès depuis l'hôte
        // d'overlay ni depuis le tiroir tant qu'ils ne sont pas décidés.
        val host = source("src/main/java/com/axonys/ai/AxonysOverlayHost.kt")
        assertFalse(host.contains("AxonysOverlay.SPOTLIGHT"))
        assertFalse(host.contains("AxonysOverlay.FOCUS"))
        val screen = source("src/main/java/com/axonys/ai/AxonysScreen.kt")
        assertFalse(screen.contains("openOverlay(AxonysOverlay.SPOTLIGHT"))
        assertFalse(screen.contains("openOverlay(AxonysOverlay.FOCUS"))
    }

    @Test
    fun bottomBarIsWiredToThePager() {
        // Audit v9 : aucune barre basse visible (pager seul, navigation
        // invisible). Le composant existait dans le design system mais
        // n'était branché nulle part, avec des libellés d'avant la
        // réorganisation des pages (« Décisions » en page 2).
        val main = source("src/main/java/com/axonys/ai/MainScreen.kt")
        assertTrue(main.contains("bottomBar = {"))
        assertTrue(main.contains("AxonysBottomNavigation("))
        // Barre masquée sous tiroir/overlays (capture appareil : elle
        // transparaissait sous le centre de contrôle ouvert).
        assertTrue(main.contains("viewModel.overlay == null && !viewModel.showSidebar"))
        assertTrue(main.contains("pagerState.animateScrollToPage(page)"))
        val design = source("src/main/java/com/axonys/ai/ui/components/AxonysDesign.kt")
        assertTrue(design.contains("BottomNavItem(0, AxonysIconOverview, \"Aujourd’hui\")"))
        assertTrue(design.contains("BottomNavItem(2, AxonysIconFocus, \"Priorités\")"))
        // Cinq destinations : Réglages en accès direct (17/12), centre de
        // contrôle distinct ouvert par l'avatar.
        assertTrue(design.contains("BottomNavItem(3, AxonysIconDecisions, \"Décisions\", pendingProposalsCount)"))
        assertTrue(design.contains("BottomNavItem(4, AxonysIconTune, \"Réglages\")"))
        assertTrue(main.contains("4 -> SettingsScreen("))
        // S4 : navigation unique — Décisions est la page 3 du pager.
        assertTrue(main.contains("3 -> DecisionsScreen("))
        assertFalse(main.contains("openOverlay(AxonysOverlay.DECISIONS)"))
        assertFalse(design.contains("BottomNavItem(2, Icons.Filled.CheckCircle, \"Décisions\""))
        // Icônes sur mesure Axonys (retour opérateur : pictogrammes Material
        // génériques jugés trop peu « technologie »), tiroir aligné.
        assertTrue(design.contains("AxonysIconSpark"))
        assertTrue(design.contains("AxonysIconOverview"))
        // Barre flottante translucide plutôt que NavigationBar pleine largeur.
        assertTrue(design.contains("RoundedCornerShape(30.dp)"))
        assertTrue(design.contains("surfaceContainerLow.copy(alpha = 0.92f)"))
        val screen = source("src/main/java/com/axonys/ai/AxonysScreen.kt")
        assertTrue(screen.contains("AxonysIconSpark"))
        assertTrue(screen.contains("AxonysIconTune"))
    }

    @Test
    fun enTeteChatNeComprimePasAvatarEtNom() {
        // Phase 0 (capture appareil adb) : AgentPresence en fillMaxWidth()
        // dans la Row d'en-tête prenait toute la largeur et compressait la
        // colonne avatar + nom du fil à zéro — avatar dessiné mais invisible.
        val screen = source("src/main/java/com/axonys/ai/AxonysScreen.kt")
        assertTrue(screen.contains("compact = true"))
        val design = source("src/main/java/com/axonys/ai/ui/components/AxonysDesign.kt")
        assertTrue(design.contains("compact: Boolean = false"))
        assertTrue(design.contains("if (compact) Modifier else Modifier.fillMaxWidth()"))
    }

    @Test
    fun offlineLocalToolsFailHonestlyInFrench() {
        // Hors ligne, un outil backend doit échouer avec un message clair
        // pour le modèle local, jamais une erreur réseau anglaise brute.
        val toolbox = source("src/main/java/com/axonys/ai/AxonysToolbox.kt")
        assertTrue(toolbox.contains("Cet outil nécessite une connexion Internet (mode hors ligne)."))
        assertTrue(toolbox.contains("Outil temporairement indisponible"))
        assertFalse(toolbox.contains("Erreur: " + '$' + "{e.message}"))
    }

    @Test
    fun consultativeProposalsDoNotPromiseAConfirmation() {
        // Types consultatifs (veille, suggestion, replan, brouillon) : le
        // pied de carte ne doit pas promettre une confirmation « depuis la
        // discussion » qui n'existe nulle part pour eux.
        val decisions = source("src/main/java/com/axonys/ai/DecisionsScreen.kt")
        assertTrue(decisions.contains("Proposition consultative : aucune confirmation requise"))
        // Jeu consultatif centralisé (Models) — plus de liste dupliquée.
        val models = source("src/main/java/com/axonys/ai/Models.kt")
        assertTrue(models.contains("fun isConsultativeProposalType"))
        assertTrue(models.contains("\"web_digest\", \"event_suggestion\", \"day_replan\", \"workspace_draft\""))
        assertTrue(decisions.contains("isConsultativeProposalType(proposal.type)"))
        // 404 du 13/12 soir : ni formulaire AXON pour un digest, et le rapport
        // complet se lit directement depuis Décisions.
        assertTrue(decisions.contains("Consulter le rapport complet"))
        assertTrue(decisions.contains("WebDigestReaderDialog"))
    }

    @Test
    fun taskPayloadIsSanitizedBeforeServerValidation() {
        // Le serveur rejette (422) nom >500 car., critères hors 0..10, score
        // hors 0..100 et échéances sans fuseau ; l'app avalait l'erreur en
        // silence et la tâche disparaissait à la resynchronisation.
        val viewModel = source("src/main/java/com/axonys/ai/MainViewModel.kt")
        assertTrue(viewModel.contains("coerceIn(0.0, 100.0)"))
        assertTrue(viewModel.contains("synchronisation serveur a échoué"))
        assertTrue(viewModel.contains("fun safeDue("))
        val toolbox = source("src/main/java/com/axonys/ai/AxonysToolbox.kt")
        assertTrue(toolbox.contains("take(500)"))
    }

    @Test
    fun responsibilitiesSectionSurvivesPartialPayloads() {
        // Crash réel sur appareil : ouvrir « Responsabilités confiées »
        // plantait (NPE events.take) quand le serveur omettait « events ».
        val panel = source("src/main/java/com/axonys/ai/AgentControlPanel.kt")
        assertTrue(panel.contains("responsibility.events.orEmpty()"))
        assertTrue(panel.contains("responsibility.steps.orEmpty()"))
        assertFalse(panel.contains("responsibility.events.take(3)"))
    }

    @Test
    fun noRetrofitWildcardMapBodiesRemain() {
        // Retrofit refuse Map<String, Any?> en @Body (« type variable or
        // wildcard ») : clôture/suppression/réouverture des tâches
        // impossibles côté client (vu au logcat appareil). Corps typés.
        val api = source("src/main/java/com/axonys/ai/AxonysApiClient.kt")
        assertFalse(api.contains("@Body body: Map<String, Any?>"))
        assertFalse(api.contains("@Body request: Map<String, Any?>"))
        assertTrue(api.contains("TaskIdRequest"))
    }

    @Test
    fun autonomyControlsGreyOutWhenAgentPaused() {
        // Audit v10 : le vert « actif » ne doit jamais coexister avec la
        // pause globale (vu en capture appareil : switches verts, agent off).
        val panel = source("src/main/java/com/axonys/ai/AgentControlPanel.kt")
        assertTrue(panel.contains("val autonomyUsable = state.signedIn && state.enabled"))
        assertTrue(panel.contains("signedIn && viewModel.cloudAgentEnabled"))
        assertTrue(panel.contains("Agent en pause : ces choix sont sans effet"))
    }

    @Test
    fun followRunsAreJournaledAndVisibleOnCards() {
        val panel = source("src/main/java/com/axonys/ai/MonitorsScreen.kt")
        assertTrue(panel.contains("fun FollowRunLine("))
        assertTrue(panel.contains("FollowRunHistoryDialog("))
        assertTrue(panel.contains("Lancer maintenant"))
        val viewModel = source("src/main/java/com/axonys/ai/MainViewModel.kt")
        assertTrue(viewModel.contains("fun runFollowNow("))
        assertTrue(viewModel.contains("fun refreshFollowRuns()"))
    }

    @Test
    fun v10HonestyGuards() {
        val panel = source("src/main/java/com/axonys/ai/AgentControlPanel.kt")
        assertTrue(panel.contains("fun autonomyEffectSummary(level: Int): String"))
        val decisions = source("src/main/java/com/axonys/ai/DecisionsScreen.kt")
        assertTrue(decisions.contains("duplicateCounts"))
        assertTrue(decisions.contains("à décider · Historique de tes choix."))
        val card = source("src/main/java/com/axonys/ai/ui/components/ProposalCard.kt")
        assertTrue(card.contains("Proposée " + '$' + "count fois"))
        assertTrue(card.contains("TaskDeadlineCodec.expiryLabel(expiresAt)"))
        val codec = source("src/main/java/com/axonys/ai/TaskDeadlinePicker.kt")
        assertTrue(codec.contains("fun expiryLabel("))
        assertTrue(codec.contains("fun relativeLabel("))
    }

    @Test
    fun onboardingTimezonePrefilledFromDevice() {
        val onboarding = source("src/main/java/com/axonys/ai/OnboardingEntryScreen.kt")
        assertTrue(onboarding.contains("TimeZone.getDefault().id"))
        assertTrue(onboarding.contains("qId == \"q_fuseau\""))
    }

    @Test
    fun retourCaptures17DecembreApplique() {
        // Centre de contrôle : chaque entrée ouvre un écran réel persisté,
        // plus de vitrine (Avancé mort, Identité qui rebouclait sur
        // l'accueil, état répété deux fois, nom codé « Axonys »).
        val host = source("src/main/java/com/axonys/ai/AxonysOverlayHost.kt")
        assertTrue(host.contains("centrePageForPanelTab"))
        assertTrue(host.contains("AgentPanelIdentityContent(viewModel)"))
        assertTrue(host.contains("AgentPanelAutonomyContent("))
        assertTrue(host.contains("CentreAdvancedContent(viewModel, signedIn)"))
        assertFalse(host.contains("État actuel :"))
        assertTrue(host.contains("avatarPresenceLabel(currentPresence, name)"))
        // Priorités : saisie personnelle d'abord, liste dessous, préparées
        // en complément — plus d'écran vide « demande-moi de préparer ».
        val priorites = source("src/main/java/com/axonys/ai/PrioritizerScreen.kt")
        val saisie = priorites.indexOf("\"Ta priorité\"")
        val liste = priorites.indexOf("\"Ta liste\"")
        val preparees = priorites.indexOf("\"Préparées par Axonys\"")
        assertTrue(saisie >= 0 && liste > saisie && preparees > liste)
        assertFalse(priorites.contains("title = \"Aucune priorité\""))
        // Chat : photo seule envoyable (« Décris cette photo »), avatar qui
        // se réduit, pas de divider sous le bandeau fondu.
        val screen = source("src/main/java/com/axonys/ai/AxonysScreen.kt")
        assertTrue(screen.contains("Décris cette photo."))
        assertTrue(screen.contains("headerAvatarSize"))
        assertTrue(screen.contains("onNavigateToPage(4)"))
        val capsule = source(
            "src/main/java/com/axonys/ai/ui/components/JarvisScreenComponents.kt")
        assertTrue(capsule.contains("selectedImageUri != null || hasDocument"))
        // Réglages distinct du centre : le tiroir ne confond plus les deux.
        assertTrue(screen.contains("\"Centre de contrôle\""))
    }

    @Test
    fun overlayBlocksTapsAndDrawerButtonHasOnePlace() {
        // Écrans par-dessus les autres (centre de contrôle…) : l'hôte
        // d'overlay consomme tous les taps, zones vides comprises, sinon
        // le tap traverse jusqu'à la page en dessous (bouton tiroir de
        // l'en-tête du chat sous le centre) ; ouvrir un overlay referme
        // le tiroir (exclusion mutuelle, retour appareil 18/12).
        val host = source("src/main/java/com/axonys/ai/AxonysOverlayHost.kt")
        assertTrue(host.contains("indication = null"))
        val viewModel = source("src/main/java/com/axonys/ai/MainViewModel.kt")
        assertTrue(viewModel.contains("showSidebar = false"))
        // Bouton tiroir EN HAUT à gauche, intégré à l'en-tête de chaque
        // page (correction opérateur 18/12 : pas de flottant en bas) ;
        // plus aucun bouton flottant dans MainScreen.
        val main = source("src/main/java/com/axonys/ai/MainScreen.kt")
        assertFalse(main.contains("AxonysMenuButton"))
        assertTrue(main.contains("onOpenMenu = { viewModel.showSidebar = true }"))
        val screen = source("src/main/java/com/axonys/ai/AxonysScreen.kt")
        assertTrue(screen.contains("showSidebar = !viewModel.showSidebar"))
        // Barre du chat : le contenu sous-jacent est flouté et fondu sous
        // une teinte translucide, sans dépendre de l'ancien alpha exact.
        assertTrue(screen.contains("drawLayer(blurLayer)"))
        assertTrue(screen.contains("BlendMode.DstIn"))
        assertTrue(screen.contains("headerTint.copy(alpha = "))
        assertTrue(screen.contains("topContentPadding = clearance"))
        val dashboard = source("src/main/java/com/axonys/ai/NeuralDashboardScreen.kt")
        assertTrue(dashboard.contains("AxonysMenuButton("))
        val decisions = source("src/main/java/com/axonys/ai/DecisionsScreen.kt")
        assertTrue(decisions.contains("AxonysMenuButton("))
        val priorites = source("src/main/java/com/axonys/ai/PrioritizerScreen.kt")
        assertTrue(priorites.contains("onOpenMenu"))
        val reglages = source("src/main/java/com/axonys/ai/SettingsScreen.kt")
        assertTrue(reglages.contains("onOpenMenu"))
    }

    @Test
    fun ideasOverlayHasVisibleCloseAndNoPhantomCallbacks() {
        val host = source("src/main/java/com/axonys/ai/AxonysOverlayHost.kt")
        assertTrue(host.contains("Fermer les idées et les rêves"))
        assertTrue(host.contains("IdeasScreen(viewModel = viewModel)"))
        val ideas = source("src/main/java/com/axonys/ai/ui/components/IdeasScreen.kt")
        assertFalse(ideas.contains("onNavigateToPage"))
        assertFalse(ideas.contains("onOpenChatProposal"))
    }
}
