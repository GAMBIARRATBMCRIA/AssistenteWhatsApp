package br.com.assistentezap.notifications

import br.com.assistentezap.core.IncomingMessage

/** Fonte de mensagens recebidas (Fase 03 traz a implementação real; Fase 02 usa dados de demonstração). */
interface MessageStore {
    /** Mensagens ainda não lidas, da mais antiga para a mais nova. */
    suspend fun pending(): List<IncomingMessage>
    /** Mensagens não lidas cujo remetente casa com [displayName] (comparação normalizada). */
    suspend fun fromSender(displayName: String): List<IncomingMessage>
    suspend fun markRead(ids: List<String>)
}
