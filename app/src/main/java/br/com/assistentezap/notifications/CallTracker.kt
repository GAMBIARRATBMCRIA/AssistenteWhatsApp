package br.com.assistentezap.notifications

import br.com.assistentezap.core.CallEvent
import br.com.assistentezap.core.CallState

/** Guarda a ligação tocando (ou a mais recente) para "quem está ligando?". */
class CallTracker(private val clock: () -> Long = System::currentTimeMillis, private val recentMs: Long = 120_000) {
    private val active = LinkedHashMap<String, CallEvent>()
    @Volatile private var last: CallEvent? = null

    /** Registra a chamada; retorna true se a chave é nova (anunciar só uma vez por ligação). */
    @Synchronized fun ringing(key: String, e: CallEvent): Boolean { val isNew = key !in active; active[key] = e; last = e; return isNew }

    /** Retorna a chamada que terminou (se conhecida). */
    @Synchronized fun ended(key: String): CallEvent? {
        val e = active.remove(key) ?: return null
        val end = e.copy(state = CallState.ENDED)
        last = end
        return end
    }

    /** Chamada tocando agora, ou terminada há pouco tempo. */
    @Synchronized fun current(): CallEvent? {
        active.values.lastOrNull()?.let { return it }
        return last?.takeIf { clock() - it.postedAt <= recentMs }
    }
}
