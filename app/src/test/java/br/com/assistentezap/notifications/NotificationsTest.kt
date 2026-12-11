package br.com.assistentezap.notifications

import br.com.assistentezap.core.CallEvent
import br.com.assistentezap.core.CallState
import br.com.assistentezap.core.Event
import br.com.assistentezap.core.EventBus
import br.com.assistentezap.core.IncomingMessage
import br.com.assistentezap.core.MessageKind
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.launch
import kotlinx.coroutines.Job
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

private const val WA = "com.whatsapp"

private fun raw(
    title: String? = null, text: String? = null, key: String = "k1", category: String? = "msg", summary: Boolean = false,
    conv: String? = null, group: Boolean? = null, msgs: List<RawMessage> = emptyList(), pkg: String = WA, post: Long = 1000L, reply: Boolean = true,
) = RawNotification(pkg, key, post, category, summary, title, text, conv, group, msgs, reply)

private fun messages(r: ParseResult) = (r as ParseResult.Messages).list

class NotificationParserTest {
    @Test fun individualTextMessage() {
        val m = messages(NotificationParser.parse(raw(title = "Maria", text = "Oi, tudo bem?")))
        assertEquals(1, m.size)
        assertEquals("Maria", m[0].senderName); assertEquals("Oi, tudo bem?", m[0].text)
        assertEquals(MessageKind.TEXT, m[0].kind); assertFalse(m[0].isGroup); assertTrue(m[0].replyAvailable)
    }

    @Test fun messagingStyleWithSeveralMessages() {
        val r = NotificationParser.parse(raw(title = "Maria", msgs = listOf(RawMessage("Maria", "Oi", 10), RawMessage("Maria", "Você vai amanhã?", 20))))
        val m = messages(r)
        assertEquals(listOf("Oi", "Você vai amanhã?"), m.map { it.text })
        assertEquals(2, m.map { it.id }.toSet().size)
        assertEquals(1, m.map { it.chatKey }.toSet().size)
    }

    @Test fun groupMessageUsesGroupNameAndRealSender() {
        val m = messages(NotificationParser.parse(raw(title = "Família", conv = "Família", group = true, msgs = listOf(RawMessage("Ana", "Cheguei", 5)))))
        assertTrue(m[0].isGroup); assertEquals("Família", m[0].groupName); assertEquals("Ana", m[0].senderName)
    }

    @Test fun groupDetectedWithoutFlagWhenSenderDiffersFromConversation() {
        val m = messages(NotificationParser.parse(raw(title = "Família", conv = "Família", msgs = listOf(RawMessage("Ana", "oi", 5)))))
        assertTrue(m[0].isGroup)
    }

    @Test fun summaryNotificationIsIgnored() {
        assertTrue(NotificationParser.parse(raw(title = "WhatsApp", text = "3 mensagens de 2 conversas", summary = true)) is ParseResult.Ignored)
        assertTrue(NotificationParser.parse(raw(title = "WhatsApp", text = "3 novas mensagens de 2 conversas")) is ParseResult.Messages == false)
    }

    @Test fun countOnlyTextBecomesContentlessMessage() {
        val m = messages(NotificationParser.parse(raw(title = "João", text = "3 novas mensagens")))
        assertEquals(MessageKind.OTHER, m[0].kind); assertNull(m[0].text)
    }

    @Test fun markersAreClassified() {
        fun k(t: String) = NotificationParser.classify(t)
        assertEquals(MessageKind.VOICE to 12, k("🎤 Mensagem de voz (0:12)").let { it.first to it.second })
        assertEquals(MessageKind.VOICE to 75, k("🎤 1:15").let { it.first to it.second })
        assertEquals(MessageKind.VOICE, k("Áudio (0:05)").first)
        assertEquals(MessageKind.IMAGE, k("📷 Foto").first)
        assertEquals(MessageKind.VIDEO, k("🎥 Vídeo").first)
        assertEquals(MessageKind.DOC, k("📄 relatorio.pdf").first)
        assertEquals(MessageKind.OTHER, k("Figurinha").first)
        assertEquals(MessageKind.TEXT, k("Bom dia, tudo bem?").first)
        assertEquals(MessageKind.OTHER, k("   ").first)
    }

    @Test fun invisibleMarksAreStripped() {
        val m = messages(NotificationParser.parse(raw(title = "\u200EMaria", text = "\u200Eoi")))
        assertEquals("Maria", m[0].senderName)
    }

    @Test fun otherAppsAndEmptyAreIgnored() {
        assertTrue(NotificationParser.parse(raw(title = "x", text = "y", pkg = "com.outro")) is ParseResult.Ignored)
        assertTrue(NotificationParser.parse(raw(title = null, text = null)) is ParseResult.Ignored)
    }

    @Test fun callWithSavedContact() {
        val c = (NotificationParser.parse(raw(title = "Maria", text = "Chamada de voz recebida", category = "call")) as ParseResult.Call).event
        assertEquals("Maria", c.callerName); assertFalse(c.isNumberOnly); assertEquals(CallState.RINGING, c.state)
    }

    @Test fun callWithNumberOnly() {
        val c = (NotificationParser.parse(raw(title = "+55 11 91234-5678", text = "Ligação do WhatsApp", category = "call")) as ParseResult.Call).event
        assertNull(c.callerName); assertTrue(c.isNumberOnly)
    }

