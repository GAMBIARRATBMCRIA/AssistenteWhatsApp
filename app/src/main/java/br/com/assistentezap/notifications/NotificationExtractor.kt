package br.com.assistentezap.notifications

import android.app.Notification
import android.service.notification.StatusBarNotification
import androidx.core.app.NotificationCompat

/** Adaptador Android → [RawNotification]. Único ponto que lê `extras` (formato varia por versão do WhatsApp). */
object NotificationExtractor {
    fun extract(sbn: StatusBarNotification): RawNotification {
        val n = sbn.notification
        val extras = n.extras
        val style = runCatching { NotificationCompat.MessagingStyle.extractMessagingStyleFromNotification(n) }.getOrNull()
        val messages = style?.messages?.map { RawMessage(it.person?.name?.toString(), it.text?.toString(), it.timestamp) }.orEmpty()
        val reply = n.actions?.any { a -> a.remoteInputs?.isNotEmpty() == true } == true
        return RawNotification(
            pkg = sbn.packageName,
            key = sbn.key,
            postTime = sbn.postTime,
            category = n.category,
            isGroupSummary = (n.flags and Notification.FLAG_GROUP_SUMMARY) != 0,
            title = extras?.getCharSequence(Notification.EXTRA_TITLE)?.toString(),
            text = (extras?.getCharSequence(Notification.EXTRA_BIG_TEXT) ?: extras?.getCharSequence(Notification.EXTRA_TEXT))?.toString(),
            conversationTitle = (style?.conversationTitle ?: extras?.getCharSequence(Notification.EXTRA_CONVERSATION_TITLE))?.toString(),
            isGroupConversation = style?.isGroupConversation,
            messages = messages,
            replyAvailable = reply,
        )
    }
}
