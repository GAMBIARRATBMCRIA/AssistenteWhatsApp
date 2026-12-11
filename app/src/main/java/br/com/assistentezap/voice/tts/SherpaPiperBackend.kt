package br.com.assistentezap.voice.tts

import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioTrack
import br.com.assistentezap.diagnostics.Logger
import com.k2fsa.sherpa.onnx.OfflineTts
import com.k2fsa.sherpa.onnx.OfflineTtsConfig
import com.k2fsa.sherpa.onnx.OfflineTtsModelConfig
import com.k2fsa.sherpa.onnx.OfflineTtsVitsModelConfig
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.isActive
import kotlinx.coroutines.withContext
import java.io.File
import kotlin.coroutines.coroutineContext

/**
 * Voz Piper pt-BR via Sherpa-ONNX (1.13.8; TD-05). Sintetiza frase a frase: a 1ª frase começa a tocar
 * enquanto as seguintes são geradas. Cada frase é normalizada em pico (a voz miro-high sai mais baixa que as demais).
 */
class SherpaPiperBackend(
    private val modelsDir: File,
    private val voiceDir: () -> String,
) : SpeechBackend {
    override val name = "piper"
    private var tts: OfflineTts? = null
    private var loadedVoice: String? = null

    private fun voiceFolder() = File(modelsDir, voiceDir())

    override fun isAvailable(): Boolean =
        voiceFolder().listFiles { f -> f.extension == "onnx" }?.isNotEmpty() == true &&
            File(modelsDir, "espeak-ng-data").isDirectory

    @Synchronized
    private fun engine(): OfflineTts {
        val voice = voiceDir()
        if (tts != null && loadedVoice == voice) return tts!!
        tts?.release()
        val dir = voiceFolder()
        val onnx = dir.listFiles { f -> f.extension == "onnx" }!!.first()
        val t0 = System.currentTimeMillis()
        val e = OfflineTts(
            null,
            OfflineTtsConfig(
                model = OfflineTtsModelConfig(
                    vits = OfflineTtsVitsModelConfig(
                        model = onnx.path,
                        tokens = File(dir, "tokens.txt").path,
                        dataDir = File(modelsDir, "espeak-ng-data").path,
                    ),
                    numThreads = 4,
                    provider = "cpu",
                ),
            ),
        )
        Logger.i("Tts", "piper carregado ($voice) em ${System.currentTimeMillis() - t0}ms")
        tts = e; loadedVoice = voice
        return e
    }

    override suspend fun speak(text: String, rate: Float, volume: Float) = withContext(Dispatchers.Default) {
        val startedAt = System.currentTimeMillis()
        val engine = engine()
        var track: AudioTrack? = null
        var frames = 0L
        var rateHz = 22050
        try {
            for (sentence in SentenceSplitter.split(text)) {
                ensureActive()
                val g0 = System.currentTimeMillis()
                val audio = engine.generate(sentence, 0, rate)
                Logger.d("Tts", "frase gerada em ${System.currentTimeMillis() - g0}ms: ${audio.samples.size} amostras @${audio.sampleRate}")
                if (audio.samples.isEmpty()) continue
                if (track == null) {
                    track = buildTrack(audio.sampleRate)
                    track.play()
                    Logger.d("Tts", "1º áudio em ${System.currentTimeMillis() - startedAt}ms após pedido de fala")
                }
                val out = AudioGain.normalize(audio.samples, volume)
                val w = track.write(out, 0, out.size, AudioTrack.WRITE_BLOCKING)
                Logger.d("Tts", "write=$w de ${out.size} (estado=${track.playState})")
                if (w < 0) error("AudioTrack.write falhou: $w")
                frames += w
                rateHz = audio.sampleRate
            }
            val t = track ?: return@withContext
            Logger.d("Tts", "aguardando reprodução de $frames amostras")
            // Limite de segurança: duração esperada + 3 s (nunca ficar preso se a posição não avançar).
            val deadline = System.currentTimeMillis() + frames * 1000 / rateHz + 3000
            while (coroutineContext.isActive && t.playbackHeadPosition < frames && System.currentTimeMillis() < deadline) delay(20)
            Logger.d("Tts", "reprodução terminou: head=${t.playbackHeadPosition}/$frames")
        } finally {
            track?.runCatching { pause(); flush(); release() }
        }
    }

    private fun buildTrack(rate: Int): AudioTrack = newTrack(rate).also {
        // API 31+: por padrão a reprodução só começa com o buffer (12 s) cheio → nada tocava. Começar após ~100 ms.
        if (android.os.Build.VERSION.SDK_INT >= 31) it.startThresholdInFrames = rate / 10
    }

    private fun newTrack(rate: Int): AudioTrack = AudioTrack.Builder()
        .setAudioAttributes(
            AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_ASSISTANT)
                .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH).build(),
        )
        .setAudioFormat(
            AudioFormat.Builder().setEncoding(AudioFormat.ENCODING_PCM_FLOAT)
                .setSampleRate(rate).setChannelMask(AudioFormat.CHANNEL_OUT_MONO).build(),
        )
        .setBufferSizeInBytes(rate * 4 * 12) // ~12 s: escrita não bloqueia, geração segue em paralelo à reprodução
        .setTransferMode(AudioTrack.MODE_STREAM)
        .build()

    override suspend fun preload() { if (isAvailable()) withContext(Dispatchers.Default) { engine() } }

    @Synchronized
    override fun release() {
        tts?.release(); tts = null; loadedVoice = null
    }
}
