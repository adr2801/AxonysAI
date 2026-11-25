package com.axonys.ai

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ThreadHistoryMergeTest {

    @Test
    fun emptyRemoteKeepsLocalUntouched() {
        val local = listOf(
            AxonysChatMessage(text = "Bonjour", isUser = true, id = "local-1"),
            AxonysChatMessage(text = "Salut !", isUser = false, id = "local-2")
        )
        val merged = mergeThreadHistories(local, emptyList())
        assertEquals(local, merged)
    }

    @Test
    fun nonEmptyRemoteKeepsServerOrderAndReattachesUnsynced() {
        val syncedLocal = AxonysChatMessage(text = "Ancien", isUser = true, id = "uuid-1", serverId = 7)
        val unsyncedLocal = AxonysChatMessage(text = "Pas encore envoyé ?", isUser = true, id = "uuid-2")
        val remote = listOf(
            AxonysChatMessage(text = "Ancien", isUser = true, id = "server-7", serverId = 7),
            AxonysChatMessage(text = "Réponse", isUser = false, id = "server-8", serverId = 8)
        )
        val merged = mergeThreadHistories(listOf(syncedLocal, unsyncedLocal), remote)
        assertEquals(3, merged.size)
        assertEquals("server-7", merged[0].id)
        assertEquals("server-8", merged[1].id)
        assertEquals("uuid-2", merged[2].id)
    }

    @Test
    fun transientStatesAreNotResurrected() {
        val thinking = AxonysChatMessage(text = "...", isUser = false, id = "tmp-1", isThinking = true)
        val error = AxonysChatMessage(text = "raté", isUser = false, id = "tmp-2", isError = true)
        val remote = listOf(AxonysChatMessage(text = "OK", isUser = false, id = "server-1", serverId = 1))
        val merged = mergeThreadHistories(listOf(thinking, error), remote)
        assertEquals(1, merged.size)
        assertTrue(merged.none { it.isThinking || it.isError })
    }

    @Test
    fun pendingDeletedServerIdsAreExcludedFromRemote() {
        val local = listOf(
            AxonysChatMessage(text = "Local unsynced", isUser = true, id = "uuid-unsynced")
        )
        val remote = listOf(
            AxonysChatMessage(text = "Supprimé en offline", isUser = true, id = "server-10", serverId = 10),
            AxonysChatMessage(text = "Conservé", isUser = false, id = "server-11", serverId = 11)
        )
        val merged = mergeThreadHistories(local, remote, pendingDeletedServerIds = setOf(10))
        assertEquals(2, merged.size)
        assertEquals("server-11", merged[0].id)
        assertEquals("uuid-unsynced", merged[1].id)
    }

    private fun card(id: String, createdAt: String?) = AxonysChatMessage(
        text = "", isUser = false, id = id, isAgentProposal = true,
        agentProposalId = id, agentProposalType = "task_breakdown",
        agentProposalStatus = "awaiting_confirmation",
        agentProposalCreatedAt = createdAt
    )

    private fun msg(id: String, sentAt: String?) =
        AxonysChatMessage(text = id, isUser = true, id = id, sentAt = sentAt)

    @Test
    fun datedCardInterleavesAtItsCreationInstant() {
        val messages = listOf(
            msg("m1", "2026-10-12T10:00:00Z"),
            msg("m2", "2026-10-12T12:00:00Z")
        )
        val merged = mergeChatChronological(messages, listOf(card("c1", "2026-10-12T11:00:00Z")))
        assertEquals(listOf("m1", "c1", "m2"), merged.map { it.id })
    }

    @Test
    fun undatedKeepsMessagesThenCardsLikeBefore() {
        // Locaux Room/prefs non synchronisés (sentAt null) : rendu identique
        // à l'ancien `messages + cards`, jamais de carte perdue.
        val messages = listOf(msg("m1", null), msg("m2", "pas-une-date"))
        val cards = listOf(card("c1", null), card("c2", ""))
        val merged = mergeChatChronological(messages, cards)
        assertEquals(listOf("m1", "m2", "c1", "c2"), merged.map { it.id })
    }

    @Test
    fun datedCardsNeverRiseAboveUndatedMessages() {
        // Barrière E1 : message legacy sans date + cartes datées. Sans la
        // barrière, les cartes passaient AU-DESSUS de tout le fil (« mur
        // de propositions » en haut).
        val messages = listOf(msg("m1", null), msg("m2", "2026-10-12T12:00:00Z"))
        val cards = listOf(card("c1", "2026-10-12T11:00:00Z"), card("c2", "2026-10-12T09:00:00Z"))
        val merged = mergeChatChronological(messages, cards)
        assertEquals(listOf("m1", "m2", "c1", "c2"), merged.map { it.id })
    }

    @Test
    fun localCreatedAtCountsAsADateForTheBarrier() {
        // Un message 100 % local daté n'est PAS une barrière : les cartes
        // s'intercalent normalement à leur created_at.
        val messages = listOf(
            msg("m1", "2026-10-12T10:00:00Z"),
            AxonysChatMessage(
                text = "m2", isUser = true, id = "m2",
                localCreatedAt = java.time.Instant.parse("2026-10-12T13:00:00Z").toEpochMilli()
            )
        )
        val merged = mergeChatChronological(messages, listOf(card("c1", "2026-10-12T11:00:00Z")))
        assertEquals(listOf("m1", "c1", "m2"), merged.map { it.id })
    }

    @Test
    fun tiesKeepInputOrderStably() {
        // Ex-aequo : l'ordre d'entrée gagne (le pré-tri triage des cartes
        // sert de tiebreak entre elles).
        val messages = listOf(msg("m1", "2026-10-12T10:00:00Z"))
        val cards = listOf(card("c1", "2026-10-12T10:00:00Z"), card("c2", "2026-10-12T10:00:00Z"))
        val merged = mergeChatChronological(messages, cards)
        assertEquals(listOf("m1", "c1", "c2"), merged.map { it.id })
    }

    private fun localMsg(id: String, createdAtMillis: Long?) = AxonysChatMessage(
        text = id, isUser = true, id = id, localCreatedAt = createdAtMillis
    )

    private fun remoteMsg(id: String, serverId: Int, sentAt: String?) = AxonysChatMessage(
        text = id, isUser = true, id = "server-$serverId", serverId = serverId, sentAt = sentAt
    )

    @Test
    fun agedLocalInterleavesAtItsCreationInstant() {
        // Échange 100 % local (offline jamais synchronisé) plus ancien que
        // l'historique synchronisé ensuite : il retrouve sa place au lieu
        // de rester collé en fin de fil.
        val eleven = java.time.Instant.parse("2026-10-12T11:00:00Z").toEpochMilli()
        val remote = listOf(
            remoteMsg("m1", 1, "2026-10-12T10:00:00Z"),
            remoteMsg("m2", 2, "2026-10-12T12:00:00Z")
        )
        val merged = mergeThreadHistories(listOf(localMsg("local-1", eleven)), remote)
        assertEquals(listOf("server-1", "local-1", "server-2"), merged.map { it.id })
    }

    @Test
    fun freshLocalStaysAtEnd() {
        // Sans ancre temporelle (tout frais) : comportement historique,
        // annexé en fin dans l'ordre d'origine.
        val remote = listOf(
            remoteMsg("m1", 1, "2026-10-12T10:00:00Z"),
            remoteMsg("m2", 2, "2026-10-12T12:00:00Z")
        )
        val merged = mergeThreadHistories(
            listOf(localMsg("local-1", null), localMsg("local-2", null)), remote
        )
        assertEquals(listOf("server-1", "server-2", "local-1", "local-2"), merged.map { it.id })
    }

    @Test
    fun localCreatedAtIsOrderingOnly() {
        // Hors equals/hashCode comme sentAt : deux copies ne diffèrent pas
        // pour la suppression, le distinct ou les tests.
        val base = AxonysChatMessage(text = "a", isUser = true, id = "x")
        assertEquals(base, base.copy(localCreatedAt = 123L))
        assertEquals(base.hashCode(), base.copy(localCreatedAt = 456L).hashCode())
    }
}
