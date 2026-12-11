package br.com.assistentezap.notifications

import br.com.assistentezap.core.IncomingMessage

/** Destino das mensagens extraídas das notificações. */
interface MessageSink {
    suspend fun ingest(messages: List<IncomingMessage>)
}
