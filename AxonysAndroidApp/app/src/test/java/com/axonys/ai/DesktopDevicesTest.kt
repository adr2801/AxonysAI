package com.axonys.ai

import com.google.gson.Gson
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** PC distant (phase 5) : logique pure + désérialisation des DTO. */
class DesktopDevicesTest {

    @Test
    fun codeAppairageSixChiffresSeulement() {
        assertTrue(isValidDesktopPairCode("123456"))
        assertTrue(isValidDesktopPairCode(" 123456 "))
        assertFalse(isValidDesktopPairCode("12345"))
        assertFalse(isValidDesktopPairCode("1234567"))
        assertFalse(isValidDesktopPairCode("12a456"))
        assertFalse(isValidDesktopPairCode(""))
    }

    @Test
    fun libellesStatutsOrdre() {
        assertEquals("En attente de confirmation sur le PC", desktopOrderStatusLabel("pending"))
        assertEquals("Terminé", desktopOrderStatusLabel("completed"))
        assertEquals("Refusé sur le PC", desktopOrderStatusLabel("denied"))
        assertEquals("inconnu", desktopOrderStatusLabel("inconnu"))
    }

    @Test
    fun statutsTerminauxOrdreArretentLePolling() {
        assertTrue(isTerminalDesktopOrderStatus("completed"))
        assertTrue(isTerminalDesktopOrderStatus("failed"))
        assertTrue(isTerminalDesktopOrderStatus("denied"))
        assertTrue(isTerminalDesktopOrderStatus("cancelled"))
        assertTrue(isTerminalDesktopOrderStatus("expired"))
        assertTrue(isTerminalDesktopOrderStatus(" Completed "))
        assertFalse(isTerminalDesktopOrderStatus("pending"))
        assertFalse(isTerminalDesktopOrderStatus("running"))
        assertFalse(isTerminalDesktopOrderStatus(""))
        assertFalse(isTerminalDesktopOrderStatus("inconnu"))
    }

    @Test
    fun texteStatutOrdreAvecSortieBornee() {
        assertEquals("Ordre : Terminé\npropre", desktopOrderStatusText("completed", "propre"))
        assertEquals("Ordre : Terminé", desktopOrderStatusText("completed", "  "))
        assertEquals("Ordre : Terminé", desktopOrderStatusText("completed", null))
        val longOutput = "x".repeat(3000)
        val bounded = desktopOrderStatusText("completed", longOutput)
        assertTrue(bounded.startsWith("Ordre : Terminé\n"))
        assertTrue(bounded.endsWith("… (sortie tronquée sur le PC)"))
        assertEquals(2000, bounded.lines()[1].length)
        assertEquals(
            "Ordre : En cours sur le PC…\nsortie\n… (sortie tronquée sur le PC)",
            desktopOrderStatusText("running", "sortie", outputTruncated = true)
        )
    }

    @Test
    fun reponseAppareilsSeDeserialise() {
        val json = """{"devices":[{"id":"dev-1","name":"PC bureau","platform":"linux","status":"active","paired_at":"2026-12-22T11:00:00Z","last_seen_at":null,"revoked_at":null}]}"""
        val parsed = Gson().fromJson(json, DesktopDevicesResponse::class.java)
        assertEquals(1, parsed.devices.size)
        assertEquals("dev-1", parsed.devices[0].id)
        assertEquals("active", parsed.devices[0].status)
        assertEquals("2026-12-22T11:00:00Z", parsed.devices[0].paired_at)
    }

    @Test
    fun reponseOrdreSeDeserialise() {
        val json = """{"id":"ord-1","device_id":"dev-1","workspace_path":"/home/u/projet","command":"git status","output":"propre","output_truncated":false,"status":"completed","exit_code":0,"created":true}"""
        val parsed = Gson().fromJson(json, DesktopOrderResponse::class.java)
        assertEquals("completed", parsed.status)
        assertEquals(0, parsed.exit_code)
        assertEquals("propre", parsed.output)
        assertEquals(false, parsed.output_truncated)
    }
}
