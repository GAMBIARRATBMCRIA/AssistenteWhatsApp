package br.com.assistentezap.whatsapp

import br.com.assistentezap.core.Evidence
import br.com.assistentezap.core.OperationResult
import br.com.assistentezap.core.OperationStatus

/** Único ponto que o `dialog` usa para agir no WhatsApp (ARCHITECTURE §6). Padrões = indisponível até as Fases 04/05. */
interface WhatsAppGateway {
    suspend fun reply(chatKey: String?, contactName: String, text: String): OperationResult = unavailable()
    suspend fun playVoice(contactName: String?, ordinal: Int?): OperationResult = unavailable()
    suspend fun stopVoice(): OperationResult = unavailable()
    suspend fun startRecording(contactName: String): OperationResult = unavailable()
    suspend fun finishRecording(send: Boolean): OperationResult = unavailable()
    suspend fun cancelRecording(): OperationResult = unavailable()

    companion object {
        /** Ação real ainda não implementada: nunca finge sucesso. */
        val NOT_YET = object : WhatsAppGateway {}

        fun unavailable(reason: String = "not_implemented") = OperationResult(OperationStatus.UNAVAILABLE, Evidence.E0, reason)
    }
}
