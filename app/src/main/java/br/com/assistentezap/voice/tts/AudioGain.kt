package br.com.assistentezap.voice.tts

import kotlin.math.abs

/** Normalização de pico por frase: vozes diferentes saem com volumes diferentes (miro-high é mais baixa). */
object AudioGain {
    const val TARGET_PEAK = 0.9f
    const val MAX_GAIN = 8f

    fun normalize(samples: FloatArray, volume: Float): FloatArray {
        var peak = 0f
        for (s in samples) { val a = abs(s); if (a > peak) peak = a }
        val gain = (if (peak > 0.005f) minOf(TARGET_PEAK / peak, MAX_GAIN) else 1f) * volume.coerceIn(0f, 1f)
        return FloatArray(samples.size) { (samples[it] * gain).coerceIn(-1f, 1f) }
    }
}
