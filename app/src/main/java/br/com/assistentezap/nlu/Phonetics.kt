package br.com.assistentezap.nlu

/** Utilidades de similaridade para nomes falados em pt-BR. Entrada: texto já normalizado (sem acento). */
object Phonetics {

    fun levenshtein(a: String, b: String): Int {
        if (a == b) return 0
        if (a.isEmpty()) return b.length
        if (b.isEmpty()) return a.length
        var prev = IntArray(b.length + 1) { it }
        var cur = IntArray(b.length + 1)
        for (i in 1..a.length) {
            cur[0] = i
            for (j in 1..b.length) {
                val cost = if (a[i - 1] == b[j - 1]) 0 else 1
                cur[j] = minOf(cur[j - 1] + 1, prev[j] + 1, prev[j - 1] + cost)
            }
            val t = prev; prev = cur; cur = t
        }
        return prev[b.length]
    }

    fun similarity(a: String, b: String): Float {
        val max = maxOf(a.length, b.length)
        return if (max == 0) 1f else 1f - levenshtein(a, b).toFloat() / max
    }

    /**
     * Chave fonética aproximada: reescreve dígrafos do português, "m" final → "n", descarta vogais (exceto a inicial),
     * funde consoantes parecidas (surda/sonora) e colapsa repetições.
     */
    fun key(word: String): String {
        // "m" final é nasal como "n" ("Natam" = "Natan"; PHASE_08 4e).
        var w = word.replace(Regex("m\\b"), "n").replace(" ", "")
        if (w.isEmpty()) return ""
        w = w.replace("ch", "x").replace("lh", "li").replace("nh", "ni")
            .replace("qu", "k").replace("gu", "g").replace("ph", "f")
            .replace("ss", "s").replace("sc", "s").replace("rr", "r")
            .replace(Regex("c(?=[ei])"), "s").replace("c", "k")
            .replace(Regex("g(?=[ei])"), "j")
            .replace("h", "").replace("w", "v").replace("y", "i")
        val sb = StringBuilder()
        for ((i, c) in w.withIndex()) {
            val m = when (c) {
                'b' -> 'p'; 'd' -> 't'; 'g' -> 'k'; 'v' -> 'f'; 'z', 'x', 'j' -> 's'
                else -> c
            }
            val isVowel = m in "aeiou"
            if (isVowel && i > 0) continue
            if (sb.isNotEmpty() && sb.last() == m) continue
            sb.append(m)
        }
        return sb.toString()
    }
}
