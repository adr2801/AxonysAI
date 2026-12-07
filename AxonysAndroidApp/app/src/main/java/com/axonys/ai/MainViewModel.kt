package com.axonys.ai

import android.app.Application
import android.app.Activity
import android.app.DownloadManager
import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.net.Uri
import android.os.SystemClock
import android.util.Base64
import android.util.Log
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.core.content.edit
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.google.android.gms.auth.api.signin.GoogleSignInAccount
import com.google.gson.Gson
import com.google.gson.reflect.TypeToken
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.flow.onCompletion
import kotlinx.coroutines.launch
import kotlinx.coroutines.Job
import kotlinx.coroutines.withContext
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

import androidx.compose.ui.graphics.Color
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import java.io.ByteArrayOutputStream
import java.io.File
import java.util.Locale
import java.util.TimeZone
import java.util.UUID
import android.graphics.Color as AndroidColor

import com.axonys.ai.AxonysUndoAction
import com.axonys.ai.DeletedMessageUndo
import com.axonys.ai.OnboardingPermission
import com.axonys.ai.OnboardingUiState
import com.axonys.ai.defaultOnboardingQuestions
import com.axonys.ai.defaultOnboardingPermissions
import com.axonys.ai.OnboardingStep
import com.axonys.ai.OnboardingEntryScreen
import com.axonys.ai.OnboardingScreen
import com.axonys.ai.ProfileSummaryScreen
import com.axonys.ai.PermissionsScreen

/** Cadence maximale de rafraîchissement du fil pendant le streaming SSE :
 *  chaque token est accumulé (bon marché), mais l'état Compose n'est publié
 *  qu'à ~20 Hz au lieu d'une recomposition par token. */
private const val STREAM_UI_THROTTLE_MS = 50L

data class AxonysUndoAction(
    val title: String,
    val onUndo: () -> Unit
)

data class DeletedMessageUndo(
    val message: AxonysChatMessage,
    val threadId: String
)

class MainViewModel(application: Application) : AndroidViewModel(application) {

    var accountUsage by mutableStateOf<UsageBudget?>(null)

    var rewardedAdInProgress by mutableStateOf(false)
    var rewardedAdMessage by mutableStateOf<String?>(null)
    var budgetMessage by mutableStateOf<String?>(null)

    private val applicationContext = application.applicationContext
    private val prefs = PrefsManager.getEncryptedPrefs(application)

    var agentAutonomousMode by mutableStateOf(prefs.getBoolean("agent_autonomous_mode", false))

    fun updateAgentAutonomousMode(enabled: Boolean) {
        agentAutonomousMode = enabled
        prefs.edit { putBoolean("agent_autonomous_mode", enabled) }
        queueAgentSettings(AgentSettingsIntent(autonomyLevel = if (enabled) "bounded" else "consultative"))
    }

    /** Nombre d'événements du calendrier local envoyés au backend (pour l'affichage du mode local). */
    var localCalendarEventsCount by mutableStateOf(0)

    /** Envoie les événements du calendrier local au backend comme faits situationnels.
     *  Fonctionne sans compte Google connecté. Idempotent (upsert par source_reference). */
    fun sendLocalCalendarContext(identityToken: String) {
        if (!LocalContextSync.hasExplicitCloudConsent(applicationContext)) return
        viewModelScope.launch(Dispatchers.IO) {
            try {
                val events = contextCollector.getLocalCalendarEvents()
                if (events.isNotEmpty()) {
                    repository.sendLocalCalendarEvents(identityToken, events)
                    withContext(Dispatchers.Main) {
                        localCalendarEventsCount = events.size
                    }
                }
            } catch (error: Exception) {
                Log.w("MainViewModel", "Envoi contexte local échoué: ${error::class.simpleName}")
            }
        }
    }

    /** Crée un événement dans le calendrier local du téléphone et l'enregistre au backend.
     *  Nécessite une confirmation utilisateur avant appel (pas d'écriture automatique). */
    fun createLocalCalendarEvent(
        identityToken: String,
        title: String,
        startMillis: Long,
        endMillis: Long,
        location: String? = null
    ) {
        viewModelScope.launch(Dispatchers.IO) {
            try {
                val eventId = repository.createLocalCalendarEvent(
                    applicationContext, identityToken, title, startMillis, endMillis, location
                )
                if (eventId != null) {
                    withContext(Dispatchers.Main) {
                        localCalendarEventsCount = localCalendarEventsCount + 1
                    }
                }
            } catch (error: Exception) {
                Log.w("MainViewModel", "Création événement local échouée: ${error::class.simpleName}")
            }
        }
    }

    // 044 : notifs « c'est fait » personnalisées (MCP + LLM sous quota) ou sobres.
    var agentNotifPersonalized by mutableStateOf(prefs.getBoolean("agent_notif_personalized", false))

    fun updateAgentNotifPersonalized(enabled: Boolean) {
        agentNotifPersonalized = enabled
        prefs.edit { putBoolean("agent_notif_personalized", enabled) }
        queueAgentSettings(AgentSettingsIntent(notifStyle = if (enabled) "personnalise" else "sobre"))
    }

    /** Indique si le compte Google est connecté (pour l'affichage du mode local/cloud). */
    var googleConnected by mutableStateOf(false)

    fun checkGoogleConnection(identityToken: String) {
        viewModelScope.launch(Dispatchers.IO) {
            try {
                val status = repository.getGoogleOAuthStatus(identityToken)
                withContext(Dispatchers.Main) {
                    googleConnected = status.connected == true
                }
            } catch (error: Exception) {
                withContext(Dispatchers.Main) {
                    googleConnected = false
                }
            }
        }
    }

    var lastUndoableAction by mutableStateOf<AxonysUndoAction?>(null)

    /** Dernier message supprimé, gardé dans le fil pour une restauration explicite. */
    var deletedMessageForUndo by mutableStateOf<DeletedMessageUndo?>(null)

    fun triggerUndoAction(title: String, onUndo: () -> Unit) {
        lastUndoableAction = AxonysUndoAction(title, onUndo)
    }

    fun dismissUndoAction() {
        lastUndoableAction = null
    }

    fun executeUndo() {
        val action = lastUndoableAction ?: return
        lastUndoableAction = null
        action.onUndo()
    }

    private val messageDao = AxonysDatabase.get(application).messageDao()
    private val triageSampleDao = AxonysDatabase.get(application).triageSampleDao()
    private val pendingMessageDeletionDao = AxonysDatabase.get(application).pendingMessageDeletionDao()
    private var messageObserver: Job? = null
    private var briefingObserver: Job? = null
    private var briefingObserverOwner: String? = null
    private val repository = AxonysRepository()
    private val adsRepository = AdMobAdsRepository()
    private val taskSyncMutex = Mutex()
    private val deletingTaskIds = mutableSetOf<Int>()
    private val contextCollector = AxonysContextCollector(applicationContext!!)
    
    private val localIntelligence = AxonysLocalIntelligence(applicationContext!!, repository, contextCollector)
    private val chatRouter = AxonysChatRouter(localIntelligence, repository, applicationContext!!)

    fun startRewardedBudgetAd(activity: Activity) {
        if (rewardedAdInProgress) return
        if (!AdsConsentManager.canRequestAds) {
            rewardedAdMessage = "Publicité indisponible (consentement manquant)"
            return
        }
        if (BuildConfig.ADMOB_REWARDED_ID.isBlank()) {
            rewardedAdMessage = "Publicité non configurée"
            return
        }
        viewModelScope.launch {
            rewardedAdInProgress = true
            rewardedAdMessage = "Chargement de la publicité..."
            try {
                val identityToken = AuthManager.getFreshIdentityToken(applicationContext)
                val nonce = identityToken?.let { token ->
                    runCatching { repository.issueAdRewardNonce(token).nonce }.getOrNull()
                }

                adsRepository.showRewardedBudgetAd(activity) { completed ->
                    viewModelScope.launch(Dispatchers.IO) {
                        try {
                            if (!completed) throw IllegalStateException("Publicité non disponible ou non terminée")
                            if (identityToken != null && nonce != null) {
                                val response = repository.consumeAdReward(identityToken, nonce)
                                val usage = response.usage
                                    ?: repository.getAccountUsage(identityToken).usage
                                val bonus = (response.reward["bonus_percent"] as? Number)?.toInt() ?: 10
                                withContext(Dispatchers.Main) {
                                    accountUsage = usage
                                    rewardedAdMessage = "+$bonus points de budget ajoutés"
                                    rewardedAdInProgress = false
                                }
                            } else {
                                withContext(Dispatchers.Main) {
                                    rewardedAdMessage = "Publicité visionnée avec succès"
                                    rewardedAdInProgress = false
                                }
                            }
                        } catch (error: Exception) {
                            withContext(Dispatchers.Main) {
                                rewardedAdMessage = error.message ?: "La récompense n’a pas pu être confirmée"
                                rewardedAdInProgress = false
                            }
                        }
                    }
                }
            } catch (error: Exception) {
                rewardedAdMessage = "Impossible de préparer la publicité"
                rewardedAdInProgress = false
            }
        }
    }

    /**
     * Valide un achat Google Play puis rafraîchit le budget affiché (plan, plafond).
     * `silent` = rejeu au démarrage : le plan est mis à jour sans message.
     */
    fun verifyPurchase(productIds: List<String>, purchaseToken: String, identityToken: String, silent: Boolean = false) {
        viewModelScope.launch(Dispatchers.IO) {
            try {
                // Un reçu Play peut contenir plusieurs produits : on le valide une fois,
                // puis on consomme une seule fois le token s'il contient un pack de crédits.
                val response = repository.verifyGooglePurchase(identityToken, productIds.first(), purchaseToken)
                val usage = response.usage ?: repository.getAccountUsage(identityToken).usage
                val duplicate = response.purchase["duplicate"] == true
                withContext(Dispatchers.Main) {
                    accountUsage = usage
                    if (!silent && !duplicate) {
                        budgetMessage = when (response.purchase["plan"]) {
                            "plus" -> "Axonys Plus activé : 700 % de budget par mois."
                            else -> "Achat confirmé : crédits ajoutés à ton budget."
                        }
                    }
                }
                // Consomme les crédits côté Google Play après validation serveur,
                // afin que le pack puisse être racheté plusieurs fois (y compris en
                // rejeu silencieux ou en cas de doublon serveur). Les abonnements
                // (Plus) ne sont pas consommés ; `BillingManager.restore` rejoue la
                // consommation si elle échoue.
                val creditProductId = productIds.firstOrNull { productId -> AxonysProduct.entries.any {
                    it.productId == productId && it.creditsPercent != null
                } }
                if (creditProductId != null) {
                    val consumed = BillingRuntime.manager?.consumePurchaseSuspend(purchaseToken) ?: false
                    if (!consumed) {
                        // Le contenu a déjà été crédité côté serveur : on acquitte
                        // l'achat pour éviter un remboursement automatique, puis la
                        // consommation sera retentée au prochain rejeu (`restore`).
                        val acknowledged = BillingRuntime.manager
                            ?.acknowledgePurchaseSuspend(purchaseToken) ?: false
                        Log.w(
                            "Billing",
                            "Consommation échouée pour $creditProductId (acquitté=$acknowledged) — rejeu au prochain démarrage"
                        )
                    }
                }
            } catch (error: Exception) {
                // Le code HTTP est indispensable au diagnostic : 409 (token déjà
                // associé, achat non finalisé), 503 (validation Play non configurée)
                // et 401/403 (identité) n'ont pas la même remédiation.
                val httpCode = (error as? retrofit2.HttpException)?.code()
                Log.w(
                    "MainViewModel",
                    "Validation achat impossible: ${error::class.simpleName}" +
                        (httpCode?.let { " (HTTP $it)" } ?: "")
                )
                if (!silent) {
                    withContext(Dispatchers.Main) {
                        budgetMessage = when (httpCode) {
                            503 -> "Validation Play indisponible côté serveur. Réessaie plus tard."
                            409 -> "Achat déjà enregistré sous un autre compte Axonys."
                            else -> "Achat non confirmé par Axonys. Réessaie dans un instant."
                        }
                    }
                }
            }
        }
    }

    // Instance MLP partagée : chargée une seule fois, réutilisée pour le routage ET l'anticipation
    private val sharedMlp = AxonysMlpInference(applicationContext!!)

    private fun newAnticipationEngine() = AnticipationEngine(
        applicationContext!!,
        repository,
        sharedMlp,
        contextCollector
    )
    private var anticipationEngine = newAnticipationEngine()
    private var anticipationCollectJob: Job? = null
    private var locationJob: Job? = null
    private var backgroundStopJob: Job? = null
    private var anticipationActive = false

    /** Anticipation en arrière-plan (moteur 30 s + capteurs + GPS hors premier
     * plan). Activé par défaut : couper économise la batterie mais endort
     * l'anticipation hors app (les workers système continuent). */
    var anticipationBackgroundEnabled by mutableStateOf(
        prefs.getBoolean("anticipation_background_enabled", true)
    )

    fun updateAnticipationBackgroundEnabled(enabled: Boolean) {
        anticipationBackgroundEnabled = enabled
        prefs.edit { putBoolean("anticipation_background_enabled", enabled) }
    }

    /** Réflexes locaux hors ligne : exécution d'actions simples sans serveur. */
    var localFallbackEnabled by mutableStateOf(
        prefs.getBoolean("local_fallback_enabled", false)
    )
    var upcomingLocalCalendarEvent by mutableStateOf<LocalCalendarEvent?>(null)
        private set
    var localCalendarReadState by mutableStateOf(
        if (localFallbackEnabled) LocalCalendarReadState.READING else LocalCalendarReadState.NOT_ENABLED
    )
        private set
    private var localCalendarRefreshGeneration = 0

    /** Lecture locale seule pour Aujourd’hui ; cette méthode ne transmet rien au backend. */
    fun refreshUpcomingLocalCalendarEvent() {
        val generation = ++localCalendarRefreshGeneration
        val hasPermission = applicationContext.checkSelfPermission(Manifest.permission.READ_CALENDAR) ==
            PackageManager.PERMISSION_GRANTED
        if (!localFallbackEnabled || !hasPermission) {
            upcomingLocalCalendarEvent = null
            localCalendarReadState = if (localFallbackEnabled) {
                LocalCalendarReadState.UNAVAILABLE
            } else LocalCalendarReadState.NOT_ENABLED
            return
        }
        localCalendarReadState = LocalCalendarReadState.READING
        viewModelScope.launch(Dispatchers.IO) {
            val result = runCatching {
                contextCollector.getLocalCalendarEvents().minByOrNull { it.start }
            }
            withContext(Dispatchers.Main) {
                if (generation == localCalendarRefreshGeneration && localFallbackEnabled) {
                    upcomingLocalCalendarEvent = result.getOrNull()
                    localCalendarReadState = if (result.isSuccess) {
                        LocalCalendarReadState.READY
                    } else LocalCalendarReadState.UNAVAILABLE
                }
            }
        }
    }

    fun updateLocalFallbackEnabled(enabled: Boolean) {
        localFallbackEnabled = enabled
        prefs.edit { putBoolean("local_fallback_enabled", enabled) }
        refreshUpcomingLocalCalendarEvent()
        val manager = androidx.work.WorkManager.getInstance(applicationContext)
        if (enabled) manager.enqueueUniquePeriodicWork("axonys_local_reflex", androidx.work.ExistingPeriodicWorkPolicy.UPDATE,
            androidx.work.PeriodicWorkRequestBuilder<AnticipationWorker>(15, java.util.concurrent.TimeUnit.MINUTES).build())
        else manager.cancelUniqueWork("axonys_local_reflex")
    }

    private val iaPrioriseur = MlpPrioriseur(applicationContext)

    // UI States
    var themeMode by mutableStateOf(
        runCatching {
            ThemeMode.valueOf(prefs.getString("theme_mode", ThemeMode.SYSTEM.name) ?: ThemeMode.SYSTEM.name)
        }.getOrDefault(ThemeMode.SYSTEM)
    )

    private fun normalizeServerUrl(value: String): String {
        return AxonysApiClient.normalizeBaseUrl(value)
    }

