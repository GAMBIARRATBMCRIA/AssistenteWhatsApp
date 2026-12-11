package br.com.assistentezap.whatsapp

import br.com.assistentezap.accessibility.A11yGateway
import br.com.assistentezap.accessibility.Bounds
import br.com.assistentezap.accessibility.UiNode
import br.com.assistentezap.core.MessageKind
import br.com.assistentezap.core.OperationStatus
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** Estrutura copiada da inspeção `chatdump` (WhatsApp 2.26.47.82); textos fictícios. */
class ChatReaderTest {
    private val b = Bounds(0, 0, 10, 10)
    private fun n(id: String?, text: String? = null, children: List<UiNode> = emptyList(), scrollable: Boolean = false, desc: String? = null) =
        UiNode(id?.let { "com.whatsapp:id/$it" }, "android.view.View", text, desc, false, false, false, scrollable, b, children)

    private fun text(t: String, mine: Boolean, divider: String? = null) = n("conversation_row_text", children = listOfNotNull(
        divider?.let { n("conversation_row_date_divider", it) }, n("message_text", t), n("date", "10:00"), if (mine) n("status", desc = "Lida") else null,
    ))
    private fun voice(d: String, mine: Boolean, divider: String? = null) = n("conversation_row_voice_note", children = listOfNotNull(
        divider?.let { n("conversation_row_date_divider", it) },
        n("main_layout", children = listOfNotNull(n("control_btn", desc = "Reproduzir mensagem de voz"), n("description", d), n("date", "10:01"), if (mine) n("status") else null)),
    ))
    private val system = n("conversation_row_ephemeral_setting_change", children = listOf(n("info", "aviso")))

    private fun chat(vararg rows: UiNode) = n(null, children = listOf(
        n("conversation_contact_name", "Maria"), n("entry"), n("list", scrollable = true, children = rows.toList()),
    ))

    private class Screens(var pages: List<UiNode>, var i: Int) : A11yGateway {
        val log = ArrayList<String>()
        override fun isConnected() = true
        override fun snapshot() = pages[i]
        override fun click(node: UiNode) = false
        override fun setText(node: UiNode, text: String) = false
        override fun scrollBackward(node: UiNode): Boolean { log += "up"; if (i == 0) return false; i--; return true }
        override fun scrollForward(node: UiNode): Boolean { log += "down"; if (i == pages.lastIndex) return false; i++; return true }
        override fun back() = false
        override fun launchWhatsApp() = false
        override suspend fun holdAndSwipe(node: UiNode, holdMs: Long, dy: Int, swipeMs: Long, dx: Int) = false
    }

    @Test fun rows_kindTextDurationAndSender_systemRowsSkipped() {
        val rows = ChatReader.rows(chat(text("Oi", mine = false, divider = "Ontem"), system, voice("0:12", mine = true, divider = "HOJE"), text("Tudo bem?", mine = false)))
        val e = rows.mapNotNull { it.entry }
        assertEquals(listOf(MessageKind.TEXT, MessageKind.VOICE, MessageKind.TEXT), e.map { it.kind })
        assertEquals(listOf(false, true, false), e.map { it.fromMe })
        assertEquals(12, e[1].voiceDurationSec)
        assertEquals("Oi", e[0].text)
        assertEquals(listOf("Ontem", null, "HOJE", null), rows.map { it.divider })
        assertEquals(65, ChatReader.seconds("1:05"))
    }

    @Test fun today_startsAtTheHojeDivider_orIsEmptyWhenTheLastDayIsAnother() {
        val r = ChatReader.rows(chat(text("velha", false, "Ontem"), text("a", false, "Hoje"), voice("0:03", false)))
        assertEquals(listOf("a", null), ChatReader.today(r).map { it.entry?.text })
        val old = ChatReader.rows(chat(text("x", false, "Hoje"), text("y", false, "Ontem")))
        assertTrue(ChatReader.today(old).isEmpty())
    }

    @Test fun read_scrollsUpUntilADividerThenReturnsToTheBottom() = runBlocking {
        val top = chat(text("antes", false, "Ontem"), text("h1", false, "Hoje"), text("h2", true))
        val bottom = chat(text("h2", true), voice("0:07", false), text("h3", false))
        val a = Screens(listOf(top, bottom), 1)
        val h = ChatReader(a, settleMs = 0).read(todayOnly = true)
        assertEquals(OperationStatus.SUCCESS, h.result.status)
        assertEquals(listOf("h1", "h2", null, "h3"), h.entries.map { it.text })
        assertEquals("termina no fim da conversa", 1, a.i)
        assertTrue(a.log.contains("up"))
    }

    @Test fun read_recentTakesTheVisibleBottomScreen() = runBlocking {
        val screen = chat(text("1", false), text("2", true), text("3", false), voice("0:05", false), text("5", true), text("6", false))
        val h = ChatReader(Screens(listOf(screen), 0), settleMs = 0).read(todayOnly = false)
        assertEquals(6, h.entries.size)
    }
}
