package br.com.assistentezap.voice.bench

import android.content.Context
import android.os.Debug
import android.os.SystemClock
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import br.com.assistentezap.diagnostics.Logger
import br.com.assistentezap.voice.asr.SherpaConfigs
import br.com.assistentezap.voice.asr.Wav
import com.k2fsa.sherpa.onnx.OfflineRecognizer
import com.k2fsa.sherpa.onnx.OfflineRecognizerConfig
import com.k2fsa.sherpa.onnx.OfflineTts
import com.k2fsa.sherpa.onnx.OfflineTtsConfig
import com.k2fsa.sherpa.onnx.OfflineTtsModelConfig
import com.k2fsa.sherpa.onnx.OfflineTtsVitsModelConfig
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import java.io.File
import java.util.Locale

/**
 * Benchmark de ASR/TTS no aparelho (Fase 02, TD-04/TD-05).
 * Modelos: `<filesDir>/models/<id>`; áudios: arquivos `.wav` em `<filesDir>/bench` (+ `.txt` com a referência).
 * Resultado: log + `<filesDir>/bench/results.txt`.
 */
class VoiceBench(private val context: Context, private val log: (String) -> Unit) {
    private val base = context.filesDir // adb push em Android/data cria arquivos ilegíveis para o app; usar armazenamento interno via run-as (models/push.sh)
    val modelsDir = File(base, "models")
    val benchDir = File(base, "bench")
    private val report = StringBuilder()

    var lastAudio: Pair<FloatArray, Int>? = null
        private set

    private fun out(s: String) {
        log(s); report.appendLine(s); Logger.i("Bench", s)
    }

    private fun pssMb(): Float = Debug.MemoryInfo().also { Debug.getMemoryInfo(it) }.totalPss / 1024f

    data class AsrCandidate(val id: String, val config: () -> OfflineRecognizerConfig)

    fun asrCandidates(): List<AsrCandidate> = buildList {
        File(modelsDir, "nemo-pt").takeIf { File(it, "model.int8.onnx").exists() }
            ?.let { d -> add(AsrCandidate("nemo-pt-int8") { SherpaConfigs.nemoPt(d) }) }
        for (s in listOf("tiny", "base", "small")) {
            File(modelsDir, "whisper-$s").takeIf { File(it, "$s-encoder.int8.onnx").exists() }
                ?.let { d -> add(AsrCandidate("whisper-$s-int8") { SherpaConfigs.whisper(d, s) }) }
        }
    }

    fun benchWavs(): List<File> =
        benchDir.listFiles { f -> f.extension == "wav" }?.sortedBy { it.name } ?: emptyList()

    suspend fun runAsr() = withContext(Dispatchers.Default) {
        report.clear()
        val wavs = benchWavs()
        val cands = asrCandidates()
        out("== ASR: ${cands.size} modelos, ${wavs.size} áudios (pasta ${base.path}; modelos legíveis=${modelsDir.canRead()} itens=${modelsDir.list()?.size})")
        if (wavs.isEmpty() || cands.isEmpty()) { out("Nada a testar (modelos/áudios ausentes)."); return@withContext }
        for (c in cands) {
            System.gc()
            val pssBefore = pssMb()
            val t0 = SystemClock.elapsedRealtime()
            val rec = try { OfflineRecognizer(null, c.config()) } catch (e: Throwable) {
                out("${c.id}: FALHA ao carregar: ${e.message}"); continue
            }
            val loadMs = SystemClock.elapsedRealtime() - t0
            val pssLoaded = pssMb()
            val times = ArrayList<Long>(); var rtfSum = 0.0; var errs = 0; var refWords = 0; var withRef = 0
            var peak = pssLoaded
            // Aquecimento (não contado): a 1ª inferência paga custos de inicialização do ONNX Runtime.
            Wav.read(wavs.first()).let { w ->
                rec.createStream().let { st -> st.acceptWaveform(Wav.resample(w, 16000), 16000); rec.decode(st); st.release() }
            }
            for (f in wavs) {
                val wav = Wav.read(f)
                val samples = Wav.resample(wav, 16000)
                val t1 = SystemClock.elapsedRealtime()
                val text = rec.createStream().let { st ->
                    st.acceptWaveform(samples, 16000)
                    rec.decode(st)
                    rec.getResult(st).text.also { st.release() }
                }
                val dt = SystemClock.elapsedRealtime() - t1
                times += dt; rtfSum += dt / 1000.0 / wav.durationSec
                peak = maxOf(peak, pssMb())
                val ref = File(f.parentFile, f.nameWithoutExtension + ".txt").takeIf { it.exists() }?.readText()
                var werTxt = ""
                if (ref != null) {
                    val (e, n) = Wer.errors(ref, text); errs += e; refWords += n; withRef++
                    werTxt = " WER=${"%.0f".format(100.0 * e / maxOf(n, 1))}%"
                }
                out("  ${c.id} ${f.name} (${"%.1f".format(wav.durationSec)}s) ${dt}ms$werTxt → \"$text\"")
            }
            val sorted = times.sorted()
            fun pct(p: Double) = if (sorted.isEmpty()) 0 else sorted[((sorted.size - 1) * p).toInt()]
            out(
                "RESUMO ${c.id}: carga ${loadMs}ms; RAM +${"%.0f".format(pssLoaded - pssBefore)}MB (pico +${"%.0f".format(peak - pssBefore)}MB); " +
                    "decode p50=${pct(0.5)}ms p95=${pct(0.95)}ms RTF=${"%.2f".format(if (times.isEmpty()) 0.0 else rtfSum / times.size)}; " +
                    (if (refWords > 0) "WER global=${"%.1f".format(100.0 * errs / refWords)}% ($withRef frases)" else "sem referências"),
            )
            rec.release()
        }
        save("asr")
    }

