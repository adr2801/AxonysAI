package com.axonys.ai.ui.components

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SafeMarkdownTest {
    @Test
    fun rendersFormattingListsAndOnlyHttpsLinks() {
        val rendered = renderSafeMarkdown(
            "## Priorités\n\n**Important** et `code`.\n\n- Première\n- Deuxième\n\n[ouvrir](https://example.com) [refuser](javascript:alert(1))"
        )

        assertTrue(rendered.text.contains("Priorités"))
        assertTrue(rendered.text.contains("Important"))
        assertTrue(rendered.text.contains("Première"))
        assertEquals(1, rendered.getStringAnnotations("url", 0, rendered.length).size)
    }

    @Test
    fun leavesMalformedMarkdownVisibleAndBoundsInput() {
        val rendered = renderSafeMarkdown("Texte **non fermé")
        assertTrue(rendered.text.contains("Texte"))
        assertTrue(rendered.text.contains("non fermé"))
        assertFalse(rendered.text.isEmpty())
    }

    @Test
    fun tablesBecomeAlignedMonospaceBlocks() {
        val source = "| Nom | Score |\n|---|---|\n| Alpha | 12 |\n| Bêta-long | 3 |"
        val normalized = normalizeTablesMarkdown(source)
        assertTrue(normalized.startsWith("```\n"))
        assertTrue(normalized.contains("Bêta-long"))
        // Colonnes calibrées : "12" et "3" démarrent à la même colonne.
        // (le normaliseur retire le '\n' final quand la source n'en a pas)
        val body = normalized.removePrefix("```\n").removeSuffix("```")
            .lines().filter { it.isNotBlank() }
        assertEquals(3, body.size)
        assertEquals(body[1].indexOf("12"), body[2].indexOf("3"))
        val rendered = renderSafeMarkdown(source)
        assertTrue(rendered.text.contains("Alpha"))
        assertFalse(rendered.text.contains("|"))
    }

    @Test
    fun trailingBlankLinesAreTrimmedWithoutLosingLinks() {
        val rendered = renderSafeMarkdown("[ouvrir](https://example.com)")
        assertFalse(rendered.text.endsWith("\n"))
        val annotations = rendered.getStringAnnotations("url", 0, rendered.length)
        assertEquals(1, annotations.size)
        assertEquals("https://example.com", annotations[0].item)
        // Idempotent : un texte déjà propre est inchangé.
        val clean = renderSafeMarkdown("Bonjour")
        assertEquals("Bonjour", clean.text)
    }

    @Test
    fun tablesInsideFencesAndPlainTextAreUntouched() {
        val fenced = "```\n| a | b |\n|---|---|\n```"
        assertEquals(fenced, normalizeTablesMarkdown(fenced))
        val plain = "Pas de tableau ici : 12h30 et un | simple"
        assertEquals(plain, normalizeTablesMarkdown(plain))
        val noDelimiter = "| a | b |\n| c | d |"
        assertEquals(noDelimiter, normalizeTablesMarkdown(noDelimiter))
    }

    @Test
    fun tableIsSeparatedFromMarkdownButFenceIsNotDetectedAsTable() {
        val segments = splitMarkdownTables(
            "Avant\n\n| Nom | Score |\n|---|---|\n| Alpha | 12 |\n\nAprès"
        )
        assertEquals(3, segments.size)
        assertTrue(segments[1] is MarkdownSegment.Table)
        assertEquals(listOf("Nom", "Score"), (segments[1] as MarkdownSegment.Table).value.rows.first())

        val fenced = splitMarkdownTables("```\n| a | b |\n|---|---|\n```")
        assertEquals(1, fenced.size)
        assertTrue(fenced.single() is MarkdownSegment.Text)
    }
}
