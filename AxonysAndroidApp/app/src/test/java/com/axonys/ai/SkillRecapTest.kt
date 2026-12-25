package com.axonys.ai

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** Récap structuré d’une routine : déclencheur exact lu avant activation. */
class SkillRecapTest {

    private fun skill(
        spec: Map<String, Any?>,
        sources: List<String> = listOf("google_calendar", "gmail"),
        actions: List<String> = listOf("read", "analyze", "propose"),
        stopping: String = "Résumé livré dans le chat ; aucune mutation sans confirmation."
    ) = UserSkill(
        id = "s1",
        name = "Routine du matin",
        description = "Tous les jours de semaine à 7h, analyse mon calendrier et mes mails.",
        trigger_type = "cron",
        trigger_spec = spec,
        sources = sources,
        actions = actions,
        stopping_condition = stopping,
        status = "draft"
    )

    @Test
    fun joursDeSemaineALHeureLocale() {
        val routine = skill(
            mapOf("kind" to "weekdays", "hour" to 7.0, "minute" to 0.0)
        )
        assertEquals("Tous les jours de semaine à 07:00", skillTriggerRecapLabel(routine))
        val lines = skillRecapLines(routine)
        assertTrue(lines.contains("Sources lues : Google Calendar, Gmail"))
        assertTrue(lines.contains("Actions : Lecture, Analyse, Prépare une proposition"))
        assertTrue(lines.any { it.startsWith("Arrêt : Résumé livré") })
    }

    @Test
    fun hebdomadaireEtQuotidien() {
        assertEquals(
            "Chaque vendredi à 16:00",
            skillTriggerRecapLabel(skill(mapOf("kind" to "weekly", "weekday" to 4.0, "hour" to 16.0)))
        )
        assertEquals(
            "Tous les jours à 08:30",
            skillTriggerRecapLabel(skill(mapOf("kind" to "daily", "hour" to 8.0, "minute" to 30.0)))
        )
    }

    @Test
    fun manuelParDefaut() {
        assertEquals(
            "Manuel (lancement à la demande)",
            skillTriggerRecapLabel(skill(mapOf("kind" to "manual")))
        )
        assertEquals(
            "Manuel (lancement à la demande)",
            skillTriggerRecapLabel(skill(emptyMap()))
        )
    }
}
