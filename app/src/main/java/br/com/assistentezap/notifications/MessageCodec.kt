package br.com.assistentezap.notifications

import br.com.assistentezap.core.IncomingMessage
import br.com.assistentezap.core.MessageKind

/** Serializa os campos sensíveis de uma mensagem para cifrar em `textEnc` (campos separados por U+0000). */
object MessageCodec {
    private const val SEP = '\u0000'

    fun encode(m: IncomingMessage): String =
        listOf(m.voiceDurationSec?.toString().orEmpty(), if (m.isGroup) "1" else "0", m.groupName.orEmpty(), m.notifKey.orEmpty(),
            if (m.replyAvailable) "1" else "0", m.text.orEmpty()).joinToString(SEP.toString())

    fun decode(id: String, chatKey: String, senderName: String, kind: String, postedAt: Long, payload: String?): IncomingMessage {
        val p = (payload ?: "").split(SEP, limit = 6)
        fun f(i: Int) = p.getOrNull(i).orEmpty()
        return IncomingMessage(
            id = id, chatKey = chatKey, senderName = senderName, isGroup = f(1) == "1", groupName = f(2).ifEmpty { null },
            kind = runCatching { MessageKind.valueOf(kind) }.getOrDefault(MessageKind.OTHER),
            text = f(5).ifEmpty { null }, voiceDurationSec = f(0).toIntOrNull(), postedAt = postedAt,
            notifKey = f(3).ifEmpty { null }, replyAvailable = f(4) == "1",
        )
    }
}
