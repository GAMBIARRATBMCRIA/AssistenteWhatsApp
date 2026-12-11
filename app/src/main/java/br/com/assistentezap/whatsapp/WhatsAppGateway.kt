package br.com.assistentezap.whatsapp

import br.com.assistentezap.core.ChatHistory
import br.com.assistentezap.core.Evidence
import br.com.assistentezap.core.OperationResult
import br.com.assistentezap.core.OperationStatus

/** Único ponto que o `dialog` usa para agir no WhatsApp (ARCHITECTURE §6). Padrões = indisponível até as Fases 04/05. */
interface WhatsAppGateway {
    /** true se tocar/parar áudio está implementado (o diálogo avisa antes de tocar, nunca durante). */
    val supportsAudio: Boolean get() = false
    /** true se gravar/enviar áudio está implementado. */
    val supportsRecording: Boolean get() = false
    /** true se ler o histórico da conversa está implementado (PHASE_07 item 8). */
    val supportsHistory: Boolean get() = false

    suspend fun reply(chatKey: String?, contactName: String, text: String): OperationResult = unavailable()
    suspend fun openChat(contactName: String): OperationResult = unavailable()
    suspend fun playVoice(contactName: String?, ordinal: Int?): OperationResult = unavailable()
    suspend fun stopVoice(): OperationResult = unavailable()
    suspend fun startRecording(contactName: String): OperationResult = unavailable()
    suspend fun finishRecording(send: Boolean): OperationResult = unavailable()
    suspend fun cancelRecording(): OperationResult = unavailable()
    /** Abre a conversa e devolve as mensagens visíveis (ou as de hoje), em ordem cronológica. */
    suspend fun readChat(contactName: String, todayOnly: Boolean): ChatHistory = ChatHistory(unavailable())

    companion object {
        /** Ação real ainda não implementada: nunca finge sucesso. */
        val NOT_YET = object : WhatsAppGateway {}

        fun unavailable(reason: String = "not_implemented") = OperationResult(OperationStatus.UNAVAILABLE, Evidence.E0, reason)
    }
}
