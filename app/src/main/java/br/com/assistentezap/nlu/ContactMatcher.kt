package br.com.assistentezap.nlu

import br.com.assistentezap.core.ContactCandidate

data class LexiconEntry(val contactId: Long, val displayName: String, val aliases: List<String> = emptyList())

/** Fonte de contatos/apelidos conhecidos (implementada em `personalization`). Snapshot síncrono. */
interface LexiconProvider {
    fun entries(): List<LexiconEntry>
}

/** Resolve um nome falado para contatos conhecidos. Apelidos explícitos valem como nome completo. */
class ContactMatcher(private val lexicon: LexiconProvider) {

    data class Match(val start: Int, val end: Int, val candidates: List<ContactCandidate>)

    /** [spoken] já normalizado (ex.: "maria silva"). Retorna até 3 candidatos com score ≥ MIN_SCORE. */
    fun resolve(spoken: String): List<ContactCandidate> {
        val s = spoken.trim()
        if (s.isEmpty()) return emptyList()
        val sTokens = s.split(' ')
        return lexicon.entries().mapNotNull { e ->
            val names = (listOf(e.displayName) + e.aliases).map { Normalizer.key(it) }.filter { it.isNotEmpty() }
            val best = names.maxOfOrNull { scoreName(s, sTokens, it) } ?: 0f
            if (best >= MIN_SCORE) ContactCandidate(e.contactId, best) else null
        }.sortedByDescending { it.score }.take(3)
    }

    private fun scoreName(s: String, sTokens: List<String>, name: String): Float {
        if (s == name) return 1f
        val nTokens = name.split(' ')
        if (sTokens.size < nTokens.size && sTokens.all { it in nTokens }) {
            return if (nTokens.first() == sTokens.first()) 0.9f else 0.72f // só sobrenome/meio: fraco → vira pergunta se houver 2
        }
        var best = 0f
        if (s.length >= 4 && Phonetics.key(s) == Phonetics.key(name) && Phonetics.key(s).length >= 3) best = 0.8f
        if (sTokens.size < nTokens.size && s.length >= 4 && Phonetics.key(s) == Phonetics.key(nTokens.first())) best = maxOf(best, 0.75f)
        if (s.length >= 4 && name.length >= 4) {
            val sim = Phonetics.similarity(s, name)
            if (sim >= 0.75f) best = maxOf(best, sim * 0.85f)
        }
        return best
    }

    /** Procura o melhor trecho de 1..3 tokens que seja um contato, em [from, to). */
    fun find(tokens: List<String>, from: Int = 0, to: Int = tokens.size): Match? {
        var best: Match? = null
        for (n in 3 downTo 1) {
            var i = from
            while (i + n <= to) {
                val span = tokens.subList(i, i + n)
                if (span.none { it in Lexicon.STOP }) {
                    val c = resolve(span.joinToString(" "))
                    if (c.isNotEmpty() && c.first().score >= FIND_THRESHOLD &&
                        (best == null || c.first().score > best.candidates.first().score + 1e-6f)
                    ) best = Match(i, i + n, c)
                }
                i++
            }
        }
        return best
    }

    companion object {
        const val MIN_SCORE = 0.6f
        const val FIND_THRESHOLD = 0.7f
    }
}
