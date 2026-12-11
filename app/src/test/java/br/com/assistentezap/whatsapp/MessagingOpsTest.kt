package br.com.assistentezap.whatsapp

import br.com.assistentezap.accessibility.Bounds
import br.com.assistentezap.accessibility.FakeA11y
import br.com.assistentezap.accessibility.KeyEventHub
import br.com.assistentezap.accessibility.Trees
import br.com.assistentezap.accessibility.UiNode
import br.com.assistentezap.core.Evidence
import br.com.assistentezap.core.IncomingMessage
import br.com.assistentezap.core.OperationResult
import br.com.assistentezap.core.OperationStatus
import br.com.assistentezap.notifications.MessageStore
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

private var yy = 5000
private fun nd(id: String? = null, text: String? = null, desc: String? = null, click: Boolean = false, edit: Boolean = false,
               kids: List<UiNode> = emptyList(), top: Int = 100): UiNode {
    yy += 10
    return UiNode(id?.let { "com.whatsapp:id/$it" }, "View", text, desc, click, false, edit, false, Bounds(0, top, 100, top + 10 + yy % 7), kids)
}

private fun chatTree(title: String, texts: List<String> = emptyList(), voices: Int = 0, typed: Boolean = false, rec: Boolean = false) = nd(kids = listOf(
    nd("whatsapp_toolbar_home", click = true, desc = "Voltar"),
    nd("conversation_contact_name", text = title),
    nd("list", kids = texts.map { nd("message_text", text = it) } + (0 until voices).map { nd("conversation_row_voice_note") }),
    nd("entry", text = if (typed) "digitado" else "Mensagem", edit = true, click = true),
    if (rec) nd("voice_note_cancel_btn_v2", desc = "Descartar mensagem de voz", click = true) else nd("voice_note_btn", desc = "Mensagem de voz, Botão."),
    *(if (rec) arrayOf(nd("draft_send_v2", desc = "Enviar", click = true)) else emptyArray()),
    *(if (typed) arrayOf(nd("send", desc = "Enviar", click = true)) else emptyArray()),
))

class TextOpsTest {
    @Test fun typesClicksSendAndConfirmsByNewBubble() = runBlocking {
        val a = FakeA11y(chatTree("Maria"))
        a.onSetText = { chatTree("Maria", typed = true) }
        a.onClick = { chatTree("Maria", texts = listOf("Estou chegando")) }
        val r = TextOps(a, 500).send("Estou chegando")
        assertEquals(OperationStatus.SUCCESS, r.status); assertEquals(Evidence.E2, r.evidence)
        assertEquals(listOf("text:Estou chegando", "click:send"), a.log)
    }

    @Test fun noNewBubbleIsOnlyUnconfirmed() = runBlocking {
        val a = FakeA11y(chatTree("Maria"))
        a.onSetText = { chatTree("Maria", typed = true) }
        a.onClick = { chatTree("Maria") }
        val r = TextOps(a, 300).send("oi")
        assertEquals(OperationStatus.UNCONFIRMED, r.status); assertEquals(Evidence.E1, r.evidence)
    }

    @Test fun identicalOlderMessageDoesNotCountAsConfirmation() = runBlocking {
        val a = FakeA11y(chatTree("Maria", texts = listOf("oi")))
        a.onSetText = { chatTree("Maria", texts = listOf("oi"), typed = true) }
        a.onClick = { chatTree("Maria", texts = listOf("oi")) }
        assertEquals(OperationStatus.UNCONFIRMED, TextOps(a, 300).send("oi").status)
    }

    @Test fun refusesOutsideChatAndWhenSendButtonNeverAppears() = runBlocking {
        assertEquals("not_in_chat", TextOps(FakeA11y(Trees.chatList("x")), 200).send("oi").reason)
        assertEquals("no_send_button", TextOps(FakeA11y(chatTree("Maria")), 300).send("oi").reason)
    }
}

class RecordingOpsTest {
    @Test fun lockedRecordingIsDetected_andNeverSendsOnStart() = runBlocking {
        val a = FakeA11y(chatTree("Maria"))
        a.onHold = { _, dy -> assertTrue("deve deslizar para cima", dy < 0); chatTree("Maria", rec = true) }
        val ops = RecordingOps(a, 400)
        val r = ops.start()
        assertEquals(OperationStatus.SUCCESS, r.status); assertTrue(ops.recording)
        assertFalse(a.log.any { it.contains("draft_send") })
    }

    @Test fun unlockedGestureThatSentIsReportedHonestly() = runBlocking {
        val a = FakeA11y(chatTree("Maria"))
        a.onHold = { _, _ -> chatTree("Maria", voices = 1) }
        val r = RecordingOps(a, 300).start()
        assertEquals("sent_unintentionally", r.reason); assertEquals(OperationStatus.FAILED, r.status)
    }

    @Test fun finishSendConfirmsByNewVoiceBubble_discardConfirmsByNoBubble() = runBlocking {
        val a = FakeA11y(chatTree("Maria", rec = true, voices = 1))
        a.onClick = { chatTree("Maria", voices = 2) }
        val ops = RecordingOps(a, 300)
        val s = ops.finish(send = true)
        assertEquals(OperationStatus.SUCCESS, s.status); assertEquals(Evidence.E2, s.evidence); assertTrue(a.log.contains("click:draft_send_v2"))

        val b = FakeA11y(chatTree("Maria", rec = true, voices = 1))
        b.onClick = { chatTree("Maria", voices = 1) }
        val d = RecordingOps(b, 300).finish(send = false)
        assertEquals("discarded", d.reason); assertTrue(b.log.contains("click:voice_note_cancel_btn_v2")); assertFalse(b.log.any { it.contains("draft_send") })
    }

