package br.com.assistentezap.whatsapp

import br.com.assistentezap.accessibility.A11yGateway
import br.com.assistentezap.accessibility.NodeFinder
import br.com.assistentezap.accessibility.Screen
import br.com.assistentezap.accessibility.ScreenDetector
import br.com.assistentezap.accessibility.UiNode
import br.com.assistentezap.accessibility.awaitTree
import br.com.assistentezap.core.ChatEntry
import br.com.assistentezap.core.ChatHistory
import br.com.assistentezap.core.Evidence
import br.com.assistentezap.core.MessageKind
import br.com.assistentezap.core.OperationResult
import br.com.assistentezap.core.OperationStatus
import br.com.assistentezap.diagnostics.Logger
import br.com.assistentezap.nlu.Normalizer
import br.com.assistentezap.whatsapp.WhatsAppSelectors as S
import kotlinx.coroutines.delay

/**
 * Lê as mensagens da conversa ABERTA (PHASE_07 item 8) pela árvore de acessibilidade. Termina sempre com a lista no
 * fim da conversa (os ordinais negativos de `AudioOps` contam dos áudios visíveis embaixo). Nunca loga texto.
 */
class ChatReader(private val a11y: A11yGateway, private val settleMs: Long = 400) {

    /** Linha visível: [entry] null = aviso do sistema; [divider] = rótulo do separador de dia, se a linha o tem. */
    data class Row(val entry: ChatEntry?, val divider: String?, val sig: String)

    suspend fun read(todayOnly: Boolean, minCount: Int = 5): ChatHistory {
        var root = a11y.snapshot() ?: return fail("whatsapp_not_open")
        if (ScreenDetector.detect(root) != Screen.CHAT) return fail("not_in_chat")
        // Logo após abrir, o cabeçalho já confere mas a lista pode ainda estar vazia (visto na inspeção).
        if (rows(root).isEmpty()) root = a11y.awaitTree(LOAD_MS) { rows(it).isNotEmpty() } ?: root
        root = toBottom(root)
        var rows = rows(root)
        var scrolls = 0
        while (scrolls < MAX_SCROLLS && needMore(rows, todayOnly, minCount)) {
            val list = NodeFinder.firstById(root, S.MESSAGE_LIST) ?: break
            if (!a11y.scrollBackward(list)) break
            delay(settleMs)
            root = a11y.snapshot() ?: break
            val older = rows(root)
            val merged = merge(older, rows)
            if (merged.size == rows.size) break // não rolou mais (início da conversa)
            rows = merged; scrolls++
        }
        if (scrolls > 0) a11y.snapshot()?.let { toBottom(it) }
        val picked = if (todayOnly) today(rows) else rows
        val entries = picked.mapNotNull { it.entry }
        Logger.i("ChatReader", "linhas=${rows.size} rolagens=$scrolls hoje=$todayOnly itens=${entries.size} tipos=${entries.groupingBy { it.kind }.eachCount()}")
        return ChatHistory(OperationResult(OperationStatus.SUCCESS, Evidence.E2, "read"), entries)
    }

    private suspend fun toBottom(start: UiNode): UiNode {
        var root = start
        repeat(MAX_SCROLLS) {
            val list = NodeFinder.firstById(root, S.MESSAGE_LIST) ?: return root
            val before = rows(root).lastOrNull()?.sig
            if (!a11y.scrollForward(list)) return root
            delay(settleMs)
            root = a11y.snapshot() ?: return root
            if (rows(root).lastOrNull()?.sig == before) return root
        }
        return root
    }

    private fun needMore(rows: List<Row>, todayOnly: Boolean, minCount: Int): Boolean =
        if (todayOnly) rows.none { it.divider != null } // sem separador visível: hoje pode começar mais acima
        else rows.count { it.entry != null } < minCount

    private fun fail(reason: String) = ChatHistory(OperationResult(OperationStatus.FAILED, Evidence.E0, reason))

    companion object {
        const val MAX_SCROLLS = 6
        const val LOAD_MS = 2_000L

        /** Linhas de mensagem visíveis, de cima para baixo (filhas diretas da lista). Lógica pura (testada em JVM). */
        fun rows(root: UiNode): List<Row> {
            val list = NodeFinder.firstById(root, S.MESSAGE_LIST) ?: return emptyList()
            return list.children.filter { it.shortId?.startsWith(S.ROW_PREFIX) == true }.map { row(it) }
        }

        private fun row(r: UiNode): Row {
            val divider = NodeFinder.firstById(r, S.DATE_DIVIDER)?.text?.trim()?.takeIf { it.isNotEmpty() }
            val time = NodeFinder.firstById(r, S.ROW_TIME)?.text
            val entry = if (time == null) null else {
                val kind = kindOf(r.shortId.orEmpty())
                val text = NodeFinder.firstById(r, S.MESSAGE_TEXT)?.text?.takeIf { it.isNotBlank() }
                val dur = if (kind == MessageKind.VOICE) NodeFinder.firstById(r, S.VOICE_DURATION)?.text?.let(::seconds) else null
                ChatEntry(kind, text, dur, fromMe = NodeFinder.firstById(r, S.ROW_STATUS) != null)
            }
            val sig = listOf(r.shortId, divider, time, entry?.kind, entry?.text?.hashCode(), entry?.voiceDurationSec, entry?.fromMe).joinToString("|")
            return Row(entry, divider, sig)
        }

        private fun kindOf(id: String): MessageKind = when (id.removePrefix(S.ROW_PREFIX)) {
            "text" -> MessageKind.TEXT
            "voice_note" -> MessageKind.VOICE
            "image" -> MessageKind.IMAGE
            "video" -> MessageKind.VIDEO
            "document" -> MessageKind.DOC
            else -> MessageKind.OTHER
        }

        /** "0:10" → 10; "1:05" → 65. */
        fun seconds(s: String): Int? = Regex("""^(\d+):(\d{2})$""").find(s.trim())?.destructured?.let { (m, ss) -> m.toInt() * 60 + ss.toInt() }

        /** [older] (tela de cima) + [current]: junta pela maior sobreposição entre o fim de [older] e o início de [current]. */
        fun merge(older: List<Row>, current: List<Row>): List<Row> {
            val max = minOf(older.size, current.size)
            for (k in max downTo 1) {
                if (older.takeLast(k).map { it.sig } == current.take(k).map { it.sig }) return older + current.drop(k)
            }
            return older + current
        }

        /** Linhas a partir do último separador "Hoje"; se o último separador é de outro dia, nada é de hoje. */
        fun today(rows: List<Row>): List<Row> {
            val last = rows.indexOfLast { it.divider != null }
            if (last < 0) return rows // nenhum separador nem rolando: tudo o que se vê é do mesmo dia (presumido hoje)
            return if (Normalizer.key(rows[last].divider!!) == "hoje") rows.drop(last) else emptyList()
        }
    }
}
