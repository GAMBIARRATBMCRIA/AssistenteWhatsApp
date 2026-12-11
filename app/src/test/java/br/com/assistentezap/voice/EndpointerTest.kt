package br.com.assistentezap.voice

import br.com.assistentezap.voice.asr.Endpointer
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class EndpointerTest {
    private val f = 512 // quadro de 32 ms a 16 kHz

    /** Alimenta quadros com padrão de fala/silêncio; retorna o intervalo fechado. */
    private fun run(ep: Endpointer, pattern: List<Boolean>): IntRange? {
        var total = 0
        for (s in pattern) { total += f; ep.onFrame(total, s)?.let { return it } }
        return ep.finish(total)
    }

    @Test fun includesPreRollAndClosesAfterEndSilence() {
        val ep = Endpointer(preMs = 400, endSilenceMs = 800, tailMs = 250)
        val pattern = List(30) { false } + List(40) { true } + List(10) { false } + List(40) { true } + List(40) { false }
        val r = run(ep, pattern)!!
        val speechStart = 30 * f; val speechEnd = 120 * f
        assertTrue("inclui margem antes do início detectado", r.first <= speechStart - 400 * 16)
        assertTrue("uma pausa de 320 ms NÃO encerra a frase", r.last >= speechEnd)
        assertEquals(speechEnd + 250 * 16 - 1, r.last) // IntRange fechado (until)
    }

    @Test fun silenceOnlyNeverCloses_andStartNeverNegative() {
        assertNull(run(Endpointer(), List(100) { false }))
        val r = run(Endpointer(preMs = 400), listOf(true) + List(60) { false })!!
        assertEquals(0, r.first)
    }

    @Test fun maxSpeechForcesClose() {
        val r = run(Endpointer(maxSpeechMs = 2_000), List(200) { true })!!
        assertTrue(r.last - r.first <= 2_000 * 16 + 250 * 16 + f)
    }
}
