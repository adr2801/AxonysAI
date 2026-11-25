package com.axonys.ai

internal object LocalConversationContext {
    const val MAX_MESSAGES = 8
    const val MAX_CHARACTERS = 4_000
    private const val MAX_MESSAGE_CHARACTERS = 950

    fun format(messages: List<AxonysChatMessage>): String {
        val recentMessages = messages
            .filterNot { it.isError || it.isThinking || it.isToolRunning }
            .filter { it.text.isNotBlank() }
            .takeLast(MAX_MESSAGES)

        var remainingCharacters = MAX_CHARACTERS
        val formattedRecentFirst = mutableListOf<String>()

        for (message in recentMessages.asReversed()) {
            val prefix = if (message.isUser) "Utilisateur: " else "Axonys: "
            val availableTextCharacters = minOf(
                remainingCharacters - prefix.length,
                MAX_MESSAGE_CHARACTERS
            )
            if (availableTextCharacters <= 1) break

            val text = message.text.trim()
            val boundedText = if (text.length > availableTextCharacters) {
                if (message.isUser) {
                    text.take(availableTextCharacters - 1) + "…"
                } else {
                    "…" + text.takeLast(availableTextCharacters - 1)
                }
            } else {
                text
            }
            val entry = prefix + boundedText
            formattedRecentFirst += entry
            remainingCharacters -= entry.length + 1
        }

        return formattedRecentFirst.asReversed().joinToString("\n")
    }
}