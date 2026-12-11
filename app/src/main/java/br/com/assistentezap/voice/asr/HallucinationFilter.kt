package br.com.assistentezap.voice.asr

import br.com.assistentezap.nlu.Normalizer
import kotlin.math.sqrt

/** Descarta saídas típicas de alucinação do Whisper em silêncio/ruído (KL-10). Lógica pura. */
object HallucinationFilter {
    private val knownPhrases = listOf(
        "legendas pela comunidade", "amara org", "inscreva se no canal", "obrigado por assistir", "legendado por", "transcrito por",
    )

    fun rms(samples: FloatArray): Float {
        if (samples.isEmpty()) return 0f
        var s = 0.0
        for (x in samples) s += x * x
        return sqrt(s / samples.size).toFloat()
    }

    fun accept(text: String, durationMs: Long, rms: Float): Boolean {
        val words = text.trim().split(Regex("\\s+")).map { Normalizer.clean(it) }.filter { it.isNotEmpty() }
        if (words.isEmpty() || durationMs < 250) return false
        val joined = words.joinToString(" ")
        if (knownPhrases.any { joined.contains(it) }) return false
        if (rms < 0.003f) return false
        if (words.size >= 5) {
            val top = words.groupingBy { it }.eachCount().maxOf { it.value }
            if (top >= 5 && top.toFloat() / words.size > 0.6f) return false
        }
        // palavras faladas por segundo implausíveis (> 8) indicam texto inventado
        if (words.size / (durationMs / 1000f) > 8f && words.size > 6) return false
        return true
    }
}
