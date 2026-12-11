package br.com.assistentezap.nlu

import java.text.Normalizer as JNormalizer

/**
 * Texto normalizado. [tokens] e [originalTokens] têm sempre o mesmo tamanho (1:1),
 * o que permite recuperar o trecho original (com caixa/pontuação) a partir de índices dos tokens.
 */
data class NormalizedText(val originalTokens: List<String>, val tokens: List<String>) {
    fun original(from: Int, to: Int): String =
        originalTokens.subList(from.coerceAtLeast(0), to.coerceAtMost(originalTokens.size)).joinToString(" ")
}

object Normalizer {
    private val colloquial = mapOf(
        "pra" to "para", "pro" to "para", "pras" to "para", "pros" to "para",
        "ta" to "esta", "to" to "estou", "tou" to "estou", "tava" to "estava",
        "vc" to "voce", "ce" to "voce", "eh" to "e",
        "zap" to "whatsapp", "zapzap" to "whatsapp", "wpp" to "whatsapp", "whats" to "whatsapp", "zipzap" to "whatsapp",
        "msg" to "mensagem", "msgs" to "mensagens",
        "okay" to "ok", "ok" to "ok", "mande" to "manda", "mandar" to "mandar",
    )

    /** Hesitações puras (não são palavras do conteúdo; "aí", "então", "tipo" ficam, pois podem fazer parte de mensagens). */
    private val fillers = setOf("ne", "hum", "hm", "ah", "uh", "oh", "ow")

    fun normalize(text: String): NormalizedText {
        val orig = ArrayList<String>()
        val norm = ArrayList<String>()
        for (raw in text.trim().split(Regex("\\s+"))) {
            if (raw.isEmpty()) continue
            val clean = clean(raw)
            if (clean.isEmpty() || clean in fillers) continue
            orig += raw
            norm += colloquial[clean] ?: clean
        }
        return NormalizedText(orig, norm)
    }

    fun clean(word: String): String {
        var decomposed = JNormalizer.normalize(word.lowercase(), JNormalizer.Form.NFD).trimEnd { !it.isLetterOrDigit() && it != '̃' }
        // "ã" final soa "an" em pt-BR ("Natã" = "Natan", "Bernã" = "Bernan"; PHASE_08 4e): sem isto o acento sumiria
        // e "nata" casaria com "Nonato". Vale igual para a fala e para os nomes dos contatos.
        if (decomposed.endsWith("ã")) decomposed = decomposed.dropLast(1) + "n"
        val sb = StringBuilder()
        for (c in decomposed) {
            if (Character.getType(c) == Character.NON_SPACING_MARK.toInt()) continue
            if (c in 'a'..'z' || c in '0'..'9') sb.append(c)
        }
        return sb.toString()
    }

    /** Normaliza uma string curta (nome de contato) para comparação. */
    fun key(text: String): String = text.trim().split(Regex("\\s+")).map { clean(it) }.filter { it.isNotEmpty() }.joinToString(" ")
}
