package br.com.assistentezap.voice.tts

import android.content.Context
import android.os.Bundle
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import br.com.assistentezap.diagnostics.Logger
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withTimeout
import java.util.Locale
import kotlin.coroutines.resume

/** Fallback: TextToSpeech do sistema. Offline apenas se o mecanismo tiver voz pt-BR instalada (KL-15). */
class AndroidTtsBackend(private val context: Context) : SpeechBackend {
    override val name = "android"
    private var tts: TextToSpeech? = null
    private var ready: Boolean? = null

    override fun isAvailable(): Boolean = ready != false

    private suspend fun engine(): TextToSpeech? {
        tts?.let { return it }
        val init = CompletableDeferred<Boolean>()
        val t = TextToSpeech(context.applicationContext) { init.complete(it == TextToSpeech.SUCCESS) }
        val ok = runCatching { withTimeout(10_000) { init.await() } }.getOrDefault(false)
        val lang = if (ok) t.setLanguage(Locale.forLanguageTag("pt-BR")) else TextToSpeech.LANG_NOT_SUPPORTED
        ready = ok && lang != TextToSpeech.LANG_MISSING_DATA && lang != TextToSpeech.LANG_NOT_SUPPORTED
        Logger.i("Tts", "android tts pronto=$ready")
        if (ready != true) { t.shutdown(); return null }
        tts = t
        return t
    }

    override suspend fun speak(text: String, rate: Float, volume: Float) {
        val t = engine() ?: throw IllegalStateException("Android TTS indisponível")
        t.setSpeechRate(rate)
        suspendCancellableCoroutine { cont ->
            val id = "u${System.nanoTime()}"
            t.setOnUtteranceProgressListener(object : UtteranceProgressListener() {
                override fun onStart(utteranceId: String?) = Unit
                override fun onDone(utteranceId: String?) { if (utteranceId == id && cont.isActive) cont.resume(Unit) }
                @Deprecated("Deprecated in Java")
                override fun onError(utteranceId: String?) {
                    if (utteranceId == id && cont.isActive) cont.resumeWith(Result.failure(IllegalStateException("erro TTS")))
                }
            })
            val params = Bundle().apply { putFloat(TextToSpeech.Engine.KEY_PARAM_VOLUME, volume.coerceIn(0f, 1f)) }
            t.speak(text, TextToSpeech.QUEUE_FLUSH, params, id)
            cont.invokeOnCancellation { t.stop() }
        }
    }

    override fun release() {
        tts?.shutdown(); tts = null; ready = null
    }
}
