package br.com.assistentezap.whatsapp

import android.app.RemoteInput
import android.content.Context
import android.content.Intent
import android.os.Bundle
import br.com.assistentezap.core.Evidence
import br.com.assistentezap.core.OperationResult
import br.com.assistentezap.core.OperationStatus
import br.com.assistentezap.diagnostics.Logger
import br.com.assistentezap.notifications.NotificationHandles
import kotlinx.coroutines.delay

/**
 * Responde pela ação de resposta da NOTIFICAÇÃO (oficial, funciona com tela bloqueada; TD-09). Só existe enquanto a
 * notificação existir. Evidência: o PendingIntent aceitar = E1; a notificação da conversa ser atualizada/removida
 * logo depois (efeito do WhatsApp processar a resposta) = E2 (indireto: não há recibo oficial de entrega, KL-18).
 */
interface ReplySender {
    fun available(chatKey: String?): Boolean
    suspend fun reply(chatKey: String, text: String): OperationResult
}

class RemoteInputReplier(
    private val context: Context,
    private val handles: NotificationHandles,
    private val observeMs: Long = 6_000,
) : ReplySender {
    override fun available(chatKey: String?): Boolean = chatKey != null && handles.replyAction(chatKey) != null

    override suspend fun reply(chatKey: String, text: String): OperationResult {
        val action = handles.replyAction(chatKey) ?: return OperationResult(OperationStatus.UNAVAILABLE, Evidence.E0, "no_reply_action")
        val inputs = action.remoteInputs ?: return OperationResult(OperationStatus.UNAVAILABLE, Evidence.E0, "no_remote_input")
        val since = System.currentTimeMillis()
        try {
            val intent = Intent()
            val results = Bundle().also { b -> inputs.forEach { b.putCharSequence(it.resultKey, text) } }
            RemoteInput.addResultsToIntent(inputs, intent, results)
            action.actionIntent.send(context, 0, intent)
        } catch (e: Exception) {
            Logger.w("Reply", "PendingIntent recusado", e)
            return OperationResult(OperationStatus.FAILED, Evidence.E0, "pending_intent")
        }
        val end = since + observeMs
        while (System.currentTimeMillis() < end) {
            if (handles.lastChange(chatKey) > since) return OperationResult(OperationStatus.SUCCESS, Evidence.E2, "remoteinput+notification_changed")
            delay(150)
        }
        return OperationResult(OperationStatus.UNCONFIRMED, Evidence.E1, "remoteinput_sent")
    }
}
