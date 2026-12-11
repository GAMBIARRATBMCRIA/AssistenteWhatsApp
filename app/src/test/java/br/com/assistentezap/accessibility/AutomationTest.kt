package br.com.assistentezap.accessibility

import br.com.assistentezap.core.Evidence
import br.com.assistentezap.core.OperationStatus
import br.com.assistentezap.personalization.ContactPhoneLookup
import br.com.assistentezap.whatsapp.AudioOps
import br.com.assistentezap.whatsapp.ChatOpener
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

private var y = 0
private fun n(id: String? = null, text: String? = null, desc: String? = null, click: Boolean = false, edit: Boolean = false,
              scroll: Boolean = false, kids: List<UiNode> = emptyList()): UiNode {
    y += 10
    return UiNode(id?.let { "com.whatsapp:id/$it" }, "View", text, desc, click, false, edit, scroll, Bounds(0, y, 100, y + 10), kids)
}

/** Estruturas inspiradas nos dumps reais do WhatsApp 2.26.47.82 (VALIDATION 2026-12-11). */
object Trees {
    fun chatList(vararg names: String, withEdit: Boolean = false) = n(kids = listOf(
        n("search_bar_inner_layout", click = true, desc = "Pergunte à Meta AI ou pesquise"),
        *(if (withEdit) arrayOf(n("search_input", edit = true, click = true)) else emptyArray()),
        n("list", scroll = true, kids = names.map { nm ->
            n("contact_row_container", click = true, kids = listOf(n("conversations_row_contact_name", text = nm)))
        }),
    ))

    fun chat(title: String, voice: List<String> = emptyList()) = n(kids = listOf(
        n("whatsapp_toolbar_home", click = true, desc = "Voltar"),
        n("conversation_contact_name", text = title),
        n("list", scroll = true, kids = voice.map { d -> n("control_btn", desc = d, click = true) }),
        n("entry", text = "Mensagem", edit = true, click = true),
        n("voice_note_btn", desc = "Mensagem de voz, Botão. Toque duas vezes e segure para gravar"),
    ))
}

class FakeA11y(var screen: UiNode?) : A11yGateway {
    var connected = true
    val log = ArrayList<String>()
    var onLaunch: () -> UiNode? = { screen }
    var onBack: () -> UiNode? = { screen }
    var onClick: (UiNode) -> UiNode? = { screen }
    var onSetText: (String) -> UiNode? = { screen }
    override fun isConnected() = connected
    override fun snapshot() = screen
    override fun click(node: UiNode): Boolean { log += "click:${node.shortId ?: node.desc}"; screen = onClick(node); return true }
    override fun setText(node: UiNode, text: String): Boolean { log += "text:$text"; screen = onSetText(text); return true }
    override fun scrollBackward(node: UiNode): Boolean { log += "scroll"; return true }
    override fun back(): Boolean { log += "back"; screen = onBack(); return true }
    override fun launchWhatsApp(): Boolean { log += "launch"; screen = onLaunch(); return true }
    var onHold: (UiNode, Int) -> UiNode? = { _, _ -> screen }
    override suspend fun holdAndSwipe(node: UiNode, holdMs: Long, dy: Int, swipeMs: Long, dx: Int): Boolean { log += "hold:${node.shortId}:dy=$dy"; screen = onHold(node, dy); return true }
}

class ScreenDetectorTest {
    @Test fun detectsScreens() {
        assertEquals(Screen.CHAT_LIST, ScreenDetector.detect(Trees.chatList("Meta AI")))
        assertEquals(Screen.CHAT, ScreenDetector.detect(Trees.chat("Meta AI")))
        assertEquals("Meta AI", ScreenDetector.chatTitle(Trees.chat("Meta AI")))
        assertEquals(Screen.OTHER, ScreenDetector.detect(n(kids = listOf(n("qualquer")))))
        assertEquals(Screen.NONE, ScreenDetector.detect(null))
    }

