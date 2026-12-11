package br.com.assistentezap.notifications

import br.com.assistentezap.core.BusyReason
import br.com.assistentezap.core.CallEvent
import br.com.assistentezap.core.Event
import br.com.assistentezap.core.EventBus
import br.com.assistentezap.core.IncomingMessage
import br.com.assistentezap.diagnostics.Logger
import br.com.assistentezap.voice.tts.SpeechPriority
import br.com.assistentezap.voice.tts.SpeechSynthesizer
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/**
 * Anuncia ligações (sempre, URGENT) e novas mensagens (somente se o ajuste proativo estiver ligado).
 * Com uma operação em curso ([busy]: áudio, gravação, conversa) a mensagem vai para a [queue] e é entregue depois
 * num resumo único pelo diálogo ([deliver]) — nunca interrompe (PHASE_07 item 5).
 */
class Announcer(
    private val bus: EventBus,
    private val speech: () -> SpeechSynthesizer,
    private val proactive: () -> Boolean,
    private val demoMode: () -> Boolean,
    private val scope: CoroutineScope,
    /** Espera o toque da notificação terminar (senão a fala o corta); true se houve toque. */
    private val awaitNotificationSound: suspend () -> Boolean,
    private val busy: () -> BusyReason? = { null },
    private val queue: NotificationQueue = NotificationQueue(),
    /** Entrega o resumo da fila (diálogo); chamado quando nada mais está em curso. */
    private val deliver: suspend () -> Unit = {},
    /** Carrega a voz durante a espera do toque (o Piper é liberado após 60 s ocioso; recarga ~3,7 s). */
    private val preloadVoice: suspend () -> Unit = {},
) {
    private var job: Job? = null
    private var watcher: Job? = null

    @Synchronized fun start() {
        if (job?.isActive == true) return
        job = scope.launch {
            bus.events.collect { e ->
                try {
                    if (demoMode()) return@collect
                    when (e) {
                        is Event.CallRinging -> speech().speak(callPhrase(e.call), SpeechPriority.URGENT)
                        is Event.MessageArrived -> if (proactive()) route(e.message)
                        else -> Unit
                    }
                } catch (t: Exception) {
                    Logger.w("Announcer", "falha ao anunciar", t)
                }
            }
        }
    }

    /** true = foi para a fila (há operação em curso); false = anunciada agora. */
    fun route(m: IncomingMessage): Boolean {
        val b = busy()
        if (b == null) { announceMessage(m.senderName); return false }
        queue.add(m, b)
        Logger.d("Announcer", "mensagem na fila: $b")
        watchQueue()
        return true
    }

    /** Em corrotina própria: a espera pelo toque não pode atrasar o anúncio de uma ligação. */
    private fun announceMessage(sender: String) = scope.launch {
        try {
            val t0 = System.currentTimeMillis()
            val pre = scope.launch { runCatching { preloadVoice() } }
            val heard = awaitNotificationSound()
            Logger.d("Announcer", "toque de notificação=${if (heard) "sim" else "não"} esperou=${System.currentTimeMillis() - t0}ms voz pronta=${pre.isCompleted}")
            speech().speak("Mensagem de $sender.", SpeechPriority.NORMAL)
        } catch (t: Exception) {
            Logger.w("Announcer", "falha ao anunciar", t)
        }
    }

    /**
     * Se ninguém consumir a fila (a sessão de conversa entrega no próximo turno), entrega quando nada estiver em curso
     * nem sendo falado por [QUIET_MS] seguidos.
     */
    @Synchronized private fun watchQueue() {
        if (watcher?.isActive == true) return
        watcher = scope.launch {
            var quietFor = 0L
            while (!queue.isEmpty()) {
                delay(POLL_MS)
                quietFor = if (busy() == null && !speech().isSpeaking.value) quietFor + POLL_MS else 0L
                if (quietFor >= QUIET_MS) { runCatching { deliver() }.onFailure { Logger.w("Announcer", "falha ao entregar a fila", it) }; quietFor = 0L }
            }
        }
    }

    companion object {
        private const val POLL_MS = 500L
        private const val QUIET_MS = 1_500L
        fun callPhrase(c: CallEvent): String =
            if (c.callerName != null) "Ligação do WhatsApp de ${c.callerName}." else "Ligação do WhatsApp de número não identificado."
    }
}
