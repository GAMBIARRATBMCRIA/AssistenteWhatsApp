package br.com.assistentezap.whatsapp

/**
 * Seletores do WhatsApp num único lugar (TD-11). Verificados no WhatsApp [VERIFIED_VERSION] (pt-BR, SM-M556B) por
 * inspeção estrutural, exceto os marcados NÃO VERIFICADO. Ao atualizar o WhatsApp, revalidar com o selftest.
 */
object WhatsAppSelectors {
    const val PACKAGE = "com.whatsapp"
    const val VERIFIED_VERSION = "2.26.47.82"

    // Lista de conversas
    val CHAT_ROW = listOf("contact_row_container")
    val CHAT_ROW_NAME = listOf("conversations_row_contact_name")
    val SEARCH_BAR = listOf("search_bar_inner_layout", "my_search_bar", "menuitem_search")

    // Conversa aberta
    val CHAT_HEADER_NAME = listOf("conversation_contact_name")
    val CHAT_ENTRY = listOf("entry")
    val BACK_BUTTON = listOf("whatsapp_toolbar_home")
    /** Não é clicável pela a11y: gravar exige "tocar e segurar" (descrição do próprio botão). */
    val VOICE_NOTE_BUTTON = listOf("voice_note_btn")
    val SEND_BUTTON = listOf("send") // NÃO VERIFICADO (aparece só com texto digitado)
    val MESSAGE_LIST = listOf("list")

    // Mensagens de voz — NÃO VERIFICADO (nenhuma conversa com áudio inspecionada ainda)
    val VOICE_PLAY_DESC = listOf("Reproduzir", "Tocar", "Play")
    val VOICE_PAUSE_DESC = listOf("Pausar", "Pause")
    val VOICE_ROW_ID_HINTS = listOf("voice_note", "audio", "ptt")
}