    @Test fun nameMatchingToleratesSurnameAndAccents() {
        assertTrue(NodeFinder.nameMatches("Maria Silva", "Maria"))
        assertTrue(NodeFinder.nameMatches("João", "joao"))
        assertFalse(NodeFinder.nameMatches("Mariana", "Maria"))
        assertFalse(NodeFinder.nameMatches(null, "Maria"))
        assertTrue(NodeFinder.nameMatches("Wesley Ferreira (Você)", "Você"))
        assertFalse(NodeFinder.nameMatches("Wesley Ferreira", "Você"))
    }

    @Test fun clickableAncestorIsFound() {
        val list = Trees.chatList("Ana")
        val name = NodeFinder.firstById(list, listOf("conversations_row_contact_name"))!!
        assertEquals("contact_row_container", name.clickableSelfOrAncestor()?.shortId)
    }
}

class ChatOpenerTest {
    private fun opener(a: FakeA11y, notif: Boolean = false, phone: Boolean = false, locked: Boolean = false) =
        ChatOpener(a, { notif.also { if (it) a.screen = Trees.chat("Maria") } }, { phone.also { if (it) a.screen = Trees.chat("Maria") } }, { locked }, timeoutMs = 600)

    @Test fun lockedScreenFailsWithReason() = runBlocking {
        val r = opener(FakeA11y(null), locked = true).open(null, "Maria")
        assertEquals("locked", r.reason); assertEquals(OperationStatus.FAILED, r.status)
    }

    @Test fun a11yOffIsUnavailable() = runBlocking {
        val a = FakeA11y(null).apply { connected = false }
        assertEquals(OperationStatus.UNAVAILABLE, opener(a).open(null, "Maria").status)
    }

    @Test fun notificationRouteIsPreferred() = runBlocking {
        val a = FakeA11y(null)
        val r = opener(a, notif = true).open("k", "Maria")
        assertEquals(OperationStatus.SUCCESS, r.status); assertEquals(Evidence.E2, r.evidence); assertEquals("notification", r.reason)
        assertTrue(a.log.isEmpty())
    }

    @Test fun searchRoute_backsOutOfOtherChat_searches_opensAndVerifiesHeader() = runBlocking {
        val a = FakeA11y(null)
        a.onLaunch = { Trees.chat("Pedro") }
        a.onBack = { Trees.chatList("Pedro", "Meta AI") }
        a.onClick = { node ->
            when (node.shortId) {
                "search_bar_inner_layout" -> Trees.chatList("Pedro", "Meta AI", withEdit = true)
                "contact_row_container" -> Trees.chat("Meta AI")
                else -> a.screen
            }
        }
        a.onSetText = { q -> Trees.chatList("Meta AI", withEdit = true).takeIf { q == "Meta AI" } }
        val r = opener(a).open(null, "Meta AI")
        assertEquals(OperationStatus.SUCCESS, r.status); assertEquals("search", r.reason)
        assertEquals(listOf("launch", "back", "click:search_bar_inner_layout", "text:Meta AI", "click:contact_row_container"), a.log)
    }

    @Test fun searchWithoutResultFailsWithoutClickingWrongRow() = runBlocking {
        val a = FakeA11y(null)
        a.onLaunch = { Trees.chatList("Pedro") }
        a.onClick = { Trees.chatList("Pedro", withEdit = true) }
        a.onSetText = { Trees.chatList("Pedro", withEdit = true) }
        val r = opener(a).open(null, "Maria")
        assertEquals("not_found", r.reason)
        assertFalse(a.log.contains("click:contact_row_container"))
    }

    @Test fun alreadyOpenChatIsReused() = runBlocking {
        val a = FakeA11y(Trees.chat("Maria Silva"))
        assertEquals("already_open", opener(a).open(null, "Maria").reason)
    }
}

class AudioOpsTest {
    @Test fun playsLastVoiceByDefault_andConfirmsByPauseControl() = runBlocking {
        val a = FakeA11y(Trees.chat("Maria", voice = listOf("Reproduzir mensagem de voz", "Reproduzir mensagem de voz")))
        a.onClick = { Trees.chat("Maria", voice = listOf("Reproduzir mensagem de voz", "Pausar mensagem de voz")) }
        val ops = AudioOps(a, timeoutMs = 500)
        val r = ops.play(null)
        assertEquals(OperationStatus.SUCCESS, r.status); assertEquals(Evidence.E2, r.evidence); assertTrue(ops.playing)
    }

