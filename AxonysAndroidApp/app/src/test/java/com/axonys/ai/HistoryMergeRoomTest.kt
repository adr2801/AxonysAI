package com.axonys.ai

import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * Fusion d'historique sur vraie Room en mémoire (contrôle v15) : la PK
 * `localId` étant globale, les copies portent des ids dérivés — ce test
 * aurait échoué avec l'ancienne copie à localId constant (tout était ignoré).
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class HistoryMergeRoomTest {

    private lateinit var db: AxonysDatabase

    @Before
    fun setup() {
        db = Room.inMemoryDatabaseBuilder(
            ApplicationProvider.getApplicationContext(),
            AxonysDatabase::class.java
        ).allowMainThreadQueries().build()
    }

    @After
    fun teardown() {
        db.close()
    }

    private fun entity(
        localId: String,
        userId: String,
        text: String,
        serverId: Int? = null,
        timestamp: Long = 1000L
    ) = MessageEntity(
        localId = localId,
        serverId = serverId,
        threadId = "main",
        userId = userId,
        text = text,
        isUser = true,
        timestamp = timestamp
    )

    @Test
    fun fusionCopiesWithDerivedIdsAndDedupes() = runBlocking {
        val dao = db.messageDao()
        dao.insert(entity("local-a", "ancien", "premier message", timestamp = 1000))
        dao.insert(entity("local-b", "ancien", "message serveur", serverId = 9, timestamp = 2000))
        dao.insert(entity("local-c", "nouveau", "message serveur", serverId = 9, timestamp = 2000))
        dao.insert(entity("local-d", "nouveau", "déjà là", timestamp = 3000))

        val inserted = mergeHistoryRows(
            dao.listByUser("ancien"),
            dao.listByUser("nouveau"),
            "nouveau"
        ) { dao.insertIgnore(it) }

        // Seul « premier message » est nouveau : « message serveur » existe
        // déjà côté nouveau sous l'id serveur 9 (dédoublonnage).
        assertEquals(1, inserted)
        val after = dao.listByUser("nouveau")
        assertEquals(3, after.size)
        assertTrue(after.any { it.text == "premier message" })
        // La copie porte un localId dérivé, jamais celui de la source.
        val copied = after.single { it.text == "premier message" }
        assertEquals(mergedLocalId("local-a", "nouveau"), copied.localId)
        // L'ancien seau est intact tant que la fusion n'est pas confirmée par
        // l'appelant (vidage seulement après vérification).
        assertEquals(2, dao.listByUser("ancien").size)
        // Idempotent : rejouer la fusion n'insère rien de plus.
        val again = mergeHistoryRows(
            dao.listByUser("ancien"),
            dao.listByUser("nouveau"),
            "nouveau"
        ) { dao.insertIgnore(it) }
        assertEquals(0, again)
        assertEquals(3, dao.listByUser("nouveau").size)
    }
}
