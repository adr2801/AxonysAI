package com.axonys.ai

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** Machines (Réglages) : profils persistés, validation https stricte,
 *  dédoublonnage par URL, garanties machine d'origine + machine courante. */
class ServerProfilesTest {

    private val defaultUrl = "https://cloud.exemple.fr"
    private val pcUrl = "https://mon-pc.montail.ts.net"

    @Test
    fun decodeSansStockageGarantitDefautEtCourante() {
        val profiles = ServerProfiles.decode(null, defaultUrl, pcUrl)
        assertEquals(2, profiles.size)
        assertEquals(ServerProfiles.DEFAULT_ID, profiles[0].id)
        assertEquals("https://cloud.exemple.fr/", profiles[0].url)
        assertEquals("https://mon-pc.montail.ts.net/", profiles[1].url)
    }

    @Test
    fun decodeConserveLeNomStockeDeLaMachineCourante() {
        val stored = ServerProfiles.encode(
            listOf(ServerProfile("id-pc", "Mon PC", pcUrl))
        )
        val profiles = ServerProfiles.decode(stored, defaultUrl, pcUrl)
        val pc = profiles.first { it.url == "https://mon-pc.montail.ts.net/" }
        assertEquals("Mon PC", pc.name)
        assertEquals("id-pc", pc.id)
    }

    @Test
    fun decodeIgnoreHttpEtDoublons() {
        val stored = ServerProfiles.encode(
            listOf(
                ServerProfile("a", "PC http", "http://mon-pc.local:8000"),
                ServerProfile("b", "PC https", pcUrl),
                ServerProfile("c", "PC https bis", "$pcUrl/")
            )
        )
        val profiles = ServerProfiles.decode(stored, defaultUrl, defaultUrl)
        assertEquals(listOf("https://cloud.exemple.fr/", "https://mon-pc.montail.ts.net/"), profiles.map { it.url })
        assertEquals("PC https", profiles[1].name)
    }

    @Test
    fun decodeIllisibleRepartDesGaranties() {
        val profiles = ServerProfiles.decode("{{pas du json", defaultUrl, defaultUrl)
        assertEquals(1, profiles.size)
        assertEquals(ServerProfiles.DEFAULT_ID, profiles[0].id)
    }

    @Test
    fun decodePlafonneALaCapacite() {
        val stored = ServerProfiles.encode(
            (1..12).map { ServerProfile("id-$it", "Machine $it", "https://m$it.exemple.fr") }
        )
        val profiles = ServerProfiles.decode(stored, defaultUrl, "https://m1.exemple.fr")
        assertEquals(ServerProfiles.MAX_PROFILES, profiles.size)
        assertEquals(ServerProfiles.DEFAULT_ID, profiles[0].id)
        assertTrue(profiles.any { it.url == "https://m1.exemple.fr/" })
    }

    @Test
    fun urlHttpsSeuleEstUtilisable() {
        assertTrue(ServerProfiles.isUsableMachineUrl("https://mon-pc.montail.ts.net"))
        assertFalse(ServerProfiles.isUsableMachineUrl("http://mon-pc.montail.ts.net"))
        assertFalse(ServerProfiles.isUsableMachineUrl("https://localhost"))
        assertFalse(ServerProfiles.isUsableMachineUrl("https://avec espace.fr"))
        assertFalse(ServerProfiles.isUsableMachineUrl("tcp://mon-pc.fr"))
        assertEquals(
            "https://mon-pc.montail.ts.net/",
            ServerProfiles.normalizedMachineUrl("https://mon-pc.montail.ts.net/api")
        )
    }

    @Test
    fun libelleDeSondeDitLaVerite() {
        assertEquals("Pas encore testée", machineProbeLabel(MachineProbeState.Unknown))
        assertEquals("Vérification…", machineProbeLabel(MachineProbeState.Probing))
        assertEquals("Joignable · agent de fond actif", machineProbeLabel(MachineProbeState.Reachable(true)))
        assertEquals("Joignable · agent de fond inactif", machineProbeLabel(MachineProbeState.Reachable(false)))
        assertEquals("Joignable", machineProbeLabel(MachineProbeState.Reachable(null)))
        assertEquals("Injoignable", machineProbeLabel(MachineProbeState.Unreachable))
    }
}
