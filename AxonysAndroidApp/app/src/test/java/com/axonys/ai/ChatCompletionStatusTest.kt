package com.axonys.ai

import com.google.gson.Gson
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class ChatCompletionStatusTest {
    @Test
    fun incompleteStatusesHaveAnExplicitFrenchLabel() {
        assertEquals("Réponse interrompue", AxonysChatMessage(
            text = "partiel", completionStatus = "interrupted"
        ).incompleteResponseLabel())
        assertEquals("Réponse tronquée", AxonysChatMessage(
            text = "partiel", completionStatus = "truncated"
        ).incompleteResponseLabel())
        assertNull(AxonysChatMessage(text = "complet", completionStatus = "complete")
            .incompleteResponseLabel())
        assertNull(AxonysChatMessage(text = "ancien").incompleteResponseLabel())
    }

    @Test
    fun terminalStatusAndRequestIdAreParsedFromSse() {
        val chunk = Gson().fromJson(
            """{"done":true,"status":"interrupted","request_id":"req-123"}""",
            StreamChunk::class.java
        )
        assertEquals(true, chunk.done)
        assertEquals("interrupted", chunk.status)
        assertEquals("req-123", chunk.request_id)
    }

    @Test
    fun historySyncKeepsIncompleteStatusWithoutDuplicatingPartial() {
        val local = AxonysChatMessage(
            id = "local-a", serverId = 42, text = "réponse partielle",
            completionStatus = "interrupted"
        )
        val remote = AxonysChatMessage(
            id = "remote-a", serverId = 42, text = "réponse partielle"
        )
        val merged = mergeThreadHistories(listOf(local), listOf(remote))
        assertEquals(1, merged.size)
        assertEquals("interrupted", merged.single().completionStatus)
    }

    @Test
    fun roomEntityCarriesTheTerminalStatus() {
        val entity = MessageEntity(
            localId = "local-a", threadId = "main", userId = "user-a",
            text = "partiel", isUser = false, completionStatus = "truncated"
        )
        assertEquals("truncated", entity.completionStatus)
    }

    @Test
    fun doneWithoutRecognizedStatusIsInterrupted() {
        assertEquals("interrupted", terminalCompletionStatus(null, done = true, error = false))
        assertEquals("interrupted", terminalCompletionStatus("error", done = true, error = false))
        assertEquals("complete", terminalCompletionStatus("complete", done = true, error = false))
        assertEquals("truncated", terminalCompletionStatus("truncated", done = true, error = false))
        assertEquals("interrupted", terminalCompletionStatus(null, done = false, error = true))
        assertNull(terminalCompletionStatus(null, done = false, error = false))
    }

    @Test
    fun historyItemKeepsServerTerminalStatus() {
        val item = Gson().fromJson(
            """{"id":42,"text":"partiel","isUser":false,"completionStatus":"interrupted","continuesMessageId":null}""",
            HistoryItem::class.java
        )
        assertEquals(42, item.id)
        assertEquals("interrupted", item.completionStatus)
    }

    @Test
    fun chatRequestCarriesBoundedContinuationContract() {
        val json = Gson().toJson(
            ChatRequest(
                prompt = "Continuer la réponse précédente",
                user_id = "user-a",
                continues_message_id = 42,
                continuation_context = "partiel"
            )
        )
        assertTrue(json.contains("\"continues_message_id\":42"))
        assertTrue(json.contains("\"continuation_context\":\"partiel\""))
    }

    @Test
    fun localFailureAfterTokensIsInterrupted() {
        val source = File("src/main/java/com/axonys/ai/AxonysChatRouter.kt").readText()
        assertFalse(source.contains("emit(StreamChunk(chunk = \"\", done = true))"))
        assertTrue(source.contains("status = \"interrupted\""))
        assertTrue(source.contains("status = \"complete\""))
    }
}
