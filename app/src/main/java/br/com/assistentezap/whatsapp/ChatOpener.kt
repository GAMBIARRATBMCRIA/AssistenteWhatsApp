package br.com.assistentezap.whatsapp

import br.com.assistentezap.accessibility.A11yGateway
import br.com.assistentezap.accessibility.NodeFinder
import br.com.assistentezap.accessibility.Screen
import br.com.assistentezap.accessibility.ScreenDetector
import br.com.assistentezap.accessibility.awaitTree
import br.com.assistentezap.core.Evidence
import br.com.assistentezap.core.OperationResult
import br.com.assistentezap.core.OperationStatus
import br.com.assistentezap.diagnostics.Logger
import br.com.assistentezap.whatsapp.WhatsAppSelectors as S

/**
 * Abre a conversa de um contato (TD-10): 1) contentIntent da notificação; 2) link por telefone; 3) busca pela a11y.
 * Sucesso só com evidência E2: cabeçalho da conversa aberta corresponde ao nome procurado.
 */
class ChatOpener(
    private val a11y: A11yGateway,
    private val openByNotification: (chatKey: String) -> Boolean,
    private val openByPhone: (name: String) -> Boolean,
    private val isLocked: () -> Boolean,
    private val timeoutMs: Long = 6_000,
) {
    suspend fun open(chatKey: String?, name: String): OperationResult {
        if (isLocked()) return fail("locked")
        if (!a11y.isConnected()) return OperationResult(OperationStatus.UNAVAILABLE, Evidence.E0, "a11y_off")
        if (inChat(a11y.snapshot(), name)) return ok("already_open")
        if (chatKey != null && openByNotification(chatKey) && awaitChat(name)) return ok("notification")
        if (openByPhone(name) && awaitChat(name)) return ok("phone")
        return openBySearch(name)
    }

    private fun inChat(root: br.com.assistentezap.accessibility.UiNode?, name: String) =
        ScreenDetector.detect(root) == Screen.CHAT && NodeFinder.nameMatches(ScreenDetector.chatTitle(root), name)

    private suspend fun awaitChat(name: String) = a11y.awaitTree(timeoutMs) { inChat(it, name) } != null

    private suspend fun openBySearch(name: String): OperationResult {
        if (!a11y.launchWhatsApp()) return fail("launch")
        var root = a11y.awaitTree(timeoutMs) { ScreenDetector.detect(it).let { s -> s == Screen.CHAT || s == Screen.CHAT_LIST } }
            ?: return fail("whatsapp_ui")
        if (inChat(root, name)) return ok("search_already_open")
        repeat(5) {
            if (ScreenDetector.detect(root) == Screen.CHAT_LIST) return@repeat
            a11y.back()
            root = a11y.awaitTree(timeoutMs) { ScreenDetector.detect(it) == Screen.CHAT_LIST } ?: root
        }
        if (ScreenDetector.detect(root) != Screen.CHAT_LIST) return fail("not_chat_list")
        val bar = NodeFinder.firstById(root, S.SEARCH_BAR)?.clickableSelfOrAncestor() ?: return fail("no_search")
        a11y.click(bar)
        val withEdit = a11y.awaitTree(timeoutMs) { NodeFinder.firstEditable(it) != null } ?: return fail("no_search_input")
        a11y.setText(NodeFinder.firstEditable(withEdit)!!, name)
        val results = a11y.awaitTree(timeoutMs) { r -> NodeFinder.byId(r, S.CHAT_ROW_NAME).any { NodeFinder.nameMatches(it.text, name) } }
            ?: return fail("not_found")
        val row = NodeFinder.byId(results, S.CHAT_ROW_NAME).first { NodeFinder.nameMatches(it.text, name) }.clickableSelfOrAncestor()
            ?: return fail("row_not_clickable")
        a11y.click(row)
        return if (awaitChat(name)) ok("search") else fail("not_opened")
    }

    private fun ok(via: String): OperationResult {
        Logger.d("ChatOpener", "conversa aberta via $via")
        return OperationResult(OperationStatus.SUCCESS, Evidence.E2, via)
    }

    private fun fail(reason: String): OperationResult {
        Logger.d("ChatOpener", "falha: $reason")
        return OperationResult(OperationStatus.FAILED, Evidence.E0, reason)
    }
}
