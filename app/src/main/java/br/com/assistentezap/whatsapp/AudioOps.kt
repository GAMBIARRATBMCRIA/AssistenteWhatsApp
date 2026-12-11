package br.com.assistentezap.whatsapp

import br.com.assistentezap.accessibility.A11yGateway
import br.com.assistentezap.accessibility.NodeFinder
import br.com.assistentezap.accessibility.Screen
import br.com.assistentezap.accessibility.ScreenDetector
import br.com.assistentezap.accessibility.UiNode
import br.com.assistentezap.accessibility.awaitTree
import br.com.assistentezap.core.Evidence
import br.com.assistentezap.core.OperationResult
import br.com.assistentezap.core.OperationStatus
import br.com.assistentezap.whatsapp.WhatsAppSelectors as S

/**
 * Tocar/parar mensagem de voz na conversa aberta (PHASE_04 item 6). EXPERIMENTAL: seletores de áudio ainda não
 * verificados (nenhuma conversa com áudio inspecionada). Sucesso exige E2: o controle virou "pausar"/"reproduzir".
 */
class AudioOps(
    private val a11y: A11yGateway,
    private val mediaActive: () -> Boolean = { false },
    private val timeoutMs: Long = 4_000,
) {
    @Volatile var playing = false
        private set

    private fun controls(root: UiNode) = NodeFinder.topToBottom(NodeFinder.byId(root, S.VOICE_CONTROL))
    private fun isPlayLabel(n: UiNode) = n.desc?.let { br.com.assistentezap.nlu.Normalizer.key(it).startsWith(br.com.assistentezap.nlu.Normalizer.key(S.VOICE_PLAY_PREFIX)) } == true

    /** Botões "Reproduzir mensagem de voz" (áudios parados), de cima para baixo. */
    fun playButtons(root: UiNode): List<UiNode> = controls(root).filter { isPlayLabel(it) }

    /** Controles de áudios em reprodução/pausa: rótulo diferente de "Reproduzir…" (rótulo exato não verificado). */
    fun pauseButtons(root: UiNode): List<UiNode> = controls(root).filter { !isPlayLabel(it) && !it.desc.isNullOrBlank() }

    /** [ordinal]: null/0/-1 = último visível; -2 = penúltimo; n ≥ 1 = n-ésimo de cima para baixo. */
    suspend fun play(ordinal: Int?): OperationResult {
        var root = a11y.snapshot() ?: return fail("whatsapp_not_open")
        if (ScreenDetector.detect(root) != Screen.CHAT) return fail("not_in_chat")
        var buttons = playButtons(root)
        var tries = 0
        while (buttons.isEmpty() && tries < 3) {
            val list = NodeFinder.firstById(root, S.MESSAGE_LIST) ?: NodeFinder.firstScrollable(root) ?: break
            a11y.scrollBackward(list); tries++
            root = a11y.awaitTree(1_000) { playButtons(it).isNotEmpty() } ?: (a11y.snapshot() ?: break)
            buttons = playButtons(root)
        }
        if (buttons.isEmpty()) return fail("no_voice")
        val target = when {
            ordinal == null || ordinal == 0 || ordinal == -1 -> buttons.last()
            ordinal < 0 -> buttons.getOrNull(buttons.size + ordinal) ?: return fail("no_option") // -2 = penúltimo
            else -> buttons.getOrNull(ordinal - 1) ?: return fail("no_option")
        }
        val clickable = target.clickableSelfOrAncestor() ?: return fail("not_clickable")
        if (!a11y.click(clickable)) return fail("click")
        val confirmed = a11y.awaitTree(timeoutMs) { pauseButtons(it).isNotEmpty() } != null || mediaActive()
        playing = true
        return if (confirmed) OperationResult(OperationStatus.SUCCESS, Evidence.E2, "playing")
        else OperationResult(OperationStatus.UNCONFIRMED, Evidence.E1, "clicked")
    }

    suspend fun stop(): OperationResult {
        val root = a11y.snapshot() ?: return fail("no_window")
        val pause = pauseButtons(root).lastOrNull()?.clickableSelfOrAncestor() ?: run { playing = false; return fail("not_playing") }
        if (!a11y.click(pause)) return fail("click")
        playing = false
        val confirmed = a11y.awaitTree(timeoutMs) { pauseButtons(it).isEmpty() } != null
        return OperationResult(if (confirmed) OperationStatus.SUCCESS else OperationStatus.UNCONFIRMED, if (confirmed) Evidence.E2 else Evidence.E1, "stopped")
    }

    fun markEnded() { playing = false }

    private fun fail(reason: String) = OperationResult(OperationStatus.FAILED, Evidence.E0, reason)
}
