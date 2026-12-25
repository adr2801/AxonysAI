package com.axonys.ai

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

/** Cache disque de l'avatar généré (Phase 1) : lié au compte, borné. */
class AvatarDiskCacheTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    @Test
    fun fileNameIsStableAndBoundToOwnerAndArtifact() {
        val first = avatarCacheFileName("owner-a", "art-1")
        assertEquals(first, avatarCacheFileName("owner-a", "art-1"))
        assertNotEquals(first, avatarCacheFileName("owner-b", "art-1"))
        assertNotEquals(first, avatarCacheFileName("owner-a", "art-2"))
        assertTrue(requireNotNull(first).endsWith(".bin"))
    }

    @Test
    fun noCacheWithoutOwnerOrArtifact() {
        assertNull(avatarCacheFileName(null, "art-1"))
        assertNull(avatarCacheFileName("  ", "art-1"))
        assertNull(avatarCacheFileName("owner-a", "  "))
    }

    @Test
    fun artifactIdIsSanitized() {
        val name = requireNotNull(avatarCacheFileName("owner-a", "../evil/x"))
        assertFalse(name.contains("/"))
        assertFalse(name.contains(".."))
    }

    @Test
    fun writeThenReadRoundTrip() {
        val dir = tempFolder.newFolder("avatars")
        val payload = byteArrayOf(1, 2, 3, 4)
        assertTrue(writeAvatarCache(dir, "owner-a", "art-1", payload))
        assertArrayEquals(payload, readAvatarCache(dir, "owner-a", "art-1"))
        // Un autre compte ne lit jamais l'image du compte précédent.
        assertNull(readAvatarCache(dir, "owner-b", "art-1"))
        assertNull(readAvatarCache(dir, "owner-a", "art-2"))
    }

    @Test
    fun absentEntryReadsNull() {
        val dir = tempFolder.newFolder("empty")
        assertNull(readAvatarCache(dir, "owner-a", "art-absent"))
    }

    @Test
    fun oversizeRejectedBothWays() {
        val dir = tempFolder.newFolder("big")
        val tooBig = ByteArray(AVATAR_CACHE_MAX_BYTES.toInt() + 1)
        assertFalse(writeAvatarCache(dir, "owner-a", "art-1", tooBig))
        assertFalse(writeAvatarCache(dir, "owner-a", "art-1", ByteArray(0)))
        val name = requireNotNull(avatarCacheFileName("owner-a", "art-1"))
        File(dir, name).writeBytes(tooBig)
        assertNull(readAvatarCache(dir, "owner-a", "art-1"))
    }
}
