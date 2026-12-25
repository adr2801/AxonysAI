package com.axonys.ai

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Test

/** Diagnostic historique 14/12 : identité stable et clés de fusion déterministes. */
class HistoryIdentityTest {

    @Test
    fun connectedAccountWinsOverRememberedAndLegacy() {
        assertEquals(
            "google-actuel",
            resolveLocalOwnerId("google-actuel", "google-memorise", "user_default")
        )
    }

    @Test
    fun disconnectedReadsRememberedAccountBucket() {
        // Recette 2 du diagnostic : déconnecté, même seau qu'en ligne.
        assertEquals(
            "google-memorise",
            resolveLocalOwnerId(null, "google-memorise", "user_default")
        )
        assertEquals(
            "google-memorise",
            resolveLocalOwnerId(" ", "google-memorise", null)
        )
    }

    @Test
    fun anonymousBucketOnlyBeforeAnyConnection() {
        assertEquals("device-uuid", resolveLocalOwnerId(null, null, "device-uuid"))
        assertEquals("user_default", resolveLocalOwnerId(null, null, null))
        assertEquals("user_default", resolveLocalOwnerId(null, " ", ""))
    }

    @Test
    fun mergeKeyPrefersServerIdThenFingerprint() {
        assertEquals("s:42", historyMergeKey(42, "main", null, 1000L, "salut"))
        // Même contenu+horodatage = même empreinte (doublon inter-seaux détecté).
        assertEquals(
            historyMergeKey(null, "main", "2026-12-14T10:00:00Z", 1L, "salut"),
            historyMergeKey(null, "main", "2026-12-14T10:00:00Z", 999L, "salut")
        )
        assertNotEquals(
            historyMergeKey(null, "main", null, 1000L, "salut"),
            historyMergeKey(null, "main", null, 1000L, "autre texte")
        )
        assertNotEquals(
            historyMergeKey(null, "main", null, 1000L, "salut"),
            historyMergeKey(null, "autre-fil", null, 1000L, "salut")
        )
    }
}
