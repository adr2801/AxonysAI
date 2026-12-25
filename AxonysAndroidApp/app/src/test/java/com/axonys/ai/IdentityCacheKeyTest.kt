package com.axonys.ai

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Cache identité/Soul liés au compte : jamais de clé partagée entre comptes. */
class IdentityCacheKeyTest {

    @Test
    fun keysAreBoundToAccountAndDeterministic() {
        val a1 = identityCacheKey("compte-a")
        val a2 = identityCacheKey("compte-a")
        val b = identityCacheKey("compte-b")
        assertEquals(a1, a2)
        assertNotEquals(a1, b)
        assertTrue(a1!!.startsWith("identity_cache_v1_"))
        // L'identifiant brut du compte ne doit pas fuiter dans la clé.
        assertTrue(!a1.contains("compte-a"))
    }

    @Test
    fun pendingAndSoulKeysAreDistinctFromIdentityCache() {
        val identity = identityCacheKey("compte-a")!!
        val pending = identityPendingKey("compte-a")!!
        val soul = soulCacheKey("compte-a")!!
        assertTrue(pending.startsWith("identity_pending_v1_"))
        assertTrue(soul.startsWith("soul_cache_v1_"))
        assertNotEquals(identity, pending)
        assertNotEquals(identity, soul)
        assertNotEquals(pending, soul)
        // Même suffixe de compte, préfixes distincts.
        assertEquals(
            identity.removePrefix("identity_cache_v1_"),
            pending.removePrefix("identity_pending_v1_")
        )
    }

    @Test
    fun toneExamplesAreDistinctAndFallBackSafely() {
        val sobre = soulToneExample("sobre")
        val chaleureux = soulToneExample("chaleureux")
        val complice = soulToneExample("complice")
        assertTrue(sobre.contains("l'essentiel"))
        assertTrue(chaleureux.contains("Avec plaisir"))
        assertTrue(complice.contains("je garde le reste pour moi"))
        assertEquals(chaleureux, soulToneExample(null))
        assertEquals(chaleureux, soulToneExample("inconnu"))
        assertEquals(sobre, soulToneExample(" Sobre "))
    }

    @Test
    fun historyItemRoundTripsToProfile() {
        val profile = IdentityProfileItem(
            name = "Alfred", avatar_preset = "bibo", theme_mode = "violet",
            voice_rate = 1.2
        )
        val archived = profile.toHistoryItem(archivedAt = "2026-12-14")
        assertEquals(profile, archived.toProfile())
        assertEquals("Alfred", archived.displayName)
        assertEquals("2026-12-14", archived.archived_at)
    }

    @Test
    fun voiceCatalogSortsFrenchFirstAndDedupes() {
        val sorted = sortedVoiceCatalog(listOf(
            VoiceCatalogItem(name = "en-US-voice", locale = "en-US"),
            VoiceCatalogItem(name = "fr-FR-b", locale = "fr-FR"),
            VoiceCatalogItem(name = "fr-FR-a", locale = "fr-FR"),
            VoiceCatalogItem(name = "FR-FR-A", locale = "fr-FR"),
            VoiceCatalogItem(name = "de-DE-voice", locale = "de-DE")
        ))
        assertEquals(
            listOf("fr-FR-a", "fr-FR-b", "de-DE-voice", "en-US-voice"),
            sorted.map { it.name }
        )
    }

    @Test
    fun unknownOwnerGetsNoKey() {
        assertNull(identityCacheKey(null))
        assertNull(identityCacheKey(""))
        assertNull(identityCacheKey("   "))
        assertNull(identityPendingKey(null))
        assertNull(soulCacheKey(""))
    }
}
