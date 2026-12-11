package br.com.assistentezap.dialog

import br.com.assistentezap.core.Evidence
import br.com.assistentezap.core.IncomingMessage
import br.com.assistentezap.core.MessageKind
import br.com.assistentezap.core.OperationResult
import br.com.assistentezap.core.OperationStatus
import br.com.assistentezap.nlu.LexiconEntry
import br.com.assistentezap.nlu.LexiconProvider
import br.com.assistentezap.nlu.Normalizer
import br.com.assistentezap.notifications.MessageStore
import br.com.assistentezap.whatsapp.WhatsAppGateway

/** Dados de demonstração da Fase 02 (sem WhatsApp). Substituídos por implementações reais nas Fases 03–05. */
class DemoLexicon : LexiconProvider {
    override fun entries() = listOf(
        LexiconEntry(-1, "Maria"), LexiconEntry(-2, "João"), LexiconEntry(-3, "Ana"), LexiconEntry(-4, "Pedro"),
    )
}

class DemoMessageStore : MessageStore {
    private fun m(id: String, from: String, text: String?, kind: MessageKind = MessageKind.TEXT, dur: Int? = null) =
        IncomingMessage(id, "demo-$from", from, false, null, kind, text, dur, 0L, null, true)

    private val all = listOf(
        m("d1", "Maria", "Oi, tudo bem? Você vai amanhã?"),
        m("d2", "Maria", null, MessageKind.VOICE, 12),
        m("d3", "João", "Estou chegando"),
    )
    private val read = HashSet<String>()

    override suspend fun pending() = all.filter { it.id !in read }
    override suspend fun fromSender(displayName: String) =
        pending().filter { Normalizer.key(it.senderName) == Normalizer.key(displayName) }
    override suspend fun markRead(ids: List<String>) { read += ids }
    fun reset() = read.clear()
}

/** Finge o envio (sucesso com evidência E2) — apenas para a demonstração. */
class DemoGateway : WhatsAppGateway {
    override suspend fun reply(chatKey: String?, contactName: String, text: String) =
        OperationResult(OperationStatus.SUCCESS, Evidence.E2)
}
