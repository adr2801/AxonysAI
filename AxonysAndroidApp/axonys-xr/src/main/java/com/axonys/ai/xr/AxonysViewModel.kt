package com.axonys.ai.xr

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

/**
 * États métier de la machine d'états XR (source unique de vérité de l'écran).
 *
 * L'état audio (`isSpeaking`) et le dernier message audible sont suivis
 * séparément : une annonce vocale ne doit jamais écraser `Processing`, une
 * demande de permission ou une erreur.
 */
sealed interface XrState {
    /** Repos. [status] affiche un message ponctuel (ex. audio arrêté). */
    data class Idle(val status: String? = null) : XrState
    data class Listening(val partial: String? = null) : XrState
    data object Processing : XrState
    data object PermissionNeeded : XrState
    data class Error(val message: String) : XrState
}

/**
 * Interface du client IA, pour que le module XR ne dépende pas du client concret.
 */
interface AiClient {
    suspend fun getResponse(message: String): String
}

/**
 * ViewModel central de l'expérience XR.
 *
 * Le tap des lunettes est l'action principale : il arrête l'audio en cours,
 * coupe le micro, annonce l'état ou répète la dernière réponse audible. Le swipe
 * vers le bouton Parler reste le seul moyen de démarrer une écoute.
 *
 * Le dernier message répétable ([lastResponse]) est distinct des annonces de
 * statut (« Micro coupé », « Je réfléchis ») : répéter ne rejoue jamais un
 * statut technique.
 */
