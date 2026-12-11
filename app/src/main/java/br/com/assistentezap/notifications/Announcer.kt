package br.com.assistentezap.notifications

import br.com.assistentezap.core.CallEvent
import br.com.assistentezap.core.Event
import br.com.assistentezap.core.EventBus
import br.com.assistentezap.diagnostics.Logger
import br.com.assistentezap.voice.tts.SpeechPriority
import br.com.assistentezap.voice.tts.SpeechSynthesizer
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch

/** Anuncia ligações (sempre, URGENT) e novas mensagens (somente se o ajuste proativo estiver ligado). */
class Announcer(
    private val bus: EventBus,
    private val speech: () -> SpeechSynthesizer,
    private val proactive: () -> Boolean,
    private val demoMode: () -> Boolean,
    private val scope: CoroutineScope,
) {
    private var job: Job? = null

    @Synchronized fun start() {
        if (job?.isActive == true) return
        job = scope.launch {
            bus.events.collect { e ->
                try {
                    if (demoMode()) return@collect
                    when (e) {
                        is Event.CallRinging -> speech().speak(callPhrase(e.call), SpeechPriority.URGENT)
                        is Event.MessageArrived -> if (proactive()) speech().speak("Mensagem de ${e.message.senderName}.", SpeechPriority.NORMAL)
                        else -> Unit
                    }
                } catch (t: Exception) {
                    Logger.w("Announcer", "falha ao anunciar", t)
                }
            }
        }
    }

    companion object {
        fun callPhrase(c: CallEvent): String =
            if (c.callerName != null) "Ligação do WhatsApp de ${c.callerName}." else "Ligação do WhatsApp de número não identificado."
    }
}
