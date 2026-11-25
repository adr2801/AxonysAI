package com.axonys.ai

import org.junit.Assert.assertEquals
import org.junit.Test

class NavigationJournalTest {

    @Test
    fun backFollowsVisitedHistoryInsteadOfQuitting() {
        assertEquals(1, backNavigationTarget(listOf(1, 0), 0))
        assertEquals(1, backNavigationTarget(listOf(1, 2, 1, 3), 3))
        assertEquals(1, backNavigationTarget(listOf(1, 1, 2), 2))
        assertEquals(3, backNavigationTarget(listOf(1, 3, 0), 0))
    }

    @Test
    fun backOnHomeRequestsExit() {
        assertEquals(-1, backNavigationTarget(listOf(1), 1))
        assertEquals(-1, backNavigationTarget(listOf(2, 1), 1))
    }

    @Test
    fun unknownHistoryFallsBackHome() {
        assertEquals(1, backNavigationTarget(emptyList(), 2))
    }
}
