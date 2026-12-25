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
    val fileResult: String? = null,
    // Grille des options d'avatar générées du message (Phase 1, Room v8).
    val avatarOptions: String? = null,
    // ISO serveur d'origine (ordre + affichage) : sans lui, chaque sync
    // faisait resauter les messages du bas vers le milieu du fil.
    val sentAt: String? = null,
    val timestamp: Long = System.currentTimeMillis(),
    // File d'envoi visible : 1 = en attente de connexion, à envoyer au retour
    // réseau (jamais deux fois : le flush le consomme par id).
    val pendingSend: Boolean = false,
    // Statut terminal cloud conservé localement (null pour l'historique ancien).
    val completionStatus: String? = null,
    val proactiveId: String? = null,
    val proactiveBand: String? = null,
    val proactiveSource: String? = null,
    val proactiveSignalAt: String? = null,
    val proactiveStatus: String? = null,
    val proactiveReason: String? = null,
    val proactiveProposalId: String? = null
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

    /** Fusion d'historique (diagnostic 14/12) : total et lignes d'un seau. */
    @Query("SELECT COUNT(*) FROM messages WHERE userId = :userId")
    suspend fun countByUser(userId: String): Int

    @Query("SELECT * FROM messages WHERE userId = :userId ORDER BY timestamp ASC")
    suspend fun listByUser(userId: String): List<MessageEntity>

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insertIgnore(message: MessageEntity): Long

    @Query("SELECT * FROM messages WHERE userId = :userId AND threadId = :threadId ORDER BY timestamp ASC")
    fun observeMessages(userId: String, threadId: String): Flow<List<MessageEntity>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insert(message: MessageEntity)

    /** Upsert qui conserve le `timestamp` d'insertion d'origine : les
     *  réécritures (serverId/sentAt attribués, texte finalisé) ne déplacent
     *  plus les messages dans l'ordre Room `ORDER BY timestamp ASC`.
     *  `sentAt`, lui, suit le serveur à chaque réécriture. */
    @Query("INSERT INTO messages(localId, serverId, threadId, userId, text, isUser, isError, imageResult, fileResult, avatarOptions, sentAt, pendingSend, completionStatus, proactiveId, proactiveBand, proactiveSource, proactiveSignalAt, proactiveStatus, proactiveReason, proactiveProposalId, timestamp) VALUES(:localId, :serverId, :threadId, :userId, :text, :isUser, :isError, :imageResult, :fileResult, :avatarOptions, :sentAt, :pendingSend, :completionStatus, :proactiveId, :proactiveBand, :proactiveSource, :proactiveSignalAt, :proactiveStatus, :proactiveReason, :proactiveProposalId, :timestamp) ON CONFLICT(localId) DO UPDATE SET serverId=excluded.serverId, text=excluded.text, isUser=excluded.isUser, isError=excluded.isError, imageResult=excluded.imageResult, fileResult=excluded.fileResult, avatarOptions=excluded.avatarOptions, sentAt=excluded.sentAt, pendingSend=excluded.pendingSend, completionStatus=excluded.completionStatus, proactiveId=excluded.proactiveId, proactiveBand=excluded.proactiveBand, proactiveSource=excluded.proactiveSource, proactiveSignalAt=excluded.proactiveSignalAt, proactiveStatus=excluded.proactiveStatus, proactiveReason=excluded.proactiveReason, proactiveProposalId=excluded.proactiveProposalId")
    suspend fun upsertKeepTimestamp(localId: String, serverId: Int?, threadId: String, userId: String, text: String, isUser: Boolean, isError: Boolean, imageResult: String?, fileResult: String?, avatarOptions: String?, sentAt: String?, pendingSend: Boolean, completionStatus: String?, proactiveId: String? = null, proactiveBand: String? = null, proactiveSource: String? = null, proactiveSignalAt: String? = null, proactiveStatus: String? = null, proactiveReason: String? = null, proactiveProposalId: String? = null, timestamp: Long)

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

/**
 * Fusion d'un seau source dans le seau cible (diagnostic historique, contrôle
 * v15) : chaque copie reçoit un `localId` **dérivé nouveau** — la PK étant
 * globale, recopier le même id entrait en collision avec la ligne source
 * elle-même et tout était ignoré. Dédoublonnage par id serveur puis
 * empreinte ; retourne le nombre de lignes réellement insérées (rowId != -1).
 */
suspend fun mergeHistoryRows(
    olds: List<MessageEntity>,
    existing: List<MessageEntity>,
    targetUserId: String,
    insert: suspend (MessageEntity) -> Long
): Int {
    val keys = existing.mapTo(mutableSetOf()) {
        historyMergeKey(it.serverId, it.threadId, it.sentAt, it.timestamp, it.text)
    }
    var inserted = 0
    for (old in olds) {
        val key = historyMergeKey(old.serverId, old.threadId, old.sentAt, old.timestamp, old.text)
        if (key in keys) continue
        keys += key
        val rowId = insert(
            old.copy(
                userId = targetUserId,
                localId = mergedLocalId(old.localId, targetUserId)
            )
        )
        if (rowId != -1L) inserted++
    }
    return inserted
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

@Database(entities = [MessageEntity::class, TriageSampleEntity::class, PendingMessageDeletionEntity::class], version = 9, exportSchema = false)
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
                .addMigrations(MIGRATION_1_2, MIGRATION_2_3, MIGRATION_3_4, MIGRATION_4_5, MIGRATION_5_6, MIGRATION_6_7, MIGRATION_7_8, MIGRATION_8_9)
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

        // Additive : mémorise qu'un texte partiel est interrompu ou tronqué.
        val MIGRATION_5_6 = object : androidx.room.migration.Migration(5, 6) {
            override fun migrate(db: androidx.sqlite.db.SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE `messages` ADD COLUMN `completionStatus` TEXT")
            }
        }
        val MIGRATION_6_7 = object : androidx.room.migration.Migration(6, 7) {
            override fun migrate(db: androidx.sqlite.db.SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE `messages` ADD COLUMN `fileResult` TEXT")
            }
        }
        // Additive : grille des options d'avatar générées du message (Phase 1).
        val MIGRATION_7_8 = object : androidx.room.migration.Migration(7, 8) {
            override fun migrate(db: androidx.sqlite.db.SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE `messages` ADD COLUMN `avatarOptions` TEXT")
            }
        }
        // Additif : provenance des messages proactifs (aucune ligne existante
        // n'est déplacée ni supprimée ; les messages ordinaires restent NULL).
        val MIGRATION_8_9 = object : androidx.room.migration.Migration(8, 9) {
            override fun migrate(db: androidx.sqlite.db.SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE `messages` ADD COLUMN `proactiveId` TEXT")
                db.execSQL("ALTER TABLE `messages` ADD COLUMN `proactiveBand` TEXT")
                db.execSQL("ALTER TABLE `messages` ADD COLUMN `proactiveSource` TEXT")
                db.execSQL("ALTER TABLE `messages` ADD COLUMN `proactiveSignalAt` TEXT")
                db.execSQL("ALTER TABLE `messages` ADD COLUMN `proactiveStatus` TEXT")
                db.execSQL("ALTER TABLE `messages` ADD COLUMN `proactiveReason` TEXT")
                db.execSQL("ALTER TABLE `messages` ADD COLUMN `proactiveProposalId` TEXT")
            }
        }
    }
}
