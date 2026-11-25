package com.axonys.ai

import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class AxonysRepositoryStreamContractTest {
    @Test
    fun serverErrorIsTerminalBeforeFinallyFallback() {
        val sourceFile = File("src/main/java/com/axonys/ai/AxonysRepository.kt")
        val source = sourceFile.readText()
        val terminalError = source.indexOf("if (chunk.error != null || chunk.done)")
        val fallbackError = source.indexOf("Flux interrompu avant sa fin.")

        assertTrue("error chunk must terminate the stream", terminalError >= 0)
        assertTrue("fallback must remain after terminal handling", fallbackError > terminalError)
        assertTrue(source.substring(terminalError, fallbackError).contains("doneEmitted = true"))
    }
}