    @Test fun missedAndOngoingCallsDoNotRing() {
        assertTrue(NotificationParser.parse(raw(title = "Maria", text = "Chamada de voz perdida", category = "call")) is ParseResult.Ignored)
        assertTrue(NotificationParser.parse(raw(title = "Maria", text = "Chamada em andamento", category = "call")) is ParseResult.Ignored)
    }

    @Test fun idsAreStableAcrossReposts() {
        val a = messages(NotificationParser.parse(raw(title = "Maria", msgs = listOf(RawMessage("Maria", "oi", 10)), post = 1)))
        val b = messages(NotificationParser.parse(raw(title = "Maria", msgs = listOf(RawMessage("Maria", "oi", 10)), post = 999)))
        assertEquals(a[0].id, b[0].id)
    }

    @Test fun parserNeverThrowsOnWeirdInput() {
        NotificationParser.parse(raw(title = "", text = "", msgs = listOf(RawMessage(null, null, 0))))
    }
}

class MessageCodecTest {
    @Test fun roundTripKeepsEveryField() {
        val m = IncomingMessage("id", "chat", "Ana", true, "Família", MessageKind.VOICE, null, 33, 77L, "key", true)
        val d = MessageCodec.decode(m.id, m.chatKey, m.senderName, m.kind.name, m.postedAt, MessageCodec.encode(m))
        assertEquals(m, d)
        val t = m.copy(kind = MessageKind.TEXT, text = "olá\nmundo", voiceDurationSec = null, isGroup = false, groupName = null, notifKey = null, replyAvailable = false)
        assertEquals(t, MessageCodec.decode(t.id, t.chatKey, t.senderName, t.kind.name, t.postedAt, MessageCodec.encode(t)))
    }

    @Test fun corruptedPayloadDegradesWithoutCrashing() {
        val d = MessageCodec.decode("i", "c", "s", "???", 1L, null)
        assertEquals(MessageKind.OTHER, d.kind); assertNull(d.text)
    }
}

class CallTrackerTest {
    @Test fun announcesOncePerKeyAndTracksEnd() {
        var now = 0L
        val t = CallTracker({ now }, recentMs = 1000)
        val e = CallEvent("Maria", false, WA, CallState.RINGING, 0L)
        assertTrue(t.ringing("a", e)); assertFalse(t.ringing("a", e))
        assertEquals("Maria", t.current()?.callerName)
        assertEquals(CallState.ENDED, t.ended("a")?.state)
        now = 500; assertEquals(CallState.ENDED, t.current()?.state)
        now = 5000; assertNull(t.current())
        assertNull(t.ended("zzz"))
    }
}

class MessageIngestorTest {
    private class Sink : MessageSink { val got = ArrayList<IncomingMessage>(); override suspend fun ingest(messages: List<IncomingMessage>) { got += messages } }

    @Test fun deduplicatesRepostsAndPublishesEvents() {
        val sink = Sink(); val bus = EventBus(); val calls = CallTracker()
        val scope = CoroutineScope(Dispatchers.Unconfined + Job())
        val ing = MessageIngestor(sink, bus, calls, scope)
        val n = raw(title = "Maria", msgs = listOf(RawMessage("Maria", "oi", 10)))
        ing.onPosted(n); ing.onPosted(n.copy(postTime = 5000))
        assertEquals(1, sink.got.size)
    }

    @Test fun callLifecycle_announcesOnce_andEnds() = runBlocking {
        val bus = EventBus(); val calls = CallTracker()
        val events = ArrayList<Event>()
        val scope = CoroutineScope(Dispatchers.Unconfined + Job())
        val job = scope.launch(start = CoroutineStart.UNDISPATCHED) { bus.events.collect { events += it } }
        val ing = MessageIngestor(Sink(), bus, calls, scope)
        val c = raw(title = "Maria", text = "Chamada de voz recebida", category = "call", key = "call1")
        ing.onPosted(c); ing.onPosted(c)
        ing.onRemoved("call1")
        assertEquals(1, events.count { it is Event.CallRinging })
        assertEquals(1, events.count { it is Event.CallEnded })
        job.cancel()
    }
}

/**
 * Formas REAIS observadas no SM-M556B (WhatsApp, 2026-12-11; ver VALIDATION). Conteúdo sintético, estrutura real:
 * conversa individual = category null, MessagingStyle com 1 mensagem, sem conversationTitle, isGroup=false, reply=true;
 * resumo = category "msg", FLAG_GROUP_SUMMARY, sem mensagens; notificações vazias (sem título/texto) frequentes.
 */
class RealShapeFixturesTest {
    @Test fun individualConversation_realShape() {
        val r = NotificationParser.parse(raw(title = "Meta AI", text = "texto qualquer", category = null, conv = null, group = false,
            msgs = listOf(RawMessage("Meta AI", "texto qualquer", 123L)), reply = true))
        val m = messages(r).single()
        assertEquals(MessageKind.TEXT, m.kind); assertFalse(m.isGroup); assertTrue(m.replyAvailable); assertEquals("Meta AI", m.senderName)
    }

    @Test fun summary_realShape_isIgnored() {
        assertTrue(NotificationParser.parse(raw(title = "Meta AI", text = "texto qualquer", category = "msg", summary = true, reply = false)) is ParseResult.Ignored)
    }

    @Test fun emptyWhatsAppNotifications_realShape_areIgnored() {
        assertTrue(NotificationParser.parse(raw(title = null, text = null, category = null, reply = false)) is ParseResult.Ignored)
    }
}
