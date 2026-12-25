package com.axonys.ai

import android.content.Context
import android.content.Intent
import android.media.AudioAttributes
import android.media.AudioFocusRequest
import android.media.AudioManager
import android.os.Bundle
import android.speech.RecognitionListener
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import android.speech.tts.UtteranceProgressListener
import android.speech.tts.TextToSpeech
import android.util.Log
import java.util.Locale

/**
 * Accumulation de dictée continue (Phase 7) : les segments reconnus
 * s'ajoutent au lieu de s'écraser, pour qu'une longue dictée ne perde
 * jamais les phrases déjà prononcées.
 */
internal class DictationAccumulator {
    private var text: String = ""

    fun reset() {
        text = ""
    }

    fun onPartial(segment: String): String = join(text, segment)

    fun onFinal(segment: String): String {
        text = join(text, segment)
        return text
    }

    private fun join(base: String, segment: String): String =
        listOf(base.trim(), segment.trim())
            .filter { it.isNotEmpty() }
            .joinToString(" ")
}

class VoiceAssistant(
    private val context: Context,
    private val onSpeakStatusChanged: (Boolean) -> Unit = {},
    private val onListeningStatusChanged: (Boolean) -> Unit = {},
    private val onResult: (String) -> Unit,
    private val onPartialResult: (String) -> Unit = {}
) : RecognitionListener {

    private var speechRecognizer: SpeechRecognizer? = null
    private var textToSpeech: TextToSpeech? = null
    private var isTtsReady = false

    @Volatile
    private var continuousListening = false
    private val accumulator = DictationAccumulator()
    private val audioManager =
        context.getSystemService(Context.AUDIO_SERVICE) as? AudioManager
    private var focusRequest: AudioFocusRequest? = null
    private val focusListener = AudioManager.OnAudioFocusChangeListener { change ->
        // Appel ou autre coupure audio : l'assistant se tait (Phase 7).
        if (change == AudioManager.AUDIOFOCUS_LOSS ||
            change == AudioManager.AUDIOFOCUS_LOSS_TRANSIENT
        ) {
            stopSpeaking()
        }
    }

    init {
        speechRecognizer = SpeechRecognizer.createSpeechRecognizer(context)
        speechRecognizer?.setRecognitionListener(this)

        textToSpeech = TextToSpeech(context) { status ->
            if (status == TextToSpeech.SUCCESS) {
                textToSpeech?.setLanguage(Locale.FRENCH)
                textToSpeech?.setOnUtteranceProgressListener(object : UtteranceProgressListener() {
                    override fun onStart(utteranceId: String?) {
                        onSpeakStatusChanged(true)
                    }
                    override fun onDone(utteranceId: String?) {
                        onSpeakStatusChanged(false)
                        abandonTtsFocus()
                    }
                    override fun onError(utteranceId: String?) {
                        onSpeakStatusChanged(false)
                        abandonTtsFocus()
                    }
                })
                isTtsReady = true
            }
        }
    }

    private fun dictationIntent(): Intent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
        putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
        putExtra(RecognizerIntent.EXTRA_LANGUAGE, "fr-FR")
        putExtra(RecognizerIntent.EXTRA_PROMPT, "Je vous écoute...")
        putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, true)
        // Silence toléré plus long avant fin de segment (dictée avec pauses).
        putExtra(RecognizerIntent.EXTRA_SPEECH_INPUT_POSSIBLY_COMPLETE_SILENCE_LENGTH_MILLIS, 2000)
    }

    /**
     * Démarre (ou redémarre) la dictée continue. Barge-in : parler pendant
     * que l'assistant lit coupe la lecture immédiatement.
     */
    fun startListening() {
        stopSpeaking()
        continuousListening = true
        accumulator.reset()
        speechRecognizer?.startListening(dictationIntent())
    }

    /** Coupe la dictée (le texte déjà reconnu reste dans le champ). */
    fun stopListening() {
        continuousListening = false
        runCatching { speechRecognizer?.cancel() }
        onListeningStatusChanged(false)
    }

    /** Interruption explicite de la lecture (tap pendant la parole). */
    fun stopSpeaking() {
        runCatching { textToSpeech?.stop() }
        onSpeakStatusChanged(false)
        abandonTtsFocus()
    }

    private fun restartIfContinuous() {
        if (continuousListening) {
            speechRecognizer?.startListening(dictationIntent())
        }
    }

    private fun requestTtsFocus() {
        val manager = audioManager ?: return
        val request = focusRequest ?: AudioFocusRequest.Builder(
            AudioManager.AUDIOFOCUS_GAIN_TRANSIENT_MAY_DUCK
        ).setAudioAttributes(
            AudioAttributes.Builder()
                .setUsage(AudioAttributes.USAGE_ASSISTANT)
                .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
                .build()
        ).setOnAudioFocusChangeListener(focusListener).build().also { focusRequest = it }
        runCatching { manager.requestAudioFocus(request) }
    }

    private fun abandonTtsFocus() {
        val request = focusRequest ?: return
        focusRequest = null
        runCatching { audioManager?.abandonAudioFocusRequest(request) }
    }

    /** Applique la voix/debit/hauteur choisis dans l'identité (repli propre). */
    fun applyVoice(voiceName: String?, rate: Float, pitch: Float) {
        val tts = textToSpeech ?: return
        if (voiceName != null) {
            tts.voices?.firstOrNull { it.name == voiceName }?.let { tts.voice = it }
        }
        tts.setSpeechRate(rate.coerceIn(0.5f, 2f))
        tts.setPitch(pitch.coerceIn(0.5f, 2f))
    }

    fun speak(text: String) {
        if (isTtsReady) {
            requestTtsFocus()
            val params = Bundle()
            params.putString(TextToSpeech.Engine.KEY_PARAM_UTTERANCE_ID, "axonys_speech")
            textToSpeech?.speak(text, TextToSpeech.QUEUE_FLUSH, params, "axonys_speech")
        }
    }

    fun destroy() {
        continuousListening = false
        abandonTtsFocus()
        speechRecognizer?.destroy()
        textToSpeech?.stop()
        textToSpeech?.shutdown()
    }

    // RecognitionListener callbacks
    override fun onReadyForSpeech(params: Bundle?) {
        Log.d("VoiceAssistant", "Prêt")
        onListeningStatusChanged(true)
    }
    override fun onBeginningOfSpeech() {}
    override fun onRmsChanged(rmsdB: Float) {}
    override fun onBufferReceived(buffer: ByteArray?) {}
    override fun onEndOfSpeech() {
        onListeningStatusChanged(false)
    }
    override fun onError(error: Int) {
        onListeningStatusChanged(false)
        // Dictée longue : silence trop long ou rien compris = on repart,
        // le texte accumulé est conservé. Toute autre erreur arrête tout
        // (pas de boucle sur réseau/occupé/permissions).
        if (continuousListening &&
            (error == SpeechRecognizer.ERROR_SPEECH_TIMEOUT ||
                error == SpeechRecognizer.ERROR_NO_MATCH)
        ) {
            restartIfContinuous()
            return
        }
        continuousListening = false
        val message = when (error) {
            SpeechRecognizer.ERROR_AUDIO -> "Erreur audio"
            SpeechRecognizer.ERROR_CLIENT -> "Erreur client"
            SpeechRecognizer.ERROR_INSUFFICIENT_PERMISSIONS -> "Permissions insuffisantes"
            SpeechRecognizer.ERROR_NETWORK -> "Erreur réseau"
            SpeechRecognizer.ERROR_NO_MATCH -> "Aucun match"
            SpeechRecognizer.ERROR_RECOGNIZER_BUSY -> "Reconnaissance occupée"
            SpeechRecognizer.ERROR_SPEECH_TIMEOUT -> "Timeout"
            else -> "Erreur inconnue: $error"
        }
        Log.e("VoiceAssistant", message)
    }

    override fun onResults(results: Bundle?) {
        onListeningStatusChanged(false)
        val matches = results?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)
        if (!matches.isNullOrEmpty()) {
            onResult(accumulator.onFinal(matches[0]))
        }
        restartIfContinuous()
    }

    override fun onPartialResults(partialResults: Bundle?) {
        val matches = partialResults?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)
        if (!matches.isNullOrEmpty()) {
            onPartialResult(accumulator.onPartial(matches[0]))
        }
    }
    override fun onEvent(eventType: Int, params: Bundle?) {}
}
