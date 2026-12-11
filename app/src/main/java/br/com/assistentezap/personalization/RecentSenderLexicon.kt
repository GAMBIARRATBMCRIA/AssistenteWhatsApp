package br.com.assistentezap.personalization

import br.com.assistentezap.nlu.LexiconEntry
import br.com.assistentezap.nlu.LexiconProvider
import br.com.assistentezap.nlu.Normalizer

/**
 * Remetentes das mensagens recentes (cache de notificações) que NÃO estão nos contatos do sistema — ex.: "Camila CTF Novo",
 * nome que o WhatsApp mostra mas a agenda não tem. O assistente anuncia esses nomes; sem eles no léxico, "lê as da Camila
 * CTF Novo" respondia "Não achei" (teste real 2026-12-11). IDs sintéticos ≤ -1000, estáveis enquanto o app roda.
 * Fonte = só o cache real (o modo demonstração não passa por aqui).
 */
class RecentSenderLexicon(
    private val contacts: LexiconProvider,
    private val recentSenders: suspend () -> List<String>,
) : LexiconProvider {
    private val ids = HashMap<String, Long>()
    private var next = FIRST_ID
    @Volatile private var names: List<Pair<String, String>> = emptyList()

    suspend fun refresh() {
        val fresh = recentSenders().map { it.trim() }.associateBy { Normalizer.key(it) }
            .filterKeys { it.isNotEmpty() && it != SELF_KEY }
        synchronized(ids) { fresh.keys.forEach { k -> ids.getOrPut(k) { next-- } } }
        names = fresh.entries.map { it.key to it.value }
    }

    override fun entries(): List<LexiconEntry> {
        val known = contacts.entries().mapTo(HashSet()) { Normalizer.key(it.displayName) }
        return names.filter { it.first !in known }.map { (k, n) -> LexiconEntry(synchronized(ids) { ids.getValue(k) }, n) }
    }

    companion object {
        const val FIRST_ID = -1000L
        /** Mensagens da conversa própria chegam como "Você" — já tratada como `SELF_ID` pelo NLU. */
        private const val SELF_KEY = "voce"
    }
}
