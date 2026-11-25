package com.axonys.ai.xr

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.flow.*
import kotlinx.coroutines.launch
class AxonysViewModel(private val aiClient: AxonysAiClient) : ViewModel() {
    private val _uiText = MutableStateFlow("Bonjour, je suis Axonys")
    val uiText: StateFlow<String> = _uiText.asStateFlow()
    private val _isListening = MutableStateFlow(false)
    val isListening: StateFlow<Boolean> = _isListening.asStateFlow()

    private val _isProcessing = MutableStateFlow(false)
    val isProcessing: StateFlow<Boolean> = _isProcessing.asStateFlow()

    fun startListening() {
        _isListening.value = true
        _isProcessing.value = false
        _uiText.value = "Je vous écoute..."
    }
    fun stopListening() {
        _isListening.value = false
        _uiText.value = "Thinking..."
    }
    fun processMessage(message: String, onResponseReady: (String) -> Unit) {
        viewModelScope.launch {
            _isProcessing.value = true
            _uiText.value = "Réflexion en cours..."
            try {
                val responseText = aiClient.getResponse(message)
                _uiText.value = responseText
                onResponseReady(responseText)
            } finally {
                _isProcessing.value = false
            }
        }
    }
}
