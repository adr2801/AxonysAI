package com.axonys.ai

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class AxonysLocalToolCallParserTest {
    @Test
    fun parsesSearchCallAndArguments() {
        val result = AxonysLocalToolCallParser.parse(
            "[TOOL_CALL]{\"name\":\"search_eye\",\"arguments\":{\"query\":\"actualité IA\",\"count\":3}}[/TOOL_CALL]"
        )

        assertNotNull(result)
        val call = result?.toolCall
        assertEquals("search_eye", call?.name)
        assertEquals("actualité IA", call?.arguments?.get("query"))
        assertEquals(3L, call?.arguments?.get("count"))
        assertEquals("", result?.preamble)
        assertEquals("", result?.postamble)
    }

    @Test
    fun parsesPreambleAndPostambleWithMarkdownFence() {
        val text = "Je vais vérifier pour vous.\n[TOOL_CALL]```json\n{\"action\":\"add_task\",\"parameters\":{\"name\":\"Acheter du pain\"}}\n```[/TOOL_CALL]\nMerci !"
        val result = AxonysLocalToolCallParser.parse(text)

        assertNotNull(result)
        assertEquals("Je vais vérifier pour vous.\n", result?.preamble)
        assertEquals("\nMerci !", result?.postamble)
        val call = result?.toolCall
        assertEquals("add_task", call?.name)
        assertEquals("Acheter du pain", call?.arguments?.get("name"))
    }

    @Test
    fun parsesTopLevelArgumentsWithoutArgumentsWrapper() {
        val text = "[TOOL_CALL]{\"name\":\"get_location\",\"lat\":48.85,\"lng\":2.35}[/TOOL_CALL]"
        val result = AxonysLocalToolCallParser.parse(text)

        assertNotNull(result)
        val call = result?.toolCall
        assertEquals("get_location", call?.name)
        assertEquals(48.85, call?.arguments?.get("lat"))
        assertEquals(2.35, call?.arguments?.get("lng"))
    }

    @Test
    fun keepsOrdinaryAssistantTextOutOfToolDispatch() {
        assertNull(AxonysLocalToolCallParser.parse("Voici les résultats de ma recherche."))
        assertFalse(AxonysLocalToolCallParser.isPotentialToolCall("Voici la réponse."))
    }

    @Test
    fun buffersPartialToolPrefix() {
        assertTrue(AxonysLocalToolCallParser.isPotentialToolCall(" [TOOL_CALL"))
        assertTrue(AxonysLocalToolCallParser.isPotentialToolCall("Je vérifie... [TOOL_CALL"))
    }
}
