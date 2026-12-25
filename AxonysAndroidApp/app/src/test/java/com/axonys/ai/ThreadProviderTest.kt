package com.axonys.ai

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** Fournisseur par conversation : options fermées + libellés honnêtes. */
class ThreadProviderTest {

    @Test
    fun optionsSontFermeesEtAutomatiqueEnTete() {
        val options = threadProviderOptions()
        assertEquals(6, options.size)
        assertEquals(null, options[0].first)
        assertEquals(
            listOf("operator", "openrouter", "openai", "deepseek", "anthropic"),
            options.drop(1).map { it.first }
        )
        assertTrue(options[0].second.contains("Automatique"))
    }

    @Test
    fun libellesDisentLaCleUtilisee() {
        assertEquals("Automatique", threadProviderLabel(null))
        assertEquals("Automatique", threadProviderLabel("inconnu"))
        assertEquals("Modèle Axonys", threadProviderLabel("operator"))
        assertEquals("OpenRouter (ta clé)", threadProviderLabel("openrouter"))
        assertEquals("Anthropic (ta clé)", threadProviderLabel("anthropic"))
    }
}
