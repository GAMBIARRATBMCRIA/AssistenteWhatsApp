package br.com.assistentezap.voice

import br.com.assistentezap.voice.asr.HallucinationFilter
import br.com.assistentezap.voice.tts.AudioGain
import br.com.assistentezap.voice.tts.SentenceSplitter
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class VoiceLogicTest {
    @Test fun filter_rejectsKnownHallucinations() {
        assertFalse(HallucinationFilter.accept("Legendas pela comunidade Amara.org", 3000, 0.05f))
        assertFalse(HallucinationFilter.accept("", 2000, 0.05f))
        assertFalse(HallucinationFilter.accept("sim", 100, 0.05f))
        assertFalse(HallucinationFilter.accept("sim sim sim sim sim sim sim", 4000, 0.05f))
        assertFalse(HallucinationFilter.accept("tem mensagem nova", 1500, 0.0005f))
    }

    @Test fun filter_acceptsNormalSpeech() {
        assertTrue(HallucinationFilter.accept("Tem mensagem nova?", 1500, 0.05f))
        assertTrue(HallucinationFilter.accept("Tchau", 600, 0.05f))
        assertTrue(HallucinationFilter.accept("Sim, vou pela manhã, por volta das nove horas.", 4500, 0.04f))
    }

    @Test fun splitter_splitsSentencesAndSkipsPunctuationOnly() {
        assertEquals(listOf("Você recebeu três mensagens.", "Duas de Maria e uma de João."),
            SentenceSplitter.split("Você recebeu três mensagens. Duas de Maria e uma de João."))
        assertEquals(listOf("Oi, tudo bem?"), SentenceSplitter.split("Oi, tudo bem? ..."))
        assertTrue(SentenceSplitter.split("   ").isEmpty())
        val long = (1..60).joinToString(", ") { "palavra$it" }
        assertTrue(SentenceSplitter.split(long).all { it.length <= 200 })
    }

    @Test fun gain_normalizesQuietVoiceToTargetPeakAndAppliesVolume() {
        val quiet = floatArrayOf(0.1f, -0.2f, 0.05f)
        val out = AudioGain.normalize(quiet, 1f)
        assertEquals(0.9f, out.maxOf { kotlin.math.abs(it) }, 1e-4f)
        val half = AudioGain.normalize(quiet, 0.5f)
        assertEquals(0.45f, half.maxOf { kotlin.math.abs(it) }, 1e-4f)
        assertEquals(0f, AudioGain.normalize(floatArrayOf(0f, 0f), 1f).maxOf { kotlin.math.abs(it) }, 0f)
        // ganho limitado: ruído quase nulo não é amplificado ao máximo
        assertTrue(AudioGain.normalize(floatArrayOf(0.001f), 1f)[0] <= 0.004f + 1e-6f)
    }
}

class PhrasesTest {
    @org.junit.Test fun questionsKeepTheirPunctuation() {
        org.junit.Assert.assertEquals("Você vai amanhã?", br.com.assistentezap.dialog.Phrases.endSentence("Você vai amanhã?"))
        org.junit.Assert.assertEquals("Estou chegando.", br.com.assistentezap.dialog.Phrases.endSentence("Estou chegando"))
        org.junit.Assert.assertEquals("Que bom!", br.com.assistentezap.dialog.Phrases.endSentence("Que bom!"))
        org.junit.Assert.assertEquals("Oi.", br.com.assistentezap.dialog.Phrases.endSentence("Oi,"))
    }
}
