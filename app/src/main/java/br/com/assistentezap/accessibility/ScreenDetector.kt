package br.com.assistentezap.accessibility

import br.com.assistentezap.whatsapp.WhatsAppSelectors as S

enum class Screen { CHAT_LIST, CHAT, OTHER, NONE }

/** Classifica a tela do WhatsApp antes de agir (PHASE_04 item 3). Lógica pura. */
object ScreenDetector {
    fun detect(root: UiNode?): Screen {
        if (root == null) return Screen.NONE
        val hasEntry = NodeFinder.firstById(root, S.CHAT_ENTRY) != null
        val hasHeader = NodeFinder.firstById(root, S.CHAT_HEADER_NAME) != null
        if (hasEntry && hasHeader) return Screen.CHAT
        if (NodeFinder.firstById(root, S.CHAT_ROW_NAME) != null || NodeFinder.firstById(root, S.SEARCH_BAR) != null) return Screen.CHAT_LIST
        return Screen.OTHER
    }

    /** Nome no cabeçalho da conversa aberta (null se não estiver numa conversa). */
    fun chatTitle(root: UiNode?): String? =
        root?.let { NodeFinder.firstById(it, S.CHAT_HEADER_NAME)?.text }
}
