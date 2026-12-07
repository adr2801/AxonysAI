package com.axonys.ai

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class ChatNavigationTest {

    @Test
    fun proposalJumpAccountsForChatHeaderItems() {
        assertEquals(4, chatMessageListItemIndex(3, 10, hasUndoCard = false, isLoading = false))
        assertEquals(5, chatMessageListItemIndex(2, 3, hasUndoCard = true, isLoading = false))
        assertEquals(3, chatMessageListItemIndex(2, 3, hasUndoCard = false, isLoading = true))
    }

    @Test
    fun proposalJumpRejectsMissingMessageIndexes() {
        assertNull(chatMessageListItemIndex(-1, 4, hasUndoCard = false, isLoading = false))
        assertNull(chatMessageListItemIndex(4, 4, hasUndoCard = false, isLoading = false))
    }
}
