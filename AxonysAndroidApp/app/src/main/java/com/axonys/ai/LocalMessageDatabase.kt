package com.axonys.ai

import android.content.Context
import androidx.room.Database
import androidx.room.Entity
import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Room
import androidx.room.RoomDatabase
import kotlinx.coroutines.flow.Flow

@Entity(tableName = "messages")
data class MessageEntity(
    @androidx.room.PrimaryKey val localId: String,
    val serverId: Int? = null,
    val threadId: String,
    val userId: String,
    val text: String,
    val isUser: Boolean,
    val isError: Boolean = false,
    val imageResult: String? = null,
    // ISO serveur d'origine (ordre + affichage) : sans lui, chaque sync
    // faisait resauter les messages du bas vers le milieu du fil.
    val sentAt: String? = null,
    val timestamp: Long = System.currentTimeMillis(),
    // File d'envoi visible : 1 = en attente de connexion, à envoyer au retour
    // réseau (jamais deux fois : le flush le consomme par id).
    val pendingSend: Boolean = false
)

/**
 * Échantillon local pour le mini-modèle urgent/utile : un retour utilisateur
 * + les features du cas. 100 % appareil, par compte, effaçable (jamais envoyé
 * au serveur, jamais partagé entre comptes).
 */
@Entity(tableName = "triage_samples")
data class TriageSampleEntity(
    @androidx.room.PrimaryKey val id: String,
    val userId: String,
    val label: String,
    val title: String,
    val source: String,
    val senderDomain: String,
    val hourOfDay: Int,
    val dayOfWeek: Int,
    val createdAt: Long = System.currentTimeMillis()
)

@Dao
interface TriageSampleDao {
    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insert(sample: TriageSampleEntity)

    @Query("SELECT COUNT(*) FROM triage_samples WHERE userId = :userId")
    suspend fun countByUser(userId: String): Int

    @Query("SELECT * FROM triage_samples WHERE userId = :userId ORDER BY createdAt DESC LIMIT :limit")
    suspend fun listByUser(userId: String, limit: Int): List<TriageSampleEntity>

    @Query("DELETE FROM triage_samples WHERE userId = :userId")
    suspend fun clearByUser(userId: String)
}

@Dao
interface MessageDao {
    @Query("SELECT COUNT(*) FROM messages WHERE userId = :userId AND threadId = :threadId")
    suspend fun count(userId: String, threadId: String): Int

    @Query("SELECT * FROM messages WHERE userId = :userId AND threadId = :threadId ORDER BY timestamp ASC")
    fun observeMessages(userId: String, threadId: String): Flow<List<MessageEntity>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insert(message: MessageEntity)

    /** Upsert qui conserve le `timestamp` d'insertion d'origine : les
     *  réécritures (serverId/sentAt attribués, texte finalisé) ne déplacent
     *  plus les messages dans l'ordre Room `ORDER BY timestamp ASC`.
     *  `sentAt`, lui, suit le serveur à chaque réécriture. */
    @Query("INSERT INTO messages(localId, serverId, threadId, userId, text, isUser, isError, imageResult, sentAt, pendingSend, timestamp) VALUES(:localId, :serverId, :threadId, :userId, :text, :isUser, :isError, :imageResult, :sentAt, :pendingSend, :timestamp) ON CONFLICT(localId) DO UPDATE SET serverId=excluded.serverId, text=excluded.text, isUser=excluded.isUser, isError=excluded.isError, imageResult=excluded.imageResult, sentAt=excluded.sentAt, pendingSend=excluded.pendingSend")
    suspend fun upsertKeepTimestamp(localId: String, serverId: Int?, threadId: String, userId: String, text: String, isUser: Boolean, isError: Boolean, imageResult: String?, sentAt: String?, pendingSend: Boolean, timestamp: Long)

    @Query("DELETE FROM messages WHERE localId = :localId")
    suspend fun delete(localId: String)

    /** Suppression scopée (compte + fil) : jamais de suppression
     *  inter-comptes par localId seul. */
    @Query("DELETE FROM messages WHERE userId = :userId AND threadId = :threadId AND localId = :localId")
    suspend fun deleteById(userId: String, threadId: String, localId: String)

    /** Retire les lignes absentes d'un sync (remplace le `clearThread` +
     *  réinsertion qui ré-horodatat tout le fil). `keepIds` non vide. */
    @Query("DELETE FROM messages WHERE userId = :userId AND threadId = :threadId AND localId NOT IN (:keepIds)")
    suspend fun deleteMissing(userId: String, threadId: String, keepIds: List<String>)

