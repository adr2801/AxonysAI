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

class VoiceInterface(
    private val context: Context,
    private val onResult: (String) -> Unit
) : RecognitionListener {

    private var speechRecognizer: SpeechRecognizer? = null
    private val recognizerIntent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
        putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
        putExtra(RecognizerIntent.EXTRA_LANGUAGE, "fr-FR")
        putExtra(RecognizerIntent.EXTRA_LANGUAGE_PREFERENCE, "fr-FR")
        putExtra(RecognizerIntent.EXTRA_ONLY_RETURN_LANGUAGE_PREFERENCE, true)
        putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, true)
        putExtra(RecognizerIntent.EXTRA_CALLING_PACKAGE, context.packageName)
    }

    init {
        Handler(Looper.getMainLooper()).post {
            if (SpeechRecognizer.isRecognitionAvailable(context)) {
                speechRecognizer = SpeechRecognizer.createSpeechRecognizer(context).apply {
                    setRecognitionListener(this@VoiceInterface)
                }
            } else {
                Log.e("AxonysVoice", "La reconnaissance vocale n'est pas disponible sur cet appareil.")
            }
        }
    }

    private var isStarted = false

    fun startListening() {
        Log.d("AxonysVoice", "Ordre startListening() reçu par VoiceInterface")
        isStarted = true
        Handler(Looper.getMainLooper()).post {
            if (speechRecognizer == null) {
                speechRecognizer = SpeechRecognizer.createSpeechRecognizer(context).apply {
                    setRecognitionListener(this@VoiceInterface)
                }
            }
            speechRecognizer?.startListening(recognizerIntent)
        }
    }

    fun stopListening() {
        isStarted = false
        Handler(Looper.getMainLooper()).post {
            speechRecognizer?.stopListening()
        }
    }

    fun destroy() {
        isStarted = false
        Handler(Looper.getMainLooper()).post {
            speechRecognizer?.destroy()
            speechRecognizer = null
        }
    }

    // C'est ici que la magie opère !
    override fun onResults(results: Bundle?) {
        if (!isStarted) return
        isStarted = false

        val matches = results?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)
        if (!matches.isNullOrEmpty()) {
            onResult(matches[0]) // On prend la phrase la plus probable
            Log.d("AxonysVoice", "J'ai entendu : " + matches[0])
        }
    }
    override fun onBeginningOfSpeech() {
        Log.d("AxonysVoice", "Début de l'écoute : je capte du son !")
    }

    override fun onError(error: Int) {
        if (!isStarted) return
        isStarted = false

        Log.e("AxonysVoice", "Erreur de micro code : $error")
        // On appelle onResult directement pour débloquer le ViewModel
        onResult("Désolé, je n'ai pas pu utiliser le microphone. Veuillez vérifier l'autorisation audio.")
    }
    // On doit implémenter les autres fonctions même si elles sont vides
    override fun onReadyForSpeech(params: Bundle?) {}
    override fun onRmsChanged(rmsdB: Float) {}
    override fun onBufferReceived(buffer: ByteArray?) {}
    override fun onEndOfSpeech() {}
    override fun onPartialResults(partialResults: Bundle?) {}
    override fun onEvent(eventType: Int, params: Bundle?) {}
}