package com.axonys.ai

import org.junit.Assert.assertEquals
import org.junit.Test

/** Catalogue de connecteurs : masquage des entrées déjà déclarées. */
class IntegrationsCatalogTest {

    private fun entry(id: String, name: String, available: Boolean = true) =
        IntegrationCatalogEntry(
            id = id, name = name, url = "https://$id.exemple.fr/mcp",
            available = available
        )

    @Test
    fun declareParNomEstMasqueInsensibleALaCasse() {
        val catalog = listOf(
            entry("github", "GitHub"),
            entry("stripe", "Stripe"),
            entry("notion", "Notion")
        )
        val available = availableCatalogEntries(catalog, listOf("github"), false)
        assertEquals(listOf("stripe", "notion"), available.map { it.id })
    }

    @Test
    fun workspaceConnecteMasqueGoogleEtIndisponiblesFiltres() {
        val catalog = listOf(
            entry("google_workspace", "Google Workspace"),
            entry("github", "GitHub"),
            entry("legacy", "Legacy", available = false)
        )
        val available = availableCatalogEntries(catalog, emptyList(), true)
        assertEquals(listOf("github"), available.map { it.id })
    }
}
