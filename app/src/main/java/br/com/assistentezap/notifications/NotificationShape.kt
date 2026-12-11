package br.com.assistentezap.notifications

/**
 * Descreve a ESTRUTURA de uma notificação sem conteúdo (para criar fixtures reais da Fase 03, KL-14):
 * categoria, flags, tamanhos e o 1º caractere apenas quando não é letra/dígito (marcadores como 🎤 📷).
 */
object NotificationShape {
    fun describe(r: RawNotification): String {
        fun marker(s: String?): String {
            val t = s?.replace("\u200E", "")?.trim().orEmpty()
            if (t.isEmpty()) return "-"
            val cp = t.codePointAt(0)
            return if (Character.isLetterOrDigit(cp)) "L" else String(Character.toChars(cp))
        }
        val senders = r.messages.mapNotNull { it.sender }.toSet().size
        return "cat=${r.category} summary=${r.isGroupSummary} title=${r.title?.length ?: -1} text=${r.text?.length ?: -1}" +
            " textMark=${marker(r.text)} conv=${r.conversationTitle != null} convEqTitle=${r.conversationTitle == r.title}" +
            " isGroup=${r.isGroupConversation} msgs=${r.messages.size} senders=$senders" +
            " msgMarks=${r.messages.joinToString("") { marker(it.text) }} reply=${r.replyAvailable}"
    }
}