class AxonysViewModel(
    private val aiClient: AiClient,
    private val audioInterface: AudioController,
    initialGreeting: String? = null
) : ViewModel() {

    private enum class UtteranceKind { RESPONSE, STATUS }

    private data class Announcement(val text: String, val kind: UtteranceKind)

    private val _state = MutableStateFlow<XrState>(XrState.Idle())
    val state: StateFlow<XrState> = _state.asStateFlow()

    private val greetingTemplate: String? = initialGreeting

    /** Dernière réponse IA ou message d'accueil réellement répétable. */
    private val _lastResponse = MutableStateFlow(initialGreeting)

    /** Nom d'assistant réglé sur le compte (défaut « Axonys », mis à jour par l'activité). */
    private val _assistantName = MutableStateFlow("Axonys")
    val assistantName: StateFlow<String> = _assistantName.asStateFlow()

    fun setAssistantName(name: String?) {
        val cleaned = name?.trim()?.take(24).orEmpty()
        if (cleaned.isNotBlank()) {
            _assistantName.value = cleaned
            // Accueil parlé/affiché : reprend le nom dès qu'il est connu tant
            // qu'aucune vraie réponse n'a remplacé le message initial.
            if (_lastResponse.value == greetingTemplate && greetingTemplate != null) {
                _lastResponse.value = named(greetingTemplate)
            }
        }
    }

    /** Octets de l'avatar généré du compte (Phase 1), null = aucun affiché. */
    private val _avatarBytes = MutableStateFlow<ByteArray?>(null)
    val avatarBytes: StateFlow<ByteArray?> = _avatarBytes.asStateFlow()

    fun setAvatarBytes(bytes: ByteArray?) {
        _avatarBytes.value = bytes?.takeIf { it.isNotEmpty() && it.size <= 1_500_000 }
    }

    private fun named(template: String): String =
        template.replace("Axonys", _assistantName.value)

    /** Annonce actuellement affichée/parlée, distincte de l'état métier. */
    private val _announcement = MutableStateFlow<Announcement?>(null)

    /** Permission micro connue, pour que le libellé initial soit exact. */
    private val _recordPermission = MutableStateFlow(false)

    val uiText: StateFlow<String> = combine(
        state,
        _announcement,
        _lastResponse
    ) { current, announcement, lastResponse ->
        current.toUiText(announcement?.text, lastResponse)
    }.stateIn(
        viewModelScope,
        SharingStarted.Eagerly,
        _state.value.toUiText(_announcement.value?.text, _lastResponse.value)
    )

    val tapLabel: StateFlow<String> = combine(
        state,
        audioInterface.isSpeaking,
        _recordPermission,
        _lastResponse
    ) { current, speaking, hasPermission, lastResponse ->
        current.toTapLabel(
            speaking = speaking,
            hasPermission = hasPermission,
            hasLastResponse = lastResponse != null
        )
    }.stateIn(
        viewModelScope,
        SharingStarted.Eagerly,
        _state.value.toTapLabel(
            speaking = audioInterface.isSpeaking.value,
            hasPermission = _recordPermission.value,
            hasLastResponse = _lastResponse.value != null
        )
    )

    val isListening: StateFlow<Boolean> = state
        .map { it is XrState.Listening }
        .stateIn(viewModelScope, SharingStarted.Eagerly, false)

    /** État audio réel, indépendant de l'état métier. */
    val isSpeaking: StateFlow<Boolean> = audioInterface.isSpeaking

    val isProcessing: StateFlow<Boolean> = state
        .map { it is XrState.Processing }
        .stateIn(viewModelScope, SharingStarted.Eagerly, false)

    private var voiceInterface: VoiceController? = null

    /** Branche l'interface vocale après sa création (callbacks croisés Activity/ViewModel). */
    fun bindVoiceInterface(voiceInterface: VoiceController) {
        this.voiceInterface = voiceInterface
        viewModelScope.launch {
            voiceInterface.isListening.collect { listening ->
                // Fin d'écoute sans résultat ni erreur : on revient au repos.
                if (!listening && _state.value is XrState.Listening) {
                    _state.value = XrState.Idle()
                }
            }
        }
    }

    /** Met à jour la permission micro connue (appelé par l'Activity au démarrage et au retour). */
    fun setRecordPermission(hasPermission: Boolean) {
        _recordPermission.value = hasPermission
    }

    /**
     * Action du tap des lunettes. Priorité stricte :
     * arrêter l'audio, couper le micro, annoncer le traitement, demander la
     * permission, puis répéter la dernière réponse ou annoncer l'état prêt.
     */
    fun onTapGesture(hasRecordPermission: Boolean, requestPermission: () -> Unit) {
        setRecordPermission(hasRecordPermission)

        // 1. Arrêter l'audio en cours avant toute autre action.
        if (audioInterface.isSpeaking.value) {
            audioInterface.stopSpeaking()
            _announcement.value = null
            if (_state.value is XrState.Idle) {
                _state.value = XrState.Idle(status = AUDIO_STOPPED_MESSAGE)
            }
            return
        }

        // 2. Couper le micro pendant une écoute.
        if (_state.value is XrState.Listening || voiceInterface?.isListening?.value == true) {
            voiceInterface?.stopListening()
            _state.value = XrState.Idle()
            speakStatus(MIC_MUTED_MESSAGE)
            return
        }

        // 3. Annoncer le traitement sans relancer de requête ni quitter Processing.
        if (_state.value is XrState.Processing) {
            speakStatus(THINKING_MESSAGE)
            return
        }

        // 4. Permission micro absente : annoncer puis demander la permission projetée.
        if (!hasRecordPermission) {
            _state.value = XrState.PermissionNeeded
            speakStatus(named(PERMISSION_MESSAGE))
            requestPermission()
            return
        }

        // 5. Après une erreur, annoncer l'état prêt.
        if (_state.value is XrState.Error) {
            _state.value = XrState.Idle()
            speakStatus(named(READY_MESSAGE))
            return
        }

        // 6. Au repos : répéter la dernière réponse audible, sinon annoncer l'état.
        val lastResponse = _lastResponse.value
        if (lastResponse != null) {
            speakResponse(lastResponse)
        } else {
            speakStatus(named(READY_MESSAGE))
        }
    }

    /**
     * Action du bouton Parler, atteint par swipe. Démarre l'écoute si la
     * permission est accordée, sinon annonce la raison et demande la permission.
     * Un second appui pendant l'écoute coupe le micro.
     */
    fun onTalkGesture(hasRecordPermission: Boolean, requestPermission: () -> Unit) {
        setRecordPermission(hasRecordPermission)

        if (audioInterface.isSpeaking.value) {
            audioInterface.stopSpeaking()
            _announcement.value = null
        }

        if (_state.value is XrState.Listening || voiceInterface?.isListening?.value == true) {
            voiceInterface?.stopListening()
            _state.value = XrState.Idle()
            speakStatus(MIC_MUTED_MESSAGE)
            return
        }

        if (_state.value is XrState.Processing) {
            return
        }

        if (!hasRecordPermission) {
            _state.value = XrState.PermissionNeeded
            speakStatus(named(PERMISSION_MESSAGE))
            requestPermission()
            return
        }

        startVoiceListening()
    }

    private fun startVoiceListening() {
        val voice = voiceInterface
        if (voice == null || !voice.isAvailable) {
            reportVoiceUnavailable()
            return
        }

        _announcement.value = null
        if (!voice.startListening()) {
            reportVoiceUnavailable()
            return
        }
        _state.value = XrState.Listening()
    }

    private fun reportVoiceUnavailable() {
        _state.value = XrState.Error(VOICE_UNAVAILABLE_MESSAGE)
        speakStatus(VOICE_UNAVAILABLE_MESSAGE)
    }

    /** Permission micro accordée après la demande projetée : annoncer, sans écoute surprise. */
    fun onMicrophonePermissionGranted() {
        setRecordPermission(true)
        _state.value = XrState.Idle()
        speakStatus(MIC_GRANTED_MESSAGE)
    }

    /** Permission micro refusée : conserver un état explicite et une action possible. */
    fun onMicrophonePermissionDenied() {
        setRecordPermission(false)
        _state.value = XrState.PermissionNeeded
        speakStatus(named(MIC_REFUSED_MESSAGE))
    }

    /** Résultat de reconnaissance vocale : lancer la réponse IA. */
    fun onVoiceResult(text: String) {
        if (_state.value is XrState.Processing) return

        if (text.isBlank()) {
            _state.value = XrState.Error(NO_INPUT_MESSAGE)
            speakStatus(NO_INPUT_MESSAGE)
            return
        }

        _announcement.value = null
        _state.value = XrState.Processing
        viewModelScope.launch {
            try {
                val responseText = aiClient.getResponse(text).trim()
                if (responseText.isBlank()) {
                    _state.value = XrState.Error(EMPTY_AI_MESSAGE)
                    speakStatus(EMPTY_AI_MESSAGE)
                } else {
                    _lastResponse.value = responseText
                    _state.value = XrState.Idle()
                    speakResponse(responseText)
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                _state.value = XrState.Error(ERROR_MESSAGE)
                speakStatus(ERROR_MESSAGE)
            }
        }
    }

    /** Erreur micro réelle (pas une annulation volontaire). */
    fun onVoiceError(errorCode: Int) {
        val message = if (errorCode == VoiceController.ERROR_UNAVAILABLE) {
            VOICE_UNAVAILABLE_MESSAGE
        } else {
            ERROR_MESSAGE
        }
        _state.value = XrState.Error(message)
        speakStatus(message)
    }

    /** Parle une réponse IA et la retient comme message répétable. */
    private fun speakResponse(text: String): Boolean {
        if (text.isBlank()) return false
        if (audioInterface.speak(text)) {
            _announcement.value = Announcement(text, UtteranceKind.RESPONSE)
            return true
        }
        _announcement.value = null
        _state.value = XrState.Error(TTS_ERROR_MESSAGE)
        return false
    }

    /**
     * Parle une annonce de statut. Un échec TTS produit une erreur visible sans
     * détruire un état qui doit être conservé (permission, traitement).
     */
    private fun speakStatus(text: String): Boolean {
        if (text.isBlank()) return false
        if (audioInterface.speak(text)) {
            _announcement.value = Announcement(text, UtteranceKind.STATUS)
            return true
        }
        _announcement.value = null
        when (_state.value) {
            is XrState.Idle -> _state.value = XrState.Error(TTS_ERROR_MESSAGE)
            is XrState.Error -> Unit // l'erreur métier déjà affichée reste prioritaire
            else -> _announcement.value = Announcement(TTS_ERROR_MESSAGE, UtteranceKind.STATUS)
        }
        return false
    }

    private fun XrState.toUiText(announcement: String?, lastResponse: String?): String = when (this) {
        is XrState.Idle -> announcement ?: status ?: lastResponse ?: named(READY_MESSAGE)
        is XrState.Listening -> announcement ?: LISTENING_MESSAGE
        XrState.Processing -> announcement ?: THINKING_MESSAGE
        XrState.PermissionNeeded -> announcement ?: named(PERMISSION_MESSAGE)
        is XrState.Error -> message
    }

    private fun XrState.toTapLabel(
        speaking: Boolean,
        hasPermission: Boolean,
        hasLastResponse: Boolean
    ): String = when {
        // Priorité identique à onTapGesture : le libellé décrit l'action réelle.
        speaking -> "Touchez pour arrêter"
        this is XrState.Listening -> "Touchez pour couper le micro"
        this is XrState.Processing -> "Je réfléchis…"
        !hasPermission -> "Touchez pour autoriser le micro"
        this is XrState.Error -> "Touchez pour réessayer"
        hasLastResponse -> "Touchez pour répéter"
        else -> "Touchez pour répéter, balayez pour parler"
    }

    private companion object {
        const val READY_MESSAGE =
            "Axonys est prêt. Touchez pour répéter, balayez pour parler."
        const val AUDIO_STOPPED_MESSAGE = "Audio arrêté. Touchez pour répéter."
        const val MIC_MUTED_MESSAGE = "Micro coupé. Touchez pour répéter."
        const val THINKING_MESSAGE = "Je réfléchis."
        const val PERMISSION_MESSAGE = "Axonys a besoin du micro pour t'écouter."
        const val MIC_GRANTED_MESSAGE = "Micro autorisé. Balayez vers Parler pour commencer."
        const val MIC_REFUSED_MESSAGE = "Le micro est nécessaire pour parler à Axonys."
        const val LISTENING_MESSAGE = "Je t'écoute. Parle maintenant."
        const val NO_INPUT_MESSAGE = "Je n'ai rien entendu. Touchez pour réessayer."
        const val EMPTY_AI_MESSAGE = "Je n'ai pas de réponse pour le moment. Touchez pour réessayer."
        const val ERROR_MESSAGE = "Je n'ai pas pu traiter la demande. Touchez pour réessayer."
        const val VOICE_UNAVAILABLE_MESSAGE =
            "La reconnaissance vocale n'est pas disponible sur cet appareil."
        const val TTS_ERROR_MESSAGE =
            "La synthèse vocale n'est pas disponible. Le texte reste affiché à l'écran."
    }
}