    @Test fun finishWithoutRecordingFails() = runBlocking {
        assertEquals("not_recording", RecordingOps(FakeA11y(chatTree("Maria")), 300).finish(true).reason)
    }

    // Teste real 2026-12-11: conversa aberta pelo wa.me ainda deslizava; o toque foi em x=2066 (tela de 1080) e nada gravou.
    @Test fun waitsForTheMicToSettleInsideTheScreenBeforeTheGesture() = runBlocking {
        val a = SlidingA11y(listOf(micAt(2026), micAt(2026), micAt(1500), micAt(986)))
        RecordingOps(a, 200, 2_000).start()
        assertEquals(986, a.held?.bounds?.left)
    }

    @Test fun micThatNeverSettlesFailsWithoutAnyGesture() = runBlocking {
        val a = SlidingA11y(listOf(micAt(2026)))
        val r = RecordingOps(a, 200, 500).start()
        assertEquals("mic_not_settled", r.reason); assertEquals(OperationStatus.FAILED, r.status); assertEquals(null, a.held)
    }
}

private fun micAt(left: Int) = UiNode(null, "View", null, null, false, false, false, false, Bounds(left - 986, 0, left + 94, 2400), listOf(
    nd("conversation_contact_name", text = "Maria"),
    nd("entry", text = "Mensagem", edit = true, click = true),
    UiNode("com.whatsapp:id/voice_note_btn", "View", null, "Mensagem de voz, Botão.", false, false, false, false, Bounds(left, 2140, left + 84, 2224), emptyList()),
))

/** Telas em sequência (a última se repete) numa tela de 1080×2400; guarda o nó do gesto. */
private class SlidingA11y(private val frames: List<UiNode>) : br.com.assistentezap.accessibility.A11yGateway {
    private var i = 0
    var held: UiNode? = null
    override fun isConnected() = true
    override fun snapshot() = frames[minOf(i++, frames.lastIndex)]
    override fun screenBounds() = Bounds(0, 0, 1080, 2400)
    override suspend fun holdAndSwipe(node: UiNode, holdMs: Long, dy: Int, swipeMs: Long, dx: Int): Boolean { held = node; return true }
    override fun click(node: UiNode) = false
    override fun setText(node: UiNode, text: String) = false
    override fun scrollBackward(node: UiNode) = false
    override fun back() = false
    override fun launchWhatsApp() = false
}

class RecordingKeysTest {
    @Test fun volumeDownSendsVolumeUpCancels_andOtherCombosAreDisabledWhileRecording() {
        var rec = true; var sent = 0; var cancelled = 0; var act = 0
        val h = KeyEventHub({ false }, {}, { act++ }, isRecording = { rec }, onRecordSend = { sent++ }, onRecordCancel = { cancelled++ })
        assertTrue(h.onKey(false, true, true, 0)); assertTrue(h.onKey(false, true, false, 50)); assertEquals(1, sent)
        assertTrue(h.onKey(true, false, true, 100)); assertTrue(h.onKey(true, false, false, 150)); assertEquals(1, cancelled)
        h.onKey(true, false, true, 200); h.onKey(false, true, true, 300); h.onKey(false, true, true, 1500)
        assertEquals(0, act)
        h.onKey(true, false, false, 1600); h.onKey(false, true, false, 1600)
        rec = false
        assertFalse(h.onKey(true, false, true, 2000)) // volta ao normal
    }
}

class GatewayReplyTest {
    private class Sender(val has: Boolean, val result: OperationResult) : ReplySender {
        var calls = 0
        override fun available(chatKey: String?) = has && chatKey != null
        override suspend fun reply(chatKey: String, text: String): OperationResult { calls++; return result }
    }
    private val store = object : MessageStore {
        override suspend fun pending() = emptyList<IncomingMessage>()
        override suspend fun fromSender(displayName: String) = emptyList<IncomingMessage>()
        override suspend fun markRead(ids: List<String>) {}
    }

    private fun gateway(a: FakeA11y, s: Sender) = A11yWhatsAppGateway(
        ChatOpener(a, { false }, { false }, { false }, 300), AudioOps(a), store, s, TextOps(a, 300), RecordingOps(a, 300),
        CoroutineScope(Dispatchers.Unconfined + Job()),
    )

    @Test fun usesRemoteInputWhenAvailable_andNeverDuplicatesOnUnconfirmed() = runBlocking {
        val a = FakeA11y(null)
        val s = Sender(true, OperationResult(OperationStatus.UNCONFIRMED, Evidence.E1, "remoteinput_sent"))
        val r = gateway(a, s).reply("chat", "Maria", "oi")
        assertEquals(OperationStatus.UNCONFIRMED, r.status); assertEquals(1, s.calls); assertTrue(a.log.isEmpty())
    }

    @Test fun fallsBackToTypingOnlyWhenRemoteInputIsMissingOrFailed() = runBlocking {
        val a = FakeA11y(chatTree("Maria"))
        a.onSetText = { chatTree("Maria", typed = true) }
        a.onClick = { chatTree("Maria", texts = listOf("oi")) }
        val r = gateway(a, Sender(false, OperationResult(OperationStatus.UNAVAILABLE, Evidence.E0))).reply(null, "Maria", "oi")
        assertEquals(OperationStatus.SUCCESS, r.status); assertTrue(a.log.contains("text:oi"))

        val b = FakeA11y(chatTree("Maria"))
        b.onSetText = { chatTree("Maria", typed = true) }
        b.onClick = { chatTree("Maria", texts = listOf("oi")) }
        val s = Sender(true, OperationResult(OperationStatus.FAILED, Evidence.E0, "pending_intent"))
        assertEquals(OperationStatus.SUCCESS, gateway(b, s).reply("chat", "Maria", "oi").status)
        assertEquals(1, s.calls)
    }
}
