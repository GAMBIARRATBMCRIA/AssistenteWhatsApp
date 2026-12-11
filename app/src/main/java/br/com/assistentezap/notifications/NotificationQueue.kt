package br.com.assistentezap.notifications

import br.com.assistentezap.core.BusyReason
import br.com.assistentezap.core.IncomingMessage
import br.com.assistentezap.core.QueuedNotices

/**
 * Mensagens que chegaram enquanto o usuário ouvia/gravava um áudio ou conversava (PHASE_07 item 5).
 * O motivo é o da PRIMEIRA mensagem ("Enquanto você ouvia o áudio, …"). `takeAll` é atômico: um só resumo.
 */
class NotificationQueue {
    private val items = ArrayList<IncomingMessage>()
    private var reason: BusyReason? = null

    @Synchronized fun add(m: IncomingMessage, r: BusyReason) {
        if (items.isEmpty()) reason = r
        if (items.none { it.id == m.id }) items += m
    }

    @Synchronized fun takeAll(): QueuedNotices? {
        val r = reason ?: return null
        val out = QueuedNotices(r, items.toList())
        items.clear(); reason = null
        return out
    }

    @Synchronized fun isEmpty(): Boolean = items.isEmpty()
}
