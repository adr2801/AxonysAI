package com.axonys.ai

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/** Phase 0 (14/12) : le build installé doit être prouvable sur l'appareil. */
class BuildIdentityTest {

    private val sample = BuildIdentity(
        versionName = "0.8.8",
        versionCode = 28,
        buildDateIso = "2026-12-14",
        gitHash = "abc1234"
    )

    @Test
    fun labelAfficheVersionEtNumeroDeBuild() {
        assertEquals("Version 0.8.8 · build 28", sample.label())
    }

    @Test
    fun diagnosticContientDateFrEmpreinteEtMigrations() {
        val text = sample.diagnosticText()
        assertTrue(text.contains("Version : 0.8.8"))
        assertTrue(text.contains("Build : 28"))
        assertTrue(text.contains("Date de compilation : 14 décembre 2026"))
        assertTrue(text.contains("Empreinte : abc1234"))
        // Fenêtre des migrations du code au 15/12 (98 montantes, 001→098).
        assertTrue(text.contains("001 à 098"))
    }

    @Test
    fun dateIllisibleEstRendueTelleQuelle() {
        assertEquals("bientôt", formatBuildDateFr("bientôt"))
        assertEquals("14 décembre 2026", formatBuildDateFr("2026-12-14"))
    }

    @Test
    fun reglagesAffichentLeBuildEtSonDiagnostic() {
        val source = File("src/main/java/com/axonys/ai/SettingsScreen.kt").readText()
        assertTrue(source.contains("BuildIdentity.current().label()"))
        assertTrue(source.contains("Partager le diagnostic du build"))
        assertTrue(source.contains("BuildIdentity.current().diagnosticText()"))
    }
}
