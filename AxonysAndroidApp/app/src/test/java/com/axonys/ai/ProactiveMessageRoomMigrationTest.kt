package com.axonys.ai

import androidx.sqlite.db.SupportSQLiteDatabase
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.lang.reflect.Proxy

class ProactiveMessageRoomMigrationTest {
    @Test
    fun migration8To9IsAdditiveAndKeepsExistingMessageColumnsUntouched() {
        val statements = mutableListOf<String>()
        val database = Proxy.newProxyInstance(
            SupportSQLiteDatabase::class.java.classLoader,
            arrayOf(SupportSQLiteDatabase::class.java)
        ) { _, method, args ->
            if (method.name == "execSQL") {
                statements += args?.firstOrNull() as? String ?: ""
            }
            when (method.returnType) {
                java.lang.Boolean.TYPE -> false
                java.lang.Integer.TYPE -> 0
                java.lang.Long.TYPE -> 0L
                else -> null
            }
        } as SupportSQLiteDatabase

        AxonysDatabase.MIGRATION_8_9.migrate(database)

        assertEquals(7, statements.size)
        assertTrue(statements.all {
            it.startsWith("ALTER TABLE `messages` ADD COLUMN ") && it.endsWith(" TEXT")
        })
        assertEquals(
            listOf(
                "proactiveId", "proactiveBand", "proactiveSource",
                "proactiveSignalAt", "proactiveStatus", "proactiveReason",
                "proactiveProposalId"
            ),
            statements.map { it.substringAfter("ADD COLUMN `").substringBefore("`") }
        )
    }
}
