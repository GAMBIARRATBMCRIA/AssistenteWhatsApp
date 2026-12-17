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

/**
 * Memória fonética individual (PHONETIC_MEMORY.md): como ESTE usuário costuma ser transcrito ao dizer o nome de um contato.
 * Uma linha por (contato, forma ouvida). Só `VALIDATED` influencia a recuperação de candidatos; nunca autoriza envio.
 * Sem texto de mensagem: só o trecho da fala que nomeava o contato.
 */
@Entity(tableName = "phonetic_variant", indices = [Index(value = ["contactId", "compactKey"], unique = true)])
data class PhoneticVariantEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    /** `contact.id` (> 0). Ids sintéticos (remetentes fora da agenda, conversa própria) nunca são guardados. */
    val contactId: Long,
    /** Nome cadastrado quando a associação nasceu; se o contato for renomeado, a variante deixa de valer. */
    val registeredName: String,
    val registeredKey: String,
    /** Forma ouvida normalizada, palavras separadas por espaço. */
    val heardKey: String,
    /** [heardKey] sem espaços: a segmentação do ASR não cria variantes diferentes. */
    val compactKey: String,
    /** Última transcrição bruta do ASR (grafia original). */
    val rawHeard: String,
    /** OBSERVED (provisória, sem efeito) | VALIDATED | SUSPENDED */
    val status: String,
    /** Primeira evidência: CONFIRMATION | CORRECTION | RETRY */
    val origin: String,
    val confirmations: Int,
    val corrections: Int,
    val retries: Int,
    /** Ocasiões independentes (separadas por ≥ 1 h) com evidência desde o último reinício. */
    val episodes: Int,
    val rejections: Int,
    /** Vezes em que a variante propôs o contato e o usuário aceitou. NÃO conta como evidência. */
    val uses: Int,
    val firstSeenAt: Long,
    val lastEvidenceAt: Long,
    val lastUsedAt: Long?,
    val validatedAt: Long?,
    val suspendedAt: Long?,
    val suspendReason: String?,
)

/** Histórico de uma variante (auditoria): nunca lido pela política de decisão. */
@Entity(tableName = "phonetic_event", indices = [Index("variantId")])
data class PhoneticEventEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val variantId: Long,
    /** CONFIRMED | CORRECTED | RETRY | USED | REJECTED | VALIDATED | SUSPENDED */
    val kind: String,
    /** Intenção em curso (contexto), sem texto de mensagem. */
    val intent: String?,
    val at: Long,
)

/** Uso recente do contato com decaimento exponencial: [weight] vale em [updatedAt]. Só ordena candidatos. */
@Entity(tableName = "contact_usage")
data class ContactUsageEntity(
    @PrimaryKey val contactId: Long,
    val weight: Float,
    val updatedAt: Long,
)
