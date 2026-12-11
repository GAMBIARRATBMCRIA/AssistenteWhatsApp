package br.com.assistentezap.dialog

import br.com.assistentezap.core.BusyReason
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
    const val SAY_NAME_AGAIN = "Tudo bem. Diga o nome de novo."
    const val ALIAS_NEEDS_CONTACT = "Só consigo guardar apelidos de contatos salvos na agenda."
    fun contactNotFound(raw: String) = if (raw.isBlank()) CONTACT_NOT_FOUND else "Não achei $raw nos seus contatos."
    fun confirmContact(name: String) = "Você quis dizer $name?"
    const val SEND_UNCONFIRMED = "Enviei, mas não consegui confirmar."
    const val SEND_FAILED = "Não consegui enviar. Quer tentar de novo?"
    const val BYE = "Até logo."
    const val NO_CALL = "Nenhuma ligação agora."
    const val AUDIO_UNCONFIRMED = "Enviei o áudio, mas não consegui confirmar."
    const val AUDIO_DISCARDED = "Áudio descartado."
    const val RECORD_ABORTED = "Gravação descartada: passou de cinco minutos."
    const val NOT_RECORDING = "Não estou gravando nada."
    const val HEALTH_A11Y = "Atenção: a acessibilidade do assistente está desligada. Tocar e enviar áudios não vai funcionar."
    const val HEALTH_LISTENER = "Atenção: o acesso às notificações está desligado. Não consigo ver mensagens novas."

    fun chatOpened(name: String) = if (name == SELF_NAME) "Abri a sua conversa." else "Abri a conversa com $name."

    /** Curta e com a resposta esperada: a versão longa ("Fale após o bipe…") deixou o usuário esperando um bipe sem dizer "sim" (teste real 2026-12-11). */
    fun askRecord(name: String) = "Gravar um áudio para ${if (name == SELF_NAME) "você" else name}? Diga sim."

    /** Dita depois do "sim" e ANTES de gravar: durante a gravação nada é falado (o WhatsApp gravaria a fala do assistente). */
    const val RECORD_HOWTO = "Fale depois do bipe. Volume baixo envia, volume alto cancela."

    fun audioSent(name: String) = if (name == SELF_NAME) "Áudio enviado para você." else "Áudio enviado para $name."
    const val A11Y_OFF = "Preciso que o serviço de acessibilidade do assistente esteja ligado."

    /** Nome usado para a conversa do próprio usuário (no WhatsApp aparece como "<nome> (Você)"). */
    const val SELF_NAME = "Você"

    fun willPlay(name: String?) = if (name == SELF_NAME) "Vou tocar o seu áudio. Aperte volume para baixo para parar." else willPlayOf(name)

    private fun willPlayOf(name: String?) = if (name != null) "Vou tocar o áudio de $name. Aperte volume para baixo para parar." else "Vou tocar o áudio. Aperte volume para baixo para parar."

    fun audioFailure(reason: String?) = when (reason) {
        "locked" -> "Desbloqueie o celular para eu continuar."
        "no_voice" -> "Não achei áudio nessa conversa."
        "whatsapp_not_open", "not_in_chat" -> "Diga de quem é o áudio, por exemplo: toca o último áudio da Maria."
        "no_option" -> "Não tem esse áudio."
        "not_found", "not_opened" -> "Não consegui abrir a conversa."
        "not_playing" -> "Nenhum áudio tocando."
        "not_locked", "gesture", "no_mic_button" -> "Não consegui começar a gravar."
        "sent_unintentionally" -> "O áudio foi enviado antes da hora. Verifique a conversa."
        "no_button", "click", "not_recording" -> "Não consegui concluir a gravação."
        else -> "Não consegui tocar o áudio."
    }
    /** Falha ao abrir conversa (OPEN_CHAT): nunca falar de áudio (teste real 2026-12-11: "whatsapp_ui" virava "tocar o áudio"). */
    fun openFailure(reason: String?) = if (reason == "locked") audioFailure(reason) else "Não consegui abrir a conversa."
    const val CALLS_UNAVAILABLE = "Ainda não consigo ver ligações."
    const val READ_MORE = "Quer ouvir as outras?"
    const val HELP_IDLE = "Você pode dizer: tem mensagem nova, lê as mensagens da Maria, ou responde que estou chegando."
    const val HELP_CONFIRM = "Diga sim para enviar, ou não para mudar o texto."
    const val HELP_LISTING = "Diga o número, como a segunda, ou diga responde seguido da mensagem."

    private val feminine = listOf("zero", "uma", "duas", "três", "quatro", "cinco", "seis", "sete", "oito", "nove", "dez")
    private val masculine = listOf("zero", "um", "dois", "três", "quatro", "cinco", "seis", "sete", "oito", "nove", "dez")

    fun number(n: Int, fem: Boolean): String = (if (fem) feminine else masculine).getOrNull(n) ?: n.toString()

    /** PHASE_08 4h: até [MAX_LISTED] nomes; o resto só é contado. */
    fun contactsNamed(raw: String, names: List<String>): String = when (names.size) {
        0 -> "Não achei contatos com o nome $raw."
        1 -> "Um contato: ${names[0]}."
        else -> {
            val shown = names.take(MAX_LISTED)
            val list = if (shown.size == names.size) shown.dropLast(1).joinToString(", ") + " e " + shown.last() else shown.joinToString(", ")
            val more = if (names.size > shown.size) ", e mais ${names.size - shown.size}" else ""
            "${number(names.size, fem = false).replaceFirstChar { it.uppercase() }} contatos: $list$more."
        }
    }
    private const val MAX_LISTED = 6

    fun noMessagesFrom(name: String) = "Nenhuma mensagem de $name."
    fun noMessagesToday(name: String) = if (name == SELF_NAME) "Nenhuma mensagem de hoje na sua conversa." else "Nenhuma mensagem de hoje na conversa com $name."
    fun contactSaved(alias: String, name: String) = "Certo, $alias é $name."
    fun askWhich(a: String, b: String) = "$a ou $b?"
    /** "escrita" deixa claro que é TEXTO (não áudio) — confusão real de 2026-12-11. */
    fun confirmSend(name: String, text: String) = "Enviar mensagem escrita para $name: $text?"
    fun sent(name: String) = "Enviada para $name."
    fun rateChanged(faster: Boolean) = if (faster) "Falando mais rápido." else "Falando mais devagar."
    fun volumeChanged(up: Boolean) = if (up) "Mais alto." else "Mais baixo."

    /** "Você tem três mensagens: duas de Maria e uma de João." */
    fun summary(groups: List<Pair<String, Int>>): String {
        val total = groups.sumOf { it.second }
        return if (total == 1) "Você tem uma mensagem, de ${groups[0].first}." else "Você tem ${number(total, true)} mensagens: ${countList(groups)}."
    }

    /** PHASE_07 item 5 (pedido do usuário): "Enquanto você ouvia o áudio, chegaram duas mensagens: uma de Maria e uma de João. Quer ouvir ou responder?" */
    fun queuedSummary(reason: BusyReason, groups: List<Pair<String, Int>>): String {
        val whileDoing = when (reason) {
            BusyReason.AUDIO -> "Enquanto você ouvia o áudio"
            BusyReason.RECORDING -> "Enquanto você gravava o áudio"
            BusyReason.CONVERSATION -> "Enquanto conversávamos"
        }
        val total = groups.sumOf { it.second }
        val what = if (total == 1) "chegou uma mensagem de ${groups[0].first}" else "chegaram ${number(total, true)} mensagens: ${countList(groups)}"
        return "$whileDoing, $what. Quer ouvir ou responder?"
    }

    private fun countList(groups: List<Pair<String, Int>>): String {
        val parts = groups.map { (n, c) -> "${number(c, true)} de $n" }
        return if (parts.size == 1) parts[0] else parts.dropLast(1).joinToString(", ") + " e " + parts.last()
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