    @Test fun ordinalOutOfRangeAndNoVoiceAreReported() = runBlocking {
        val one = FakeA11y(Trees.chat("Maria", voice = listOf("Reproduzir mensagem de voz")))
        assertEquals("no_option", AudioOps(one, timeoutMs = 300).play(3).reason)
        val none = FakeA11y(Trees.chat("Maria"))
        assertEquals("no_voice", AudioOps(none, timeoutMs = 300).play(null).reason)
        assertEquals(3, none.log.count { it == "scroll" })
    }

    @Test fun penultimateCountsFromTheEnd() = runBlocking {
        val a = FakeA11y(Trees.chat("Maria", voice = listOf("Reproduzir mensagem de voz", "Reproduzir mensagem de voz", "Reproduzir mensagem de voz")))
        val clicked = ArrayList<Int>()
        a.onClick = { n -> clicked += n.bounds.top; a.screen }
        AudioOps(a, timeoutMs = 200).play(-2)
        val tops = br.com.assistentezap.accessibility.NodeFinder.byId(a.screen!!, listOf("control_btn")).map { it.bounds.top }.sorted()
        assertEquals(listOf(tops[1]), clicked)
    }

    @Test fun clickWithoutVisibleChangeIsOnlyUnconfirmed() = runBlocking {
        val a = FakeA11y(Trees.chat("Maria", voice = listOf("Reproduzir mensagem de voz")))
        val r = AudioOps(a, timeoutMs = 300).play(null)
        assertEquals(OperationStatus.UNCONFIRMED, r.status); assertEquals(Evidence.E1, r.evidence)
    }

    @Test fun refusesOutsideChat() = runBlocking {
        assertEquals("not_in_chat", AudioOps(FakeA11y(Trees.chatList("x")), timeoutMs = 300).play(null).reason)
    }
}

class KeyEventHubTest {
    @Test fun comboActivatesOnceAndConsumes() {
        var act = 0; var stop = 0
        val h = KeyEventHub({ false }, { stop++ }, { act++ }, comboMs = 800)
        assertFalse(h.onKey(isVolumeUp = true, isVolumeDown = false, isPress = true, timeMs = 0))
        assertTrue(h.onKey(false, true, true, 50))
        assertTrue(h.onKey(false, true, true, 500)); assertEquals(0, act)
        assertTrue(h.onKey(false, true, true, 900)); assertEquals(1, act)
        assertTrue(h.onKey(true, false, true, 1500)); assertEquals(1, act)
        h.onKey(true, false, false, 1600); h.onKey(false, true, false, 1600)
        assertEquals(0, stop)
    }

    @Test fun volumeDownStopsOnlyWhilePlaying() {
        var playing = false; var stop = 0
        val h = KeyEventHub({ playing }, { stop++ }, { })
        assertFalse(h.onKey(false, true, true, 0)); assertFalse(h.onKey(false, true, false, 10))
        playing = true
        assertTrue(h.onKey(false, true, true, 100)); assertTrue(h.onKey(false, true, false, 150))
        assertEquals(1, stop)
        assertFalse(h.onKey(true, false, true, 200)) // volume ↑ continua normal
    }

    @Test fun otherKeysIgnored() {
        assertFalse(KeyEventHub({ true }, { }, { }).onKey(false, false, true, 0))
    }
}

class PhoneNormalizeTest {
    @Test fun brazilianNumbersGetCountryCode() {
        assertEquals("5511912345678", ContactPhoneLookup.normalize("(11) 91234-5678"))
        assertEquals("5511912345678", ContactPhoneLookup.normalize("+55 11 91234-5678"))
        assertEquals("5511912345678", ContactPhoneLookup.normalize("011 91234-5678"))
        assertNull(ContactPhoneLookup.normalize("123"))
    }
}
