package com.axonys.ai.xr

import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.speech.RecognitionListener
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import android.util.Log
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * Contrat vocal utilisé par le ViewModel, pour permettre des tests sans micro.
 */
interface VoiceController {
    val isListening: StateFlow<Boolean>

    /** Faux si l'appareil ne fournit aucun moteur de reconnaissance vocale. */
    val isAvailable: Boolean get() = true

    /** @return false si l'écoute n'a pas pu démarrer (moteur absent ou occupé). */
    fun startListening(): Boolean
    fun stopListening()

    companion object {
        /** Code transmis au ViewModel quand le moteur vocal est indisponible. */
        const val ERROR_UNAVAILABLE = -1001
    }
}

/**
 * Interface vocale du module XR.
 *
 * Expose un état d'écoute observable, coupe proprement la session au tap
 * et distingue un résultat, une erreur et une annulation volontaire.
 */
class VoiceInterface(
    private val context: Context,
    private val onResult: (String) -> Unit,
    private val onError: (Int) -> Unit = { _ -> },
    private val onListeningStateChange: (Boolean) -> Unit = { _ -> }
) : RecognitionListener, VoiceController {

    private var speechRecognizer: SpeechRecognizer? = null
    private var isStarted = false

    private val _isAvailable = SpeechRecognizer.isRecognitionAvailable(context)

    /** Vrai si un moteur de reconnaissance est installé et utilisable. */
    override val isAvailable: Boolean
        get() = _isAvailable && speechRecognizer != null

    private val recognizerIntent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
        putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
        putExtra(RecognizerIntent.EXTRA_LANGUAGE, "fr-FR")
        putExtra(RecognizerIntent.EXTRA_LANGUAGE_PREFERENCE, "fr-FR")
        putExtra(RecognizerIntent.EXTRA_ONLY_RETURN_LANGUAGE_PREFERENCE, true)
        putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, true)
        putExtra(RecognizerIntent.EXTRA_CALLING_PACKAGE, context.packageName)
    }

    private val _isListening = MutableStateFlow(false)

    /** État d'écoute observable (vrai quand l'écoute est active, faux sinon). */
    override val isListening: StateFlow<Boolean> = _isListening.asStateFlow()

    init {
        Handler(Looper.getMainLooper()).post {
            if (_isAvailable) {
                speechRecognizer = SpeechRecognizer.createSpeechRecognizer(context).apply {
                    setRecognitionListener(this@VoiceInterface)
                }
            } else {
                Log.e("AxonysVoice", "La reconnaissance vocale n'est pas disponible sur cet appareil.")
            }
        }
    }

    override fun startListening(): Boolean {
        Log.d("AxonysVoice", "Ordre startListening() reçu par VoiceInterface")
        val recognizer = speechRecognizer
        if (!_isAvailable || recognizer == null) {
            Log.e("AxonysVoice", "Écoute refusée : aucun moteur de reconnaissance")
            return false
        }
        recognizer.cancel()
        isStarted = true
        _isListening.value = true
        onListeningStateChange(true)
        Handler(Looper.getMainLooper()).post {
            speechRecognizer?.startListening(recognizerIntent)
        }
        return true
    }

    /**
     * Coupe immédiatement l'écoute. Annule la session en cours et ne déclenche
     * ni callback de résultat ni callback d'erreur.
     */
    override fun stopListening() {
        isStarted = false
        speechRecognizer?.cancel()
        _isListening.value = false
        onListeningStateChange(false)
        Log.d("AxonysVoice", "Écoute coupée par l'utilisateur")
    }

    fun destroy() {
        isStarted = false
        speechRecognizer?.cancel()
        _isListening.value = false
        onListeningStateChange(false)
        Handler(Looper.getMainLooper()).post {
            speechRecognizer?.destroy()
            speechRecognizer = null
        }
    }

    // --- RecognitionListener callbacks ---

    override fun onResults(results: Bundle?) {
        if (!isStarted) return
        isStarted = false
        _isListening.value = false
        onListeningStateChange(false)

        val matches = results?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)
        if (!matches.isNullOrEmpty()) {
            onResult(matches[0])
            Log.d("AxonysVoice", "J'ai entendu une phrase")
        } else {
            // Résultat vide : le ViewModel doit annoncer « Je n'ai rien entendu ».
            onResult("")
            Log.d("AxonysVoice", "Résultat vide")
        }
    }

    override fun onBeginningOfSpeech() {
        Log.d("AxonysVoice", "Début de l'écoute : je capte du son")
    }

    override fun onError(error: Int) {
        if (!isStarted) return
        isStarted = false
        _isListening.value = false
        onListeningStateChange(false)

        Log.e("AxonysVoice", "Erreur de micro code : $error")
        // Un silence ou un non-match n'est pas une panne : le ViewModel annonce
        // « Je n'ai rien entendu » via le même chemin qu'un résultat vide.
        if (error == SpeechRecognizer.ERROR_NO_MATCH ||
            error == SpeechRecognizer.ERROR_SPEECH_TIMEOUT
        ) {
            onResult("")
        } else {
            // Une erreur micro ne doit jamais devenir une fausse réponse utilisateur.
            onError(error)
        }
    }

    override fun onReadyForSpeech(params: Bundle?) {}
    override fun onRmsChanged(rmsdB: Float) {}
    override fun onBufferReceived(buffer: ByteArray?) {}
    override fun onEndOfSpeech() {}
    override fun onPartialResults(partialResults: Bundle?) {}
    override fun onEvent(eventType: Int, params: Bundle?) {}
}
