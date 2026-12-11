package br.com.assistentezap.notifications

/** Visão neutra (sem Android) de uma notificação, para o parser ser testável na JVM. */
data class RawMessage(val sender: String?, val text: String?, val timestamp: Long)

data class RawNotification(
    val pkg: String,
    val key: String,
    val postTime: Long,
    val category: String?,
    val isGroupSummary: Boolean,
    val title: String?,
    val text: String?,
    val conversationTitle: String?,
    val isGroupConversation: Boolean?,
    val messages: List<RawMessage>,
    val replyAvailable: Boolean,
)