    fun hasValidatedInternet(): Boolean {
        val connectivityManager = applicationContext?.getSystemService(ConnectivityManager::class.java)
            ?: return false
        val network = connectivityManager.activeNetwork ?: return false
        val capabilities = connectivityManager.getNetworkCapabilities(network) ?: return false
        return capabilities.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET) &&
            capabilities.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED)
    }

    var serverUrl by mutableStateOf(
        run {
            val stored = prefs.getString("server_url", null)
            val defaultUrl = BuildConfig.DEFAULT_SERVER_URL
            if (stored == null || stored.contains("hf.space") || stored.contains("cloudspaces.litng.ai")) {
                prefs.edit { putString("server_url", defaultUrl) }
                normalizeServerUrl(defaultUrl)
            } else {
                normalizeServerUrl(stored)
            }
        }
    )

    var isBriefingEnabled by mutableStateOf(prefs.getBoolean("briefing_enabled", false))
    var taskRemindersEnabled by mutableStateOf(false)
    var calendarPreparationEnabled by mutableStateOf(false)
    private val cloudSettingsMutex = Mutex()
    var cloudAgentEnabled by mutableStateOf(false)
    var agentSettingsLoaded by mutableStateOf(false)
    var agentSettingsPending by mutableStateOf(false)
    var agentDailyLimit by mutableStateOf(5)
    var agentDiscreteMode by mutableStateOf(false)
    var agentQuietStart by mutableStateOf<String?>(null)
    var agentPushEnabled by mutableStateOf(true)
        private set
    var agentQuietEnd by mutableStateOf<String?>(null)
    var agentActivity by mutableStateOf(AgentActivityResponse())
    var agentResponsibilities by mutableStateOf<List<AgentResponsibility>>(emptyList())
    var responsibilityCreatePending by mutableStateOf(false)
    var responsibilityFormClearSignal by mutableStateOf(0)
    // Tap notification app ouverte : MainScreen bascule sur la Discussion.
    var requestChatOpen by mutableStateOf(0)
    var responsibilityPendingId by mutableStateOf<String?>(null)
    var pendingResponsibilityAnswerId by mutableStateOf<String?>(null)
        private set
    private var responsibilityRequestIdentity: String? = null
    private var responsibilityRequestKey: String? = null
    var agentProposals by mutableStateOf<List<AgentProposalItem>>(emptyList())
    // Propositions AXON : même modèle que les propositions historiques, donc
    // rendues par les mêmes composants (aucun écran dédié).
    var axonProposals by mutableStateOf<List<AgentProposalItem>>(emptyList())
    var agentFeedbackSummary by mutableStateOf(AgentProposalFeedbackSummaryResponse())
    // Mesures produit pour la semaine d'observation (que des compteurs, rien d'inventé).
    var accountMetrics by mutableStateOf<AccountMetricsResponse?>(null)
    // T16b : profil observé (lecture seule, effaçable avec les données).
    var agentWorkingProfile by mutableStateOf<Map<String, Any?>>(emptyMap())
    var agentStatusMessage by mutableStateOf<String?>(null)
    // T16b : profil observé (lecture seule, effaçable avec les données).
    var agentFeedbackClearPending by mutableStateOf(false)
    var proposalFeedbackPending by mutableStateOf<String?>(null)
    var snoozingProposalId by mutableStateOf<String?>(null)
    var proposalFeedbackRecorded by mutableStateOf<Set<String>>(emptySet())

    // N4 — Onboarding Board : état local de l'onboarding (question courante, réponses, fiche)
    var onboardingEntry by mutableStateOf(false)
    var onboardingUiState by mutableStateOf(OnboardingUiState())
    var onboardingQuestions by mutableStateOf<List<Triple<String, String, String>>>(defaultOnboardingQuestions())
    var onboardingPermissions by mutableStateOf<List<OnboardingPermission>>(defaultOnboardingPermissions())
    var onboardingLoaded by mutableStateOf(false)
    var onboardingLoadedEntry by mutableStateOf(false)

    fun updateOnboardingEntry(enabled: Boolean) {
        onboardingEntry = enabled
    }

    var agentMcpActionsEnabled by mutableStateOf(false)
    var axonActionsEnabled by mutableStateOf(false)
    var focusedTaskId by mutableStateOf<Int?>(null)
        private set
    var confirmingActionProposalFor by mutableStateOf<String?>(null)
    var generatedTaskSteps by mutableStateOf<Map<String, List<String>>>(emptyMap())
    // Brouillons de réponse e-mail prévisualisés (le Confirm crée ce texte exact).
    var generatedDraftPreviews by mutableStateOf<Map<String, String>>(emptyMap())
    var generatingTaskStepsFor by mutableStateOf<String?>(null)
    var agentReadiness by mutableStateOf<AgentReadinessResponse?>(null)
    // Phase 8/9 : brouillons Workspace (1-clic), mémoire situationnelle, skills + planner vivant.
    var workspaceDrafts by mutableStateOf<List<WorkspaceDraftItem>>(emptyList())
    var projectStatus by mutableStateOf<ProjectStatusResponse?>(null)
    var draftPendingId by mutableStateOf<String?>(null)
    var situationFacts by mutableStateOf<List<SituationFactItem>>(emptyList())
    var userSkills by mutableStateOf<List<UserSkill>>(emptyList())
    var skillPendingId by mutableStateOf<String?>(null)
    var skillDryRunPreview by mutableStateOf<String?>(null)
        private set

    // ──────────────────────────────────────────────────────────────────────
    // Rêve agent (Projet Abysses) — état local
    // ──────────────────────────────────────────────────────────────────────

    var dreamCandidates by mutableStateOf<DreamCandidatesResponse?>(null)
    var dreamCompressions by mutableStateOf<DreamCompressionsResponse?>(null)
    var dreamHypotheses by mutableStateOf<DreamHypothesesResponse?>(null)
    var dreamDiary by mutableStateOf<DreamDiaryResponse?>(null)
    var dreamSettings by mutableStateOf<DreamSettings?>(null)
    var dreamLoading by mutableStateOf(false)
    var dreamError by mutableStateOf<String?>(null)

    fun loadProjectStatus(query: String) {
        val clean = query.trim()
        if (clean.isEmpty()) return
        viewModelScope.launch(Dispatchers.IO) {
            val token = AuthManager.getFreshIdentityToken(applicationContext) ?: return@launch
            try {
                val result = repository.getProjectStatus(token, clean)
                withContext(Dispatchers.Main) { projectStatus = result }
            } catch (_: Exception) {
                withContext(Dispatchers.Main) { agentStatusMessage = "Vue projet indisponible. Réessaie après reconnexion." }
            }
        }
    }

    // T13a/T13i admin : statut opérateur + serveurs MCP déclarés. Écran
    // réservé aux admins (403 = masqué, fail-closed). Mutations = gestes
    // explicites, retry borné côté repository, jamais de retry auto ici.
    var isAdmin by mutableStateOf(false)
    var mcpServers by mutableStateOf(emptyList<McpServerItem>())
    var mcpDiscoveredTools by mutableStateOf(emptyList<McpToolInfo>())
    var mcpDiscovering by mutableStateOf(false)
    var mcpOAuthStarting by mutableStateOf(false)
    var mcpAdminError by mutableStateOf<String?>(null)
    // Incrémenté à chaque retour OAuth MCP réussi : l'écran Connecteurs s'en
    // sert pour recharger sa liste d'intégrations (sinon il reste figé).
    var connectorRefreshCounter by mutableStateOf(0)

    fun refreshAdminStatus() {
        viewModelScope.launch(Dispatchers.IO) {
            val token = AuthManager.getFreshIdentityToken(applicationContext) ?: return@launch
            try {
                val admin = repository.getAdminStatus(token).admin
                withContext(Dispatchers.Main) {
                    isAdmin = admin
                    if (admin) refreshMcpServers() else mcpServers = emptyList()
                }
            } catch (_: Exception) {
                withContext(Dispatchers.Main) { isAdmin = false }
            }
        }
    }

    fun refreshMcpServers() {
        viewModelScope.launch(Dispatchers.IO) {
            val token = AuthManager.getFreshIdentityToken(applicationContext) ?: return@launch
            try {
                val result = repository.listMcpServers(token)
                withContext(Dispatchers.Main) {
                    mcpServers = result.servers
                    mcpAdminError = null
                }
            } catch (_: Exception) {
                withContext(Dispatchers.Main) { mcpAdminError = "Serveurs inaccessibles. Réessaie après reconnexion." }
            }
        }
    }

    fun discoverMcpServer(url: String, token: String, serverId: String? = null) {
        val cleanUrl = url.trim()
        if (cleanUrl.isEmpty()) return
        viewModelScope.launch(Dispatchers.IO) {
            val identity = AuthManager.getFreshIdentityToken(applicationContext) ?: return@launch
            withContext(Dispatchers.Main) {
                mcpDiscovering = true
                mcpAdminError = null
            }
            try {
                val result = repository.discoverMcpServer(
                    identity, cleanUrl, token.trim().ifEmpty { null }, serverId?.ifBlank { null })
                withContext(Dispatchers.Main) {
                    mcpDiscoveredTools = result.tools
                    mcpAdminError = when (result.auth_required) {
                        "oauth" -> "Ce serveur exige une connexion navigateur (OAuth) : lance « Connecter » pour ouvrir la redirection."
                        "bearer" -> "Ce serveur exige une clé d'accès (Bearer) : renseigne-la puis redécouvre."
                        else -> if (result.tools.isEmpty()) "Aucun outil listé : URL ou auth à vérifier." else null
                    }
                }
            } catch (error: Exception) {
                withContext(Dispatchers.Main) {
                    mcpDiscoveredTools = emptyList()
                    mcpAdminError = if (error is retrofit2.HttpException && error.code() == 422) {
                        "Serveur injoignable : vérifie l'URL."
                    } else {
                        "Découverte impossible. Réessaie."
                    }
                }
            } finally {
                withContext(Dispatchers.Main) { mcpDiscovering = false }
            }
        }
    }

    fun registerMcpServer(name: String, url: String, tools: List<String>) {
        if (name.trim().isEmpty() || tools.isEmpty()) return
        viewModelScope.launch(Dispatchers.IO) {
            val token = AuthManager.getFreshIdentityToken(applicationContext) ?: return@launch
            try {
                repository.registerMcpServer(token, name.trim(), url.trim(), tools)
                withContext(Dispatchers.Main) {
                    mcpDiscoveredTools = emptyList()
                    mcpAdminError = null
                }
                refreshMcpServers()
            } catch (_: Exception) {
                withContext(Dispatchers.Main) { mcpAdminError = "Enregistrement impossible. Réessaie." }
            }
        }
    }

    fun setMcpServerStatus(serverId: String, paused: Boolean) {
        viewModelScope.launch(Dispatchers.IO) {
            val token = AuthManager.getFreshIdentityToken(applicationContext) ?: return@launch
            try {
                repository.setMcpServerStatus(token, serverId, if (paused) "paused" else "active")
                refreshMcpServers()
            } catch (_: Exception) {
                withContext(Dispatchers.Main) { mcpAdminError = "Changement d'état impossible. Réessaie." }
            }
        }
    }

    fun deleteMcpServer(serverId: String) {
        viewModelScope.launch(Dispatchers.IO) {
            val token = AuthManager.getFreshIdentityToken(applicationContext) ?: return@launch
            try {
                repository.deleteMcpServer(token, serverId)
                refreshMcpServers()
            } catch (_: Exception) {
                withContext(Dispatchers.Main) { mcpAdminError = "Suppression impossible. Réessaie." }
            }
        }
    }

    fun setMcpServerAuth(serverId: String, token: String) {
        if (token.trim().isEmpty()) return
        viewModelScope.launch(Dispatchers.IO) {
            val identity = AuthManager.getFreshIdentityToken(applicationContext) ?: return@launch
            try {
                repository.setMcpServerAuth(identity, serverId, token.trim())
                refreshMcpServers()
            } catch (_: Exception) {
                withContext(Dispatchers.Main) { mcpAdminError = "Clé refusée ou injoignable. Réessaie." }
            }
        }
    }

    fun clearMcpServerAuth(serverId: String) {
        viewModelScope.launch(Dispatchers.IO) {
            val token = AuthManager.getFreshIdentityToken(applicationContext) ?: return@launch
            try {
                repository.clearMcpServerAuth(token, serverId)
                refreshMcpServers()
            } catch (_: Exception) {
                withContext(Dispatchers.Main) { mcpAdminError = "Retrait impossible. Réessaie." }
            }
        }
    }

    fun clearMcpAdminError() {
        mcpAdminError = null
    }

    // T13k : prépare la connexion OAuth d'un serveur puis remet l'URL de
    // consentement à l'appelant (Activity) qui l'ouvre dans le navigateur.
    // Aucun jeton ne transite ici ; au retour, refreshMcpServers() reflète l'état.
    fun startMcpOAuth(serverId: String, onAuthorizationUrl: (String) -> Unit) {
        if (serverId.isBlank()) return
        viewModelScope.launch(Dispatchers.IO) {
            val identity = AuthManager.getFreshIdentityToken(applicationContext) ?: return@launch
            withContext(Dispatchers.Main) {
                mcpOAuthStarting = true
                mcpAdminError = null
            }
            try {
                val result = repository.startMcpOAuth(identity, serverId)
                val url = result.authorization_url
                withContext(Dispatchers.Main) {
                    if (url.isBlank()) {
                        mcpAdminError = "Connexion OAuth indisponible pour ce serveur."
                    } else {
                        onAuthorizationUrl(url)
                    }
                }
            } catch (error: Exception) {
                withContext(Dispatchers.Main) {
                    mcpAdminError = if (error is retrofit2.HttpException) {
                        when (error.code()) {
                            503 -> "OAuth non activé côté serveur (réglage opérateur : AGENT_MCP_OAUTH_ENABLED + redirection/clé)."
                            422 -> "Ce serveur ne propose pas OAuth : une clé d'accès (Bearer) est requise."
                            else -> "Connexion OAuth impossible (serveur ${error.code()}). Réessaie."
                        }
                    } else {
                        "Connexion OAuth impossible. Réessaie."
                    }
                }
            } finally {
                withContext(Dispatchers.Main) { mcpOAuthStarting = false }
            }
        }
    }
    // N4 — Onboarding Board : chargement et sauvegarde de l'état
    fun loadOnboardingState(identityToken: String) {
        viewModelScope.launch(Dispatchers.IO) {
            try {
                val state = repository.getOnboardingState(identityToken)
                val perms = repository.getOnboardingPermissions(identityToken)
                val status = state["onboarding_status"] as? String ?: "not_started"
                val currentStep = (state["current_step"] as? Number)?.toInt() ?: 0
                val profileRevision = (state["profile_revision"] as? Number)?.toInt() ?: 0
                val byId = perms.permissions.associateBy { it.permission_id }
                val mergedPermissions = defaultOnboardingPermissions().map { base ->
                    base.copy(granted = byId[base.id]?.status == "granted")
                }
                withContext(Dispatchers.Main) {
                    onboardingPermissions = mergedPermissions
                    onboardingUiState = onboardingUiState.copy(
                        totalQuestions = defaultOnboardingQuestions().size,
                        permissions = mergedPermissions,
                        profileUi = onboardingUiState.profileUi.copy(
                            onboardingStatus = status,
                            currentStep = currentStep,
                            profileRevision = profileRevision,
                            completedAt = state["completed_at"] as? String
                        )
                    )
                    onboardingLoaded = true
                }
            } catch (_: Exception) {
                withContext(Dispatchers.Main) {
                    onboardingUiState = OnboardingUiState()
                    onboardingPermissions = defaultOnboardingPermissions()
                    onboardingLoaded = true
                }
            }
        }
    }

    fun saveOnboardingAnswer(questionId: String, reponse: Any?) {
        viewModelScope.launch {
            val token = AuthManager.getFreshIdentityToken(applicationContext) ?: return@launch
            try {
                repository.putOnboardingAnswer(token, questionId, 1, reponse ?: "")
            } catch (_: Exception) {
                // Ignoré : l'utilisateur verra l'erreur au refresh
            }
        }
    }

    fun completeOnboarding(revision: Int) {
        viewModelScope.launch(Dispatchers.IO) {
            val token = AuthManager.getFreshIdentityToken(applicationContext) ?: return@launch
            try {
                val result = repository.completeOnboarding(token, revision)
                withContext(Dispatchers.Main) {
                    val profileUi = onboardingUiState.profileUi.copy(
                        onboardingStatus = result["onboarding_status"] as String,
                        completedAt = result["completed_at"] as? String
                    )
                    onboardingUiState = onboardingUiState.copy(profileUi = profileUi)
                }
            } catch (_: Exception) {
                // Ignoré
            }
        }
    }

    fun skipOnboarding() {
        viewModelScope.launch(Dispatchers.IO) {
            val token = AuthManager.getFreshIdentityToken(applicationContext) ?: return@launch
            try {
                val result = repository.skipOnboarding(token)
                withContext(Dispatchers.Main) {
                    val profileUi = onboardingUiState.profileUi.copy(
                        onboardingStatus = result["onboarding_status"] as String
                    )
                    onboardingUiState = onboardingUiState.copy(profileUi = profileUi)
                }
            } catch (_: Exception) {
                // Ignoré
            }
        }
    }

    fun resetOnboarding() {
        viewModelScope.launch(Dispatchers.IO) {
            val token = AuthManager.getFreshIdentityToken(applicationContext) ?: return@launch
            val owner = googleAccount?.id
            try {
                repository.resetOnboarding(token)
                // Un brouillon hors ligne survivrait a la remise a zero et
                // rejouerait les anciennes reponses : on le purge avec l'etat.
                if (owner != null) {
                    OnboardingDraft.clearForOwner(applicationContext, owner)
                }
                withContext(Dispatchers.Main) {
                    onboardingUiState = onboardingUiState.copy(
                        profileUi = onboardingUiState.profileUi.copy(
                            onboardingStatus = "not_started"
                        )
                    )
                }
            } catch (e: Exception) {
                android.util.Log.w("MainViewModel", "Onboarding reset failed: ${e.javaClass.simpleName}")
            }
        }
    }

    fun saveOnboardingPermission(permissionId: String, granted: Boolean) {
        val statut = if (granted) "granted" else "denied"
        viewModelScope.launch {
            val token = AuthManager.getFreshIdentityToken(applicationContext) ?: return@launch
            try {
                repository.putOnboardingPermission(token, permissionId, statut)
            } catch (_: Exception) {
                // Ignoré
            }
        }
    }

    fun saveDeclaredProfile(profile: Map<String, String>) {
        viewModelScope.launch {
            val token = AuthManager.getFreshIdentityToken(applicationContext) ?: return@launch
            try {
                repository.patchDeclaredProfile(token, profile)
            } catch (_: Exception) {
                // Ignoré
            }
        }
    }

    fun deleteDeclaredProfile() {
        viewModelScope.launch {
            val token = AuthManager.getFreshIdentityToken(applicationContext) ?: return@launch
            try {
                repository.deleteDeclaredProfile(token)
                withContext(Dispatchers.Main) {
                    onboardingUiState = OnboardingUiState()
                }
            } catch (_: Exception) {
                // Ignoré
            }
        }
    }

    fun loadOnboardingPermissions() {
        viewModelScope.launch(Dispatchers.IO) {
            val token = AuthManager.getFreshIdentityToken(applicationContext) ?: return@launch
            try {
                val perms = repository.getOnboardingPermissions(token)
                val byId = perms.permissions.associateBy { it.permission_id }
                val merged = defaultOnboardingPermissions().map { base ->
                    base.copy(granted = byId[base.id]?.status == "granted")
                }
                withContext(Dispatchers.Main) {
                    onboardingPermissions = merged
                }
            } catch (_: Exception) {
                withContext(Dispatchers.Main) {
                    onboardingPermissions = defaultOnboardingPermissions()
                }
            }
        }
    }

    fun updateAgentPushEnabled(enabled: Boolean) {
        val owner = AgentSettingsOutbox.owner(applicationContext) ?: return
        agentPushEnabled = enabled
        prefs.edit { putBoolean("agent_push_enabled_$owner", enabled) }
        AgentSettingsSyncWorker.enqueue(applicationContext)
        viewModelScope.launch(Dispatchers.IO) {
            if (enabled) AgentPushRegistrar.registerCurrentToken(applicationContext)
            else AgentPushRegistrar.unregisterCurrentToken(applicationContext)
        }
    }

    private fun queueAgentSettings(intent: AgentSettingsIntent) {
        val owner = AgentSettingsOutbox.owner(applicationContext)
        if (owner == null) {
            agentStatusMessage = "Connecte ton compte avant de modifier l’agent cloud."
            return
        }
        agentSettingsPending = true
        viewModelScope.launch {
            try {
                val saved = withContext(Dispatchers.IO) {
                    AgentSettingsOutbox.enqueue(applicationContext, owner, intent)
                }
                if (!saved) {
                    agentSettingsPending = false
                    agentStatusMessage = "Réglage non enregistré sur cet appareil. Réessaie après reconnexion."
                    syncCloudAgentSettings()
                    return@launch
                }
                AgentSettingsSyncWorker.enqueue(applicationContext)
                syncCloudAgentSettings()
            } catch (error: Exception) {
                agentStatusMessage = "Impossible d’enregistrer ce réglage sur l’appareil."
            }
        }
    }

    fun updateCloudAgentEnabled(enabled: Boolean) {
        cloudAgentEnabled = enabled
        val owner = AgentSettingsOutbox.owner(applicationContext) ?: return
        prefs.edit { putBoolean("agent_paused_$owner", !enabled) }
        queueAgentSettings(AgentSettingsIntent(enabled = enabled))
    }

    fun updateAgentDailyLimit(limit: Int) {
        agentDailyLimit = if (limit == -1) -1 else limit.coerceIn(0, 50)
        queueAgentSettings(AgentSettingsIntent(dailyLimit = agentDailyLimit))
    }

    // T11a : mode discret (1 notification/jour max, le reste au digest du soir).
    fun updateAgentDiscreteMode(discrete: Boolean) {
        agentDiscreteMode = discrete
        queueAgentSettings(AgentSettingsIntent(discrete = discrete))
    }

    fun updateAgentQuietHours(start: String?, end: String?) {
        agentQuietStart = start
        agentQuietEnd = end
        queueAgentSettings(AgentSettingsIntent(quietStart = start, quietEnd = end, clearQuiet = start == null))
    }

    private var activityRefreshJob: Job? = null
    private var lastActivityRefreshAt = 0L

    fun refreshAgentActivity(force: Boolean = false) {
        // Throttle 30 s + déduplication : les bascules d'onglet et les 6+
        // callbacks ne déclenchent plus une rafale de 7 requêtes.
        val now = android.os.SystemClock.elapsedRealtime()
        if (!force && now - lastActivityRefreshAt < 30_000) return
        if (activityRefreshJob?.isActive == true) return
        lastActivityRefreshAt = now
        activityRefreshJob = viewModelScope.launch(Dispatchers.IO) {
            val token = AuthManager.getFreshIdentityToken(applicationContext) ?: return@launch
            try {
                // Ces lectures n'ont aucune dépendance entre elles : les exécuter
                // ensemble évite d'attendre 7 RTT au retour dans l'application.
                val values = coroutineScope {
                        val activityDef = async { repository.getAgentActivity(token) }
                        val responsibilitiesDef = async { repository.getAgentResponsibilities(token).responsibilities }
                        val proposalsDef = async { repository.getAgentProposals(token) }
                        val feedbackDef = async { repository.getAgentFeedbackSummary(token) }
                        val metricsDef = async { runCatching { repository.getAccountMetrics(token) }.getOrNull() }
                        val profileDef = async { runCatching { repository.getWorkingProfile(token) }.getOrNull() }
                        val settingsDef = async { repository.getAgentSettings(token).settings }
                        val draftsDef = async { repository.getWorkspaceDrafts(token).drafts }
                        awaitAll(activityDef, responsibilitiesDef, proposalsDef, feedbackDef, metricsDef, profileDef, settingsDef, draftsDef)
                            .let { values ->
                                @Suppress("UNCHECKED_CAST")
                                values as List<Any?>
                            }
                    }
                @Suppress("UNCHECKED_CAST") val activity = values[0] as AgentActivityResponse
                @Suppress("UNCHECKED_CAST") val responsibilities = values[1] as List<AgentResponsibility>
                @Suppress("UNCHECKED_CAST") val response = values[2] as AgentProposalsResponse
                @Suppress("UNCHECKED_CAST") val feedbackSummary = values[3] as AgentProposalFeedbackSummaryResponse
                @Suppress("UNCHECKED_CAST") val metrics = values[4] as AccountMetricsResponse?
                @Suppress("UNCHECKED_CAST") val workingProfile = values[5] as WorkingProfileResponse?
                @Suppress("UNCHECKED_CAST") val settings = values[6] as AgentSettings
                @Suppress("UNCHECKED_CAST") val drafts = values[7] as List<WorkspaceDraftItem>
                // Propositions AXON : récupérées puis ramenées au modèle commun.
                val axonResponse = repository.getAxonProposals(token)
                withContext(Dispatchers.Main) {
                    agentActivity = activity
                    agentResponsibilities = responsibilities
                    agentProposals = response.proposals
                    axonProposals = axonResponse.proposals.map { it.toAgentProposalItem() }
                    axonActionsEnabled = axonResponse.actions_enabled
                    agentFeedbackSummary = feedbackSummary
                    if (metrics != null) accountMetrics = metrics
                    if (workingProfile != null) agentWorkingProfile = workingProfile.profile
                    triageWeights = null
                    agentMcpActionsEnabled = response.actions_enabled
                    cloudAgentEnabled = settings.enabled
                    workspaceDrafts = drafts
                    taskRemindersEnabled = "task_due" in settings.scenarios
                    agentStatusMessage = null
                }
                loadTriageWeights()
            } catch (error: CancellationException) {
                throw error
            } catch (error: Exception) {
                withContext(Dispatchers.Main) { agentStatusMessage = "Activité indisponible. Réessaie après reconnexion." }
            }
        }
    }

    // ──────────────────────────────────────────────────────────────────────
    // Rêve agent (Projet Abysses) — chargement & actions
    // ──────────────────────────────────────────────────────────────────────

    private var dreamRefreshJob: Job? = null
    private var lastDreamRefreshAt = 0L

    fun refreshDreamData(force: Boolean = false) {
        val now = android.os.SystemClock.elapsedRealtime()
        if (!force && now - lastDreamRefreshAt < 60_000) return
        if (dreamRefreshJob?.isActive == true) return
        lastDreamRefreshAt = now
        dreamRefreshJob = viewModelScope.launch(Dispatchers.IO) {
            val token = AuthManager.getFreshIdentityToken(applicationContext) ?: return@launch
            try {
                val values = coroutineScope {
                    val candidatesDef = async { repository.getDreamCandidates(token) }
                    val compressionsDef = async { repository.getDreamCompressions(token) }
                    val hypothesesDef = async { repository.getDreamHypotheses(token) }
                    val diaryDef = async { repository.getDreamDiary(token) }
                    val settingsDef = async { repository.getDreamSettings(token).settings }
                    awaitAll(candidatesDef, compressionsDef, hypothesesDef, diaryDef, settingsDef)
                        .let { values -> @Suppress("UNCHECKED_CAST") values as List<Any?> }
                }
                withContext(Dispatchers.Main) {
                    dreamCandidates = values[0] as DreamCandidatesResponse
                    dreamCompressions = values[1] as DreamCompressionsResponse
                    dreamHypotheses = values[2] as DreamHypothesesResponse
                    dreamDiary = values[3] as DreamDiaryResponse
                    dreamSettings = values[4] as DreamSettings
                    dreamLoading = false
                    dreamError = null
                }
            } catch (error: CancellationException) {
                throw error
            } catch (error: Exception) {
                withContext(Dispatchers.Main) {
                    dreamLoading = false
                    dreamError = "Données du rêve indisponibles."
                }
            }
        }
    }

    fun testDreamHypothesis(hypothesisId: String) {
        viewModelScope.launch(Dispatchers.IO) {
            val token = AuthManager.getFreshIdentityToken(applicationContext) ?: return@launch
            withContext(Dispatchers.Main) { dreamLoading = true }
            try {
                val updated = repository.testDreamHypothesis(token, hypothesisId)
                withContext(Dispatchers.Main) {
                    val current = dreamHypotheses?.hypotheses ?: emptyList()
                    dreamHypotheses = dreamHypotheses?.copy(hypotheses = current.map {
                        if (it.id == hypothesisId) updated else it
                    })
                    dreamLoading = false
                }
            } catch (error: Exception) {
                withContext(Dispatchers.Main) { dreamLoading = false }
            }
        }
    }

    fun adoptDreamHypothesis(hypothesisId: String) {
        viewModelScope.launch(Dispatchers.IO) {
            val token = AuthManager.getFreshIdentityToken(applicationContext) ?: return@launch
            withContext(Dispatchers.Main) { dreamLoading = true }
            try {
                val updated = repository.adoptDreamHypothesis(token, hypothesisId)
                withContext(Dispatchers.Main) {
                    val current = dreamHypotheses?.hypotheses ?: emptyList()
                    dreamHypotheses = dreamHypotheses?.copy(hypotheses = current.map {
                        if (it.id == hypothesisId) updated else it
                    })
                    dreamLoading = false
                    agentStatusMessage = "Hypothèse adoptée — job créé en arrière-plan."
                }
                refreshAgentActivity(force = true)
            } catch (error: Exception) {
                withContext(Dispatchers.Main) {
                    dreamLoading = false
                    agentStatusMessage = "Échec adoption. Réessaie."
                }
            }
        }
    }

    fun dismissDreamHypothesis(hypothesisId: String) {
        viewModelScope.launch(Dispatchers.IO) {
            val token = AuthManager.getFreshIdentityToken(applicationContext) ?: return@launch
            try {
                repository.dismissDreamHypothesis(token, hypothesisId)
                withContext(Dispatchers.Main) {
                    val current = dreamHypotheses?.hypotheses ?: emptyList()
                    dreamHypotheses = dreamHypotheses?.copy(hypotheses = current.filter { it.id != hypothesisId })
                }
            } catch (error: Exception) {
                withContext(Dispatchers.Main) { agentStatusMessage = "Échec ignore. Réessaie." }
            }
        }
    }

    fun loadDreamSettings() {
        viewModelScope.launch(Dispatchers.IO) {
            val token = AuthManager.getFreshIdentityToken(applicationContext) ?: return@launch
            try {
                val settings = repository.getDreamSettings(token).settings
                withContext(Dispatchers.Main) { dreamSettings = settings }
            } catch (_: Exception) { /* ignore */ }
        }
    }

    fun updateDreamSettings(patch: DreamSettingsPatch) {
        viewModelScope.launch(Dispatchers.IO) {
            val token = AuthManager.getFreshIdentityToken(applicationContext) ?: return@launch
            withContext(Dispatchers.Main) { dreamLoading = true }
            try {
                val updated = repository.patchDreamSettings(token, patch)
                withContext(Dispatchers.Main) {
                    dreamSettings = updated.settings
                    dreamLoading = false
                }
            } catch (error: Exception) {
                withContext(Dispatchers.Main) {
                    dreamLoading = false
                    dreamError = "Échec mise à jour réglages."
                }
            }
        }
    }

    fun createResponsibility(title: String, expectedOutcome: String) {
        val cleanTitle = title.trim()
        val cleanOutcome = expectedOutcome.trim()
        if (responsibilityCreatePending || cleanTitle.isEmpty() || cleanOutcome.isEmpty()) return
        val identity = "$cleanTitle\u0000$cleanOutcome"
        if (responsibilityRequestIdentity != identity) {
            responsibilityRequestIdentity = identity
            responsibilityRequestKey = UUID.randomUUID().toString()
        }
        val idempotencyKey = responsibilityRequestKey ?: UUID.randomUUID().toString()
        responsibilityRequestKey = idempotencyKey
        responsibilityCreatePending = true
        viewModelScope.launch(Dispatchers.IO) {
            val token = AuthManager.getFreshIdentityToken(applicationContext)
            if (token == null) {
                withContext(Dispatchers.Main) {
                    responsibilityCreatePending = false
                    agentStatusMessage = "Reconnecte ton compte avant de confier une responsabilité."
                }
                return@launch
            }
            try {
                val created = repository.createAgentResponsibility(
                    token,
                    CreateResponsibilityRequest(
                        title = cleanTitle,
                        expected_outcome = cleanOutcome,
                        idempotency_key = idempotencyKey
                    )
                ).responsibility
                withContext(Dispatchers.Main) {
                    agentResponsibilities = listOf(created) + agentResponsibilities.filterNot { it.id == created.id }
                    responsibilityCreatePending = false
                    responsibilityRequestIdentity = null
                    responsibilityRequestKey = null
                    responsibilityFormClearSignal += 1
                    agentStatusMessage = "Responsabilité confiée. La préparation se fait en arrière-plan."
                }
            } catch (error: Exception) {
                withContext(Dispatchers.Main) {
                    responsibilityCreatePending = false
                    agentStatusMessage = "Impossible de confier cette responsabilité. Réessaie."
                }
            }
            refreshAgentActivity()
        }
    }

    private fun updateResponsibility(
        responsibilityId: String,
        operation: suspend (String) -> AgentResponsibility
    ) {
        if (responsibilityPendingId != null) return
        viewModelScope.launch(Dispatchers.IO) {
            val token = AuthManager.getFreshIdentityToken(applicationContext)
            if (token == null) {
                withContext(Dispatchers.Main) {
                    agentStatusMessage = "Reconnecte ton compte pour modifier cette responsabilité."
                }
                return@launch
            }
            withContext(Dispatchers.Main) { responsibilityPendingId = responsibilityId }
            try {
                val updated = operation(token)
                withContext(Dispatchers.Main) {
                    agentResponsibilities = agentResponsibilities.map {
                        if (it.id == responsibilityId) updated else it
                    }
                    responsibilityPendingId = null
                    agentStatusMessage = null
                }
            } catch (error: Exception) {
                val latestResponsibilities = runCatching {
                    repository.getAgentResponsibilities(token).responsibilities
                }.getOrNull()
                withContext(Dispatchers.Main) {
                    if (latestResponsibilities != null) agentResponsibilities = latestResponsibilities
                    responsibilityPendingId = null
                    agentStatusMessage = if (error is retrofit2.HttpException && error.code() == 409) {
                        "État actualisé : cette responsabilité n’est plus modifiable dans son état actuel."
                    } else {
                        "Impossible de mettre à jour cette responsabilité. État actualisé si disponible; réessaie."
                    }
                }
            }
        }
    }

    fun transitionResponsibility(responsibilityId: String, action: String) {
        if (action !in setOf("pause", "resume", "cancel")) return
        updateResponsibility(responsibilityId) { token ->
            repository.transitionAgentResponsibility(token, responsibilityId, action).responsibility
        }
    }

    fun updateResponsibilityStep(responsibilityId: String, stepId: String, completed: Boolean) {
        updateResponsibility(responsibilityId) { token ->
            repository.updateAgentResponsibilityStep(token, responsibilityId, stepId, completed).responsibility
        }
    }

    fun prepareResponsibilityAnswer(responsibilityId: String) {
        pendingResponsibilityAnswerId = runCatching {
            UUID.fromString(responsibilityId).toString()
        }.getOrNull()
    }

    fun dismissAgentProposal(proposalId: String) {
        viewModelScope.launch(Dispatchers.IO) {
            val token = AuthManager.getFreshIdentityToken(applicationContext) ?: return@launch
            try {
                repository.dismissAgentProposal(token, proposalId)
                refreshAgentActivity()
            } catch (error: Exception) {
                withContext(Dispatchers.Main) { agentStatusMessage = "Impossible de retirer cette proposition." }
            }
        }
    }

    fun dismissAllAgentProposals(proposalType: String? = null) {
        viewModelScope.launch(Dispatchers.IO) {
            val token = AuthManager.getFreshIdentityToken(applicationContext) ?: return@launch
            try {
                repository.dismissAllAgentProposals(token, proposalType)
                withContext(Dispatchers.Main) {
                    agentProposals = if (proposalType != null) {
                        agentProposals.filterNot { it.type == proposalType && it.status == "awaiting_confirmation" }
                    } else {
                        agentProposals.filterNot { it.status == "awaiting_confirmation" }
                    }
                }
                refreshAgentActivity()
            } catch (error: Exception) {
                withContext(Dispatchers.Main) { agentStatusMessage = "Impossible d'ignorer ces propositions." }
            }
        }
    }

    fun snoozeAgentProposal(proposalId: String, durationMinutes: Int) {
        if (durationMinutes !in setOf(60, 1440, 10080) || snoozingProposalId != null) return
        viewModelScope.launch(Dispatchers.IO) {
            val token = AuthManager.getFreshIdentityToken(applicationContext) ?: return@launch
            withContext(Dispatchers.Main) { snoozingProposalId = proposalId }
            try {
                repository.snoozeAgentProposal(token, proposalId, durationMinutes)
                withContext(Dispatchers.Main) { snoozingProposalId = null }
                refreshAgentActivity()
            } catch (error: Exception) {
                withContext(Dispatchers.Main) {
                    snoozingProposalId = null
                    agentStatusMessage = "Impossible de reporter cette proposition."
                }
            }
        }
    }

    // AXON : mêmes routes authentifiées, jeton récupéré comme pour les
    // propositions historiques. Le serveur reste seul juge de l'exécution.
    fun dismissAxonProposal(proposalId: String) {
        viewModelScope.launch(Dispatchers.IO) {
            val token = AuthManager.getFreshIdentityToken(applicationContext) ?: return@launch
            try {
                repository.dismissAxonProposal(token, proposalId)
                withContext(Dispatchers.Main) {
                    axonProposals = axonProposals.filterNot { it.id == proposalId }
                }
                refreshAgentActivity()
            } catch (error: Exception) {
                withContext(Dispatchers.Main) { agentStatusMessage = "Impossible de retirer cette proposition." }
            }
        }
    }

    fun snoozeAxonProposal(proposalId: String, durationMinutes: Int) {
        if (durationMinutes !in setOf(60, 1440, 10080)) return
        viewModelScope.launch(Dispatchers.IO) {
            val token = AuthManager.getFreshIdentityToken(applicationContext) ?: return@launch
            try {
                repository.snoozeAxonProposal(token, proposalId, durationMinutes)
                withContext(Dispatchers.Main) {
                    axonProposals = axonProposals.filterNot { it.id == proposalId }
                }
                refreshAgentActivity()
            } catch (error: Exception) {
                withContext(Dispatchers.Main) { agentStatusMessage = "Impossible de reporter cette proposition." }
            }
        }
    }

    fun feedbackAxonProposal(proposalId: String, label: String) {
        if (proposalFeedbackPending != null || proposalId in proposalFeedbackRecorded) return
        viewModelScope.launch(Dispatchers.IO) {
            val token = AuthManager.getFreshIdentityToken(applicationContext) ?: return@launch
            withContext(Dispatchers.Main) { proposalFeedbackPending = proposalId }
            try {
                repository.feedbackAxonProposal(token, proposalId, label)
                withContext(Dispatchers.Main) {
                    proposalFeedbackRecorded = proposalFeedbackRecorded + proposalId
                    proposalFeedbackPending = null
                }
                refreshAgentActivity()
            } catch (error: Exception) {
                withContext(Dispatchers.Main) {
                    proposalFeedbackPending = null
                    agentStatusMessage = "Impossible d'envoyer ton retour."
                }
            }
        }
    }

    // ─── AXON : confirmation avec formulaire générique ───
    // État pour le formulaire de confirmation (un seul à la fois).
    var axonConfirmState by mutableStateOf<AxonConfirmState?>(null)
        private set

    data class AxonConfirmState(
        val proposal: AgentProposalItem,
        val uiSchema: AxonUiSchemaResponse
    )

    /** Ouvre le formulaire de confirmation pour une proposition AXON. */
    fun openAxonConfirmForm(proposal: AgentProposalItem) {
        if (confirmingActionProposalFor != null || axonConfirmState != null) return
        viewModelScope.launch(Dispatchers.IO) {
            val token = AuthManager.getFreshIdentityToken(applicationContext) ?: return@launch
            withContext(Dispatchers.Main) { confirmingActionProposalFor = proposal.id }
            try {
                val uiSchema = repository.getAxonUiSchema(token, proposal.type)
                withContext(Dispatchers.Main) {
                    axonConfirmState = AxonConfirmState(proposal, uiSchema)
                    confirmingActionProposalFor = null
                }
            } catch (error: Exception) {
                withContext(Dispatchers.Main) {
                    confirmingActionProposalFor = null
                    agentStatusMessage = "Impossible de charger le formulaire."
                }
            }
        }
    }

    /** Ferme le formulaire de confirmation. */
    fun closeAxonConfirmForm() {
        axonConfirmState = null
    }

    /** Confirme une proposition AXON avec les arguments remplis dans le formulaire. */
    fun confirmAxonProposal(proposalId: String, arguments: Map<String, Any?>) {
        if (confirmingActionProposalFor != null) return
        viewModelScope.launch(Dispatchers.IO) {
            val token = AuthManager.getFreshIdentityToken(applicationContext) ?: return@launch
            withContext(Dispatchers.Main) { confirmingActionProposalFor = proposalId }
            try {
                val execution = repository.confirmAxonProposal(token, proposalId, arguments)
                val result = execution.result.asAxonResultMap()
                withContext(Dispatchers.Main) {
                    axonConfirmState = null
                    axonProposals = axonProposals.map { p ->
                        if (p.id == proposalId) p.copy(
                            status = if (execution.status == "success") "completed" else "failed",
                            arguments = if (result?.containsKey("task_id") == true) {
                                p.arguments + ("result_task_id" to result["task_id"])
                            } else p.arguments,
                            result_summary = if (execution.status == "success") axonResultSummary(result)
                                else "Action non réalisée."
                        ) else p
                    }
                    confirmingActionProposalFor = null
                    agentStatusMessage = if (execution.status == "success") null
                        else "L’action n’a pas abouti. Consulte son état avant de la relancer."
                }
                refreshAgentActivity(force = true)
            } catch (error: Exception) {
                withContext(Dispatchers.Main) {
                    axonConfirmState = null
                    axonProposals = axonProposals.map { p ->
                        if (p.id == proposalId) p.copy(
                            status = "execution_unknown",
                            result_summary = "Résultat à vérifier avant toute nouvelle tentative."
                        ) else p
                    }
                    confirmingActionProposalFor = null
                    agentStatusMessage = "Résultat à vérifier avant toute nouvelle tentative."
                }
                refreshAgentActivity(force = true)
            }
        }
    }

    /** Repère une tâche après resynchronisation owner-scoped. */
    fun focusTask(rawTaskId: String) {
        val taskId = rawTaskId.toIntOrNull() ?: return
        focusedTaskId = taskId
        syncTasks()
    }

    fun clearFocusedTask(taskId: Int) {
        if (focusedTaskId == taskId) focusedTaskId = null
    }

    var pendingChatProposalFocusId by mutableStateOf<String?>(null)
        private set

    fun focusProposalInMainChat(proposalId: String) {
        if (proposalId.isBlank()) return
        pendingChatProposalFocusId = proposalId
        if (currentThreadId != "main") loadThreadHistory("main")
    }

    fun clearFocusedChatProposal(proposalId: String) {
        if (pendingChatProposalFocusId == proposalId) pendingChatProposalFocusId = null
    }

    fun sendProposalFeedback(proposalId: String, label: String) {
        if (proposalFeedbackPending != null || proposalId in proposalFeedbackRecorded) return
        viewModelScope.launch(Dispatchers.IO) {
            val token = AuthManager.getFreshIdentityToken(applicationContext) ?: return@launch
            withContext(Dispatchers.Main) { proposalFeedbackPending = proposalId }
            try {
                repository.feedbackAgentProposal(token, proposalId, label)
                // Dataset local du mini-modèle : même label, features du cas.
                recordTriageSample(proposalId, label)
                withContext(Dispatchers.Main) {
                    proposalFeedbackRecorded = proposalFeedbackRecorded + proposalId
                    proposalFeedbackPending = null
                }
            } catch (error: Exception) {
                withContext(Dispatchers.Main) {
                    proposalFeedbackPending = null
                    agentStatusMessage = "Impossible d’enregistrer ton retour. Réessaie."
                }
            }
        }
    }

    // Mini-modèle urgent/utile : 100 % appareil, par compte. Entraîné quand
    // assez de retours ; avant ce seuil, toutes les suggestions restent visibles.
    var triageWeights by mutableStateOf<TriageModel.Weights?>(null)
    // Compatibilité avec un backend qui n'a pas encore reçu les routes de
    // triage : un 404 désactive les synchronisations réseau pour cette session
    // au lieu de les répéter à chaque rafraîchissement.
    private var localTriageEndpointUnavailable = false

    private fun triageModelKey() = "triage_model_${getUserId()}"

    private fun loadTriageWeights() {
        viewModelScope.launch(Dispatchers.IO) {
            val weights = TriageModel.fromJson(prefs.getString(triageModelKey(), null))
            if (weights != null) {
                withContext(Dispatchers.Main) { triageWeights = weights }
                syncLocalTriageDecisions(weights)
                syncEmailCandidates(weights)
            }
        }
    }

    private suspend fun syncLocalTriageDecisions(weights: TriageModel.Weights) {
        if (localTriageEndpointUnavailable) return
        val token = AuthManager.getFreshIdentityToken(applicationContext) ?: return
        agentProposals.filter {
            it.status == "awaiting_confirmation" &&
                it.type in setOf("email_follow_up", "commitment_follow_up")
        }
            .forEach { proposal ->
                val score = triageScoreFor(proposal).coerceIn(0f, 1f)
                try {
                    repository.recordLocalTriage(token, proposal.id,
                        if (score >= 0.5f) "accepted" else "rejected", score)
                } catch (error: retrofit2.HttpException) {
                    if (error.code() == 404) {
                        localTriageEndpointUnavailable = true
                        return
                    }
                } catch (_: Exception) {
                }
            }
    }

    private suspend fun syncEmailCandidates(weights: TriageModel.Weights) {
        if (localTriageEndpointUnavailable) return
        val token = AuthManager.getFreshIdentityToken(applicationContext) ?: return
        val candidates = try {
            repository.getEmailCandidates(token).candidates
        } catch (error: retrofit2.HttpException) {
            if (error.code() == 404) localTriageEndpointUnavailable = true
            return
        } catch (_: Exception) {
            return
        }
        val calendar = java.util.Calendar.getInstance()
        candidates.forEach { candidate ->
            val score = runCatching {
                TriageModel.predict(weights, TriageModel.featurize(
                    title = candidate.title,
                    source = candidate.source,
                    senderDomain = "",
                    hourOfDay = calendar.get(java.util.Calendar.HOUR_OF_DAY),
                    dayOfWeek = calendar.get(java.util.Calendar.DAY_OF_WEEK)
                ))
            }.getOrDefault(0.5f).coerceIn(0f, 1f)
            try {
                repository.decideEmailCandidate(token, candidate.id,
                    if (score >= 0.5f) "accepted" else "rejected", score)
            } catch (error: retrofit2.HttpException) {
                if (error.code() == 404) {
                    localTriageEndpointUnavailable = true
                    return
                }
            } catch (_: Exception) {
            }
        }
    }

    private fun triageScoreFor(proposal: AgentProposalItem): Float {
        val weights = triageWeights ?: return 0.5f
        val args = proposal.arguments
        val title = args.proposalText("subject") ?: args.proposalText("task_title")
            ?: args.proposalText("event_title") ?: return 0.5f
        if (title.isBlank()) return 0.5f
        val calendar = java.util.Calendar.getInstance()
        return try {
            TriageModel.predict(
                weights,
                TriageModel.featurize(
                    title = title,
                    source = args.proposalText("source") ?: proposal.type,
                    senderDomain = args.proposalText("from").orEmpty(),
                    hourOfDay = calendar.get(java.util.Calendar.HOUR_OF_DAY),
                    dayOfWeek = calendar.get(java.util.Calendar.DAY_OF_WEEK)
                )
            )
        } catch (e: Exception) {
            0.5f
        }
    }

    private fun triageAcceptsProposal(proposal: AgentProposalItem): Boolean {
        if (proposal.type !in setOf("email_follow_up", "commitment_follow_up")) return true
        // Le modèle local ne masque les suivis qu'après entraînement suffisant.
        // Avant cela, le comportement serveur reste inchangé.
        return triageWeights == null || triageScoreFor(proposal) >= 0.5f
    }

    private fun maybeTrainTriageModel(userId: String) {
        viewModelScope.launch(Dispatchers.IO) {
            try {
                val count = triageSampleDao.countByUser(userId)
                if (count < TriageModel.MIN_SAMPLES) return@launch
                val labeled = triageSampleDao.listByUser(userId, 2000).mapNotNull { sample ->
                    val target = TriageModel.labelOf(sample.label) ?: return@mapNotNull null
                    TriageModel.featurize(
                        sample.title, sample.source, sample.senderDomain,
                        sample.hourOfDay, sample.dayOfWeek
                    ) to target
                }
                if (labeled.count { it.second == 1 } < TriageModel.MIN_CLASS_SAMPLES ||
                    labeled.count { it.second == 0 } < TriageModel.MIN_CLASS_SAMPLES
                ) return@launch
                val trained = TriageModel.train(labeled)
                val key = "triage_model_$userId"
                val stored = TriageModel.fromJson(prefs.getString(key, null))
                // Rollback intégré : on ne garde que si ça ne régresse pas.
                if (stored == null || trained.accuracy >= stored.accuracy) {
                    prefs.edit { putString(key, TriageModel.toJson(trained)) }
                    withContext(Dispatchers.Main) {
                        if (getUserId() == userId) triageWeights = trained
                    }
                }
            } catch (e: Exception) {
                Log.w("MainViewModel", "Entraînement triage ignoré: ${e.message}")
            }
        }
    }

    private fun recordTriageSample(proposalId: String, label: String) {
        try {
            val proposal = agentProposals.firstOrNull { it.id == proposalId } ?: return
            val args = proposal.arguments
            val title = args.proposalText("subject") ?: args.proposalText("task_title")
                ?: args.proposalText("event_title") ?: return
            val source = args.proposalText("source") ?: proposal.type
            val sender = args.proposalText("from").orEmpty()
            val calendar = java.util.Calendar.getInstance()
            val sample = buildTriageSample(
                userId = getUserId(),
                label = label,
                title = title,
                source = source,
                sender = sender,
                hourOfDay = calendar.get(java.util.Calendar.HOUR_OF_DAY),
                dayOfWeek = calendar.get(java.util.Calendar.DAY_OF_WEEK)
            ) ?: return
            val owner = getUserId()
            viewModelScope.launch(Dispatchers.IO) {
                try {
                    triageSampleDao.insert(sample)
                    maybeTrainTriageModel(owner)
                } catch (e: Exception) {
                    Log.w("MainViewModel", "Triage sample ignoré: ${e.message}")
                }
            }
        } catch (e: Exception) {
            Log.w("MainViewModel", "Triage sample ignoré: ${e.message}")
        }
    }

    fun clearAgentFeedback() {
        if (agentFeedbackClearPending) return
        viewModelScope.launch(Dispatchers.IO) {
            val token = AuthManager.getFreshIdentityToken(applicationContext) ?: return@launch
            withContext(Dispatchers.Main) { agentFeedbackClearPending = true }
            try {
                repository.clearAgentFeedbackSummary(token)
                val summary = repository.getAgentFeedbackSummary(token)
                withContext(Dispatchers.Main) {
                    agentFeedbackSummary = summary
                    agentFeedbackClearPending = false
                    agentStatusMessage = null
                }
            } catch (error: Exception) {
                withContext(Dispatchers.Main) {
                    agentFeedbackClearPending = false
                    agentStatusMessage = "Impossible d’effacer les retours enregistrés. Réessaie."
                }
            }
        }
    }

    fun generateStepsForProposal(proposalId: String, force: Boolean = false) {
        if (generatingTaskStepsFor != null) return
        if (!force && (generatedTaskSteps.containsKey(proposalId) || generatedDraftPreviews.containsKey(proposalId))) return
        viewModelScope.launch(Dispatchers.IO) {
            val token = AuthManager.getFreshIdentityToken(applicationContext) ?: return@launch
            withContext(Dispatchers.Main) { generatingTaskStepsFor = proposalId; agentStatusMessage = null }
            try {
                val result = repository.generateTaskSteps(token, proposalId)
                withContext(Dispatchers.Main) {
                    if (!result.draft_preview.isNullOrBlank()) {
                        generatedDraftPreviews = generatedDraftPreviews + (proposalId to result.draft_preview)
                    } else {
                        generatedTaskSteps = generatedTaskSteps + (proposalId to result.steps)
                    }
                }
            } catch (error: Exception) {
                withContext(Dispatchers.Main) { agentStatusMessage = "Impossible de générer les étapes. Vérifie la connexion et réessaie." }
            } finally {
                withContext(Dispatchers.Main) { generatingTaskStepsFor = null }
            }
        }
    }

    /** Régénère un plan insatisfaisant (le serveur écrase les étapes préparées). */
    fun regenerateStepsForProposal(proposalId: String) {
        if (generatingTaskStepsFor != null) return
        generatedTaskSteps = generatedTaskSteps - proposalId
        generatedDraftPreviews = generatedDraftPreviews - proposalId
        generateStepsForProposal(proposalId, force = true)
    }

    fun confirmTaskBreakdownProposal(proposalId: String) {
        // Garde générique commune aux 4 types exécutables : les conditions
        // par scénario (rappels, agenda…) sont revérifiées côté serveur, qui
        // répond 409 avec le message exact. Ne plus bloquer ici les types
        // non-tâche (e-mail, promesse, routine) quand seuls les rappels
        // sont coupés : sinon le bouton affiché ne fait rien.
        if (confirmingActionProposalFor != null || !agentMcpActionsEnabled ||
            !cloudAgentEnabled) return
        viewModelScope.launch(Dispatchers.IO) {
            val token = AuthManager.getFreshIdentityToken(applicationContext) ?: return@launch
            withContext(Dispatchers.Main) {
                confirmingActionProposalFor = proposalId
                agentStatusMessage = null
            }
            try {
                repository.confirmAgentProposal(token, proposalId)
                refreshAgentActivity()
                viewModelScope.launch {
                    repeat(4) {
                        delay(2_000)
                        refreshAgentActivity()
                    }
                    syncTasks()
                }
            } catch (error: Exception) {
                withContext(Dispatchers.Main) {
                    // 409 EXPIRED_OR_DECIDED = proposition expirée côté serveur,
                    // pas une erreur utilisateur : rafraîchir silencieusement.
                    val msg = error.message ?: ""
                    if (msg.contains("expiré") || msg.contains("déjà été traitée")) {
                        refreshAgentActivity() // recharge la liste sans message d'erreur
                    } else {
                        agentStatusMessage = "Impossible de confirmer cette action. La proposition est peut-être expirée ou l'action désactivée."
                    }
                }
            } finally {
                withContext(Dispatchers.Main) { confirmingActionProposalFor = null }
            }
        }
    }

    fun undoAgentProposal(proposalId: String) {
        if (confirmingActionProposalFor != null) return
        viewModelScope.launch(Dispatchers.IO) {
            val token = AuthManager.getFreshIdentityToken(applicationContext) ?: return@launch
            withContext(Dispatchers.Main) {
                confirmingActionProposalFor = proposalId
                agentStatusMessage = null
            }
            try {
                val result = repository.undoAgentProposal(token, proposalId)
                withContext(Dispatchers.Main) {
                    agentStatusMessage = when {
                        result.already_undone == true -> "Cette action était déjà annulée."
                        result.cancelled_tasks == 0 -> "Aucun élément n’a été modifié : l’action a changé depuis son exécution."
                        result.cancelled_tasks == 1 -> "Action annulée."
                        result.cancelled_tasks != null -> "Action annulée : ${result.cancelled_tasks} tâches restaurées."
                        else -> "Action annulée."
                    }
                }
                refreshAgentActivity(force = true)
            } catch (error: Exception) {
                withContext(Dispatchers.Main) {
                    agentStatusMessage = if (error is retrofit2.HttpException && error.code() == 409) {
                        "La tâche a changé depuis cette action : elle n’a pas été modifiée."
                    } else {
                        "Annulation impossible pour le moment. Vérifie ta connexion puis actualise l’activité."
                    }
                }
            } finally {
                withContext(Dispatchers.Main) { confirmingActionProposalFor = null }
            }
        }
    }

    // Palier 1 : l'aperçu relu (prepare-event) puis la confirmation explicite
    // passent par ici. Le formulaire de saisie des dates vit dans le chat
    // (prochaine étape UI) ; ces fonctions sont déjà branchées et bornées.
    fun prepareCalendarEvent(
        proposalId: String,
        summary: String,
        start: String,
        end: String,
        description: String = "",
        rescheduleEventId: String? = null
    ) {
        if (confirmingActionProposalFor != null) return
        viewModelScope.launch(Dispatchers.IO) {
            val token = AuthManager.getFreshIdentityToken(applicationContext) ?: return@launch
            withContext(Dispatchers.Main) {
                confirmingActionProposalFor = proposalId
                agentStatusMessage = null
            }
            try {
                val prepared = repository.prepareCalendarEvent(token, proposalId, summary, start, end, description, rescheduleEventId)
                withContext(Dispatchers.Main) {
                    preparedCalendarEvents = preparedCalendarEvents + (proposalId to prepared)
                    confirmingActionProposalFor = null
                    agentStatusMessage = if (prepared.reschedule_event_id != null) {
                        "Déplacement relu : « ${prepared.summary} ». Confirme pour le déplacer dans Google Agenda."
                    } else {
                        "Événement relu : « ${prepared.summary} ». Confirme pour le créer dans Google Agenda."
                    }
                }
                refreshAgentActivity()
            } catch (error: Exception) {
                withContext(Dispatchers.Main) {
                    confirmingActionProposalFor = null
                    agentStatusMessage = if (error is retrofit2.HttpException && error.code() == 409) {
                        "Cette proposition a expiré ou a changé. Actualise les suggestions."
                    } else {
                        "Préparation impossible. Vérifie les dates (formats avec fuseau) et réessaie."
                    }
                }
            }
        }
    }

    // Événements relus (prepare-event) par proposition, pour l'aperçu exact.
    var preparedCalendarEvents by mutableStateOf<Map<String, PrepareCalendarEventResponse>>(emptyMap())

    // Appui long « Confier à Axonys » : le modèle rédige le brouillon
    // (sans persister), puis la création explicite prend le relais.
    fun suggestAndCreateResponsibility(text: String) {
        val clean = text.trim()
        if (responsibilityCreatePending || clean.length < 20) return
        viewModelScope.launch(Dispatchers.IO) {
            val token = AuthManager.getFreshIdentityToken(applicationContext)
            if (token == null) {
                withContext(Dispatchers.Main) {
                    agentStatusMessage = "Reconnecte ton compte avant de confier une responsabilité."
                }
                return@launch
            }
            try {
                val draft = repository.suggestResponsibility(token, clean.take(2000))
                withContext(Dispatchers.Main) { createResponsibility(draft.title, draft.outcome) }
            } catch (error: Exception) {
                withContext(Dispatchers.Main) {
                    agentStatusMessage = "Suggestion indisponible. Réessaie ou utilise la saisie manuelle."
                }
            }
        }
    }

    fun confirmCalendarEvent(proposalId: String) {
        if (confirmingActionProposalFor != null || !agentMcpActionsEnabled) return
        viewModelScope.launch(Dispatchers.IO) {
            val token = AuthManager.getFreshIdentityToken(applicationContext) ?: return@launch
            withContext(Dispatchers.Main) {
                confirmingActionProposalFor = proposalId
                agentStatusMessage = null
            }
            try {
                repository.confirmCalendarEvent(token, proposalId)
                refreshAgentActivity()
                viewModelScope.launch {
                    repeat(4) {
                        delay(2_000)
                        refreshAgentActivity()
                    }
                }
            } catch (error: Exception) {
                withContext(Dispatchers.Main) {
                    val msg = error.message ?: ""
                    if (msg.contains("expiré") || msg.contains("déjà été traitée")) {
                        refreshAgentActivity() // silencieux : proposition expirée côté serveur
                    } else if (error is retrofit2.HttpException && error.code() == 409) {
                        agentStatusMessage = "Création impossible : consentement agenda ou scope d'écriture manquant — reconnecte Workspace."
                    } else {
                        agentStatusMessage = "Impossible de confirmer. La proposition est peut-être expirée ou l'action désactivée."
                    }
                }
            } finally {
                withContext(Dispatchers.Main) { confirmingActionProposalFor = null }
            }
        }
    }

    fun refreshWorkspaceDrafts() {
        viewModelScope.launch(Dispatchers.IO) {
            val token = AuthManager.getFreshIdentityToken(applicationContext) ?: return@launch
            try {
                val drafts = repository.getWorkspaceDrafts(token).drafts
                withContext(Dispatchers.Main) { workspaceDrafts = drafts }
            } catch (error: Exception) {
                withContext(Dispatchers.Main) { agentStatusMessage = "Brouillons indisponibles. Réessaie après reconnexion." }
            }
        }
    }

    fun confirmWorkspaceDraft(draftId: String) {
        if (draftPendingId != null) return
        viewModelScope.launch(Dispatchers.IO) {
            val token = AuthManager.getFreshIdentityToken(applicationContext) ?: return@launch
            withContext(Dispatchers.Main) { draftPendingId = draftId }
            try {
                repository.confirmWorkspaceDraft(token, draftId)
                val drafts = repository.getWorkspaceDrafts(token).drafts
                withContext(Dispatchers.Main) {
                    workspaceDrafts = drafts
                    draftPendingId = null
                    agentStatusMessage = "Brouillon validé. Aucun envoi automatique : copie-le depuis l’aperçu."
                }
            } catch (error: Exception) {
                withContext(Dispatchers.Main) {
                    draftPendingId = null
                    agentStatusMessage = "Impossible de valider ce brouillon. Il est peut-être déjà traité."
                }
            }
        }
    }

    fun discardWorkspaceDraft(draftId: String) {
        if (draftPendingId != null) return
        viewModelScope.launch(Dispatchers.IO) {
            val token = AuthManager.getFreshIdentityToken(applicationContext) ?: return@launch
            withContext(Dispatchers.Main) { draftPendingId = draftId }
            try {
                repository.discardWorkspaceDraft(token, draftId)
                val drafts = repository.getWorkspaceDrafts(token).drafts
                withContext(Dispatchers.Main) { workspaceDrafts = drafts; draftPendingId = null }
            } catch (error: Exception) {
                withContext(Dispatchers.Main) {
                    draftPendingId = null
                    agentStatusMessage = "Impossible d’abandonner ce brouillon."
                }
            }
        }
    }

    // T3 : pousse le brouillon validé vers Gmail (brouillon réel, jamais d'envoi).
    // Le worker crée côté Google puis le résultat revient dans l'activité ;
    // un double appui retrouve le job existant côté serveur.
    fun pushGmailDraft(draftId: String) {
        if (draftPendingId != null) return
        viewModelScope.launch(Dispatchers.IO) {
            val token = AuthManager.getFreshIdentityToken(applicationContext) ?: return@launch
            withContext(Dispatchers.Main) {
                draftPendingId = draftId
                agentStatusMessage = null
            }
            try {
                // 202 = job durable accepté, brouillon pas encore créé côté
                // Gmail. On attend l'identifiant externe avant d'annoncer un
                // résultat, sinon Gmail « Brouillons » peut être encore vide
                // quand l'utilisateur regarde.
                repository.createGmailDraft(token, draftId)
                var drafts: List<WorkspaceDraftItem> = emptyList()
                var pushed = false
                for (attempt in 0 until 10) {
                    if (attempt > 0) delay(2_000)
                    drafts = repository.getWorkspaceDrafts(token).drafts
                    if (drafts.firstOrNull { it.id == draftId }
                            ?.external_draft_id?.isNotBlank() == true) {
                        pushed = true
                        break
                    }
                }
                withContext(Dispatchers.Main) {
                    workspaceDrafts = drafts
                    draftPendingId = null
                    agentStatusMessage = if (pushed) {
                        "Brouillon créé dans Gmail : relis-le et envoie-le depuis Gmail."
                    } else {
                        "Création en cours dans Gmail. Vérifie le dossier Brouillons dans quelques instants."
                    }
                }
            } catch (error: Exception) {
                withContext(Dispatchers.Main) {
                    draftPendingId = null
                    agentStatusMessage = if (error is retrofit2.HttpException && error.code() == 409) {
                        "Création impossible : valide le brouillon et reconnecte Workspace avec la création de brouillons."
                    } else {
                        "Impossible de créer ce brouillon dans Gmail. Réessaie après reconnexion."
                    }
                }
            }
        }
    }

    // T8a : envoie le brouillon DEJA poussé (triple validation en amont).
    // Second envoi impossible côté serveur ; échec = vérifier les envoyés.
    fun sendGmailDraft(draftId: String) {
        if (draftPendingId != null) return
        viewModelScope.launch(Dispatchers.IO) {
            val token = AuthManager.getFreshIdentityToken(applicationContext) ?: return@launch
            withContext(Dispatchers.Main) {
                draftPendingId = draftId
                agentStatusMessage = null
            }
            try {
                // 202 = job durable accepté : l'envoi réel arrive au worker.
                // On attend l'horodatage d'envoi avant de l'affirmer.
                repository.sendGmailDraft(token, draftId)
                var drafts: List<WorkspaceDraftItem> = emptyList()
                var sent = false
                for (attempt in 0 until 10) {
                    if (attempt > 0) delay(2_000)
                    drafts = repository.getWorkspaceDrafts(token).drafts
                    if (drafts.firstOrNull { it.id == draftId }
                            ?.sent_at?.isNotBlank() == true) {
                        sent = true
                        break
                    }
                }
                withContext(Dispatchers.Main) {
                    workspaceDrafts = drafts
                    draftPendingId = null
                    agentStatusMessage = if (sent) {
                        "Message envoyé depuis ton brouillon Gmail."
                    } else {
                        "Envoi en cours. Vérifie tes messages envoyés dans Gmail dans quelques instants."
                    }
                }
            } catch (error: Exception) {
                withContext(Dispatchers.Main) {
                    draftPendingId = null
                    agentStatusMessage = if (error is retrofit2.HttpException && error.code() == 409) {
                        "Envoi impossible : pousse d’abord le brouillon dans Gmail, ou vérifie tes messages envoyés."
                    } else {
                        "Impossible d’envoyer ce brouillon. Vérifie tes envoyés dans Gmail avant de relancer."
                    }
                }
            }
        }
    }

    // T11b : partage Android → boîte « à trier » (geste système explicite).
    fun captureSharedText(text: String) {
        val clean = text.trim().take(2000)
        if (clean.isEmpty()) return
        viewModelScope.launch(Dispatchers.IO) {
            val token = AuthManager.getFreshIdentityToken(applicationContext) ?: return@launch
            try {
                repository.createCaptureItem(token, clean)
                withContext(Dispatchers.Main) {
                    agentStatusMessage = "Capturé, à trier dans l’onglet Propositions."
                }
            } catch (error: Exception) {
                withContext(Dispatchers.Main) {
                    agentStatusMessage = "Capture impossible. Réessaie connecté."
                }
                Log.w("MainViewModel", "Share capture failed: ${error.javaClass.simpleName}")
            }
        }
    }

    fun refreshSituationFacts() {
        viewModelScope.launch(Dispatchers.IO) {
            val token = AuthManager.getFreshIdentityToken(applicationContext) ?: return@launch
            try {
                val facts = repository.getSituationFacts(token).facts
                withContext(Dispatchers.Main) { situationFacts = facts }
            } catch (error: Exception) {
                withContext(Dispatchers.Main) { agentStatusMessage = "Mémoire situationnelle indisponible." }
            }
        }
    }

    fun forgetSituationFact(factId: String) {
        viewModelScope.launch(Dispatchers.IO) {
            val token = AuthManager.getFreshIdentityToken(applicationContext) ?: return@launch
            try {
                repository.deleteSituationFact(token, factId)
                val facts = repository.getSituationFacts(token).facts
                withContext(Dispatchers.Main) { situationFacts = facts }
            } catch (error: Exception) {
                withContext(Dispatchers.Main) { agentStatusMessage = "Impossible d’oublier cette information." }
            }
        }
    }

    // Export « Télécharger mes données » : assemble les lectures existantes
    // (aucune nouvelle route) en un JSON horodaté ; l'écran le propose en fichier.
    var dataExportJson by mutableStateOf<String?>(null)
    var dataExportPending by mutableStateOf(false)

    fun prepareDataExport() {
        if (dataExportPending) return
        viewModelScope.launch(Dispatchers.IO) {
            val token = AuthManager.getFreshIdentityToken(applicationContext) ?: return@launch
            withContext(Dispatchers.Main) { dataExportPending = true }
            try {
                val userId = getUserId()
                val exportedAt = java.text.SimpleDateFormat(
                    "yyyy-MM-dd'T'HH:mm:ss'Z'", Locale.US
                ).apply { timeZone = TimeZone.getTimeZone("UTC") }
                    .format(java.util.Date())
                val export = mapOf(
                    "exported_at" to exportedAt,
                    "user_id" to userId,
                    "tasks" to repository.getTasks(userId),
                    "memory" to repository.getMemory(userId),
                    "preferences" to repository.getPreferences(userId),
                    "situation_facts" to repository.getSituationFacts(token).facts,
                    "agent_settings" to repository.getAgentSettings(token).settings,
                    "skills" to repository.getUserSkills(token).skills,
                    "responsibilities" to repository.getAgentResponsibilities(token).responsibilities,
                    "capture_inbox" to repository.getCaptureItems(token).items,
                    "triage_samples" to triageSampleDao.listByUser(userId, 2000).map {
                        mapOf("label" to it.label, "title" to it.title, "source" to it.source,
                            "senderDomain" to it.senderDomain, "hourOfDay" to it.hourOfDay,
                            "dayOfWeek" to it.dayOfWeek, "createdAt" to it.createdAt)
                    }
                )
                val json = Gson().toJson(export)
                withContext(Dispatchers.Main) {
                    dataExportJson = json
                    dataExportPending = false
                }
            } catch (error: Exception) {
                withContext(Dispatchers.Main) {
                    dataExportPending = false
                    agentStatusMessage = "Export impossible. Réessaie en ligne."
                }
            }
        }
    }

    fun consumeDataExport() {
        dataExportJson = null
    }

    fun confirmSituationFact(factId: String) {
        viewModelScope.launch(Dispatchers.IO) {
            val token = AuthManager.getFreshIdentityToken(applicationContext) ?: return@launch
            try {
                repository.confirmSituationFact(token, factId)
                val facts = repository.getSituationFacts(token).facts
                withContext(Dispatchers.Main) { situationFacts = facts }
            } catch (error: Exception) {
                withContext(Dispatchers.Main) { agentStatusMessage = "Impossible de confirmer cette information." }
            }
        }
    }

    fun refreshUserSkills() {
        viewModelScope.launch(Dispatchers.IO) {
            val token = AuthManager.getFreshIdentityToken(applicationContext) ?: return@launch
            try {
                val skills = repository.getUserSkills(token).skills
                withContext(Dispatchers.Main) { userSkills = skills }
            } catch (error: Exception) {
                withContext(Dispatchers.Main) { agentStatusMessage = "Compétences indisponibles." }
            }
        }
    }

    fun createUserSkill(description: String) {
        val clean = description.trim()
        if (skillPendingId != null || clean.length < 12) return
        viewModelScope.launch(Dispatchers.IO) {
            val token = AuthManager.getFreshIdentityToken(applicationContext) ?: return@launch
            withContext(Dispatchers.Main) { skillPendingId = "create"; skillDryRunPreview = null }
            try {
                val created = repository.createUserSkill(token, clean).skill
                // Simulation obligatoire avant toute activation réelle.
                val dryRun = repository.dryRunUserSkill(token, created.id)
                val skills = repository.getUserSkills(token).skills
                withContext(Dispatchers.Main) {
                    userSkills = skills
                    skillPendingId = null
                    skillDryRunPreview = dryRun.preview
                    agentStatusMessage = "Compétence créée en brouillon et simulée. Vérifie l’aperçu avant d’activer."
                }
            } catch (error: Exception) {
                withContext(Dispatchers.Main) {
                    skillPendingId = null
                    agentStatusMessage = "Impossible de créer cette compétence. Reformule sans action d’envoi/suppression."
                }
            }
        }
    }

    fun dryRunUserSkill(skillId: String) {
        if (skillPendingId != null) return
        viewModelScope.launch(Dispatchers.IO) {
            val token = AuthManager.getFreshIdentityToken(applicationContext) ?: return@launch
            withContext(Dispatchers.Main) { skillPendingId = skillId }
            try {
                val dryRun = repository.dryRunUserSkill(token, skillId)
                withContext(Dispatchers.Main) {
                    skillPendingId = null
                    skillDryRunPreview = dryRun.preview
                }
            } catch (error: Exception) {
                withContext(Dispatchers.Main) {
                    skillPendingId = null
                    agentStatusMessage = "Simulation impossible pour cette compétence."
                }
            }
        }
    }

    fun setUserSkillStatus(skillId: String, status: String) {
        if (status !in setOf("active", "paused", "disabled") || skillPendingId != null) return
        viewModelScope.launch(Dispatchers.IO) {
            val token = AuthManager.getFreshIdentityToken(applicationContext) ?: return@launch
            withContext(Dispatchers.Main) { skillPendingId = skillId }
            try {
                repository.setUserSkillStatus(token, skillId, status)
                val skills = repository.getUserSkills(token).skills
                withContext(Dispatchers.Main) { userSkills = skills; skillPendingId = null }
            } catch (error: Exception) {
                withContext(Dispatchers.Main) {
                    skillPendingId = null
                    agentStatusMessage = if (error is retrofit2.HttpException && error.code() == 409) {
                        "Simule d’abord cette compétence (dry-run) avant de l’activer."
                    } else {
                        "Impossible de changer l’état de cette compétence."
                    }
                }
            }
        }
    }

    fun stopAllUserSkills() {
        if (skillPendingId != null) return
        viewModelScope.launch(Dispatchers.IO) {
            val token = AuthManager.getFreshIdentityToken(applicationContext) ?: return@launch
            withContext(Dispatchers.Main) { skillPendingId = "stop-all" }
            try {
                repository.stopAllUserSkills(token)
                val skills = repository.getUserSkills(token).skills
                withContext(Dispatchers.Main) {
                    userSkills = skills
                    skillPendingId = null
                    agentStatusMessage = "Toutes les compétences ont été arrêtées."
                }
            } catch (error: Exception) {
                withContext(Dispatchers.Main) {
                    skillPendingId = null
                    agentStatusMessage = "Impossible d’arrêter les compétences."
                }
            }
        }
    }

    fun rebuildDayPlan(reason: String, freedStart: String? = null, freedMinutes: Int? = null) {
        val clean = reason.trim()
        if (skillPendingId != null || clean.isEmpty()) return
        viewModelScope.launch(Dispatchers.IO) {
            val token = AuthManager.getFreshIdentityToken(applicationContext) ?: return@launch
            withContext(Dispatchers.Main) { skillPendingId = "day-plan" }
            try {
                repository.rebuildDayPlan(token, clean, freedStart, freedMinutes)
                withContext(Dispatchers.Main) {
                    skillPendingId = null
                    agentStatusMessage = "Plan du jour en reconstruction. La proposition arrive dans le chat."
                }
                refreshAgentActivity()
            } catch (error: Exception) {
                withContext(Dispatchers.Main) {
                    skillPendingId = null
                    agentStatusMessage = "Impossible de reconstruire le plan du jour."
                }
            }
        }
    }

    // Refonte — overlay unique : un seul écran par-dessus la base à la fois.
    // Remplace showWebWatches/showProposals/showFocus/showMonitors/
    // isMemoryExplorerOpen (empilement impossible par construction).
    var overlay by mutableStateOf<AxonysOverlay?>(null)
    // Segment initial du Suivis (0 Moniteurs, 1 Veilles) choisi par l'appelant.
    var suivisSegment by mutableStateOf(0)

    fun openOverlay(destination: AxonysOverlay, segment: Int = 0) {
        if (destination == AxonysOverlay.SUIVIS) suivisSegment = segment.coerceIn(0, 1)
        overlay = destination
    }

    fun closeOverlay() {
        overlay = null
    }
    // Tiroir global (toutes les pages) : piloté par le ViewModel pour être
    // ouvrable depuis n'importe quel écran.
    var showSidebar by mutableStateOf(false)
    var webWatches by mutableStateOf<List<WebWatch>>(emptyList())
    var webWatchesLoading by mutableStateOf(false)
    var webWatchPendingId by mutableStateOf<String?>(null)
    var webWatchMessage by mutableStateOf<String?>(null)

    fun loadWebWatches() {
        viewModelScope.launch(Dispatchers.IO) {
            val token = AuthManager.getFreshIdentityToken(applicationContext) ?: return@launch
            withContext(Dispatchers.Main) { webWatchesLoading = true; webWatchMessage = null }
            try {
                val watches = repository.getWebWatches(token).watches
                withContext(Dispatchers.Main) { webWatches = watches; webWatchesLoading = false }
            } catch (error: CancellationException) {
                throw error
            } catch (error: Exception) {
                withContext(Dispatchers.Main) {
                    webWatchesLoading = false
                    webWatchMessage = "Veilles indisponibles. Vérifie la connexion."
                }
            }
        }
    }

    fun createWebWatch(request: WebWatchCreateRequest) {
        if (webWatchPendingId != null) return
        if (request.urls.size !in 0..4 || (request.urls.size < 2 && request.topic.isBlank())) return
        viewModelScope.launch(Dispatchers.IO) {
            val token = AuthManager.getFreshIdentityToken(applicationContext) ?: return@launch
            withContext(Dispatchers.Main) { webWatchPendingId = "create"; webWatchMessage = null }
            try {
                repository.createWebWatch(token, request)
                val watches = repository.getWebWatches(token).watches
                withContext(Dispatchers.Main) {
                    webWatches = watches
                    webWatchPendingId = null
                    webWatchMessage = "Veille créée en brouillon. Active-la pour démarrer la surveillance."
                }
            } catch (error: CancellationException) {
                throw error
            } catch (error: Exception) {
                withContext(Dispatchers.Main) {
                    webWatchPendingId = null
                    webWatchMessage = "Création impossible : 2 à 4 liens https autorisés requis."
                }
            }
        }
    }

    fun setWebWatchStatus(watchId: String, status: String) {
        if (webWatchPendingId != null || status !in setOf("active", "paused")) return
        viewModelScope.launch(Dispatchers.IO) {
            val token = AuthManager.getFreshIdentityToken(applicationContext) ?: return@launch
            withContext(Dispatchers.Main) { webWatchPendingId = watchId; webWatchMessage = null }
            try {
                repository.setWebWatchStatus(token, watchId, status)
                val watches = repository.getWebWatches(token).watches
                withContext(Dispatchers.Main) {
                    webWatches = watches
                    webWatchPendingId = null
                    webWatchMessage = if (status == "active") "Veille activée." else "Veille en pause."
                }
            } catch (error: CancellationException) {
                throw error
            } catch (error: Exception) {
                withContext(Dispatchers.Main) {
                    webWatchPendingId = null
                    webWatchMessage = "Changement de statut impossible."
                }
            }
        }
    }

    fun deleteWebWatch(watchId: String) {
        if (webWatchPendingId != null) return
        viewModelScope.launch(Dispatchers.IO) {
            val token = AuthManager.getFreshIdentityToken(applicationContext) ?: return@launch
            withContext(Dispatchers.Main) { webWatchPendingId = watchId; webWatchMessage = null }
            try {
                repository.deleteWebWatch(token, watchId)
                val watches = repository.getWebWatches(token).watches
                withContext(Dispatchers.Main) {
                    webWatches = watches
                    webWatchPendingId = null
                    webWatchMessage = "Veille supprimée."
                }
            } catch (error: CancellationException) {
                throw error
            } catch (error: Exception) {
                withContext(Dispatchers.Main) {
                    webWatchPendingId = null
                    webWatchMessage = "Suppression impossible."
                }
            }
        }
    }

    // T7b : moniteurs personnels (overlay Suivis, tiroir). Créés actifs,
    // pilotables à l'unité, alimentant l'évaluation commune sans push direct.
    var monitors by mutableStateOf<List<MonitorItem>>(emptyList())
    var monitorsLoading by mutableStateOf(false)
    var monitorPendingId by mutableStateOf<String?>(null)
    var monitorMessage by mutableStateOf<String?>(null)

    fun loadMonitors() {
        viewModelScope.launch(Dispatchers.IO) {
            val token = AuthManager.getFreshIdentityToken(applicationContext) ?: return@launch
            withContext(Dispatchers.Main) { monitorsLoading = true; monitorMessage = null }
            try {
                val items = repository.getMonitors(token).monitors
                withContext(Dispatchers.Main) { monitors = items; monitorsLoading = false }
            } catch (error: CancellationException) {
                throw error
            } catch (error: Exception) {
                withContext(Dispatchers.Main) {
                    monitorsLoading = false
                    monitorMessage = "Moniteurs indisponibles. Vérifie la connexion."
                }
            }
        }
    }

    fun createMonitor(
        kind: String,
        from: String,
        subject: String,
        name: String,
        intervalMinutes: Int,
        urls: List<String> = emptyList(),
        topic: String = "",
        question: String = "",
        feedUrl: String? = null
    ) {
        if (monitorPendingId != null) return
        if (kind == "gmail" && from.isBlank() && subject.isBlank()) return
        if (kind == "web" && urls.size < 2 && topic.isBlank()) return
        if (kind == "feed" && (feedUrl.isNullOrBlank() || !feedUrl.startsWith("https://"))) return
        viewModelScope.launch(Dispatchers.IO) {
            val token = AuthManager.getFreshIdentityToken(applicationContext) ?: return@launch
            withContext(Dispatchers.Main) { monitorPendingId = "create"; monitorMessage = null }
            try {
                repository.createMonitor(
                    token,
                    MonitorCreateRequest(
                        kind = kind,
                        from_contains = from.takeIf { it.isNotBlank() },
                        subject_contains = subject.takeIf { it.isNotBlank() },
                        name_contains = name.takeIf { it.isNotBlank() },
                        urls = urls,
                        topic = topic,
                        question = question,
                        feed_url = feedUrl?.takeIf { it.isNotBlank() },
                        interval_minutes = intervalMinutes.coerceIn(30, 1440)
                    )
                )
                val items = repository.getMonitors(token).monitors
                withContext(Dispatchers.Main) {
                    monitors = items
                    monitorPendingId = null
                    monitorMessage = "Moniteur créé et actif."
                }
            } catch (error: CancellationException) {
                throw error
            } catch (error: Exception) {
                withContext(Dispatchers.Main) {
                    monitorPendingId = null
                    monitorMessage = "Création impossible : filtre requis (2 signes min)."
                }
            }
        }
    }

    fun setMonitorStatus(monitorId: String, status: String) {
        if (monitorPendingId != null || status !in setOf("active", "paused")) return
        viewModelScope.launch(Dispatchers.IO) {
            val token = AuthManager.getFreshIdentityToken(applicationContext) ?: return@launch
            withContext(Dispatchers.Main) { monitorPendingId = monitorId; monitorMessage = null }
            try {
                repository.setMonitorStatus(token, monitorId, status)
                val items = repository.getMonitors(token).monitors
                withContext(Dispatchers.Main) {
                    monitors = items
                    monitorPendingId = null
                    monitorMessage = if (status == "active") "Moniteur activé." else "Moniteur en pause."
                }
            } catch (error: CancellationException) {
                throw error
            } catch (error: Exception) {
                withContext(Dispatchers.Main) {
                    monitorPendingId = null
                    monitorMessage = "Changement de statut impossible."
                }
            }
        }
    }

    fun deleteMonitor(monitorId: String) {
        if (monitorPendingId != null) return
        viewModelScope.launch(Dispatchers.IO) {
            val token = AuthManager.getFreshIdentityToken(applicationContext) ?: return@launch
            withContext(Dispatchers.Main) { monitorPendingId = monitorId; monitorMessage = null }
            try {
                repository.deleteMonitor(token, monitorId)
                val items = repository.getMonitors(token).monitors
                withContext(Dispatchers.Main) {
                    monitors = items
                    monitorPendingId = null
                    monitorMessage = "Moniteur supprimé."
                }
            } catch (error: CancellationException) {
                throw error
            } catch (error: Exception) {
                withContext(Dispatchers.Main) {
                    monitorPendingId = null
                    monitorMessage = "Suppression impossible."
                }
            }
        }
    }

    fun retryAgentJob(jobId: String) {
        viewModelScope.launch(Dispatchers.IO) {
            val token = AuthManager.getFreshIdentityToken(applicationContext) ?: return@launch
            try { repository.retryAgentJob(token, jobId); refreshAgentActivity() }
            catch (error: Exception) {
                withContext(Dispatchers.Main) { agentStatusMessage = "Ce travail ne peut pas être relancé." }
            }
        }
    }

    /** Résultat du dernier « Tout supprimer » : null = jamais lancé ou en
     *  cours, true = cloud+local confirmés, false = non confirmée (rien
     *  d'effacé côté local). Observé par l'overlay Thanos et la section
     *  Mémoire pour un compte rendu honnête. */
    var dataWipeResult by mutableStateOf<Boolean?>(null)

    /** Amorce synchrone (Main) : reset le résultat AVANT le travail IO pour
     *  que l'overlay observe une transition propre, jamais un verdict périmé. */
    fun startDataWipe() {
        dataWipeResult = null
        deleteCloudData()
    }

    fun deleteCloudData() {
        viewModelScope.launch(Dispatchers.IO) {
            val owner = AgentSettingsOutbox.owner(applicationContext) ?: getUserId()
            val token = AuthManager.getFreshIdentityToken(applicationContext)
            try {
                val cloudOk = if (token != null && AgentSettingsOutbox.owner(applicationContext) == owner) {
                    runCatching { AgentSettingsOutbox.deleteCloudData(applicationContext, owner, token) }.isSuccess
                } else {
                    false
                }
                if (!cloudOk) {
                    withContext(Dispatchers.Main) {
                        agentStatusMessage = "Échec de l'effacement cloud : rien n'a été supprimé sur cet appareil."
                        dataWipeResult = false
                    }
                    return@launch
                }
                val localUserId = getUserId()
                try {
                    messageDao.clearByUser(owner)
                    if (localUserId != owner) messageDao.clearByUser(localUserId)
                } catch (e: Exception) {
                    Log.w("MainViewModel", "Room wipe kept: ${e.message}")
                }
                try {
                    triageSampleDao.clearByUser(owner)
                    if (localUserId != owner) triageSampleDao.clearByUser(localUserId)
                } catch (e: Exception) {
                    Log.w("MainViewModel", "Triage samples kept: ${e.message}")
                }
                try {
                    pendingMessageDeletionDao.clearByUser(owner)
                    if (localUserId != owner) pendingMessageDeletionDao.clearByUser(localUserId)
                } catch (e: Exception) {
                    Log.w("MainViewModel", "Pending deletions kept: ${e.message}")
                }
                // Wipe local owner-scoped : Room + caches prefs du compte
                // uniquement (sélection pure testée : localWipeKeys). Session,
                // préférences, coupe-circuit et modèles LLM conservés (voir Models).
                val editor = prefs.edit()
                localWipeKeys(prefs.all.keys, listOf(owner, localUserId).distinct())
                    .forEach { editor.remove(it) }
                editor.apply()
                withContext(Dispatchers.Main) {
                    triageWeights = null
                    cloudAgentEnabled = false
                    taskRemindersEnabled = false
                    calendarPreparationEnabled = false
                    isBriefingEnabled = false
                    prioritizedTasks = emptyList()
                    agentActivity = AgentActivityResponse()
                    agentProposals = emptyList()
                    workspaceDrafts = emptyList()
                    situationFacts = emptyList()
                    userSkills = emptyList()
                    webWatches = emptyList()
                    skillDryRunPreview = null
                    threads = listOf("main")
                    threadMessages = mapOf("main" to emptyList())
                    threadMetas = emptyMap()
                    currentThreadId = "main"
                    deletedMessageForUndo = null
                    lastUndoableAction = null
                    dataExportJson = null
                    agentStatusMessage = "Toutes les données de ce compte ont été supprimées (cloud + cet appareil)."
                    dataWipeResult = true
                }
            } catch (error: Exception) {
                withContext(Dispatchers.Main) {
                    agentStatusMessage = "Échec de l'effacement : réessaie, la liste a été resynchronisée."
                    dataWipeResult = false
                }
            }
        }
    }

    fun updateCloudScenario(scenario: String, enabled: Boolean) {
        if (scenario !in setOf("task_due", "calendar_prep")) return
        if (scenario == "task_due") taskRemindersEnabled = enabled else calendarPreparationEnabled = enabled
        queueAgentSettings(AgentSettingsIntent(scenarioChanges = mapOf(scenario to enabled)))
    }

    fun updateTaskDeadline(task: TaskItem, deadline: String?) {
        val taskId = task.id ?: return
        viewModelScope.launch(Dispatchers.IO) {
            val token = AuthManager.getFreshIdentityToken(applicationContext) ?: return@launch
            try {
                repository.updateTaskDeadline(token, taskId, deadline)
                syncTasks()
            } catch (error: Exception) {
                Log.w("MainViewModel", "Deadline update failed: ${error.javaClass.simpleName}")
                withContext(Dispatchers.Main) {
                    android.widget.Toast.makeText(applicationContext, "Impossible de modifier l’échéance", android.widget.Toast.LENGTH_LONG).show()
                }
            }
        }
    }

    fun updateTaskReminder(task: TaskItem, minutes: Int) {
        val taskId = task.id ?: return
        viewModelScope.launch(Dispatchers.IO) {
            val token = AuthManager.getFreshIdentityToken(applicationContext) ?: return@launch
            try {
                repository.updateTaskReminderRepeat(token, taskId, reminderMinutes = TaskReminderLabels.sanitize(minutes))
                syncTasks()
            } catch (error: Exception) {
                Log.w("MainViewModel", "Reminder update failed: ${error.javaClass.simpleName}")
                withContext(Dispatchers.Main) {
                    android.widget.Toast.makeText(applicationContext, "Impossible de modifier le rappel", android.widget.Toast.LENGTH_LONG).show()
                }
            }
        }
    }

    fun updateTaskRepeat(task: TaskItem, rule: String?) {
        val taskId = task.id ?: return
        viewModelScope.launch(Dispatchers.IO) {
            val token = AuthManager.getFreshIdentityToken(applicationContext) ?: return@launch
            try {
                val clean = TaskReminderLabels.sanitizeRepeat(rule)
                repository.updateTaskReminderRepeat(token, taskId, repeatRule = clean, clearRepeat = (rule == null))
                syncTasks()
            } catch (error: Exception) {
                Log.w("MainViewModel", "Repeat update failed: ${error.javaClass.simpleName}")
                withContext(Dispatchers.Main) {
                    android.widget.Toast.makeText(applicationContext, "Impossible de modifier la répétition", android.widget.Toast.LENGTH_LONG).show()
                }
            }
        }
    }

    var briefingHour by mutableStateOf(prefs.getInt("briefing_hour", 8))

    var briefingMinute by mutableStateOf(prefs.getInt("briefing_minute", 0))

    var googleAccount by mutableStateOf<GoogleSignInAccount?>(null)
    var isWorkspaceCloudConnected by mutableStateOf(false)
    // T4 : suivi Drive opt-in (métadonnées seules), distinct de la connexion.
    var isWorkspaceDriveGranted by mutableStateOf(false)
    
    var currentFeatures by mutableStateOf(FloatArray(64))

    // Real-time metrics from MainActivity
    var currentSpeed by mutableStateOf(0f)
    var currentLatitude by mutableStateOf(0.0)
    var currentLongitude by mutableStateOf(0.0)
    
    // Configurable locations (could be moved to Settings later)
    var homeLatitude by mutableStateOf(prefs.getFloat("home_lat", 0f).toDouble())
    var homeLongitude by mutableStateOf(prefs.getFloat("home_lng", 0f).toDouble())
    var workLatitude by mutableStateOf(prefs.getFloat("work_lat", 0f).toDouble())
    var workLongitude by mutableStateOf(prefs.getFloat("work_lng", 0f).toDouble())

    var lastActionSuccess by mutableStateOf(0.5f)
    var timeSinceLastAxonys by mutableStateOf(1.0f)

    var isAutoReadEnabled by mutableStateOf(prefs.getBoolean("auto_read_enabled", false))

    var isIslandEnabled by mutableStateOf(prefs.getBoolean("island_enabled", true))

    var isDownloadingModel by mutableStateOf(false)
    var modelDownloadProgress by mutableStateOf(0f)
    var isModelInstalled by mutableStateOf(localIntelligence.isModelReady())
    var modelDownloadError by mutableStateOf<String?>(null)
    val recommendedLocalModel: LocalModelSpec?
        get() = localIntelligence.recommendedModel()
    val canDownloadLocalModel: Boolean
        get() = recommendedLocalModel?.let(localIntelligence::hasEnoughSpaceFor) == true

    fun deleteLocalModels() {
        if (isDownloadingModel) return
        viewModelScope.launch(Dispatchers.IO) {
            val deleted = localIntelligence.deleteDownloadedModels()
            val downloadDirectory = applicationContext?.getExternalFilesDir(null)
            val stagingFilesDeleted = downloadDirectory?.listFiles()
                ?.filter { it.name.endsWith(".litertlm.download") }
                ?.all { !it.exists() || it.delete() } ?: true
            withContext(Dispatchers.Main) {
                isModelInstalled = false
                modelDownloadError = if (deleted && stagingFilesDeleted) {
                    null
                } else {
                    "Certains fichiers du modèle n'ont pas pu être supprimés."
                }
            }
        }
    }

    // Chat & Streaming States
    var currentThreadId by mutableStateOf("main")
    var threads by mutableStateOf(listOf("main"))
    var threadMessages by mutableStateOf(mapOf("main" to loadInitialMessages()))
    // Titres locaux hérités (lecture seule) : plus rien n'écrit ici depuis
    // la suppression des canaux manuels ; sert l'en-tête (main, briefing).
    var threadMetas by mutableStateOf<Map<String, ThreadMeta>>(emptyMap())

    private fun threadMetasKey() = "thread_metas_${getUserId()}"

    private fun loadThreadMetas() {
        try {
            val raw = prefs.getString(threadMetasKey(), null) ?: return
            val type = object : TypeToken<Map<String, ThreadMeta>>() {}.type
            val loaded: Map<String, ThreadMeta> = Gson().fromJson(raw, type) ?: return
            threadMetas = loaded.filterKeys { it.isNotBlank() }
        } catch (e: Exception) {
            Log.e("MainViewModel", "Erreur lecture titres canaux: ${e.message}")
        }
    }

    /** Nom affiché d'un canal : titre IA/personnalisé, sinon identifiant lisible. */
    fun displayThreadName(threadId: String): String = resolveThreadDisplayName(threadId, threadMetas)
    
    val axonysChatMessages: List<AxonysChatMessage>
        get() = threadMessages[currentThreadId] ?: emptyList()

    private fun proposalToMessage(
        proposal: AgentProposalItem,
        isAxonProposal: Boolean = false
    ): AxonysChatMessage =
        AxonysChatMessage(
            // E1 : l'agent « parle » — la bulle porte la phrase, la barre
            // compacte tranchant est un composant (jamais du modèle).
            text = if (isAxonProposal) {
                "Action proposée : ${proposalDisplayTitle(proposal.type, proposal.arguments)}"
            } else proposalSpokenText(proposal.type, proposal.arguments),
            isUser = false,
            id = "agent-proposal-${proposal.id}",
            isAgentProposal = true,
            isAxonProposal = isAxonProposal,
            agentProposalId = proposal.id,
            agentProposalType = proposal.type,
            agentProposalExpiresAt = proposal.expires_at,
            agentProposalArguments = proposal.arguments,
            agentProposalStatus = proposal.status,
            agentProposalResultSummary = proposal.result_summary,
            agentProposalCreatedAt = proposal.created_at,
            // Serveur récent : flag explicite. Repli local pour serveurs
            // anciens sans champ (mêmes 2 types réversibles).
            agentProposalReversible = proposal.reversible
                ?: (proposal.status == "completed"
                    && proposal.type in setOf("task_breakdown", "day_replan")),
            canConfirmAgentProposal = if (isAxonProposal) {
                axonActionsEnabled && cloudAgentEnabled
            } else agentMcpActionsEnabled && cloudAgentEnabled &&
                proposal.status == "awaiting_confirmation" &&
                ((proposal.type == "task_breakdown" && taskRemindersEnabled) ||
                    (proposal.type == "calendar_agenda_prep" && calendarPreparationEnabled &&
                        preparedCalendarEvents.containsKey(proposal.id)) ||
                    proposal.type in setOf("email_follow_up", "commitment_follow_up",
                        "skill_preview", "routine_tuning")),
            isProposalConfirming = confirmingActionProposalFor == proposal.id,
                    preparedPlan = generatedTaskSteps[proposal.id] ?: proposal.prepared_steps.takeIf { it.isNotEmpty() },
                    preparedDraft = generatedDraftPreviews[proposal.id],
                    isProposalPreparing = generatingTaskStepsFor == proposal.id
        )

    /** Fil principal : conversation + décisions EN ATTENTE uniquement.
     *  Les propositions tranchées (acceptée/refusée/ignorée/exécutée) et les
     *  expirées sortent du fil (E1) : leur trace reste dans l'écran
     *  Décisions. L'auto-scroll travaille sur cette même liste, jamais sur
     *  une taille fantôme. */
    val chatVisibleMessages: List<AxonysChatMessage>
        get() = chatDisplayMessages

    /** Fusion mémoïsée : sans cache, ce getter refaisait filtre + tri +
     *  conversion + parse d'instants à chaque lecture (huit lectures par
     *  recomposition, plus une par frame de scroll). `derivedStateOf` ne le
     *  recalcule que lorsque le fil, les propositions ou leurs états changent. */
    private val mainChatDisplayMessagesState = derivedStateOf {
        val messages = threadMessages["main"].orEmpty()
        // Ancrage chronologique F4b : cartes intercalées à leur date de
        // création (le pré-tri triage ne sert plus que de tiebreak entre
        // cartes ex-aequo ou non datées). Le filtre triage reste actif,
        // et E1 masque en attente expirée + tout ce qui est tranché.
        val cards = (agentProposals.filter(::triageAcceptsProposal).map { it to false } +
            axonProposals.map { it to true })
            .filter { (proposal, _) -> proposalFeedVisible(proposal) }
            .sortedByDescending { (proposal, _) -> triageScoreFor(proposal) }
            .map { (proposal, isAxon) -> proposalToMessage(proposal, isAxon) }
        mergeChatChronological(messages, cards)
    }

    val mainChatDisplayMessages: List<AxonysChatMessage>
        get() = mainChatDisplayMessagesState.value

    private val chatDisplayMessagesState = derivedStateOf {
        if (currentThreadId != "main") axonysChatMessages else mainChatDisplayMessages
    }

    val chatDisplayMessages: List<AxonysChatMessage>
        get() = chatDisplayMessagesState.value

    var isLoading by mutableStateOf(false)
    // Sync d'historique en tâche de fond : n'affiche qu'un indicateur discret,
    // ne bloque ni l'écran ni la saisie (contrairement à isLoading).
    var isSyncingHistory by mutableStateOf(false)
    var isModelLaunching by mutableStateOf(false)
    var isOptimizing by mutableStateOf(false)
    var isToolRunning by mutableStateOf(false)
    var runningToolName by mutableStateOf<String?>(null)
    var currentSentiment by mutableStateOf("CALM")

    // Modes / Gems
    var availableModes by mutableStateOf<List<AxonysMode>>(emptyList())
    var currentModeId by mutableStateOf<Int?>(null)

    val sentimentColor: Color
        get() = when(currentSentiment) {
            "STRESS" -> Color(0xFFFF5252)
            "FATIGUE" -> Color(0xFFB39DDB)
            "ENTHUSIASM" -> Color(0xFF00E676)
            else -> Color.Transparent
        }

    val threadColor: Color
        get() {
            val gemColorHex = availableModes.find { it.id == currentModeId }?.color
            val gemColor = if (gemColorHex != null) try { Color(AndroidColor.parseColor(gemColorHex)) } catch(e: Exception) { null } else null
            
            return gemColor ?: if (sentimentColor != Color.Transparent) sentimentColor else Color(0xFF64B5F6) // Default Blue
        }

    var prioritizedTasks by mutableStateOf(loadInitialTasks())


    /** Session expirée côté serveur : bannière + reconnexion exigée. */
    var needsReauth by mutableStateOf(false)

    fun dismissAuthAlert() {
        AuthHealth.acknowledge()
        needsReauth = false
    }

    init {
        observeLocalThread("main")
        migrateLegacyMainHistory()
        viewModelScope.launch {
            AuthHealth.reauthRequired.collect { required ->
                if (required) {
                    // Jette le jeton mort : les prochains appels referont un
                    // silent sign-in frais au lieu de rejouer le 401 en boucle.
                    withContext(Dispatchers.IO) {
                        AuthManager.invalidateIdentityToken()
                        prefs.edit { remove("axonys_identity_token") }
                    }
                    needsReauth = true
                }
            }
        }
        viewModelScope.launch {
            // Server URL Sync & Update
            val normalizedStoredUrl = normalizeServerUrl(serverUrl)
            if (normalizedStoredUrl != serverUrl) {
                Log.d("MainViewModel", "Normalizing stored Server URL: $normalizedStoredUrl")
                withContext(Dispatchers.IO) {
                    prefs.edit { putString("server_url", normalizedStoredUrl) }
                }
                serverUrl = normalizedStoredUrl
                AxonysApiClient.setBaseUrl(normalizedStoredUrl)
            } else {
                AxonysApiClient.setBaseUrl(serverUrl)
            }

            anticipationEngine.loadModel(application)
            val modelReady = withContext(Dispatchers.IO) { localIntelligence.initModel() }
            withContext(Dispatchers.Main) { isModelInstalled = modelReady }
            if (hasValidatedInternet()) {
                loadThreads()
                refreshModes()
            }
            
            // Auto-check for model installation
            if (!localIntelligence.isModelReady() && !isDownloadingModel) {
                Log.d("MainViewModel", "Intelligence locale manquante au démarrage.")
                // On pourrait déclencher le téléchargement ici si certaines conditions sont réunies
                // (ex: Wi-Fi, accord utilisateur préalable)
            }
        }
        startLocationTracking()
        setupAnticipation()
    }

    /** Coupure hors premier plan avec 60 s de grâce (rotations, allers-retours).
     * Sans effet si l'anticipation en arrière-plan est activée. */
    fun onAppBackgrounded() {
        if (anticipationBackgroundEnabled) return
        backgroundStopJob?.cancel()
        backgroundStopJob = viewModelScope.launch {
            delay(60_000)
            anticipationCollectJob?.cancel()
            locationJob?.cancel()
            anticipationEngine.stop()
            anticipationActive = false
        }
    }

    fun onAppForegrounded() {
        backgroundStopJob?.cancel()
        backgroundStopJob = null
        if (anticipationActive) return
        anticipationEngine = newAnticipationEngine()
        setupAnticipation()
        startLocationTracking()
    }

    private fun setupAnticipation() {
        anticipationEngine.onNotificationsReceived = { notifs ->
            val newMessages = axonysChatMessages + notifs.map { 
                AxonysChatMessage("🔔 **${it.title}**\n${it.message}", false)
            }
            updateMessages(newMessages)
        }

        anticipationCollectJob?.cancel()
        anticipationCollectJob = viewModelScope.launch {
            anticipationEngine.currentFeatures.collect { features ->
                currentFeatures = features
            }
        }

        anticipationEngine.start(
            speedProvider = { currentSpeed },
            locationProvider = { currentLatitude to currentLongitude },
            settingsProvider = {
                AnticipationSettings(
                    userId = getUserId(),
                    homeLat = homeLatitude,
                    homeLng = homeLongitude,
                    workLat = workLatitude,
                    workLng = workLongitude,
                    lastActionSuccess = lastActionSuccess,
                    timeSinceLastAxonys = timeSinceLastAxonys
                )
            }
        )
        anticipationActive = true
    }

    private fun startLocationTracking() {
        locationJob?.cancel()
        locationJob = viewModelScope.launch {
            val context = applicationContext ?: return@launch
            LocationProvider.getInstance(context)
                .locationUpdates()
                .catch { e -> Log.e("MainViewModel", "Location error: ${e.message}") }
                .collect { location ->
                    currentLatitude = location.latitude
                    currentLongitude = location.longitude
                    currentSpeed = (location.speed / 30f).coerceIn(0f, 1f)
                }
        }
    }

    fun refreshModes() {
        if (!hasValidatedInternet()) return
        viewModelScope.launch {
            try {
                if (AuthManager.getFreshIdentityToken(applicationContext) == null) return@launch
                val response = AxonysApiClient.apiService.getModes(getUserId())
                availableModes = response.modes
            } catch (e: Exception) {
                Log.e("MainViewModel", "Erreur modes: ${e.message}")
            }
        }
    }

    fun selectMode(modeId: Int?) {
        currentModeId = modeId
    }

    fun createMode(name: String, instruction: String, icon: String, color: String) {
        if (!hasValidatedInternet()) return
        viewModelScope.launch {
            try {
                if (AuthManager.getFreshIdentityToken(applicationContext) == null) return@launch
                AxonysApiClient.apiService.createMode(getUserId(), ModeRequest(name, instruction, icon, color))
                refreshModes()
            } catch (e: Exception) {
                Log.e("MainViewModel", "Erreur création mode: ${e.message}")
            }
        }
    }

    fun loadThreads() {
        if (!hasValidatedInternet()) return
        val userId = getUserId()
        viewModelScope.launch {
            try {
                val token = AuthManager.getFreshIdentityToken(applicationContext) ?: return@launch
                // Identité vérifiée d'abord (v1), route legacy en repli pour vieux serveurs.
                val response = try {
                    repository.getOwnThreads(token)
                } catch (e: retrofit2.HttpException) {
                    if (e.code() == 404 || e.code() == 501) AxonysApiClient.apiService.getThreads(userId)
                    else throw e
                }
                threads = (response.threads + "briefing").distinct()
                loadThreadMetas()
            } catch (e: Exception) {
                Log.e("MainViewModel", "Erreur threads: ${e.message}")
            }
        }
        // Métas même hors ligne : les titres restent visibles sans réseau.
        if (threadMetas.isEmpty()) loadThreadMetas()
    }

    fun loadThreadHistory(threadId: String) {
        currentThreadId = threadId
        observeLocalThread(threadId)
        
        // Charger d'abord depuis la persistance locale sécurisée du thread spécifique pour éviter le clignotement
        val cachedHistory = prefs.getString("chat_history_${getUserId()}_${threadId}", null)
        if (cachedHistory != null) {
            try {
                val cachedMsgs: List<AxonysChatMessage> = Gson().fromJson(cachedHistory, object : TypeToken<List<AxonysChatMessage>>() {}.type)
                val cached = cachedMsgs.sanitize().let {
                    if (threadId == AgentBriefingThread.THREAD_ID) dedupeBriefingMessages(it) else it
                }
                val updated = threadMessages.toMutableMap()
                updated[threadId] = cached
                threadMessages = updated
            } catch (e: Exception) {
                Log.e("MainViewModel", "Erreur désérialisation cache local thread: ${e.message}")
            }
        }

        // Le thread main contient souvent le message d'accueil local; il ne
        // doit pas empêcher la première synchronisation de l'historique distant.
        // La copie locale s'affiche instantanément ; la sync réseau tourne en
        // tâche de fond (isSyncingHistory) sans bloquer la saisie ni l'écran.
        if (hasValidatedInternet()) {
            isSyncingHistory = true
            viewModelScope.launch {
                try {
                    val token = AuthManager.getFreshIdentityToken(applicationContext) ?: run {
                        Log.w("MainViewModel", "Historique ignoré: jeton d'identité absent")
                        return@launch
                    }
                    // Identité vérifiée d'abord (v1), route legacy en repli pour vieux serveurs.
                    val response = try {
                        repository.getOwnHistory(token, threadId)
                    } catch (e: retrofit2.HttpException) {
                        if (e.code() == 404 || e.code() == 501) AxonysApiClient.apiService.getHistory(
                            threadId,
                            getUserId(),
                            TimeZone.getDefault().id
                        )
                        else throw e
                    }
                    val updated = threadMessages.toMutableMap()
                    val remoteMsgs = response.history.map {
                        AxonysChatMessage(text = it.text, isUser = it.isUser, isError = false,
                            id = it.id?.let { id -> "server-$id" }, serverId = it.id,
                            sentAt = it.timestamp).sanitize()
                    }
                    Log.i("MainViewModel", "Historique API: ${remoteMsgs.size} messages reçus")
                    if (remoteMsgs.isEmpty()) {
                        // Un distant vide n'est pas une preuve de thread vide : on conserve
                        // la copie locale (Room + prefs) au lieu de l'écraser. On n'alerte
                        // que si même le local est vide (vrai thread vide ou souci de compte).
                        Log.w("MainViewModel", "Historique distant vide pour $threadId, copie locale conservée.")
                        val local = threadMessages[threadId].orEmpty()
                        val cleaned = if (threadId == AgentBriefingThread.THREAD_ID) {
                            dedupeBriefingMessages(local)
                        } else local
                        if (cleaned != local) {
                            val localUpdated = threadMessages.toMutableMap()
                            localUpdated[threadId] = cleaned
                            threadMessages = localUpdated
                            // Nettoyage du cache seulement : pas de deleteMissing
                            // ici, une ligne Room plus récente que le cache ne doit
                            // jamais être perdue.
                            persistThread(threadId, cleaned, pruneMissing = false)
                        }
                        val hadLocal = cleaned.isNotEmpty()
                        if (!hadLocal) {
                            withContext(Dispatchers.Main) {
                                agentStatusMessage = "Aucun historique pour ce fil. Vérifie ton compte si ça persiste."
                            }
                        }
                        return@launch
                    }
                    val owner = getUserId()
                    val pendingDeletes = withContext(Dispatchers.IO) {
                        runCatching {
                            pendingMessageDeletionDao.listServerIdsByThread(owner, threadId).toSet()
                        }.getOrDefault(emptySet())
                    }
                    Log.i("MainViewModel", "Historique local: suppressions en attente=${pendingDeletes.size}")
                    val merged = mergeThreadHistories(threadMessages[threadId].orEmpty(), remoteMsgs, pendingDeletes)
                    // Le fil briefing peut contenir des dizaines de copies du
                    // même ancien résumé (historique serveur + clics notif) :
                    // une seule copie par texte, la plus récente.
                    val history = if (threadId == AgentBriefingThread.THREAD_ID) {
                        dedupeBriefingMessages(merged)
                    } else merged
                    Log.i("MainViewModel", "Historique fusionné: ${history.size} messages")
                    updated[threadId] = history
                    threadMessages = updated
                    Log.i("MainViewModel", "Historique publié dans l'état: ${threadMessages[threadId]?.size ?: 0} messages")
                    persistThread(threadId, history)
                } catch (e: Exception) {
                    Log.e("MainViewModel", "Erreur historique: ${e.message}")
                } finally {
                    isSyncingHistory = false
                }
            }
        }
    }

    private fun loadInitialTasks(): List<TaskItem> {
        val cacheKey = "prioritized_tasks_${getUserId()}"
        val savedTasks = prefs.getString(cacheKey, null)
        return if (savedTasks != null) {
            try {
                val tasks: List<TaskItem> = Gson().fromJson(savedTasks, object : TypeToken<List<TaskItem>>() {}.type)
                tasks.sanitize()
            } catch (e: Exception) {
                Log.e("MainViewModel", "Erreur désérialisation tâches: ${e.message}")
                emptyList()
            }
        } else emptyList()
    }

    private fun getUserId(): String = googleAccount?.id 
        ?: prefs.getString("user_id", "user_default") 
        ?: "user_default"

    private fun loadInitialMessages(): List<AxonysChatMessage> {
        val userId = getUserId()
        val chatHistory = prefs.getString("chat_history_${userId}_main", null)
            ?: prefs.getString("chat_history_${userId}", null)
        return if (chatHistory != null) {
            try {
                val msgs: List<AxonysChatMessage> = Gson().fromJson(chatHistory, object : TypeToken<List<AxonysChatMessage>>() {}.type)
                msgs.sanitize()
            } catch (e: Exception) {
                Log.e("MainViewModel", "Erreur désérialisation historique: ${e.message}")
                listOf(AxonysChatMessage("Les systèmes sont opérationnels.", false))
            }
        } else listOf(AxonysChatMessage("Les systèmes sont opérationnels.", false))
    }

    fun sendMessage(prompt: String, imageUri: Uri?, onSpeak: (String) -> Unit = {}) {
        val userId = getUserId()
        val userName = googleAccount?.displayName ?: prefs.getString("user_name", "Utilisateur") ?: "Utilisateur"
        val currentThread = currentThreadId
        
        val userMsg = AxonysChatMessage(text = prompt, isUser = true)
        if (pendingResponsibilityAnswerId != null && imageUri == null &&
            !hasValidatedInternet()
        ) {
            updateThreadMessages(currentThread, axonysChatMessages + userMsg)
            agentStatusMessage = "Connexion requise pour transmettre ta précision au suivi. Réessaie quand tu es en ligne."
            return
        }
        if (imageUri == null && !hasValidatedInternet()) {
            // File d'envoi visible (textes seuls : une image n'est pas
            // persistable hors session) : le message reste affiché « en
            // attente », flush automatique au retour réseau, jamais doublé.
            updateThreadMessages(currentThread, axonysChatMessages + userMsg.copy(pendingSend = true))
            return
        }
        if (isLoading) {
            // Deux générations concurrentes mélangeaient leurs listes de base
            // (closure stale) et perdaient des messages. Le second texte
            // attend son tour dans la file visible ; l'image attend la fin.
            if (imageUri == null) {
                updateThreadMessages(currentThread, axonysChatMessages + userMsg.copy(pendingSend = true))
                agentStatusMessage = "Réponse en cours — ton message partira juste après."
            } else {
                agentStatusMessage = "Réponse en cours — attends sa fin pour envoyer une image."
            }
            return
        }
        val updatedWithUser = axonysChatMessages + userMsg
        updateThreadMessages(currentThread, updatedWithUser)

        viewModelScope.launch {
            val waitingResponsibilityId = pendingResponsibilityAnswerId
            if (waitingResponsibilityId != null && imageUri == null) {
                val token = withContext(Dispatchers.IO) {
                    AuthManager.getFreshIdentityToken(applicationContext)
                }
                if (token == null) {
                    agentStatusMessage = "Reconnecte ton compte pour transmettre ta précision."
                } else {
                    val answerResult = runCatching {
                        withContext(Dispatchers.IO) {
                            repository.answerAgentResponsibility(token, waitingResponsibilityId, prompt)
                                .responsibility
                        }
                    }
                    val latest = answerResult.getOrNull() ?: runCatching {
                        withContext(Dispatchers.IO) {
                            repository.getAgentResponsibilities(token).responsibilities
                                .firstOrNull {
                                    it.id == waitingResponsibilityId &&
                                        it.status in setOf("active", "completed")
                                }
                        }
                    }.getOrNull()
                    if (latest != null) {
                        pendingResponsibilityAnswerId = null
                        agentResponsibilities = agentResponsibilities.map {
                            if (it.id == waitingResponsibilityId) latest else it
                        }
                        agentStatusMessage = if (latest.status == "completed") {
                            "Ce suivi est déjà terminé."
                        } else {
                            "Précision transmise. Le suivi reprend."
                        }
                    } else if (prompt.length > 240) {
                        agentStatusMessage = "Ta précision dépasse 240 caractères. Résume-la puis réponds de nouveau au suivi."
                    } else {
                        agentStatusMessage = "Je n’ai pas pu transmettre la précision. Le suivi reste en attente ; réessaie d’y répondre."
                    }
                }
            }
            // Google exige un nouveau consentement (détecté au refresh
            // précédent) : bannière « reconnecte » immédiate, sans attendre
            // l'échec des outils ni le texte du modèle.
            if (AuthManager.consumeWorkspaceReconsentNeeded(applicationContext)) {
                needsReauth = true
            }
            var imageBase64: String? = null
            if (imageUri != null) {
                withContext(Dispatchers.IO) {
                    try {
                        val maxDimension = 1024
                        val options = BitmapFactory.Options().apply { inJustDecodeBounds = true }
                            applicationContext.contentResolver.openInputStream(imageUri)?.use { inputStream ->
                                BitmapFactory.decodeStream(inputStream, null, options)
                            }
                        var sampleSize = 1
                        if (options.outWidth > maxDimension || options.outHeight > maxDimension) {
                            val halfWidth = options.outWidth / 2
                            val halfHeight = options.outHeight / 2
                            while ((halfWidth / sampleSize) >= maxDimension || (halfHeight / sampleSize) >= maxDimension) {
                                sampleSize *= 2
                            }
                        }
                        val decodeOptions = BitmapFactory.Options().apply {
                            inSampleSize = sampleSize
                        }
                        applicationContext.contentResolver.openInputStream(imageUri)?.use { sampledStream ->
                            val decoded = BitmapFactory.decodeStream(sampledStream, null, decodeOptions)
                            if (decoded != null) {
                                val width = decoded.width
                                val height = decoded.height
                                val scaled = if (width > maxDimension || height > maxDimension) {
                                    val ratio = width.toFloat() / height.toFloat()
                                    val (targetW, targetH) = if (width > height) {
                                        maxDimension to (maxDimension / ratio).toInt()
                                    } else {
                                        (maxDimension * ratio).toInt() to maxDimension
                                    }
                                    Bitmap.createScaledBitmap(decoded, targetW, targetH, true)
                                } else {
                                    decoded
                                }
                                val baos = ByteArrayOutputStream()
                                scaled.compress(Bitmap.CompressFormat.JPEG, 80, baos)
                                imageBase64 = Base64.encodeToString(baos.toByteArray(), Base64.NO_WRAP)
                                if (scaled != decoded) scaled.recycle()
                                decoded.recycle()
                            }
                        }
                    } catch (e: CancellationException) {
                        throw e
                    } catch (e: Throwable) {
                        Log.e("MainViewModel", "Error encoding image: ${e.message}")
                    }
                }
            }

            isLoading = true
            isModelLaunching = true
            isOptimizing = false
            
            val optimizationJob = launch {
                delay(5000)
                if (isLoading) isOptimizing = true
            }

            val freshGoogleToken = withContext(Dispatchers.IO) {
                AuthManager.getFreshToken(applicationContext, googleAccount)
            }

            val request = ChatRequest(
                prompt = prompt,
                google_token = freshGoogleToken,
                user_id = userId,
                user_name = userName,
                thread_id = currentThread,
                mode = availableModes.find { it.id == currentModeId }?.name,
                image_base64 = imageBase64
            )

            var fullText = ""
            // Dernière publication de l'état Compose pendant le flux : les
            // tokens sont accumulés à chaque chunk, l'affichage suit à ~20 Hz.
            var lastStreamUiAt = 0L
            val axonysMsgId = UUID.randomUUID().toString()
            val initialAxonysMsg = AxonysChatMessage(id = axonysMsgId, text = "", isUser = false, isThinking = true)
            
            // Bulle d'attente mémoire seule : la persister en Room ferait
            // clignoter le fil au retour de l'observateur local.
            updateThreadMessages(currentThread, updatedWithUser + initialAxonysMsg, saveToDb = false)

            // Récupération de la décision MLP pour le routage
            val currentFeaturesVector = currentFeatures
            val mlpDecision = sharedMlp.predict(currentFeaturesVector).isComplex

            val localConversationContext = LocalConversationContext.format(updatedWithUser.dropLast(1))
            chatRouter.routeMessage(request, mlpDecision, localConversationContext)
                .onCompletion { cause ->
                    // Annulation du collect (navigation, nouveau message) : les
                    // indicateurs retombent, jamais de spinner/outil bloqué.
                    if (cause is CancellationException) {
                        isLoading = false
                        isModelLaunching = false
                        isOptimizing = false
                        isToolRunning = false
                        runningToolName = null
                    }
                }
                .catch { e ->
                    Log.e("MainViewModel", "Stream crash: ${e.message}")
                    isLoading = false
                    isModelLaunching = false
                    isOptimizing = false
                    isToolRunning = false
                    runningToolName = null
                    optimizationJob.cancel()
                    val errorMsg = AxonysChatMessage(text = "Erreur fatale de connexion.", isUser = false, isError = true)
                    updateThreadMessages(currentThread, axonysChatMessages.filter { it.id != axonysMsgId } + errorMsg)
                }
                .collect { chunk ->
                    isModelLaunching = false
                    optimizationJob.cancel()
                    isOptimizing = false

                    if (chunk.error != null) {
                        isLoading = false
                        isToolRunning = false
                        runningToolName = null
                        val errorMsg = AxonysChatMessage(text = "Erreur: ${chunk.error}", isUser = false, isError = true)
                        // Hors ligne : le message repasse en file d'envoi au
                        // lieu de mourir en erreur (textes seuls, jamais d'image
                        // ici sans réseau : non persistable hors session).
                        val base = if (imageUri == null && !hasValidatedInternet()) {
                            axonysChatMessages.map {
                                if (it.id == userMsg.id) it.copy(pendingSend = true) else it
                            }
                        } else {
                            axonysChatMessages
                        }
                        updateThreadMessages(currentThread, base.filter { it.id != axonysMsgId } + errorMsg)
                        return@collect
                    }

                    // Accumule le token immédiatement (Gson est alloué par chunk, mais
                    // string.append est bon marché ; le vrai coût est la recomposition).
                    if (!chunk.chunk.isNullOrEmpty()) {
                        fullText += chunk.chunk
                        // Affichage progressif : le texte arrive réellement du
                        // serveur (SSE natif), mais n'était publié qu'au `done`.
                        // On met à jour la bulle en cours à cadence bornée.
                        val now = SystemClock.elapsedRealtime()
                        if (now - lastStreamUiAt >= STREAM_UI_THROTTLE_MS) {
                            lastStreamUiAt = now
                            val liveThread = threadMessages[currentThread] ?: emptyList()
                            if (liveThread.any { it.id == axonysMsgId }) {
                                updateThreadMessages(
                                    currentThread,
                                    liveThread.map {
                                        if (it.id == axonysMsgId) it.copy(text = fullText) else it
                                    },
                                    saveToDb = false
                                )
                            }
                        }
                    }

                    if (chunk.tool_use != null) {
                        isToolRunning = true
                        runningToolName = chunk.tool_use
                    }

                    if (chunk.done) {
                        isLoading = false
                        isToolRunning = false
                        runningToolName = null

                        val unhandledResult = AxonysLocalToolCallParser.parse(fullText)
                        if (unhandledResult?.toolCall != null) {
                            val toolCall = unhandledResult.toolCall
                            val toolExecResult = withContext(Dispatchers.IO) {
                                localIntelligence.executeToolDirectly(
                                    toolCall.name,
                                    toolCall.arguments,
                                    userId,
                                    googleToken = prefs.getString("google_id_token", null)
                                )
                            }
                            val cleanPreamble = unhandledResult.preamble.trim()
                            val cleanPostamble = unhandledResult.postamble.trim()
                            fullText = buildString {
                                if (cleanPreamble.isNotBlank()) append(cleanPreamble).append("\n\n")
                                append("• Résultat (").append(toolCall.name).append(") : ").append(toolExecResult)
                                if (cleanPostamble.isNotBlank()) append("\n\n").append(cleanPostamble)
                            }
                        }

                        val responseText = fullText.ifBlank {
                            "Je n’ai reçu aucune réponse exploitable. Vérifie la disponibilité des modèles et réessaie."
                        }
                        val persistedUserMsg = userMsg.copy(serverId = chunk.user_message_id ?: userMsg.serverId)
                        val finalAxonysMsg = initialAxonysMsg.copy(
                            text = responseText,
                            isThinking = false, 
                            imageResult = chunk.image_result, 
                            isNew = true,
                            serverId = chunk.message_id ?: initialAxonysMsg.serverId
                        )
                        // Fusion par id avec la liste vivante : les messages
                        // arrivés entre-temps (sync réseau) sont conservés,
                        // la bulle d'attente est remplacée, jamais dupliquée.
                        val live = threadMessages[currentThread] ?: updatedWithUser
                        val merged = live.filter { it.id != userMsg.id && it.id != axonysMsgId }.toMutableList()
                        // L'utilisateur peut avoir supprimé son message
                        // pendant la génération : ne pas le ressusciter.
                        if (live.any { it.id == userMsg.id }) merged.add(persistedUserMsg)
                        merged.add(finalAxonysMsg)
                        updateThreadMessages(currentThread, merged)
                        if (isAutoReadEnabled && responseText.isNotBlank()) onSpeak(responseText)
                        // File d'envoi : enchaîne le message en attente suivant
                        // (garde en ligne + pas déjà en vol : pas de doublon).
                        flushPendingMessages()
                    }
                }
        }
    }

    /** File d'envoi visible : envoie le plus ancien texte en attente du fil
     *  courant, puis enchaîne via la fin du pipeline. La copie en attente est
     *  retirée par id AVANT le renvoi : jamais de doublon, même si le réseau
     *  retombe entre les deux. Tap sur un message en attente = même appel. */
    fun flushPendingMessages() {
        // Toujours sur Main (NetworkCallback arrive d'un thread binder) :
        // états Compose touchés uniquement ici.
        viewModelScope.launch {
            if (!hasValidatedInternet() || isLoading) return@launch
            val threadId = currentThreadId
            val pending = (threadMessages[threadId] ?: emptyList())
                .firstOrNull { it.isUser && it.pendingSend } ?: return@launch
            val text = (pending.text as String?) ?: ""
            removeMessageById(threadId, pending.id)
            if (text.isNotBlank()) sendMessage(text, null)
            else flushPendingMessages()
        }
    }

    private fun removeMessageById(threadId: String, id: String?) {
        if (id == null) return
        updateThreadMessages(
            threadId,
            (threadMessages[threadId] ?: emptyList()).filter { it.id != id },
            saveToDb = false
        )
        val userId = getUserId()
        viewModelScope.launch(Dispatchers.IO) { runCatching { messageDao.deleteById(userId, threadId, id) } }
    }

    fun markMessageAsRead(message: AxonysChatMessage) {
        val currentThread = currentThreadId
        val updated = axonysChatMessages.map { 
            if (it.id == message.id) it.copy(isNew = false) else it
        }
        updateThreadMessages(currentThread, updated)
    }

    private fun updateThreadMessages(threadId: String, messages: List<AxonysChatMessage>, saveToDb: Boolean = true) {
        val updated = threadMessages.toMutableMap()
        updated[threadId] = messages
        threadMessages = updated
        if (saveToDb) {
            val userId = getUserId()
            val snapshot = messages.toList()
            viewModelScope.launch(Dispatchers.IO) {
                // Upsert qui conserve le timestamp d'insertion (fini le
                // REPLACE qui ré-horodatat tout et brassait l'ordre Room),
                // + miroir prefs pour survivre au redémarrage (le cache
                // n'était réécrit qu'au sync réseau).
                snapshot.forEach { message ->
                    val entity = message.toEntity(userId, threadId)
                    runCatching {
                        messageDao.upsertKeepTimestamp(
                            entity.localId, entity.serverId, entity.threadId, entity.userId,
                            entity.text, entity.isUser, entity.isError, entity.imageResult,
                            entity.sentAt, entity.pendingSend, entity.timestamp
                        )
                    }
                }
                runCatching {
                    prefs.edit { putString("chat_history_${userId}_${threadId}", Gson().toJson(snapshot)) }
                }
            }
        }
    }

    /** Persiste un fil fusionné dans Room puis dans le cache chiffré. */
    private suspend fun persistThread(
        threadId: String,
        messages: List<AxonysChatMessage>,
        pruneMissing: Boolean = true
    ) {
        val owner = getUserId()
        withContext(Dispatchers.IO) {
            // Upsert + retrait des disparus (pas de clear + insert :
            // le clear ré-horodatat tout le fil et brassait l'ordre).
            messages.forEach { message ->
                val entity = message.toEntity(owner, threadId)
                runCatching {
                    messageDao.upsertKeepTimestamp(
                        entity.localId, entity.serverId, entity.threadId, entity.userId,
                        entity.text, entity.isUser, entity.isError, entity.imageResult,
                        entity.sentAt, entity.pendingSend, entity.timestamp
                    )
                }
            }
            if (pruneMissing && messages.isNotEmpty()) {
                runCatching {
                    messageDao.deleteMissing(owner, threadId, messages.map { it.id ?: "" })
                }
            }
            runCatching {
                prefs.edit { putString("chat_history_${owner}_$threadId", Gson().toJson(messages)) }
            }
        }
    }

    private fun observeLocalThread(threadId: String) {
        messageObserver?.cancel()
        val userId = getUserId()
        messageObserver = viewModelScope.launch {
            messageDao.observeMessages(userId, threadId).collect { entities ->
                if (entities.isNotEmpty()) {
                    // Pendant une génération en cours, la version mémoire
                    // (bulle progressive, saveToDb=false) fait foi : écraser
                    // ici ferait clignoter/disparaître la réponse.
                    if (threadId == currentThreadId && isLoading) return@collect
                    val updated = threadMessages.toMutableMap()
                    val messages = entities.map { it.toMessage() }
                    updated[threadId] = if (threadId == AgentBriefingThread.THREAD_ID) {
                        dedupeBriefingMessages(messages)
                    } else messages
                    threadMessages = updated
                }
            }
        }
    }

    /**
     * Alimente la carte « Bonjour » dès le démarrage : charge le cache local
     * puis observe Room, sans changer l'onglet courant. Les briefings cloud
     * sont désormais copiés dans Room par les workers ; sans cet observateur,
     * la carte restait figée sur ce qui avait été chargé lors d'une visite
     * précédente de l'onglet Briefing.
     */
    fun primeBriefingThread() {
        val cached = loadCachedThread(AgentBriefingThread.THREAD_ID)
        if (cached.isNotEmpty()) {
            val updated = threadMessages.toMutableMap()
            updated[AgentBriefingThread.THREAD_ID] = dedupeBriefingMessages(cached)
            threadMessages = updated
        }
        val userId = getUserId()
        if (briefingObserver?.isActive == true && briefingObserverOwner == userId) return
        briefingObserver?.cancel()
        briefingObserverOwner = userId
        briefingObserver = viewModelScope.launch {
            messageDao.observeMessages(userId, AgentBriefingThread.THREAD_ID).collect { entities ->
                if (entities.isEmpty()) return@collect
                val updated = threadMessages.toMutableMap()
                updated[AgentBriefingThread.THREAD_ID] =
                    dedupeBriefingMessages(entities.map { it.toMessage() })
                threadMessages = updated
            }
        }
        // Purge les dizaines de copies déjà stockées (Room + cache chiffré),
        // même si l'utilisateur n'ouvre jamais l'onglet Briefing.
        viewModelScope.launch(Dispatchers.IO) {
            AgentBriefingThread.cleanup(applicationContext, userId)
        }
    }

    private fun migrateLegacyMainHistory() {
        viewModelScope.launch(Dispatchers.IO) {
            val userId = getUserId()
            if (messageDao.count(userId, "main") > 0) return@launch
            val cached = prefs.getString("chat_history_${userId}_main", null) ?: return@launch
            try {
                val messages: List<AxonysChatMessage> = Gson().fromJson(
                    cached, object : TypeToken<List<AxonysChatMessage>>() {}.type
                )
                messages.sanitize().forEach { messageDao.insert(it.toEntity(userId, "main")) }
            } catch (e: Exception) {
                Log.e("MainViewModel", "Erreur migration historique local: ${e.message}")
            }
        }
    }

    private fun AxonysChatMessage.toEntity(userId: String, threadId: String) = MessageEntity(
        localId = id ?: UUID.randomUUID().toString(), serverId = serverId, threadId = threadId,
        userId = userId, text = (text as String?) ?: "", isUser = isUser, isError = isError, imageResult = imageResult,
        sentAt = sentAt, pendingSend = pendingSend
    )

    private fun MessageEntity.toMessage() = AxonysChatMessage(
        text = text, isUser = isUser, isError = isError, imageResult = imageResult,
        id = localId, serverId = serverId, sentAt = sentAt, localCreatedAt = timestamp,
        pendingSend = pendingSend
    ).sanitize()

    fun deleteMessage(message: AxonysChatMessage) {
        val currentThread = currentThreadId
        val userId = getUserId()
        // Identifiant stable (pas `equals` complet : un serverId/sentAt
        // attribué entre-temps faisait rater la suppression).
        val targetId = message.id
        val updated = if (targetId == null) axonysChatMessages.filter { it != message }
            else axonysChatMessages.filter { it.id != targetId }
        updateThreadMessages(currentThread, updated)
        // Purge locale scopée + miroir prefs : sans ça, Room et le cache
        // ressuscitaient le message au prochain observe/sync/redémarrage.
        if (targetId != null) {
            viewModelScope.launch(Dispatchers.IO) {
                runCatching { messageDao.deleteById(userId, currentThread, targetId) }
            }
        }
        val serverId = message.serverId
        if (serverId != null) {
            viewModelScope.launch(Dispatchers.IO) {
                runCatching {
                    pendingMessageDeletionDao.insert(
                        PendingMessageDeletionEntity(serverId = serverId, userId = userId, threadId = currentThread)
                    )
                }
            }
        }
        deletedMessageForUndo = DeletedMessageUndo(message, currentThread)
        viewModelScope.launch {
            try {
                // Message purement local (jamais synchronisé) : rien à
                // demander au serveur (l'ancien appel envoyait message_id=null
                // → 400 silencieux). L'Undo local suffit.
                if (serverId != null && hasValidatedInternet()) {
                    runCatching {
                        repository.deleteChatMessage(userId, mapOf(
                            "thread_id" to currentThread,
                            "message_id" to serverId.toString()
                        ))
                    }.onSuccess {
                        withContext(Dispatchers.IO) {
                            runCatching { pendingMessageDeletionDao.delete(userId, serverId) }
                        }
                    }
                }
                triggerUndoAction("Message supprimé") {
                    restoreDeletedMessage()
                }
            } catch (e: Exception) {
                Log.e("MainViewModel", "Error deleting message: ${e.message}")
            }
        }
    }

    /** Restaure le dernier message supprimé, sans fenêtre d'expiration. */
    fun restoreDeletedMessage() {
        val pending = deletedMessageForUndo ?: return
        val message = pending.message
        val thread = pending.threadId
        deletedMessageForUndo = null
        lastUndoableAction = null
        val serverId = message.serverId
        val userId = getUserId()
        viewModelScope.launch(Dispatchers.IO) {
            try {
                if (serverId != null) {
                    runCatching { pendingMessageDeletionDao.delete(userId, serverId) }
                    repository.restoreMessage(userId, mapOf(
                        "message_id" to serverId.toString(), "thread_id" to thread
                    ))
                }
                val existing: List<AxonysChatMessage> = threadMessages[thread] ?: emptyList()
                // Tri par instant réel (pas string) + index en tiebreak :
                // fini les restaurés qui atterrissent au milieu du fil.
                val max = java.time.Instant.MAX
                val restored = (existing + message)
                    .distinctBy { (it as AxonysChatMessage).serverId?.let { id -> "server-$id" } ?: (it as AxonysChatMessage).id }
                    .mapIndexed { index, msg -> Triple(msg, chatMessageInstant(msg) ?: max, index) }
                    .sortedWith(compareBy({ it.second }, { it.third }))
                    .map { it.first }
                updateThreadMessages(thread, restored)
                syncTasks()
            } catch (e: Exception) {
                Log.e("MainViewModel", "Error restoring message: ${e.message}")
            }
        }
    }

    /** Rejoue les suppressions de messages en attente (mode hors-ligne ou échec réseau transitoire). */
    fun flushPendingDeletions() {
        viewModelScope.launch(Dispatchers.IO) {
            if (!hasValidatedInternet()) return@launch
            val userId = getUserId()
            val pendingList = runCatching { pendingMessageDeletionDao.listByUser(userId) }.getOrDefault(emptyList())
            if (pendingList.isEmpty()) return@launch
            for (pending in pendingList) {
                try {
                    repository.deleteChatMessage(userId, mapOf(
                        "thread_id" to pending.threadId,
                        "message_id" to pending.serverId.toString()
                    ))
                    pendingMessageDeletionDao.delete(userId, pending.serverId)
                } catch (e: Exception) {
                    Log.w("MainViewModel", "Rejouer suppression message ${pending.serverId} échoué: ${e.message}")
                }
            }
        }
    }

    // Fil unique : gestion manuelle des canaux supprimée (création,
    // renommage, suppression, restauration, titres IA). loadThreadHistory
    // ne sert plus qu'aux ouvertures programmatiques (briefing, notification).

    fun updateThemeMode(mode: ThemeMode) {
        themeMode = mode
        viewModelScope.launch(Dispatchers.IO) {
            prefs.edit { putString("theme_mode", mode.name) }
        }
    }

    fun updateBriefingEnabled(enabled: Boolean) {
        isBriefingEnabled = enabled
        prefs.edit { putBoolean("briefing_enabled", enabled) }
        queueAgentSettings(AgentSettingsIntent(scenarioChanges = mapOf("morning_briefing" to enabled),
            briefingTime = String.format(Locale.US, "%02d:%02d:00", briefingHour, briefingMinute)))
    }

    fun updateBriefingTime(hour: Int, minute: Int) {
        briefingHour = hour
        briefingMinute = minute
        prefs.edit { putInt("briefing_hour", hour); putInt("briefing_minute", minute) }
        queueAgentSettings(AgentSettingsIntent(briefingTime = String.format(Locale.US, "%02d:%02d:00", hour, minute)))
    }

    fun syncCloudAgentSettings() {
        viewModelScope.launch(Dispatchers.IO) {
            val owner = AgentSettingsOutbox.owner(applicationContext) ?: return@launch
            val identityToken = AuthManager.getFreshIdentityToken(applicationContext) ?: return@launch
            try {
                cloudSettingsMutex.withLock {
                    if (!AgentSettingsOutbox.flush(applicationContext, owner, identityToken)) return@withLock
                    val remote = repository.getAgentSettings(identityToken).settings
                    val usage = runCatching { repository.getAccountUsage(identityToken).usage }.getOrNull()
                    val readiness = runCatching { repository.getAgentReadiness(identityToken) }.getOrNull()
                    if (AgentSettingsOutbox.owner(applicationContext) != owner) return@withLock
                    val pending = prefs.contains(AgentSettingsOutbox.key(owner))
                    withContext(Dispatchers.Main) {
                        agentReadiness = readiness
                        accountUsage = usage
                        agentPushEnabled = prefs.getBoolean("agent_push_enabled_$owner", true)
                        agentSettingsPending = pending
                        if (!pending) {
                            agentSettingsLoaded = true
                            cloudAgentEnabled = remote.enabled
                            taskRemindersEnabled = "task_due" in remote.scenarios
                            calendarPreparationEnabled = "calendar_prep" in remote.scenarios
                            isBriefingEnabled = "morning_briefing" in remote.scenarios
                            agentDailyLimit = remote.daily_notification_limit
                            agentDiscreteMode = remote.discrete_mode
                            agentAutonomousMode = remote.autonomy_level == "bounded"
                            agentNotifPersonalized = remote.notif_style == "personnalise"
                            agentQuietStart = remote.quiet_hours_start
                            agentQuietEnd = remote.quiet_hours_end
                            val timeParts = remote.briefing_time.split(":")
                            briefingHour = timeParts.getOrNull(0)?.toIntOrNull() ?: 8
                            briefingMinute = timeParts.getOrNull(1)?.toIntOrNull() ?: 0
                            agentStatusMessage = null
                        }
                    }
                    if (!pending) prefs.edit { putBoolean("agent_paused_$owner", !remote.enabled) }
                }
            } catch (error: Exception) {
                Log.w("MainViewModel", "Cloud agent settings sync failed: ${error.javaClass.simpleName}")
                withContext(Dispatchers.Main) {
                    agentSettingsPending = prefs.contains(AgentSettingsOutbox.key(owner))
                    agentStatusMessage = if (agentSettingsPending) "Réglages enregistrés sur cet appareil. Application au cloud dès reconnexion."
                        else "État cloud indisponible : aucune connexion supposée."
                }
            }
        }
    }

    fun refreshWorkspaceStatus() {
        viewModelScope.launch(Dispatchers.IO) {
            val identityToken = AuthManager.getFreshIdentityToken(applicationContext) ?: return@launch
            try {
                val status = repository.getGoogleOAuthStatus(identityToken)
                withContext(Dispatchers.Main) {
                    isWorkspaceCloudConnected = status.connected
                    isWorkspaceDriveGranted = status.sources?.get("drive")?.granted == true
                }
            } catch (error: Exception) {
                Log.w("MainViewModel", "Workspace status unavailable: ${error.javaClass.simpleName}")
            }
        }
    }

    // T4 : révocation ciblée Drive (oubli curseur + faits), connexion intacte.
    fun purgeWorkspaceDrive() {
        viewModelScope.launch(Dispatchers.IO) {
            val identityToken = AuthManager.getFreshIdentityToken(applicationContext) ?: return@launch
            try {
                repository.purgeDriveData(identityToken)
                val status = repository.getGoogleOAuthStatus(identityToken)
                withContext(Dispatchers.Main) {
                    isWorkspaceDriveGranted = status.sources?.get("drive")?.granted == true
                    agentStatusMessage = "Données Drive oubliées. Gmail et Agenda restent connectés."
                }
            } catch (error: Exception) {
                withContext(Dispatchers.Main) {
                    agentStatusMessage = "Impossible d’oublier les données Drive."
                }
                Log.w("MainViewModel", "Drive purge failed: ${error.javaClass.simpleName}")
            }
        }
    }

    fun disconnectWorkspaceCloud() {
        viewModelScope.launch(Dispatchers.IO) {
            val identityToken = AuthManager.getFreshIdentityToken(applicationContext) ?: return@launch
            try {
                repository.disconnectGoogleOAuth(identityToken)
                isWorkspaceCloudConnected = false
            } catch (error: Exception) {
                Log.w("MainViewModel", "Workspace revocation failed: ${error.javaClass.simpleName}")
            }
        }
    }

    fun updateAutoReadEnabled(enabled: Boolean) {
        isAutoReadEnabled = enabled
        viewModelScope.launch(Dispatchers.IO) {
            prefs.edit { putBoolean("auto_read_enabled", enabled) }
        }
    }

    fun updateIslandEnabled(enabled: Boolean) {
        isIslandEnabled = enabled
        viewModelScope.launch(Dispatchers.IO) {
            prefs.edit { putBoolean("island_enabled", enabled) }
        }
    }

    fun downloadModel() {
        val context = applicationContext ?: return
        if (isDownloadingModel) return
        val model = localIntelligence.recommendedModel()
        if (model == null) {
            modelDownloadError = "La mémoire disponible est insuffisante pour les modèles locaux pris en charge."
            return
        }
        if (!localIntelligence.hasEnoughSpaceFor(model)) {
            modelDownloadError = "Espace insuffisant pour télécharger et installer ${model.displayName}."
            return
        }

        val fileName = model.fileName
        val tempFile = File(context.getExternalFilesDir(null), "$fileName.download")
        val stagingFile = File(context.filesDir, "$fileName.installing")
        val backupFile = File(context.filesDir, "$fileName.previous")
        val internalFile = localIntelligence.modelFileFor(model)
        
        try {
            if (tempFile.exists()) tempFile.delete()
            if (stagingFile.exists()) stagingFile.delete()
            if (backupFile.exists()) backupFile.delete()
        } catch (e: Exception) {
            Log.e("MainViewModel", "Erreur lors du nettoyage du fichier temporaire : ${e.message}")
        }

        isDownloadingModel = true
        modelDownloadProgress = 0f
        modelDownloadError = null

        val modelUrl = Uri.parse("${normalizeServerUrl(serverUrl).trimEnd('/')}/model/download")
            .buildUpon()
            .appendQueryParameter("model", model.id)
            .build()
        
        val request = DownloadManager.Request(modelUrl)
            .setTitle("${model.displayName} pour Axonys")
            .setDescription("Téléchargement du modèle LiteRT-LM...")
            .setNotificationVisibility(DownloadManager.Request.VISIBILITY_VISIBLE_NOTIFY_COMPLETED)
            .setDestinationInExternalFilesDir(context, null, tempFile.name)
            .setAllowedOverMetered(true)
            .addRequestHeader("X-Model-Download-Key", BuildConfig.MODEL_DOWNLOAD_KEY)

        val downloadManager = context.getSystemService(Context.DOWNLOAD_SERVICE) as DownloadManager
        val downloadId = downloadManager.enqueue(request)

        viewModelScope.launch(Dispatchers.IO) {
            var downloading = true
            while (downloading) {
                val query = DownloadManager.Query().setFilterById(downloadId)
                var found = false
                val cursor = downloadManager.query(query)
                cursor?.use { c ->
                    if (c.moveToFirst()) {
                        found = true
                        val bytesCol = c.getColumnIndex(DownloadManager.COLUMN_BYTES_DOWNLOADED_SO_FAR)
                        val totalCol = c.getColumnIndex(DownloadManager.COLUMN_TOTAL_SIZE_BYTES)
                        val statusCol = c.getColumnIndex(DownloadManager.COLUMN_STATUS)

                        if (bytesCol != -1 && totalCol != -1) {
                            val downloaded = c.getLong(bytesCol)
                            val total = c.getLong(totalCol)
                            if (total > 0) {
                                withContext(Dispatchers.Main) {
                                    modelDownloadProgress = downloaded.toFloat() / total.toFloat()
                                }
                            }
                        }

                        if (statusCol != -1) {
                            val status = c.getInt(statusCol)
                            if (status == DownloadManager.STATUS_SUCCESSFUL) {
                                downloading = false
                                
                                // Vérification d'intégrité avant installation.
                                if (tempFile.exists() && tempFile.length() in (100L * 1024L * 1024L)..3_000_000_000L) {
                                    var previousModelMoved = false
                                    try {
                                        tempFile.copyTo(stagingFile, overwrite = true)
                                        check(stagingFile.length() == tempFile.length()) { "Copie du modèle incomplète" }
                                        if (internalFile.exists()) {
                                            java.nio.file.Files.move(
                                                internalFile.toPath(), backupFile.toPath(),
                                                java.nio.file.StandardCopyOption.REPLACE_EXISTING
                                            )
                                            previousModelMoved = true
                                        }
                                        java.nio.file.Files.move(
                                            stagingFile.toPath(), internalFile.toPath(),
                                            java.nio.file.StandardCopyOption.REPLACE_EXISTING,
                                            java.nio.file.StandardCopyOption.ATOMIC_MOVE
                                        )
                                        val initialized = localIntelligence.initModel(model)
                                        if (!initialized) throw IllegalStateException("LiteRT-LM n'a pas pu charger ${model.displayName}")
                                        if (backupFile.exists()) backupFile.delete()
                                        File(context.filesDir, "axonys_llm_qat.task").delete()
                                        File(context.filesDir, "gemma_2b.bin").delete()
                                        Log.d("MainViewModel", "Installation de ${model.displayName} réussie")
                                        withContext(Dispatchers.Main) {
                                            isDownloadingModel = false
                                            isModelInstalled = true
                                            modelDownloadError = null
                                        }
                                    } catch (e: Exception) {
                                        Log.e("MainViewModel", "Installation du modèle impossible : ${e.message}")
                                        if (previousModelMoved && backupFile.exists()) {
                                            if (internalFile.exists()) internalFile.delete()
                                            java.nio.file.Files.move(
                                                backupFile.toPath(), internalFile.toPath(),
                                                java.nio.file.StandardCopyOption.REPLACE_EXISTING
                                            )
                                        } else if (internalFile.exists()) {
                                            internalFile.delete()
                                        }
                                        val restored = localIntelligence.initModel()
                                        withContext(Dispatchers.Main) {
                                            isDownloadingModel = false
                                            isModelInstalled = restored
                                            modelDownloadError = "Le fichier téléchargé n'est pas un modèle LiteRT-LM valide."
                                        }
                                    } finally {
                                        tempFile.delete()
                                        stagingFile.delete()
                                    }
                                } else {
                                    Log.e("MainViewModel", "Fichier téléchargé invalide ou trop petit (${tempFile.length() / 1024 / 1024} Mo)")
                                    if (tempFile.exists()) tempFile.delete()
                                    withContext(Dispatchers.Main) {
                                        isDownloadingModel = false
                                        modelDownloadError = "Taille de modèle invalide; téléchargement limité à 3 Go."
                                    }
                                }
                            } else if (status == DownloadManager.STATUS_FAILED) {
                                val reasonCol = c.getColumnIndex(DownloadManager.COLUMN_REASON)
                                val reason = if (reasonCol != -1) c.getInt(reasonCol) else -1
                                if (reason != -1) {
                                    Log.e("MainViewModel", "Le téléchargement a échoué (Code : $reason)")
                                }
                                downloading = false
                                if (tempFile.exists()) tempFile.delete()
                                withContext(Dispatchers.Main) {
                                    isDownloadingModel = false
                                    modelDownloadError = "Le téléchargement du modèle a échoué (code $reason)."
                                }
                            }
                        }
                    }
                }
                if (!found) {
                    Log.e("MainViewModel", "Téléchargement introuvable ou interrompu.")
                    downloading = false
                    withContext(Dispatchers.Main) {
                        isDownloadingModel = false
                        modelDownloadError = "Le téléchargement a été interrompu."
                    }
                }
                delay(1000)
            }
        }
    }

    fun updateMessages(newMessages: List<AxonysChatMessage>) {
        updateThreadMessages(currentThreadId, newMessages)
    }

    /**
     * Ajoute une notification au fil une seule fois. L'identifiant doit être
     * stable (`briefing-<notification_id>`, `notif-<notification_id>`) : un
     * clic, une rotation ou une recréation d'activité ne crée pas de doublon.
     * Retourne true si un nouveau message a été ajouté.
     */
    fun appendNotificationMessage(threadId: String, messageId: String?, text: String): Boolean {
        val normalized = text.trim()
        if (normalized.isEmpty()) return false
        val base = (threadMessages[threadId] ?: loadCachedThread(threadId)).let {
            if (threadId == AgentBriefingThread.THREAD_ID) dedupeBriefingMessages(it) else it
        }
        val id = messageId?.takeIf { it.isNotBlank() } ?: UUID.randomUUID().toString()
        if (base.any { it.id == id }) {
            if (threadMessages[threadId] != base) {
                val updated = threadMessages.toMutableMap()
                updated[threadId] = base
                threadMessages = updated
            }
            return false
        }
        val message = AxonysChatMessage(text = normalized, isUser = false, id = id).sanitize()
        val next = base + message
        updateThreadMessages(
            threadId,
            if (threadId == AgentBriefingThread.THREAD_ID) dedupeBriefingMessages(next) else next
        )
        return true
    }

    private fun loadCachedThread(threadId: String): List<AxonysChatMessage> {
        val raw = prefs.getString("chat_history_${getUserId()}_$threadId", null) ?: return emptyList()
        return try {
            val messages: List<AxonysChatMessage> =
                Gson().fromJson(raw, object : TypeToken<List<AxonysChatMessage>>() {}.type)
            messages.sanitize()
        } catch (e: Exception) {
            Log.e("MainViewModel", "Erreur désérialisation cache local thread: ${e.message}")
            emptyList()
        }
    }

    fun syncTasks() {
        if (!hasValidatedInternet()) return
        val userId = getUserId()
        viewModelScope.launch(Dispatchers.IO) {
            taskSyncMutex.withLock {
                try {
                    if (AuthManager.getFreshIdentityToken(applicationContext) == null) return@withLock
                    val response = repository.getTasks(userId)
                    withContext(Dispatchers.Main) {
                        prioritizedTasks = response.tasks
                        prefs.edit { putString("prioritized_tasks_${userId}", Gson().toJson(response.tasks)) }
                    }
                } catch (e: Exception) {
                    Log.e("MainViewModel", "Erreur sync tâches: ${e.message}")
                }
            }
        }
    }

    fun updateTasksLocally(tasks: List<TaskItem>) {
        prioritizedTasks = tasks
        val userId = getUserId()
        viewModelScope.launch(Dispatchers.IO) {
            prefs.edit { putString("prioritized_tasks_${userId}", Gson().toJson(tasks)) }
        }
    }

    fun addTask(task: TaskItem) {
        if (!hasValidatedInternet()) return
        val userId = getUserId()
        viewModelScope.launch(Dispatchers.IO) {
            try {
                val score = iaPrioriseur.forward(task.urgency.toDouble(), task.importance.toDouble(), task.duration.toDouble(), task.envy.toDouble(), task.energy.toDouble())
                val taskRequest = TaskRequest(
                    task.name ?: "Sans titre", task.urgency, task.importance, task.duration, task.envy, task.energy,
                    score * 100.0, task.status ?: "pending", task.due_at,
                    TaskReminderLabels.sanitize(task.reminder_minutes_before),
                    TaskReminderLabels.sanitizeRepeat(task.repeat_rule),
                    task.repeat_until
                )
                repository.addTask(userId, taskRequest)
                syncTasks()
            } catch (e: Exception) {
                Log.e("MainViewModel", "Erreur ajout tâche: ${e.message}")
            }
        }
    }

    fun deleteTask(task: TaskItem) {
        if (task.id == null) {
            updateTasksLocally(prioritizedTasks.filterNot { it.localId == task.localId })
            return
        }
        if (!hasValidatedInternet()) {
            android.widget.Toast.makeText(applicationContext, "Connexion requise pour supprimer cette tâche.", android.widget.Toast.LENGTH_SHORT).show()
            return
        }
        if (!deletingTaskIds.add(task.id)) return
        viewModelScope.launch(Dispatchers.IO) {
            try {
                val token = AuthManager.getFreshIdentityToken(applicationContext)
                    ?: error("Authentification requise")
                val response = repository.deleteOwnedTask(token, task.id)
                check(response.status in setOf("deleted", "already_absent")) { "Suppression refusée: ${response.status}" }
                withContext(Dispatchers.Main) {
                    updateTasksLocally(prioritizedTasks.filterNot { it.id == task.id })
                }
                syncTasks()
            } catch (e: Exception) {
                Log.e("MainViewModel", "Erreur suppression tâche: ${e.message}")
                syncTasks()
                withContext(Dispatchers.Main) {
                    android.widget.Toast.makeText(applicationContext, "Suppression non confirmée. La liste a été resynchronisée.", android.widget.Toast.LENGTH_LONG).show()
                }
            } finally {
                withContext(Dispatchers.Main) { deletingTaskIds.remove(task.id) }
            }
        }
    }

    fun completeTask(task: TaskItem) {
        val previousTasks = prioritizedTasks
        val completed = task.copy(status = "completed")
        updateTasksLocally(prioritizedTasks.map { current ->
            if ((task.id != null && current.id == task.id) || (task.id == null && current.localId == task.localId)) completed else current
        })
        if (task.id == null) {
            triggerUndoAction("Tâche terminée : « ${task.name ?: "Sans titre"} »") {
                updateTasksLocally(previousTasks)
            }
            return
        }
        if (!hasValidatedInternet()) {
            updateTasksLocally(previousTasks)
            android.widget.Toast.makeText(
                applicationContext,
                "Connexion requise pour terminer cette tâche.",
                android.widget.Toast.LENGTH_LONG
            ).show()
            return
        }
        val userId = getUserId()
        viewModelScope.launch(Dispatchers.IO) {
            try {
                val response = repository.completeTask(userId, mapOf("id" to task.id))
                check(response.status.equals("completed", ignoreCase = true)) { "Clôture refusée: ${response.status}" }
                syncTasks()
                withContext(Dispatchers.Main) {
                    triggerUndoAction("Tâche terminée : « ${task.name ?: "Sans titre"} »") {
                        viewModelScope.launch(Dispatchers.IO) {
                            runCatching { repository.reopenTask(userId, mapOf("id" to task.id)) }
                            syncTasks()
                        }
                    }
                }
            } catch (e: Exception) {
                Log.e("MainViewModel", "Erreur clôture tâche: ${e.message}")
                syncTasks()
                withContext(Dispatchers.Main) {
                    android.widget.Toast.makeText(
                        applicationContext,
                        "Tâche non terminée côté serveur. La liste a été resynchronisée.",
                        android.widget.Toast.LENGTH_LONG
                    ).show()
                }
            }
        }
    }

    override fun onCleared() {
        super.onCleared()
        anticipationEngine.stop()
        localIntelligence.close()
    }
}
