package br.com.assistentezap.data

import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey

@Entity(tableName = "contact", indices = [Index("normalizedName")])
data class ContactEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val displayName: String,
    val normalizedName: String,
    val phoneticKey: String?,
    val whatsappChatKey: String?,
)

@Entity(tableName = "alias", indices = [Index("normalizedAlias")])
data class AliasEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val alias: String,
    val normalizedAlias: String,
    val contactId: Long,
    /** EXPLICIT | LEARNED */
    val source: String,
    val confidence: Float,
    val updatedAt: Long,
)

@Entity(tableName = "phrase")
data class PhraseEntity(
    @PrimaryKey val normalized: String,
    val intent: String,
    val count: Int,
    val lastUsed: Long,
)

@Entity(tableName = "correction")
data class CorrectionEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val heard: String,
    val meant: String,
    val kind: String,
    val createdAt: Long,
)

/** textEnc: AES-GCM via [SecureStore]; expira em expiresAt (TTL). */
@Entity(tableName = "message_cache", indices = [Index("chatKey"), Index("expiresAt")])
data class MessageCacheEntity(
    @PrimaryKey val id: String,
    val chatKey: String,
    val senderName: String,
    val kind: String,
    val textEnc: ByteArray?,
    val postedAt: Long,
    val readFlag: Boolean,
    val expiresAt: Long,
) {
    override fun equals(other: Any?): Boolean =
        other is MessageCacheEntity && id == other.id && chatKey == other.chatKey &&
            senderName == other.senderName && kind == other.kind &&
            textEnc.contentEquals(other.textEnc) && postedAt == other.postedAt &&
            readFlag == other.readFlag && expiresAt == other.expiresAt

    override fun hashCode(): Int = id.hashCode()
}

/** Sem conteúdo de mensagens. */
@Entity(tableName = "operation_log")
data class OperationLogEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val type: String,
    val status: String,
    val evidence: String,
    val reason: String?,
    val at: Long,
)
