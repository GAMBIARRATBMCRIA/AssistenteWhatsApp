package br.com.assistentezap.data

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import kotlinx.coroutines.flow.Flow

@Dao
interface ContactDao {
    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(contact: ContactEntity): Long

    @Query("SELECT * FROM contact WHERE normalizedName = :normalized")
    suspend fun findByNormalized(normalized: String): List<ContactEntity>

    @Query("SELECT * FROM contact")
    suspend fun all(): List<ContactEntity>
}

@Dao
interface AliasDao {
    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(alias: AliasEntity): Long

    @Query("SELECT * FROM alias WHERE normalizedAlias = :normalized ORDER BY source = 'EXPLICIT' DESC, updatedAt DESC")
    suspend fun findByNormalized(normalized: String): List<AliasEntity>

    @Query("SELECT * FROM alias")
    suspend fun all(): List<AliasEntity>
}

@Dao
interface PhraseDao {
    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(phrase: PhraseEntity)

    @Query("SELECT * FROM phrase WHERE normalized = :normalized")
    suspend fun find(normalized: String): PhraseEntity?
}

@Dao
interface CorrectionDao {
    @Insert
    suspend fun insert(correction: CorrectionEntity): Long

    @Query("SELECT * FROM correction ORDER BY createdAt DESC")
    suspend fun all(): List<CorrectionEntity>
}

@Dao
interface MessageCacheDao {
    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(message: MessageCacheEntity)

    /** Não sobrescreve: preserva `readFlag` quando o WhatsApp reposta a mesma mensagem. */
    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insertIfAbsent(message: MessageCacheEntity): Long

    @Query("SELECT * FROM message_cache WHERE readFlag = 0 AND expiresAt > :now ORDER BY postedAt")
    suspend fun pendingNow(now: Long): List<MessageCacheEntity>

    @Query("UPDATE message_cache SET readFlag = 1 WHERE id IN (:ids)")
    suspend fun markReadMany(ids: List<String>)

    @Query("SELECT * FROM message_cache WHERE readFlag = 0 AND expiresAt > :now ORDER BY postedAt")
    fun observePending(now: Long): Flow<List<MessageCacheEntity>>

    @Query("SELECT * FROM message_cache WHERE chatKey = :chatKey AND expiresAt > :now ORDER BY postedAt DESC LIMIT :limit")
    suspend fun byChat(chatKey: String, now: Long, limit: Int): List<MessageCacheEntity>

    @Query("UPDATE message_cache SET readFlag = 1 WHERE id = :id")
    suspend fun markRead(id: String)

    @Query("DELETE FROM message_cache WHERE expiresAt <= :now")
    suspend fun deleteExpired(now: Long): Int

    /** Nomes de remetentes no cache (lidas ou não, dentro do TTL) → léxico de remetentes (PHASE_07). */
    @Query("SELECT DISTINCT senderName FROM message_cache WHERE expiresAt > :now")
    suspend fun recentSenders(now: Long): List<String>
}

@Dao
interface OperationLogDao {
    @Insert
    suspend fun insert(entry: OperationLogEntity): Long

    @Query("SELECT * FROM operation_log ORDER BY at DESC LIMIT :limit")
    suspend fun recent(limit: Int): List<OperationLogEntity>
}

@Dao
interface PhoneticDao {
    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertVariant(v: PhoneticVariantEntity): Long

    @Query("SELECT * FROM phonetic_variant")
    suspend fun variants(): List<PhoneticVariantEntity>

    @Insert
    suspend fun addEvent(e: PhoneticEventEntity): Long

    @Query("SELECT * FROM phonetic_event WHERE variantId = :variantId ORDER BY at, id")
    suspend fun events(variantId: Long): List<PhoneticEventEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertUsage(u: ContactUsageEntity)

    @Query("SELECT * FROM contact_usage")
    suspend fun usage(): List<ContactUsageEntity>

    @Query("DELETE FROM phonetic_variant")
    suspend fun clearVariants()

    @Query("DELETE FROM phonetic_event")
    suspend fun clearEvents()

    @Query("DELETE FROM contact_usage")
    suspend fun clearUsage()
}
