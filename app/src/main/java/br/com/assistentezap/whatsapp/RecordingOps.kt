package br.com.assistentezap.whatsapp

import br.com.assistentezap.accessibility.A11yGateway
import br.com.assistentezap.accessibility.Bounds
import br.com.assistentezap.accessibility.NodeFinder
import br.com.assistentezap.accessibility.Screen
import br.com.assistentezap.accessibility.ScreenDetector
import br.com.assistentezap.accessibility.UiNode
import br.com.assistentezap.accessibility.awaitTree
import br.com.assistentezap.core.Evidence
import br.com.assistentezap.core.OperationResult
import br.com.assistentezap.core.OperationStatus
import br.com.assistentezap.diagnostics.Logger
import br.com.assistentezap.whatsapp.WhatsAppSelectors as S

/**
 * Gravar e enviar áudio pelo botão NATIVO do WhatsApp (MASTER §5.5; TD-17). O botão não é clicável pela acessibilidade:
 * segura-se e desliza-se para cima até travar (gesto relativo aos bounds do botão). Estado travado = botões
 * Descartar/Pausar/Enviar. Nada é enviado sem [finish] com send=true.
 */
class RecordingOps(private val a11y: A11yGateway, private val timeoutMs: Long = 4_000, private val settleMs: Long = 2_000) {
    @Volatile var recording = false
        private set

    private fun voiceBubbles(root: UiNode) = NodeFinder.byId(root, S.VOICE_ROW).size
    private fun locked(root: UiNode) = NodeFinder.firstById(root, S.RECORD_DISCARD) != null && NodeFinder.firstById(root, S.RECORD_SEND) != null

    suspend fun start(): OperationResult {
        if (recording) return fail("already_recording")
        val first = a11y.snapshot() ?: return fail("whatsapp_not_open")
        if (ScreenDetector.detect(first) != Screen.CHAT) return fail("not_in_chat")
        if (NodeFinder.firstById(first, S.VOICE_NOTE_BUTTON) == null) return fail("no_mic_button")
        val root = settled() ?: return fail("mic_not_settled")
        val mic = NodeFinder.firstById(root, S.VOICE_NOTE_BUTTON) ?: return fail("no_mic_button")
        val before = voiceBubbles(root)
        val ok = a11y.holdAndSwipe(mic, S.RECORD_HOLD_MS, -S.RECORD_LOCK_HEIGHTS * mic.bounds.height, S.RECORD_SWIPE_MS)
        if (!ok) return fail("gesture")
        val lockedRoot = a11y.awaitTree(timeoutMs) { locked(it) }
        if (lockedRoot != null) {
            recording = true
            return OperationResult(OperationStatus.SUCCESS, Evidence.E2, "locked")
        }
        // Não travou: se algo foi enviado sem querer, dizer; se ainda segura (slider), soltar cancelando é impossível → relatar.
        val now = a11y.snapshot()
        return when {
            now != null && voiceBubbles(now) > before -> {
                Logger.w("Recording", "gravação enviada sem travar (liberação do gesto)")
                OperationResult(OperationStatus.FAILED, Evidence.E2, "sent_unintentionally")
            }
            else -> fail("not_locked")
        }
    }

    /** send=true → Enviar (E2: bolha de voz nova); send=false → Descartar (E2: controles somem e nenhuma bolha nova). */
    suspend fun finish(send: Boolean): OperationResult {
        val root = a11y.snapshot() ?: return fail("whatsapp_not_open")
        if (!locked(root)) { recording = false; return fail("not_recording") }
        val before = voiceBubbles(root)
        val target = NodeFinder.firstById(root, if (send) S.RECORD_SEND else S.RECORD_DISCARD)?.clickableSelfOrAncestor() ?: return fail("no_button")
        if (!a11y.click(target)) return fail("click")
        recording = false
        return if (send) {
            val seen = a11y.awaitTree(timeoutMs + 3_000) { voiceBubbles(it) > before && !locked(it) } != null
            if (seen) OperationResult(OperationStatus.SUCCESS, Evidence.E2, "sent")
            else OperationResult(OperationStatus.UNCONFIRMED, Evidence.E1, "clicked")
        } else {
            val gone = a11y.awaitTree(timeoutMs) { !locked(it) && voiceBubbles(it) == before } != null
            if (gone) OperationResult(OperationStatus.SUCCESS, Evidence.E2, "discarded")
            else OperationResult(OperationStatus.UNCONFIRMED, Evidence.E1, "clicked")
        }
    }

    /**
     * O gesto usa coordenadas: espera o botão de gravar parar DENTRO da tela (mesmos bounds em duas leituras seguidas).
     * Teste real 2026-12-11: conversa aberta pelo link wa.me ainda deslizava; toque em x=2066 numa tela de 1080 → nada.
     */
    private suspend fun settled(): UiNode? {
        val screen = a11y.screenBounds()
        var last: Bounds? = null
        return a11y.awaitTree(settleMs) { root ->
            val b = NodeFinder.firstById(root, S.VOICE_NOTE_BUTTON)?.bounds
            val ok = b != null && b == last && (screen == null || inside(b, screen))
            last = b
            ok
        }
    }

    private fun inside(b: Bounds, s: Bounds) = b.left >= s.left && b.top >= s.top && b.right <= s.right && b.bottom <= s.bottom

    private fun fail(reason: String) = OperationResult(OperationStatus.FAILED, Evidence.E0, reason)
}
