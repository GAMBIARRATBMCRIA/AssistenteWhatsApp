package br.com.assistentezap.notifications

import br.com.assistentezap.core.BusyReason
import br.com.assistentezap.core.EventBus
import br.com.assistentezap.core.IncomingMessage
import br.com.assistentezap.core.MessageKind
import br.com.assistentezap.voice.tts.SpeechEvent
import br.com.assistentezap.voice.tts.SpeechEventType
import br.com.assistentezap.voice.tts.SpeechPriority
import br.com.assistentezap.voice.tts.SpeechSynthesizer
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

private fun m(id: String, from: String) = IncomingMessage(id, "c-$from", from, false, null, MessageKind.TEXT, "x", null, 0L, null, true)

private class SilentSpeech : SpeechSynthesizer {
    val said = ArrayList<String>()
    override val events: SharedFlow<SpeechEvent> = MutableSharedFlow()
    override val isSpeaking: StateFlow<Boolean> = MutableStateFlow(false)
    override fun speak(text: String, priority: SpeechPriority): Long { said += text; return 1 }
    override suspend fun speakAndWait(text: String, priority: SpeechPriority): SpeechEventType { said += text; return SpeechEventType.DONE }
    override fun stop() = Unit
    override fun repeatLast(): Long? = null
}

class NotificationQueueTest {
    @Test fun keepsTheFirstReason_ignoresDuplicates_andTakeAllEmptiesAtOnce() {
        val q = NotificationQueue()
        assertNull(q.takeAll())
        q.add(m("1", "Maria"), BusyReason.AUDIO)
        q.add(m("1", "Maria"), BusyReason.AUDIO)
        q.add(m("2", "João"), BusyReason.CONVERSATION)
        val got = q.takeAll()!!
        assertEquals(BusyReason.AUDIO, got.reason)
        assertEquals(listOf("1", "2"), got.messages.map { it.id })
        assertTrue(q.isEmpty()); assertNull(q.takeAll())
    }

    @Test fun announcerQueuesWhileBusy_andAnnouncesWhenFree() {
        var busy: BusyReason? = BusyReason.RECORDING
        val q = NotificationQueue()
        val speech = SilentSpeech()
        val a = Announcer(EventBus(), { speech }, { true }, { false }, CoroutineScope(Dispatchers.Unconfined),
            awaitNotificationSound = { false }, busy = { busy }, queue = q)
        assertTrue("gravando → fila", a.route(m("1", "Maria")))
        assertTrue(speech.said.isEmpty())
        busy = null
        assertFalse("livre → anuncia já", a.route(m("2", "João")))
        assertEquals(listOf("Mensagem de João."), speech.said)
        assertEquals(listOf("1"), q.takeAll()!!.messages.map { it.id })
    }
}
