package br.com.assistentezap.notifications

import br.com.assistentezap.core.IncomingMessage
import br.com.assistentezap.data.MessageCacheDao
import br.com.assistentezap.data.MessageCacheEntity
import br.com.assistentezap.data.SecureStore
import br.com.assistentezap.diagnostics.Logger
import br.com.assistentezap.nlu.Normalizer

/** Cache de mensagens com TTL; texto cifrado com chave do Keystore (TD-13). Implementação real do [MessageStore]. */
class RoomMessageStore(
    private val dao: MessageCacheDao,
    private val secure: SecureStore,
    private val retentionMs: suspend () -> Long,
    private val clock: () -> Long = System::currentTimeMillis,
) : MessageStore, MessageSink {

    override suspend fun ingest(messages: List<IncomingMessage>) {
        val now = clock()
        val expires = now + retentionMs()
        dao.deleteExpired(now)
        for (m in messages) {
            dao.insertIfAbsent(
                MessageCacheEntity(
                    id = m.id, chatKey = m.chatKey, senderName = m.senderName, kind = m.kind.name,
                    textEnc = secure.encryptString(MessageCodec.encode(m)), postedAt = m.postedAt,
                    readFlag = false, expiresAt = expires,
                ),
            )
        }
    }

    override suspend fun pending(): List<IncomingMessage> = dao.pendingNow(clock()).mapNotNull(::toMessage)

    override suspend fun fromSender(displayName: String): List<IncomingMessage> {
        val key = Normalizer.key(displayName)
        val firstName = key.substringBefore(' ')
        return pending().filter {
            val s = Normalizer.key(it.senderName)
            s == key || s.substringBefore(' ') == firstName && (s == firstName || key == firstName)
        }
    }

    override suspend fun markRead(ids: List<String>) {
        if (ids.isNotEmpty()) dao.markReadMany(ids)
    }

    private fun toMessage(e: MessageCacheEntity): IncomingMessage? = try {
        MessageCodec.decode(e.id, e.chatKey, e.senderName, e.kind, e.postedAt, e.textEnc?.let(secure::decryptString))
    } catch (t: Exception) {
        Logger.w("Store", "mensagem ilegível descartada", t); null
    }
}

/** Alterna entre dados de demonstração e reais conforme o ajuste `demoMode` (lido a cada chamada). */
class SwitchingMessageStore(
    private val demo: MessageStore,
    private val real: MessageStore,
    private val isDemo: () -> Boolean,
) : MessageStore {
    private fun cur() = if (isDemo()) demo else real
    override suspend fun pending() = cur().pending()
    override suspend fun fromSender(displayName: String) = cur().fromSender(displayName)
    override suspend fun markRead(ids: List<String>) = cur().markRead(ids)
}
