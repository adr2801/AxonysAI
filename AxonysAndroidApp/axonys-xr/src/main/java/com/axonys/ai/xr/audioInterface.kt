package com.axonys.ai.xr

import android.content.Context
import android.speech.tts.TextToSpeech
import android.util.Log
import androidx.lifecycle.DefaultLifecycleObserver
import androidx.lifecycle.LifecycleOwner
import java.util.Locale

class AudioInterface(
    private val context: Context,
    private val initializationMessage: String
) : DefaultLifecycleObserver {
    private var tts: TextToSpeech? = null
    private var isReady = false

    override fun onStart(owner: LifecycleOwner) {
        super.onStart(owner)
        tts = TextToSpeech(context) { status ->
            if (status == TextToSpeech.SUCCESS) {
                val result = tts?.setLanguage(Locale.FRENCH)
                if (result == TextToSpeech.LANG_MISSING_DATA || result == TextToSpeech.LANG_NOT_SUPPORTED) {
                    Log.e(TAG, "Français non supporté ou données manquantes")
                } else {
                    isReady = true
                    speak(initializationMessage)
                }
            } else {
                Log.e(TAG, "Initialization failed with status: $status")
            }
        }
    }

    fun speak(textToSpeak: String) {
        if (isReady && textToSpeak.isNotBlank()) {
            tts?.speak(
                textToSpeak,
                TextToSpeech.QUEUE_FLUSH,
                null,
                "axonys_request_id"
            )
        } else {
            Log.w(TAG, "TTS not ready or empty text")
        }
    }

    override fun onStop(owner: LifecycleOwner) {
        super.onStop(owner)
        tts?.stop()
        tts?.shutdown()
        isReady = false
    }

    companion object {
        private const val TAG = "AudioInterface"
    }
}