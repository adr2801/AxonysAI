package com.axonys.ai

import org.junit.Assert.assertEquals
import org.junit.Test

/** Contrats de présentation des brouillons Workspace (pur, sans UI). */
class DraftPresentationTest {

    @Test
    fun unBrouillonPrepareOuValideResteNonEnvoye() {
        assertEquals("Non envoyé", workspaceDraftStatusLabel("prepared"))
        assertEquals("Non envoyé", workspaceDraftStatusLabel("confirmed"))
    }

    @Test
    fun seulUnHorodatageDenvoiAfficheEnvoye() {
        assertEquals(
            "Envoyé",
            workspaceDraftStatusLabel("confirmed", "2026-12-08T10:00:00Z")
        )
    }

    @Test
    fun unBrouillonAbandonneNaffichePasNonEnvoye() {
        assertEquals("Abandonné", workspaceDraftStatusLabel("discarded"))
    }

    @Test
    fun unBrouillonDiscardePuisEnvoyeResteEnvoye() {
        // Le serveur ne devrait pas produire cet état ; si l'horodatage existe,
        // l'état « envoyé » doit primer pour ne pas mentir à l'utilisateur.
        assertEquals(
            "Envoyé",
            workspaceDraftStatusLabel("discarded", "2026-12-08T10:00:00Z")
        )
    }
}
