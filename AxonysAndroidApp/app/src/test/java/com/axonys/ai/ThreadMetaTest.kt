package com.axonys.ai

import org.junit.Assert.assertEquals
import org.junit.Test

class ThreadMetaTest {

    @Test
    fun mainAlwaysResolvesToAxonys() {
        assertEquals("Axonys", resolveThreadDisplayName("main", emptyMap()))
    }

    @Test
    fun iaOrCustomTitleWinsOverRawId() {
        val metas = mapOf("thread-abc123" to ThreadMeta(title = "Roadmap Q4"))
        assertEquals("Roadmap Q4", resolveThreadDisplayName("thread-abc123", metas))
    }

    @Test
    fun unknownThreadFallsBackToReadableId() {
        assertEquals("Thread abc123", resolveThreadDisplayName("thread_abc123", emptyMap()))
        // Titre vide = comme absent : identifiant lisible, jamais de blanc.
        assertEquals(
            "Thread-x",
            resolveThreadDisplayName("thread-x", mapOf("thread-x" to ThreadMeta(title = "  ")))
        )
    }

    @Test
    fun freshThreadShowsPlaceholder() {
        assertEquals(
            "Nouveau canal",
            resolveThreadDisplayName("thread-y", mapOf("thread-y" to ThreadMeta()))
        )
    }
}
