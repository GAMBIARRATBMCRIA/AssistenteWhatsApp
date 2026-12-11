package br.com.assistentezap.voice.bench

import android.content.Context
import android.os.Debug
import android.os.SystemClock
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import br.com.assistentezap.diagnostics.Logger
import br.com.assistentezap.voice.asr.Endpointer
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

    // ---------- Ablação do VAD (hipótese: o corte do início das falas causa erros ao vivo) ----------

    /**
     * Para cada gravação do corpus decodifica: (A) arquivo inteiro; (B) só o 1º segmento do VAD como no app hoje;
     * (C) segmento do VAD com margem antes/depois ([preMs]/[postMs]). Mesmo modelo de comando dos Settings.
     */
    suspend fun runVadAblation(modelDir: java.io.File = java.io.File(modelsDir, "nemo-pt"), preMs: Int = 400, postMs: Int = 250) = withContext(Dispatchers.Default) {
        report.clear()
        val wavs = benchWavs().filter { java.io.File(it.parentFile, it.nameWithoutExtension + ".txt").exists() }
        val rec = OfflineRecognizer(null, SherpaConfigs.nemoPt(modelDir))
        val vadPath = java.io.File(modelsDir, "vad/silero_vad.onnx").path
        fun decode(s: FloatArray): String = rec.createStream().let { st -> st.acceptWaveform(s, 16000); rec.decode(st); rec.getResult(st).text.also { st.release() } }
        var eA = 0; var eB = 0; var eC = 0; var eD = 0; var n = 0; var cut = 0
        out("== Ablação VAD (nemo-pt, margem ${preMs}ms/${postMs}ms), ${wavs.size} frases")
        for (f in wavs) {
            val ref = java.io.File(f.parentFile, f.nameWithoutExtension + ".txt").readText()
            val audio = Wav.resample(Wav.read(f), 16000)
            val vad = com.k2fsa.sherpa.onnx.Vad(null, com.k2fsa.sherpa.onnx.VadModelConfig(
                sileroVadModelConfig = com.k2fsa.sherpa.onnx.SileroVadModelConfig(model = vadPath, threshold = 0.5f, minSilenceDuration = 0.6f, minSpeechDuration = 0.25f, windowSize = 512, maxSpeechDuration = 12f),
                sampleRate = 16000, numThreads = 1, provider = "cpu"))
            var i = 0
            var seg: com.k2fsa.sherpa.onnx.SpeechSegment? = null
            while (i + 512 <= audio.size && seg == null) {
                vad.acceptWaveform(audio.copyOfRange(i, i + 512)); i += 512
                if (!vad.empty()) { seg = vad.front(); vad.pop() }
            }
            if (seg == null) { vad.flush(); if (!vad.empty()) { seg = vad.front(); vad.pop() } }
            vad.release()
            val tA = decode(audio)
            val tB = seg?.let { decode(it.samples) } ?: ""
            val tC = seg?.let {
                val s0 = maxOf(0, it.start - preMs * 16); val s1 = minOf(audio.size, it.start + it.samples.size + postMs * 16)
                decode(audio.copyOfRange(s0, s1))
            } ?: ""
            if (seg != null && seg.start > 0) cut++
            // (D) Endpointing: VAD só detecta início/fim; decodifica o áudio BRUTO contínuo (margem antes, fim após 0,8 s de silêncio).
            val ep = Endpointer(preMs = preMs, endSilenceMs = 800, tailMs = postMs)
            val v2 = com.k2fsa.sherpa.onnx.Vad(null, com.k2fsa.sherpa.onnx.VadModelConfig(
                sileroVadModelConfig = com.k2fsa.sherpa.onnx.SileroVadModelConfig(model = vadPath, threshold = 0.5f, minSilenceDuration = 0.3f, minSpeechDuration = 0.25f, windowSize = 512, maxSpeechDuration = 30f),
                sampleRate = 16000, numThreads = 1, provider = "cpu"))
            var j = 0; var range: IntRange? = null
            while (j + 512 <= audio.size && range == null) {
                v2.acceptWaveform(audio.copyOfRange(j, j + 512)); j += 512
                range = ep.onFrame(j, v2.isSpeechDetected())
            }
            v2.release()
            val r = range ?: ep.finish(audio.size)
            val tD = r?.let { decode(audio.copyOfRange(it.first, minOf(audio.size, it.last))) } ?: ""
            val a = Wer.errors(ref, tA); val b = Wer.errors(ref, tB); val c = Wer.errors(ref, tC); val dd = Wer.errors(ref, tD)
            eA += a.first; eB += b.first; eC += c.first; eD += dd.first; n += a.second
            if (dd.first > a.first) out("  ${f.name}: endpoint pior que inteiro (${dd.first}>${a.first}) → \"$tD\"")
            if (false) out("  ${f.name}: inteiro=${a.first} vad=${b.first} vad+margem=${c.first} | vad→\"$tB\" | margem→\"$tC\"")
        }
        rec.release()
        fun p(e: Int) = "%.1f".format(100.0 * e / maxOf(n, 1))
        out("RESUMO ablação: WER inteiro=${p(eA)}% | VAD atual=${p(eB)}% | VAD+margem=${p(eC)}% | endpointing=${p(eD)}% ($n palavras; segmentos com início deslocado: $cut)")
        save("vad")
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
