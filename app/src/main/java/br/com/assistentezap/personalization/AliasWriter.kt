package br.com.assistentezap.personalization

/** Grava correções/apelidos explícitos do usuário (prioridade absoluta sobre inferências). */
interface AliasWriter {
    suspend fun saveAlias(alias: String, contactId: Long)
}
