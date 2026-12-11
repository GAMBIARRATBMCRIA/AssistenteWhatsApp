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
import br.com.assistentezap.nlu.Normalizer
import br.com.assistentezap.whatsapp.WhatsAppSelectors as S

/**
 * Envia texto na conversa ABERTA digitando na caixa e tocando em "Enviar" (fallback do RemoteInput; PHASE_05).
 * Sucesso (E2) só quando uma bolha nova com o mesmo texto aparece e a caixa esvazia.
 */
class TextOps(private val a11y: A11yGateway, private val timeoutMs: Long = 5_000) {

    private fun bubbles(root: UiNode, text: String): Int {
        val k = Normalizer.key(text)
        return NodeFinder.byId(root, S.MESSAGE_TEXT).count { Normalizer.key(it.text.orEmpty()) == k }
    }

    suspend fun send(text: String): OperationResult {
        val root = a11y.snapshot() ?: return fail("whatsapp_not_open")
        if (ScreenDetector.detect(root) != Screen.CHAT) return fail("not_in_chat")
        val entry = NodeFinder.firstById(root, S.CHAT_ENTRY) ?: return fail("no_entry")
        val before = bubbles(root, text)
        if (!a11y.setText(entry, text)) return fail("set_text")
        val withSend = a11y.awaitTree(timeoutMs) { NodeFinder.firstById(it, S.SEND_BUTTON) != null } ?: return fail("no_send_button")
        val send = NodeFinder.firstById(withSend, S.SEND_BUTTON)!!.clickableSelfOrAncestor() ?: return fail("send_not_clickable")
        if (!a11y.click(send)) return fail("click")
        val seen = a11y.awaitTree(timeoutMs) { bubbles(it, text) > before } != null
        return if (seen) OperationResult(OperationStatus.SUCCESS, Evidence.E2, "bubble")
        else OperationResult(OperationStatus.UNCONFIRMED, Evidence.E1, "clicked")
    }

    private fun fail(reason: String) = OperationResult(OperationStatus.FAILED, Evidence.E0, reason)
}
