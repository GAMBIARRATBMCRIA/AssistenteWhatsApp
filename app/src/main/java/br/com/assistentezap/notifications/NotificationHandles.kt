package br.com.assistentezap.notifications

import android.app.Notification
import android.app.PendingIntent
import java.util.concurrent.ConcurrentHashMap

/**
 * Guarda, em memória, os PendingIntents da última notificação de cada conversa:
 * abrir a conversa exata (contentIntent; TD-10) e responder (ação com RemoteInput; Fase 05).
 */
class NotificationHandles {
    private val content = ConcurrentHashMap<String, PendingIntent>()
    private val reply = ConcurrentHashMap<String, Notification.Action>()

    private val keyToChat = ConcurrentHashMap<String, String>()
    private val lastChange = ConcurrentHashMap<String, Long>()

    /** Registra que a notificação de [chatKey] foi postada/atualizada/removida (evidência após responder). */
    fun touched(chatKey: String, at: Long = System.currentTimeMillis()) { lastChange[chatKey] = at }
    fun changedByKey(sbnKey: String) { keyToChat[sbnKey]?.let { touched(it) } }
    fun lastChange(chatKey: String): Long = lastChange[chatKey] ?: 0L

    fun put(chatKey: String, n: Notification, sbnKey: String? = null) {
        sbnKey?.let { keyToChat[it] = chatKey }
        touched(chatKey)
        n.contentIntent?.let { content[chatKey] = it }
        n.actions?.firstOrNull { a -> a.remoteInputs?.isNotEmpty() == true }?.let { reply[chatKey] = it }
    }

    fun contentIntent(chatKey: String): PendingIntent? = content[chatKey]
    fun replyAction(chatKey: String): Notification.Action? = reply[chatKey]

    /** Dispara o contentIntent; false se não houver ou se foi cancelado. */
    fun open(chatKey: String): Boolean =
        content[chatKey]?.let { runCatching { it.send() }.isSuccess } == true
}
