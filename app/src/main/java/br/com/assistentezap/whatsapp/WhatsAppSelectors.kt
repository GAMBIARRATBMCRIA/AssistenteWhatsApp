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
    /** VERIFICADO: o botão "Enviar" (ImageButton clicável, id `send`) só existe com texto digitado na caixa `entry`. */
    val SEND_BUTTON = listOf("send")
    val MESSAGE_TEXT = listOf("message_text")

    // Gravação de áudio — VERIFICADO (2.26.47.82): segurar `voice_note_btn` (700 ms) e deslizar para cima ≈ 3× a altura
    // do botão TRAVA a gravação. Segurar só mostra `voice_note_btn_slider`; deslizar para a esquerda cancela.
    // Gravação travada: Descartar / Pausar / Enviar abaixo.
    val RECORD_SLIDER = listOf("voice_note_btn_slider")
    val RECORD_DISCARD = listOf("voice_note_cancel_btn_v2")   // "Descartar mensagem de voz"
    val RECORD_PAUSE = listOf("voice_note_draft_stop_btn_v2") // "Pausar" (vira rascunho)
    val RECORD_SEND = listOf("draft_send_v2")                 // "Enviar"
    const val RECORD_HOLD_MS = 700L
    const val RECORD_SWIPE_MS = 600L
    /** Distância de deslize para travar, em múltiplos da altura do botão de voz. */
    const val RECORD_LOCK_HEIGHTS = 3
    val MESSAGE_LIST = listOf("list")

    // Mensagens de voz — VERIFICADO (2.26.47.82): linha `conversation_row_voice_note`; botão `control_btn` (ImageButton
    // clicável) com descrição "Reproduzir mensagem de voz"; bolha `main_layout` com descrição
    // "<remetente>, mensagem de voz, <N> segundos, <hora>, <estado>"; `audio_seekbar` "... N segundo(s) reproduzidos".
    // Durante a reprodução o botão passa a "Pausar mensagem de voz" (VERIFICADO); qualquer rótulo que não comece com "Reproduzir" vale como tocando.
    // Histórico da conversa — VERIFICADO (2.26.47.82, conversa própria, inspeção `chatdump` 2026-12-11 sem conteúdo):
    // cada linha é filha direta de `list` com id `conversation_row_<tipo>` (text, voice_note, document, …; avisos do
    // sistema como `conversation_row_ephemeral_setting_change` não têm hora). O separador de dia
    // (`conversation_row_date_divider`) fica DENTRO da 1ª linha do dia. `date` = hora; `status` (tiques) só nas
    // mensagens enviadas por mim (em recebidas NÃO VERIFICADO: inferido do padrão do WhatsApp); `description` do áudio = "m:ss".
    const val ROW_PREFIX = "conversation_row_"
    val DATE_DIVIDER = listOf("conversation_row_date_divider")
    val ROW_TIME = listOf("date")
    val ROW_STATUS = listOf("status")
    val VOICE_DURATION = listOf("description")
    val VOICE_CONTROL = listOf("control_btn")
    const val VOICE_PLAY_PREFIX = "Reproduzir mensagem de voz"
    val VOICE_ROW = listOf("conversation_row_voice_note")
}
