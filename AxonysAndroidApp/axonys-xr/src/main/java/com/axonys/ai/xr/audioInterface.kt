package com.axonys.ai.xr

import android.content.Context
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import android.util.Log
import androidx.lifecycle.DefaultLifecycleObserver
import androidx.lifecycle.LifecycleOwner
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.util.Locale

/**
 * Contrat audio utilisé par le ViewModel, pour permettre des tests sans TTS.
 */
interface AudioController {
    val isSpeaking: StateFlow<Boolean>
    val lastSpokenText: String?
    fun speak(text: String): Boolean
    fun stopSpeaking()
}

/**
 * Contrôleur audio du module XR.
 *
 * Mémorise la dernière utterance acceptée pour permettre au tap des lunettes
 * de répéter le dernier message audible, expose un état observable `isSpeaking`
 * et permet d'arrêter immédiatement la lecture en cours.
 */
class AudioInterface(
    private val context: Context,
    private val initializationMessage: String
) : DefaultLifecycleObserver, AudioController {

    private var tts: TextToSpeech? = null
    private var isReady = false

    /** Dernière utterance acceptée (jamais vide, jamais écrasée par un vide). */
    private var lastUtterance: String? = null

    private val _isSpeaking = MutableStateFlow(false)

    /** État observable : vrai pendant la lecture, faux à l'arrêt, la fin ou l'erreur. */
    override val isSpeaking: StateFlow<Boolean> = _isSpeaking.asStateFlow()

    /** Texte de la dernière utterance, utilisé pour l'état parlé et la répétition. */
    override val lastSpokenText: String?
        get() = lastUtterance

    override fun onStart(owner: LifecycleOwner) {
        super.onStart(owner)
        tts = TextToSpeech(context) { status ->
            if (status == TextToSpeech.SUCCESS) {
                tts?.setOnUtteranceProgressListener(object : UtteranceProgressListener() {
                    override fun onStart(utteranceId: String?) {
                        _isSpeaking.value = true
                    }

                    override fun onDone(utteranceId: String?) {
                        _isSpeaking.value = false
                    }

                    @Suppress("OVERRIDE_DEPRECATION")
                    override fun onError(utteranceId: String?) {
                        Log.e(TAG, "Erreur de lecture TTS")
                        _isSpeaking.value = false
                    }

                    override fun onStop(utteranceId: String?, interrupted: Boolean) {
                        _isSpeaking.value = false
                    }
                })

                val result = tts?.setLanguage(Locale.FRENCH)
                if (result == TextToSpeech.LANG_MISSING_DATA || result == TextToSpeech.LANG_NOT_SUPPORTED) {
                    Log.e(TAG, "Français non supporté ou données manquantes")
                } else {
                    isReady = true
                    speak(initializationMessage)
                }
            } else {
                Log.e(TAG, "Initialisation TTS échouée avec le statut : $status")
            }
        }
    }

    /**
     * Parle le texte donné et le mémorise comme dernier message audible.
     *
     * @return true si la lecture a été effectivement lancée, false si le TTS
     * n'est pas prêt, si la langue est absente ou si le moteur refuse la
     * requête. L'appelant doit alors afficher une erreur visible.
     */
    override fun speak(textToSpeak: String): Boolean {
        if (textToSpeak.isBlank()) return false
        val engine = tts
        if (!isReady || engine == null) {
            Log.w(TAG, "TTS pas prêt : lecture refusée")
            return false
        }

        val result = engine.speak(
            textToSpeak,
            TextToSpeech.QUEUE_FLUSH,
            null,
            UTTERANCE_ID
        )
        if (result != TextToSpeech.SUCCESS) {
            Log.e(TAG, "Échec de tts.speak(), code $result")
            _isSpeaking.value = false
            return false
        }

        lastUtterance = textToSpeak
        _isSpeaking.value = true
        return true
    }

    /**
     * Arrête immédiatement la lecture en cours et met l'état à faux.
     */
    override fun stopSpeaking() {
        tts?.stop()
        _isSpeaking.value = false
    }

    override fun onStop(owner: LifecycleOwner) {
        super.onStop(owner)
        tts?.stop()
        tts?.shutdown()
        tts = null
        isReady = false
        _isSpeaking.value = false
    }

    companion object {
        private const val TAG = "AudioInterface"
        private const val UTTERANCE_ID = "axonys_request_id"
    }
}
