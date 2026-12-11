package br.com.assistentezap.notifications

import br.com.assistentezap.core.Event
import br.com.assistentezap.core.EventBus
import br.com.assistentezap.diagnostics.Logger
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch

/**
 * Liga listener → parser → armazenamento/eventos. Sem Android. Nunca registra conteúdo em log.
 * Mantém o mapa chave-de-notificação → chamada para detectar o fim da ligação.
 */
class MessageIngestor(
    private val sink: MessageSink,
    private val bus: EventBus,
    private val calls: CallTracker,
    private val scope: CoroutineScope,
) {
    private val seen = HashSet<String>()

    fun onPosted(raw: RawNotification): ParseResult {
        val r = NotificationParser.parse(raw)
        Logger.d("Shape", NotificationShape.describe(raw) + " → " + when (r) {
            is ParseResult.Messages -> "msgs:" + r.list.joinToString(",") { it.kind.name + (if (it.isGroup) "/g" else "") }
            is ParseResult.Call -> "call(numberOnly=${r.event.isNumberOnly})"
            is ParseResult.Ignored -> "ignored:${r.reason}"
        })
        when (r) {
            is ParseResult.Messages -> {
                val fresh = synchronized(seen) { r.list.filter { seen.add(it.id) } }
                if (fresh.isEmpty()) return r
                scope.launch {
                    runCatching { sink.ingest(fresh) }.onFailure { Logger.e("Ingest", "falha ao gravar mensagens", it) }
                    fresh.forEach { bus.publish(Event.MessageArrived(it)) }
                }
                Logger.d("Ingest", "mensagens novas: ${fresh.size}")
            }
            is ParseResult.Call -> {
                if (calls.ringing(raw.key, r.event)) bus.publish(Event.CallRinging(r.event))
                Logger.d("Ingest", "chamada tocando (número apenas=${r.event.isNumberOnly})")
            }
            is ParseResult.Ignored -> Logger.d("Ingest", "ignorada: ${r.reason}")
        }
        return r
    }

    fun onRemoved(key: String) {
        calls.ended(key)?.let { bus.publish(Event.CallEnded(it)); Logger.d("Ingest", "chamada encerrada") }
        bus.publish(Event.NotificationRemoved(key))
    }
}