    @Query("DELETE FROM messages WHERE userId = :userId AND threadId = :threadId")
    suspend fun clearThread(userId: String, threadId: String)

    @Query("DELETE FROM messages WHERE userId = :userId")
    suspend fun clearByUser(userId: String)
}

@Entity(tableName = "pending_message_deletions")
data class PendingMessageDeletionEntity(
    @androidx.room.PrimaryKey val serverId: Int,
    val userId: String,
    val threadId: String,
    val createdAt: Long = System.currentTimeMillis()
)

@Dao
interface PendingMessageDeletionDao {
    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insert(item: PendingMessageDeletionEntity)

    @Query("SELECT * FROM pending_message_deletions WHERE userId = :userId")
    suspend fun listByUser(userId: String): List<PendingMessageDeletionEntity>

    @Query("SELECT serverId FROM pending_message_deletions WHERE userId = :userId AND threadId = :threadId")
    suspend fun listServerIdsByThread(userId: String, threadId: String): List<Int>

    @Query("DELETE FROM pending_message_deletions WHERE userId = :userId AND serverId = :serverId")
    suspend fun delete(userId: String, serverId: Int)

    @Query("DELETE FROM pending_message_deletions WHERE userId = :userId")
    suspend fun clearByUser(userId: String)
}

@Database(entities = [MessageEntity::class, TriageSampleEntity::class, PendingMessageDeletionEntity::class], version = 5, exportSchema = false)
abstract class AxonysDatabase : RoomDatabase() {
    abstract fun messageDao(): MessageDao
    abstract fun triageSampleDao(): TriageSampleDao
    abstract fun pendingMessageDeletionDao(): PendingMessageDeletionDao

    companion object {
        @Volatile private var INSTANCE: AxonysDatabase? = null
        val MIGRATION_1_2 = object : androidx.room.migration.Migration(1, 2) {
            // Additive uniquement : la table messages (historiques) est intouchée.
            override fun migrate(db: androidx.sqlite.db.SupportSQLiteDatabase) {
                db.execSQL(
                    "CREATE TABLE IF NOT EXISTS `triage_samples` (" +
                        "`id` TEXT NOT NULL, `userId` TEXT NOT NULL, `label` TEXT NOT NULL, " +
                        "`title` TEXT NOT NULL, `source` TEXT NOT NULL, `senderDomain` TEXT NOT NULL, " +
                        "`hourOfDay` INTEGER NOT NULL, `dayOfWeek` INTEGER NOT NULL, " +
                        "`createdAt` INTEGER NOT NULL, PRIMARY KEY(`id`))"
                )
            }
        }

        fun get(context: Context): AxonysDatabase = INSTANCE ?: synchronized(this) {
            INSTANCE ?: Room.databaseBuilder(context, AxonysDatabase::class.java, "axonys_messages.db")
                .addMigrations(MIGRATION_1_2, MIGRATION_2_3, MIGRATION_3_4, MIGRATION_4_5)
                .fallbackToDestructiveMigrationOnDowngrade(true)
                .build().also { INSTANCE = it }
        }

        // Additive uniquement : colonne file d'envoi, défaut 0 (envoyé).
        val MIGRATION_2_3 = object : androidx.room.migration.Migration(2, 3) {
            override fun migrate(db: androidx.sqlite.db.SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE `messages` ADD COLUMN `pendingSend` INTEGER NOT NULL DEFAULT 0")
            }
        }

        // Additive uniquement : ISO serveur d'origine (ordre + affichage).
        val MIGRATION_3_4 = object : androidx.room.migration.Migration(3, 4) {
            override fun migrate(db: androidx.sqlite.db.SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE `messages` ADD COLUMN `sentAt` TEXT")
            }
        }

        // Additive uniquement : file d'attente de suppressions offline.
        val MIGRATION_4_5 = object : androidx.room.migration.Migration(4, 5) {
            override fun migrate(db: androidx.sqlite.db.SupportSQLiteDatabase) {
                db.execSQL(
                    "CREATE TABLE IF NOT EXISTS `pending_message_deletions` (" +
                        "`serverId` INTEGER NOT NULL, `userId` TEXT NOT NULL, `threadId` TEXT NOT NULL, " +
                        "`createdAt` INTEGER NOT NULL, PRIMARY KEY(`serverId`))"
                )
            }
        }
    }
}
