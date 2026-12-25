package com.axonys.ai

import org.junit.Assert.assertEquals
import org.junit.Test

/** Dictée continue sans perte (Phase 7) : les segments s'accumulent. */
class VoiceDictationTest {

    @Test
    fun finalsAccumulateWithoutLosingPreviousSegments() {
        val accumulator = DictationAccumulator()
        assertEquals("Bonjour", accumulator.onFinal("Bonjour"))
        assertEquals("Bonjour le monde", accumulator.onFinal("le monde"))
        assertEquals("Bonjour le monde entier", accumulator.onFinal("  entier  "))
    }

    @Test
    fun partialsPreviewAccumulatedTextWithoutCommitting() {
        val accumulator = DictationAccumulator()
        accumulator.onFinal("Première phrase.")
        assertEquals("Première phrase. Deuxième", accumulator.onPartial("Deuxième"))
        // Le partiel ne commit pas : le final le remplace proprement.
        assertEquals(
            "Première phrase. Deuxième phrase.",
            accumulator.onFinal("Deuxième phrase.")
        )
    }

    @Test
    fun resetStartsFreshDictation() {
        val accumulator = DictationAccumulator()
        accumulator.onFinal("Ancienne dictée")
        accumulator.reset()
        assertEquals("Nouvelle", accumulator.onFinal("Nouvelle"))
        // Partiel vide : il ne perd rien de l'accumulé.
        assertEquals("Nouvelle", accumulator.onPartial("   "))
    }
}
