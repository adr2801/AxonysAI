package com.axonys.ai

import org.junit.Assert.assertEquals
import org.junit.Test

class BriefingThreadDedupeTest {

    private fun briefing(id: String, text: String) =
        AxonysChatMessage(text = text, isUser = false, id = id)

    @Test
    fun injectedCopyCollapsesIntoCleanText() {
        val clean = briefing("briefing-1", "Ton briefing Axonys\n\nRien de pressant.")
        val injected = briefing("uuid-clic", "🔔 **Ton briefing Axonys**\nRien de pressant.")
        val deduped = dedupeBriefingMessages(listOf(clean, injected))
        assertEquals(1, deduped.size)
        assertEquals("Ton briefing Axonys\n\nRien de pressant.", deduped.single().text)
        // La copie la plus récente garde sa position, mais affiche le texte propre.
        assertEquals("uuid-clic", deduped.single().id)
    }

    @Test
    fun identicalTextsKeepOnlyTheNewest() {
        val first = briefing("ancien", "Même briefing")
        val second = briefing("recent", "Même briefing")
        assertEquals(listOf("recent"), dedupeBriefingMessages(listOf(first, second)).map { it.id })
    }

    @Test
    fun distinctBriefingsSurvive() {
        val first = briefing("a", "Briefing A")
        val second = briefing("b", "Briefing B")
        assertEquals(listOf("a", "b"), dedupeBriefingMessages(listOf(first, second)).map { it.id })
    }

    @Test
    fun historyIsBoundedToTheNewestEntries() {
        val messages = (1..20).map { briefing("m$it", "Briefing $it") }
        val deduped = dedupeBriefingMessages(messages, keep = 14)
        assertEquals(14, deduped.size)
        assertEquals("m7", deduped.first().id)
        assertEquals("m20", deduped.last().id)
    }

    @Test
    fun userMessagesArePreserved() {
        val user = AxonysChatMessage(text = "Question", isUser = true, id = "u")
        val bot = briefing("b", "Réponse")
        assertEquals(listOf("u", "b"), dedupeBriefingMessages(listOf(user, bot)).map { it.id })
    }

    @Test
    fun keyIgnoresBellAndBoldMarkers() {
        assertEquals(
            briefingTextKey("Titre\n\nCorps"),
            briefingTextKey("🔔 **Titre**\nCorps")
        )
    }

    @Test
    fun loneInjectedCopyIsCleaned() {
        val injected = briefing("ancien-clic", "🔔 **Ton briefing Axonys**\nRien de pressant.")
        val deduped = dedupeBriefingMessages(listOf(injected))
        assertEquals("Ton briefing Axonys\n\nRien de pressant.", deduped.single().text)
    }
}
