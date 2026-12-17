package br.com.assistentezap.nlu

import br.com.assistentezap.core.ContactCandidate

data class LexiconEntry(val contactId: Long, val displayName: String, val aliases: List<String> = emptyList())

/** Fonte de contatos/apelidos conhecidos (implementada em `personalization`). Snapshot síncrono. */
interface LexiconProvider {
    fun entries(): List<LexiconEntry>
}

/** Forma ouvida (normalizada, palavras separadas por espaço) que a memória fonética JÁ VALIDOU para um contato. */
data class LearnedVariant(val contactId: Long, val form: String)

/**
 * Sinais individuais do usuário que só ajudam a RECUPERAR e ORDENAR candidatos (implementado em `personalization`).
 * Nenhum deles prova identidade nem autoriza ação (ver PHONETIC_MEMORY.md).
 */
interface PersonalSignals {
    /** Só variantes validadas e consistentes com o nome atual do contato; observações provisórias nunca aparecem aqui. */
    fun variants(): List<LearnedVariant> = emptyList()
    /** Uso recente do contato, com decaimento no tempo (≥ 0). Só desempata candidatos abaixo de [ContactMatcher.NO_TIEBREAK_FROM]. */
    fun usage(contactId: Long): Float = 0f

    companion object { val NONE: PersonalSignals = object : PersonalSignals {} }
}

/** Resolve um nome falado para contatos conhecidos. Apelidos explícitos valem como nome completo. */
class ContactMatcher(private val lexicon: LexiconProvider, private val signals: PersonalSignals = PersonalSignals.NONE) {

    data class Match(val start: Int, val end: Int, val candidates: List<ContactCandidate>)

    /**
     * [spoken] já normalizado (ex.: "maria silva"). Retorna até 3 candidatos com score ≥ MIN_SCORE.
     * Variante aprendida só entra se superar o nome cadastrado, fica abaixo de 0,9 (sempre confirma) e vem marcada `learned`.
     * Empate de score abaixo de [NO_TIEBREAK_FROM] é desfeito pelo uso recente; nunca acima (homônimos/exatos).
     */
    fun resolve(spoken: String): List<ContactCandidate> {
        val s = spoken.trim()
        if (s.isEmpty()) return emptyList()
        val sTokens = s.split(' ')
        val learned = signals.variants().groupBy { it.contactId }
        return lexicon.entries().mapNotNull { e ->
            val base = names(e).maxOfOrNull { scoreName(s, sTokens, it) } ?: 0f
            val viaVariant = learned[e.contactId]?.maxOfOrNull { scoreLearned(s, it.form) } ?: 0f
            val best = maxOf(base, viaVariant)
            if (best >= MIN_SCORE) ContactCandidate(e.contactId, best, learned = viaVariant > base) else null
        }.sortedWith { a, b ->
            val byScore = b.score.compareTo(a.score)
            if (byScore != 0 || a.score >= NO_TIEBREAK_FROM) byScore else signals.usage(b.contactId).compareTo(signals.usage(a.contactId))
        }.take(3)
    }

    /**
     * Compara sequências de palavras sem depender da segmentação do ASR ("nee else" = "neeelse"). Só exato ou quase exato
     * (≥ 0,85 de similaridade, forma com ≥ 6 letras); nunca generaliza por esqueleto de consoantes.
     */
    private fun scoreLearned(s: String, form: String): Float {
        val a = s.replace(" ", ""); val b = form.replace(" ", "")
        if (a.isEmpty() || b.isEmpty()) return 0f
        if (a == b) return LEARNED_EXACT
        return if (b.length >= LEARNED_NEAR_MIN_LEN && Phonetics.similarity(a, b) >= LEARNED_NEAR_SIM) LEARNED_NEAR else 0f
    }

    /**
     * Pontuação tolerante, só para nomes que o assistente ACABOU de anunciar (PHASE_07): além da normal, compara a
     * grafia com o nome inteiro e com o início do nome (mesmo nº de palavras) — "camilla set novo" ~ "camila ctf novo",
     * "nata" ~ "natan" (teste real 2026-12-11). Quem usa continua pedindo confirmação abaixo de 0,9.
     */
    fun looseScore(spoken: String, e: LexiconEntry): Float {
        val s = spoken.trim()
        if (s.isEmpty()) return 0f
        val sTokens = s.split(' ')
        return names(e).maxOfOrNull { n ->
            val head = n.split(' ').take(sTokens.size).joinToString(" ")
            maxOf(scoreName(s, sTokens, n), Phonetics.similarity(s, n) * 0.85f, Phonetics.similarity(s, head) * 0.85f)
        } ?: 0f
    }

