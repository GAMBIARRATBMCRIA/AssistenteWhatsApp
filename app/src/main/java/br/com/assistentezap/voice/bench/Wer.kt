package br.com.assistentezap.voice.bench

import br.com.assistentezap.nlu.Normalizer

/** WER por palavras sobre texto normalizado (sem acentos/pontuação/caixa). */
object Wer {
    fun words(s: String): List<String> =
        s.trim().split(Regex("\\s+")).map { Normalizer.clean(it) }.filter { it.isNotEmpty() }

    /** Retorna (erros, tamanho da referência). */
    fun errors(reference: String, hypothesis: String): Pair<Int, Int> {
        val r = words(reference)
        val h = words(hypothesis)
        var prev = IntArray(h.size + 1) { it }
        var cur = IntArray(h.size + 1)
        for (i in 1..r.size) {
            cur[0] = i
            for (j in 1..h.size) {
                val c = if (r[i - 1] == h[j - 1]) 0 else 1
                cur[j] = minOf(cur[j - 1] + 1, prev[j] + 1, prev[j - 1] + c)
            }
            val t = prev; prev = cur; cur = t
        }
        return prev[h.size] to r.size
    }
}
