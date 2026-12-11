package br.com.assistentezap.voice.asr

/**
 * Detecção de início/fim de fala (endpointing) sobre o estado do VAD por quadro. O áudio enviado ao ASR é o BRUTO
 * contínuo entre [início − preMs] e [fim + tailMs] — não os segmentos recortados pelo VAD, que cortavam sílabas e
 * partiam a frase em pausas curtas (ablação 2026-12-11: WER 38,6% → ver VALIDATION). Lógica pura (amostras a 16 kHz).
 */
class Endpointer(
    private val preMs: Int = 400,
    private val endSilenceMs: Int = 800,
    private val tailMs: Int = 250,
    private val maxSpeechMs: Int = 30_000,
    private val rate: Int = 16_000,
) {
    private var start = -1
    private var lastSpeech = -1

    val started: Boolean get() = start >= 0

    /** [sampleEnd] = total de amostras já recebidas. Retorna o intervalo [ini, fim) quando a fala termina. */
    fun onFrame(sampleEnd: Int, speech: Boolean): IntRange? {
        if (speech) {
            if (start < 0) start = maxOf(0, sampleEnd - ms(preMs) - ms(250)) // 250 ms ≈ atraso de detecção do VAD
            lastSpeech = sampleEnd
        }
        if (start < 0) return null
        val silent = sampleEnd - lastSpeech
        if (silent >= ms(endSilenceMs) || sampleEnd - start >= ms(maxSpeechMs)) return start until (lastSpeech + ms(tailMs))
        return null
    }

    /** Fim do áudio/tempo: fecha a fala em andamento, se houver. */
    fun finish(sampleEnd: Int): IntRange? = if (start < 0) null else start until minOf(sampleEnd, lastSpeech + ms(tailMs))

    private fun ms(v: Int) = v * rate / 1000
}
