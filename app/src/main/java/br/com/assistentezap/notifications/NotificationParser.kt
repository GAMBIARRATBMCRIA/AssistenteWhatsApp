package br.com.assistentezap.notifications

import br.com.assistentezap.core.CallEvent
import br.com.assistentezap.core.CallState
import br.com.assistentezap.core.IncomingMessage
import br.com.assistentezap.core.MessageKind
import br.com.assistentezap.nlu.Normalizer

sealed interface ParseResult {
    data class Messages(val list: List<IncomingMessage>) : ParseResult
    data class Call(val event: CallEvent) : ParseResult
    data class Ignored(val reason: String) : ParseResult
}

/**
 * Converte notificações do WhatsApp em mensagens/chamadas (PHASE_03). Tolerante: campo ausente degrada, nunca lança.
 * Os padrões de texto (marcadores de voz/foto/chamada) são EXPERIMENTAIS: variam por versão (KL-14) e devem ser
 * confirmados com notificações reais do aparelho.
 */
object NotificationParser {
    val WHATSAPP_PACKAGES = setOf("com.whatsapp", "com.whatsapp.w4b")

    private val countOnly = Regex("^\\d+\\s+(novas?\\s+)?mensagens?$", RegexOption.IGNORE_CASE)
    private val multiChatSummary = Regex("\\d+\\s+(novas?\\s+)?mensagens?\\s+de\\s+\\d+\\s+(conversas?|chats?)", RegexOption.IGNORE_CASE)
    private val duration = Regex("(\\d{1,2}):(\\d{2})")
    private val callWords = Regex("chamada de voz|chamada de v[ií]deo|liga[cç][aã]o|videochamada|incoming (voice|video) call|voice call|video call", RegexOption.IGNORE_CASE)
    private val ongoingWords = Regex("em andamento|ongoing|em chamada|conectando|chamando\\.\\.\\.|calling", RegexOption.IGNORE_CASE)
    private val missedWords = Regex("perdida|missed", RegexOption.IGNORE_CASE)

    fun parse(raw: RawNotification): ParseResult = try {
        parseInternal(raw)
    } catch (e: Exception) {
        ParseResult.Ignored("erro_parser")
    }

    private fun parseInternal(raw: RawNotification): ParseResult {
        if (raw.pkg !in WHATSAPP_PACKAGES) return ParseResult.Ignored("outro_app")
        if (isCall(raw)) return parseCall(raw)
        if (raw.isGroupSummary) return ParseResult.Ignored("resumo")
        val body = clean(raw.text)
        // Resumo agrupado sem a flag (ou com título do app): nunca vira mensagem de "WhatsApp".
        if (body != null && multiChatSummary.containsMatchIn(body)) return ParseResult.Ignored("resumo")
        if (clean(raw.title).equals("WhatsApp", ignoreCase = true) && raw.messages.isEmpty()) return ParseResult.Ignored("resumo")
        if (raw.messages.isEmpty() && body != null && countOnly.matches(body)) {
            // "3 novas mensagens": sem conteúdo; registra só a ocorrência da conversa.
            val sender = clean(raw.title) ?: return ParseResult.Ignored("sem_titulo")
            return ParseResult.Messages(listOf(build(raw, sender, null, raw.postTime, sender)))
        }
        val title = clean(raw.title)
        val convTitle = clean(raw.conversationTitle)
        val group = raw.isGroupConversation
            ?: (convTitle != null && raw.messages.any { m -> m.sender != null && clean(m.sender) != convTitle })
        val groupName = if (group) (convTitle ?: title) else null

        val list = ArrayList<IncomingMessage>()
        if (raw.messages.isNotEmpty()) {
            for (m in raw.messages) {
                val sender = clean(m.sender) ?: title ?: continue
                list += build(raw, sender, clean(m.text), if (m.timestamp > 0) m.timestamp else raw.postTime, groupName, group)
            }
        } else {
            val text = body ?: return ParseResult.Ignored("sem_texto")
            // Legado: grupo vem como "Família: Ana" ou título "Ana @ Família"
            var sender = title ?: return ParseResult.Ignored("sem_titulo")
            var content: String? = text
            var gName = groupName
            if (gName == null && title.contains(" @ ")) {
                sender = title.substringBefore(" @ ").trim(); gName = title.substringAfter(" @ ").trim()
            }
            list += build(raw, sender, content, raw.postTime, gName, gName != null)
        }
        return if (list.isEmpty()) ParseResult.Ignored("sem_mensagens") else ParseResult.Messages(list)
    }

