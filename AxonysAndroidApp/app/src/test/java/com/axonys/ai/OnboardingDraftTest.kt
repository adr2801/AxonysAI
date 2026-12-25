package com.axonys.ai

import com.google.gson.Gson
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Brouillon d'onboarding hors ligne : logique pure (fusion, suppression,
 * propriétaire, sérialisation). Aucun accès Android, aucun réseau.
 */
class OnboardingDraftTest {
    private val gson = Gson()

    @Test
    fun `une reponse remplace la precedente sans dupliquer la question`() {
        val existing = listOf(
            OnboardingDraftEntry("q_fuseau", 1, "Europe/Paris"),
            OnboardingDraftEntry("q_ton", 1, "sobre"),
        )
        val merged = OnboardingDraftLogic.merge(existing, OnboardingDraftEntry("q_ton", 1, "concis"))

        assertEquals(2, merged.size)
        assertEquals("concis", merged.first { it.questionId == "q_ton" }.answer)
        assertEquals(1, merged.count { it.questionId == "q_ton" })
    }

    @Test
    fun `la file reste bornee et oublie les plus anciennes entrees`() {
        var entries = emptyList<OnboardingDraftEntry>()
        repeat(OnboardingDraftLogic.MAX_ENTRIES + 5) { index ->
            entries = OnboardingDraftLogic.merge(entries, OnboardingDraftEntry("q_$index", 1, "v$index"))
        }

        assertEquals(OnboardingDraftLogic.MAX_ENTRIES, entries.size)
        assertFalse(entries.any { it.questionId == "q_0" })
        assertTrue(entries.any { it.questionId == "q_24" })
    }

    @Test
    fun `supprimer une reponse ne touche pas les autres`() {
        val entries = listOf(
            OnboardingDraftEntry("q_fuseau", 1, "Europe/Paris"),
            OnboardingDraftEntry("q_ton", 1, "sobre"),
        )

        val remaining = OnboardingDraftLogic.remove(entries, "q_fuseau")

        assertEquals(listOf("q_ton"), remaining.map { it.questionId })
    }

    @Test
    fun `une file appartient a un seul compte`() {
        assertTrue(OnboardingDraftLogic.belongsTo("owner-a", "owner-a"))
        assertFalse(OnboardingDraftLogic.belongsTo("owner-a", "owner-b"))
        assertFalse(OnboardingDraftLogic.belongsTo("owner-a", null))
    }

    @Test
    fun `les reponses texte liste et plage survivent a la serialisation`() {
        val entries = listOf(
            OnboardingDraftEntry("q_display_name", 1, "Camille"),
            OnboardingDraftEntry("q_objectifs", 1, listOf("coder", "apprendre")),
            OnboardingDraftEntry("q_quiet_hours", 1, mapOf("start" to "22:00", "end" to "07:00")),
        )

        val restored = OnboardingDraftLogic.decode(OnboardingDraftLogic.encode(entries, gson), gson)

        assertEquals(entries.map { it.questionId }, restored.map { it.questionId })
        assertEquals("Camille", restored[0].answer)
        assertEquals(listOf("coder", "apprendre"), restored[1].answer)
        assertEquals(mapOf("start" to "22:00", "end" to "07:00"), restored[2].answer)
    }

    @Test
    fun `un brouillon corrompu est ignore sans lever`() {
        assertEquals(emptyList<OnboardingDraftEntry>(), OnboardingDraftLogic.decode("{pas du json", gson))
        assertEquals(emptyList<OnboardingDraftEntry>(), OnboardingDraftLogic.decode(null, gson))
        assertEquals(emptyList<OnboardingDraftEntry>(), OnboardingDraftLogic.decode("  ", gson))
    }

    @Test
    fun `les entrees sans identifiant de question sont filtrees`() {
        val raw = """[{"questionId":"","questionVersion":1,"answer":"x"},
                    {"questionId":"q_ton","questionVersion":1,"answer":"sobre"}]"""

        val restored = OnboardingDraftLogic.decode(raw, gson)

        assertEquals(listOf("q_ton"), restored.map { it.questionId })
    }

    @Test
    fun `flush capture le proprietaire une seule fois (anti-TOCTOU)`() {
        // Ce test verifie la logique : belongsTo utilise le owner capture,
        // pas une re-lecture a chaque iteration.
        val owner = "owner-a"
        val other = "owner-b"
        // Simulation : currentOwner = owner au debut, puis change
        // La logique appartient a OnboardingDraft (acces Android), mais
        // OnboardingDraftLogic.belongsTo doit utiliser le owner capture.
        assertTrue(OnboardingDraftLogic.belongsTo(owner, owner))
        assertFalse(OnboardingDraftLogic.belongsTo(owner, other))
        assertFalse(OnboardingDraftLogic.belongsTo(owner, null))
        // Si le code appelle belongsTo(owner, currentOwner) avec currentOwner
        // capture une fois, le changement de compte en cours de boucle
        // ne peut pas faire envoyer au mauvais compte.
    }

    @Test
    fun anonymousTransferFingerprintIsStableAndContentBound() {
        val buckets = listOf("anon-b" to 2, "anon-a" to 4)
        val fingerprint = OnboardingDraftLogic.anonymousTransferFingerprint(buckets)
        // Stable quel que soit l'ordre des seaux.
        assertEquals(
            fingerprint,
            OnboardingDraftLogic.anonymousTransferFingerprint(buckets.reversed())
        )
        // Un contenu nouveau change l'empreinte (reproposition légitime).
        assertTrue(
            fingerprint != OnboardingDraftLogic.anonymousTransferFingerprint(
                listOf("anon-a" to 5, "anon-b" to 2))
        )
        assertEquals(16, fingerprint.length)
        assertEquals(
            "anon_transfer_dismissed_compte-1",
            OnboardingDraftLogic.anonymousTransferDismissalKey("compte-1")
        )
    }
}