    // ---------- TTS ----------
    private val phrases = listOf(
        "Você recebeu três mensagens. Duas de Maria e uma de João.",
        "Maria enviou: Oi, tudo bem? Você vai amanhã?",
        "Você quer enviar: Sim, vou pela manhã?",
        "Ligação do WhatsApp de Mainha.",
        "Mensagem enviada.",
    )

    fun ttsVoices(): List<File> =
        modelsDir.listFiles { f -> f.isDirectory && f.name.startsWith("tts-") }?.sortedBy { it.name } ?: emptyList()

    private fun ttsConfig(dir: File): OfflineTtsConfig {
        val onnx = dir.listFiles { f -> f.extension == "onnx" }!!.first()
        return OfflineTtsConfig(
            model = OfflineTtsModelConfig(
                vits = OfflineTtsVitsModelConfig(
                    model = onnx.path,
                    tokens = File(dir, "tokens.txt").path,
                    dataDir = File(modelsDir, "espeak-ng-data").path,
                ),
                numThreads = 4,
                provider = "cpu",
            ),
        )
    }

    suspend fun runTts() = withContext(Dispatchers.Default) {
        report.clear()
        val voices = ttsVoices()
        out("== TTS Sherpa/Piper: ${voices.size} vozes")
        for (v in voices) {
            System.gc()
            val pssBefore = pssMb()
            val t0 = SystemClock.elapsedRealtime()
            val tts = try { OfflineTts(null, ttsConfig(v)) } catch (e: Throwable) {
                out("${v.name}: FALHA ao carregar: ${e.message}"); continue
            }
            val loadMs = SystemClock.elapsedRealtime() - t0
            val ram = pssMb() - pssBefore
            val gens = ArrayList<Long>(); var rtf = 0.0
            for ((i, p) in phrases.withIndex()) {
                val t1 = SystemClock.elapsedRealtime()
                val audio = tts.generate(p, 0, 1.0f)
                val dt = SystemClock.elapsedRealtime() - t1
                val dur = audio.samples.size.toFloat() / audio.sampleRate
                if (i > 0) { gens += dt; rtf += dt / 1000.0 / dur } // frase 1 = aquecimento
                out("  ${v.name} frase ${i + 1}: ${dt}ms para ${"%.1f".format(dur)}s de áudio")
                if (i == 1) lastAudio = audio.samples to audio.sampleRate
                if (i == 1) Wav.write(File(benchDir, "tts_${v.name}.wav"), audio.samples, audio.sampleRate)
            }
            out("RESUMO ${v.name}: carga ${loadMs}ms; RAM +${"%.0f".format(ram)}MB; geração média ${gens.average().toLong()}ms; RTF=${"%.2f".format(rtf / gens.size)}")
            tts.release()
        }
        out("== TTS Android (mecanismo do sistema)")
        androidTts()
        save("tts")
    }

    private suspend fun androidTts() {
        val ready = CompletableDeferred<Boolean>()
        lateinit var tts: TextToSpeech
        tts = TextToSpeech(context.applicationContext) { ready.complete(it == TextToSpeech.SUCCESS) }
        if (withTimeoutOrNull(10_000) { ready.await() } != true) { out("Android TTS: indisponível"); return }
        val r = tts.setLanguage(Locale.forLanguageTag("pt-BR"))
        out("Android TTS engine=${tts.defaultEngine} pt-BR resultado=$r")
        if (r == TextToSpeech.LANG_MISSING_DATA || r == TextToSpeech.LANG_NOT_SUPPORTED) { tts.shutdown(); return }
        val lat = ArrayList<Long>()
        for ((i, p) in phrases.withIndex()) {
            val started = CompletableDeferred<Long>()
            val done = CompletableDeferred<Unit>()
            val t0 = SystemClock.elapsedRealtime()
            tts.setOnUtteranceProgressListener(object : UtteranceProgressListener() {
                override fun onStart(id: String?) { started.complete(SystemClock.elapsedRealtime() - t0) }
                override fun onDone(id: String?) { done.complete(Unit) }
                @Deprecated("Deprecated in Java") override fun onError(id: String?) { started.complete(-1); done.complete(Unit) }
            })
            tts.speak(p, TextToSpeech.QUEUE_FLUSH, null, "b$i")
            val l = withTimeoutOrNull(10_000) { started.await() } ?: -1
            withTimeoutOrNull(15_000) { done.await() }
            if (i > 0) lat += l
            out("  android frase ${i + 1}: início da fala em ${l}ms")
        }
        out("RESUMO android-tts: latência até 1º áudio média ${lat.filter { it >= 0 }.average().toLong()}ms")
        tts.shutdown()
    }

    private fun save(kind: String) {
        benchDir.mkdirs()
        File(benchDir, "results_$kind.txt").writeText(report.toString())
        log("Resultados salvos em bench/results_$kind.txt")
    }
}