    private fun build(raw: RawNotification, sender: String, text: String?, at: Long, groupName: String?, isGroup: Boolean = groupName != null): IncomingMessage {
        val (kind, dur, shown) = classify(text)
        val chatKey = raw.pkg + ":" + Normalizer.key(groupName ?: sender)
        return IncomingMessage(
            id = "${raw.pkg}|$chatKey|$at|${Normalizer.key(sender)}|${(text ?: "").hashCode()}",
            chatKey = chatKey, senderName = sender, isGroup = isGroup, groupName = groupName,
            kind = kind, text = shown, voiceDurationSec = dur, postedAt = at, notifKey = raw.key,
            replyAvailable = raw.replyAvailable,
        )
    }

    /** Tipo da mensagem a partir do texto-marcador. Retorna (tipo, duração do áudio, texto a exibir). */
    internal fun classify(text: String?): Triple<MessageKind, Int?, String?> {
        val t = text?.trim().orEmpty()
        if (t.isEmpty()) return Triple(MessageKind.OTHER, null, null)
        val n = Normalizer.key(t.filter { it.isLetterOrDigit() || it.isWhitespace() || it == ':' })
        val voiceIcon = t.startsWith("🎤") || t.startsWith("🎙") || t.startsWith("🎧")
        if (voiceIcon || n.startsWith("mensagem de voz") || n.startsWith("audio") || n.startsWith("voice message") || n.startsWith("ptt")) {
            val d = duration.find(t)?.let { it.groupValues[1].toInt() * 60 + it.groupValues[2].toInt() }
            return Triple(MessageKind.VOICE, d, null)
        }
        if (t.startsWith("📷") || n.startsWith("foto") || n.startsWith("imagem") || n.startsWith("photo")) return Triple(MessageKind.IMAGE, null, null)
        if (t.startsWith("🎥") || t.startsWith("📹") || n.startsWith("video") || n.startsWith("gif")) return Triple(MessageKind.VIDEO, null, null)
        if (t.startsWith("📄") || n.startsWith("documento") || n.startsWith("document")) return Triple(MessageKind.DOC, null, null)
        if (n.startsWith("figurinha") || n.startsWith("sticker") || n.startsWith("localizacao") || n.startsWith("location") ||
            n.startsWith("contato") || n.startsWith("enquete")
        ) return Triple(MessageKind.OTHER, null, null)
        return Triple(MessageKind.TEXT, null, t)
    }

    // ---------- chamadas ----------

    private fun isCall(raw: RawNotification): Boolean {
        if (raw.category == "call") return true
        val all = listOfNotNull(raw.title, raw.text).joinToString(" ")
        return callWords.containsMatchIn(all) && raw.messages.isEmpty()
    }

    private fun parseCall(raw: RawNotification): ParseResult {
        val all = listOfNotNull(raw.title, raw.text).joinToString(" ")
        if (missedWords.containsMatchIn(all)) return ParseResult.Ignored("chamada_perdida")
        if (ongoingWords.containsMatchIn(all)) return ParseResult.Ignored("chamada_em_andamento")
        val name = clean(raw.title)
        val numberOnly = name == null || isNumberLike(name)
        return ParseResult.Call(
            CallEvent(callerName = name.takeUnless { numberOnly }, isNumberOnly = numberOnly, app = raw.pkg, state = CallState.RINGING, postedAt = raw.postTime),
        )
    }

    internal fun isNumberLike(s: String): Boolean {
        val chars = s.filter { !it.isWhitespace() }
        if (chars.isEmpty()) return true
        return chars.count { it.isDigit() || it in "+-()." }.toFloat() / chars.length >= 0.7f
    }

    /** Remove marcas invisíveis (LRM/RLM) que o WhatsApp insere e espaços. */
    private fun clean(s: CharSequence?): String? =
        s?.toString()?.replace("\u200E", "")?.replace("\u200F", "")?.trim()?.takeIf { it.isNotEmpty() }
}
