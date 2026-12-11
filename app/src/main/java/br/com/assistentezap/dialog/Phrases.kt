package br.com.assistentezap.dialog

import br.com.assistentezap.core.IncomingMessage
import br.com.assistentezap.core.MessageKind

/** Textos falados (pt-BR). Curtos (≤ 2 frases). Ponto único de edição. */
object Phrases {
    const val NOTHING_NEW = "Nada novo."
    const val DIDNT_UNDERSTAND = "Não entendi, pode repetir?"
    const val EXAMPLE = "Tente, por exemplo: tem mensagem nova?"
    const val NOTHING_TO_CONFIRM = "Não há nada para confirmar."
    const val CANCELLED = "Cancelado."
    const val OK = "Pronto."
    const val NOT_AVAILABLE_YET = "Ainda não sei fazer isso."
    const val WHO_TO = "Para quem?"
    const val WHAT_TO_SAY = "O que você quer dizer?"
    const val NO_LIST = "Não tenho uma lista para escolher."
    const val NO_OPTION = "Não tenho essa opção."
    const val NO_WHERE_BACK = "Não há para onde voltar."
    const val CONTACT_NOT_FOUND = "Não achei esse contato."
    const val SEND_UNCONFIRMED = "Enviei, mas não consegui confirmar."
    const val SEND_FAILED = "Não consegui enviar. Quer tentar de novo?"
    const val BYE = "Até logo."
    const val NO_CALL = "Nenhuma ligação agora."
    const val CALLS_UNAVAILABLE = "Ainda não consigo ver ligações."
    const val READ_MORE = "Quer ouvir as outras?"
    const val HELP_IDLE = "Você pode dizer: tem mensagem nova, lê as mensagens da Maria, ou responde que estou chegando."
    const val HELP_CONFIRM = "Diga sim para enviar, ou não para mudar o texto."
    const val HELP_LISTING = "Diga o número, como a segunda, ou diga responde seguido da mensagem."

    private val feminine = listOf("zero", "uma", "duas", "três", "quatro", "cinco", "seis", "sete", "oito", "nove", "dez")
    private val masculine = listOf("zero", "um", "dois", "três", "quatro", "cinco", "seis", "sete", "oito", "nove", "dez")

    fun number(n: Int, fem: Boolean): String = (if (fem) feminine else masculine).getOrNull(n) ?: n.toString()

    fun noMessagesFrom(name: String) = "Nenhuma mensagem de $name."
    fun contactSaved(alias: String, name: String) = "Certo, $alias é $name."
    fun askWhich(a: String, b: String) = "$a ou $b?"
    fun confirmSend(name: String, text: String) = "Você quer enviar para $name: $text?"
    fun sent(name: String) = "Enviada para $name."
    fun rateChanged(faster: Boolean) = if (faster) "Falando mais rápido." else "Falando mais devagar."
    fun volumeChanged(up: Boolean) = if (up) "Mais alto." else "Mais baixo."

    /** "Você tem três mensagens: duas de Maria e uma de João." */
    fun summary(groups: List<Pair<String, Int>>): String {
        val total = groups.sumOf { it.second }
        val parts = groups.map { (n, c) -> "${number(c, true)} de $n" }
        val list = when (parts.size) {
            1 -> parts[0]
            else -> parts.dropLast(1).joinToString(", ") + " e " + parts.last()
        }
        return if (total == 1) "Você tem uma mensagem, de ${groups[0].first}." else "Você tem ${number(total, true)} mensagens: $list."
    }

    /** Mantém ? e ! (entonação de pergunta/exclamação na voz); acrescenta ponto só se não houver pontuação final. */
    fun endSentence(text: String): String {
        val t = text.trim().trimEnd(',', ';', ':').trim()
        return if (t.isEmpty() || t.last() in ".?!…") t else "$t."
    }

    fun message(m: IncomingMessage): String {
        val who = if (m.isGroup) "No grupo ${m.groupName ?: "sem nome"}, ${m.senderName} disse" else "${m.senderName} enviou"
        return when (m.kind) {
            MessageKind.TEXT -> if (m.text.isNullOrBlank()) "${m.senderName} enviou uma mensagem, mas o WhatsApp não mostra o conteúdo."
                                else "$who: ${endSentence(m.text)}"
            MessageKind.VOICE -> "${m.senderName} enviou um áudio${m.voiceDurationSec?.let { " de $it segundos" } ?: ""}."
            MessageKind.IMAGE -> "${m.senderName} enviou uma foto."
            MessageKind.VIDEO -> "${m.senderName} enviou um vídeo."
            MessageKind.DOC -> "${m.senderName} enviou um documento."
            MessageKind.OTHER -> "${m.senderName} enviou uma mensagem sem conteúdo legível."
        }
    }
}
