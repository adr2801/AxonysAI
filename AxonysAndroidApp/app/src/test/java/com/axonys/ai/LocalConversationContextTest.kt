package com.axonys.ai

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class LocalConversationContextTest {
    @Test
    fun includesOnlyTheMostRecentMessagesWithSpeakerLabels() {
        val messages = (0..9).map { index ->
            AxonysChatMessage(text = "message-$index", isUser = index % 2 == 0)
        }

        val context = LocalConversationContext.format(messages)

        assertFalse(context.contains("message-0"))
        assertFalse(context.contains("message-1"))
        assertTrue(context.contains("Utilisateur: message-2"))
        assertTrue(context.contains("Axonys: message-9"))
        assertEquals(LocalConversationContext.MAX_MESSAGES, context.lines().size)
    }

    @Test
    fun excludesIncompleteAndErrorMessagesAndRespectsCharacterLimit() {
        val messages = listOf(
            AxonysChatMessage(text = "erreur", isUser = false, isError = true),
            AxonysChatMessage(text = "en cours", isUser = false, isThinking = true),
            AxonysChatMessage(text = "question récente", isUser = true),
            AxonysChatMessage(text = "a".repeat(5_000), isUser = false),
            AxonysChatMessage(text = "réponse récente", isUser = false)
        )

        val context = LocalConversationContext.format(messages)

        assertFalse(context.contains("erreur"))
        assertFalse(context.contains("en cours"))
        assertTrue(context.contains("question récente"))
        assertTrue(context.contains("réponse récente"))
        assertTrue(context.length <= LocalConversationContext.MAX_CHARACTERS)
    }
}