    /** Formas de nome do contato (nome, apelidos, sigla falada), normalizadas. */
    internal fun names(e: LexiconEntry) =
        (listOf(e.displayName) + e.aliases + listOfNotNull(spokenAcronyms(e.displayName))).map { Normalizer.key(it) }.filter { it.isNotEmpty() }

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
            // Esqueleto de consoantes quase igual ("camila set brito" ~ "camila cetefe brito"); sempre < 0,9 → confirma.
            val ks = Phonetics.key(s); val kn = Phonetics.key(name)
            if (ks.length >= 5 && kn.length >= 5) {
                val ksim = Phonetics.similarity(ks, kn)
                if (ksim >= 0.85f) best = maxOf(best, ksim * 0.85f)
            }
        }
        return best
    }

    /**
     * Contatos cujo nome tem todas as palavras ditas, iguais ou com o mesmo som ("natan" acha "Natan CTF"; PHASE_08 4h).
     * [spoken] normalizado. Sem a conversa própria.
     */
    fun withName(spoken: String): List<LexiconEntry> {
        val words = spoken.trim().split(' ').filter { it.isNotEmpty() }
        if (words.isEmpty()) return emptyList()
        fun same(w: String, n: String) = w == n || (w.length >= 3 && Phonetics.key(w).length >= 2 && Phonetics.key(w) == Phonetics.key(n))
        return lexicon.entries().filter { e ->
            e.contactId != ContactCandidate.SELF_ID && names(e).any { name -> val nt = name.split(' '); words.all { w -> nt.any { same(w, it) } } }
        }
    }

    /** O nome (ou apelido/forma falada) do contato contém todas estas palavras normalizadas. */
    fun nameHasAll(contactId: Long, words: List<String>): Boolean {
        val e = lexicon.entries().firstOrNull { it.contactId == contactId } ?: return false
        return names(e).any { n -> n.split(' ').containsAll(words) }
    }

    /** Procura o melhor trecho de 1..3 tokens que seja um contato, em [from, to). */
    fun find(tokens: List<String>, from: Int = 0, to: Int = tokens.size): Match? {
        var best: Match? = null
        for (n in 3 downTo 1) {
            var i = from
            while (i + n <= to) {
                val span = tokens.subList(i, i + n)
                val stops = span.filter { it in Lexicon.STOP }
                if (span.first() !in Lexicon.STOP) {
                    val c = resolve(span.joinToString(" "))
                    // Palavra comum no meio/fim só vale se faz parte do nome do contato ("Camila CTF Novo"; PHASE_08).
                    val stopsOk = stops.isEmpty() || c.firstOrNull()?.let { top -> nameHasAll(top.contactId, stops) } == true
                    if (stopsOk && c.isNotEmpty() && c.first().score >= FIND_THRESHOLD &&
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

        /** Igual a `DialogManager.EXACT_SCORE`: de 0,99 para cima nada é desempatado por uso (grafia exata, homônimos). */
        const val NO_TIEBREAK_FROM = 0.99f
        /** Variante aprendida: sempre < 0,9 (`DialogManager.CERTAIN_SCORE`) e acima do melhor parecido fonético (0,85). */
        const val LEARNED_EXACT = 0.88f
        const val LEARNED_NEAR = 0.8f
        private const val LEARNED_NEAR_SIM = 0.85f
        private const val LEARNED_NEAR_MIN_LEN = 6

        /** Nome das letras em pt-BR (dado da língua, não lista de nomes). */
        private val LETTER_NAMES = mapOf(
            'A' to "a", 'B' to "be", 'C' to "ce", 'D' to "de", 'E' to "e", 'F' to "efe", 'G' to "ge", 'H' to "aga",
            'I' to "i", 'J' to "jota", 'K' to "ca", 'L' to "ele", 'M' to "eme", 'N' to "ene", 'O' to "o", 'P' to "pe",
            'Q' to "que", 'R' to "erre", 'S' to "esse", 'T' to "te", 'U' to "u", 'V' to "ve", 'W' to "dablio",
            'X' to "xis", 'Y' to "ipsilon", 'Z' to "ze",
        )

        /**
         * Forma falada das siglas de um nome de contato (PHASE_08 4f): "Natan CTF" → "Natan cetefe" — o ASR
         * escreve "cê tê efe" como "Seteff/Cet/Set". Sigla = 2–5 maiúsculas sem vogal, ou com no máximo uma vogal
         * num nome que tem minúsculas (evita tratar "MARIA" de um contato todo em maiúsculas como sigla).
         * null se o nome não tem sigla.
         */
        fun spokenAcronyms(displayName: String): String? {
            val tokens = displayName.trim().split(Regex("\\s+"))
            val mixedCase = displayName.any { it.isLowerCase() }
            fun isAcronym(t: String) = t.length in 2..5 && t.all { it in 'A'..'Z' } &&
                (t.none { it in "AEIOU" } || (mixedCase && t.count { it in "AEIOU" } <= 1))
            if (tokens.none(::isAcronym)) return null
            // Junção sem vogal dobrada: "tê" + "efe" → "tefe" (como se fala).
            fun spell(t: String) = t.map { LETTER_NAMES.getValue(it) }.reduce { acc, l -> if (acc.last() == l.first()) acc + l.drop(1) else acc + l }
            return tokens.joinToString(" ") { t -> if (isAcronym(t)) spell(t) else t }
        }
    }
}
