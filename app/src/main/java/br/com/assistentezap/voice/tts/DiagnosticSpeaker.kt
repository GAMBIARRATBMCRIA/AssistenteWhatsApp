package br.com.assistentezap.voice.tts

import android.content.Context
import android.speech.tts.TextToSpeech
import br.com.assistentezap.diagnostics.Logger
import java.util.Locale

/**
 * Fala mínima de diagnóstico (Fase 01) via Android TextToSpeech, só para validar o caminho de áudio.
 * NÃO é o SpeechSynthesizer definitivo (Fase 02, TD-05).
 */
class DiagnosticSpeaker(context: Context) {
    private var ready = false
    private var pending: String? = null
    private val tts: TextToSpeech = TextToSpeech(context.applicationContext) { status ->
        if (status == TextToSpeech.SUCCESS) {
            val r = tts.setLanguage(Locale.forLanguageTag("pt-BR"))
            ready = r != TextToSpeech.LANG_MISSING_DATA && r != TextToSpeech.LANG_NOT_SUPPORTED
            Logger.i("Tts", "init ok; pt-BR disponível=$ready")
            if (ready) pending?.let { speakNow(it) }
        } else {
            Logger.e("Tts", "init falhou status=$status")
        }
        pending = null
    }

    fun speak(text: String) {
        if (ready) speakNow(text) else pending = text
    }

    private fun speakNow(text: String) {
        tts.speak(text, TextToSpeech.QUEUE_FLUSH, null, "diag")
    }
}
