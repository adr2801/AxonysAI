package com.axonys.ai

import com.google.gson.Gson
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ProactiveMessageModelsTest {
    @Test
    fun historyAndNotificationDecodeProactiveLinksAdditively() {
        val history = Gson().fromJson(
            """{"history":[{"id":42,"text":"Échéance proche","isUser":false,"proactiveId":"p-1","proactiveBand":"high","proactiveSource":"task_due","proactiveSignalAt":"2026-12-21T08:00:00Z","proactiveStatus":"open","proactiveReason":"Échéance demain","proactiveProposalId":"proposal-1"}]}""",
            HistoryResponse::class.java
        ).history.single()
        assertEquals("p-1", history.proactiveId)
        assertEquals("task_due", history.proactiveSource)
        assertEquals("Échéance demain", history.proactiveReason)
        assertEquals("open", history.proactiveStatus)

        val notification = Gson().fromJson(
            """{"id":"n-1","type":"proactive_message","title":"Échéance","message":"À relire","proactive_message_id":"p-1"}""",
            AgentNotificationItem::class.java
        )
        assertEquals("p-1", notification.proactive_message_id)
        assertEquals("Gmail", proactiveSourceLabel("gmail"))
        assertEquals("Tâches Axonys", proactiveSourceLabel("task_due"))
        assertNull(proactiveSourceLabel("unknown_internal_key"))
    }

    @Test
    fun targetIndexUsesProactiveIdAndLazyListOffsetAccountsForLeadingItems() {
        val messages = listOf(
            AxonysChatMessage(text = "ordinaire"),
            AxonysChatMessage(text = "lié", proactiveId = "p-2")
        )
        val firstTarget = listOf(
            AxonysChatMessage(text = "lié", proactiveId = "p-1"),
            AxonysChatMessage(text = "ordinaire")
        )
        assertEquals(1, proactiveMessageIndex(messages, "p-2"))
        assertEquals(0, proactiveMessageIndex(firstTarget, "p-1"))
        assertNull(proactiveMessageIndex(messages, "missing"))
        assertEquals(
            4,
            chatMessageListItemIndex(
                messageIndex = 1,
                messageCount = messages.size,
                hasUndoCard = true,
                isLoading = false
            )
        )
    }

    @Test
    fun proactiveMetadataParticipatesInMessageEquality() {
        val base = AxonysChatMessage(text = "même texte", proactiveId = "p-1")
        assertNotEquals(base, base.copy(proactiveStatus = "read"))
        assertTrue(base.copy(proactiveStatus = "open") != base)
    }

    @Test
    fun notificationOwnerMismatchCannotTargetAnotherAccountsHistory() {
        assertTrue(notificationIntentOwnerMatches(null, "owner-a"))
        assertTrue(notificationIntentOwnerMatches("owner-a", "owner-a"))
        assertFalse(notificationIntentOwnerMatches("owner-a", "owner-b"))
        assertFalse(notificationIntentOwnerMatches("owner-a", null))
    }

    @Test
    fun proactiveNotificationIsTapOnlyButOtherProposalActionsRemain() {
        val ordinary = AgentNotificationItem(
            id = "n-1", type = "proposal", title = "Titre", message = "Corps",
            proposal_id = "proposal-1"
        )
        val proactive = ordinary.copy(proactive_message_id = "proactive-1")
        assertTrue(canShowNotificationProposalActions(ordinary))
        assertFalse(canShowNotificationProposalActions(proactive))
    }
}
