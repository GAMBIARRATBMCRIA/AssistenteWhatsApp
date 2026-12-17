package br.com.assistentezap.voice.bench

import android.app.ActivityManager
import android.content.Context
import android.os.Debug
import android.os.SystemClock
import br.com.assistentezap.diagnostics.Logger
import br.com.assistentezap.voice.asr.SherpaConfigs
import br.com.assistentezap.voice.asr.Wav
import com.k2fsa.sherpa.onnx.OfflineRecognizer
import com.k2fsa.sherpa.onnx.OfflineTts
import com.k2fsa.sherpa.onnx.OfflineTtsConfig
import com.k2fsa.sherpa.onnx.OfflineTtsModelConfig
import com.k2fsa.sherpa.onnx.OfflineTtsVitsModelConfig
import com.k2fsa.sherpa.onnx.OnlineRecognizer
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.io.File
import kotlin.concurrent.thread

/**
 * EXPERIMENTO TEMPORÁRIO de comparação de ASR (ASR_MODEL_COMPARISON.md). Não participa do fluxo de produção.
 * Entrada: `<filesDir>/asr_exp/wav/<id>.wav` (o mesmo corpus 16 kHz do PC) e `<filesDir>/asr_exp/models.txt` (ids, um por linha).
 * Modelos em `<filesDir>/models/<id>`: nemo-pt, parakeet-v3, parakeet-ptbr, kroko-pt.
 * Saída em `<filesDir>/asr_exp/out/`: `hyp_<id>.tsv` (mesmo formato de tools/asr_bench/run_asr.py) e `sum_<id>.json`.
 * Fases por modelo: (1) carga a frio; (2) passada 1 em todo o corpus; (3) passada 2 só nas gravações reais (estabilidade);
 * (4) [ciclos] × carregar → 5 arquivos → liberar (memória volta?); (5) com a voz Piper carregada e falando em paralelo.
 */
class AsrExperiment(private val context: Context, private val log: (String) -> Unit) {
    private val base = File(context.filesDir, "asr_exp")
    private val modelsDir = File(context.filesDir, "models")

    private fun out(s: String) { log(s); Logger.i("AsrExp", s) }
    private fun pssMb(): Float = Debug.MemoryInfo().also { Debug.getMemoryInfo(it) }.totalPss / 1024f
    private fun nativeMb(): Float = Debug.getNativeHeapAllocatedSize() / 1048576f

    private interface Rec { fun decode(samples: FloatArray): String; fun release() }

    private fun build(id: String): Rec {
        val dir = File(modelsDir, id)
        return when (id) {
            "kroko-pt" -> {
                val r = OnlineRecognizer(null, SherpaConfigs.krokoStreaming(dir))
                object : Rec {
                    override fun decode(samples: FloatArray): String {
                        val s = r.createStream()
                        try {
                            s.acceptWaveform(samples, 16000)
                            s.acceptWaveform(FloatArray(32000), 16000) // 2 s de silêncio: esvazia o streaming (igual ao PC)
                            s.inputFinished()
                            while (r.isReady(s)) r.decode(s)
                            return r.getResult(s).text.trim()
                        } finally { s.release() }
                    }
                    override fun release() = r.release()
                }
            }
            else -> {
                val cfg = when (id) {
                    "nemo-pt" -> SherpaConfigs.nemoPt(dir)
                    "parakeet-v3", "parakeet-ptbr" -> SherpaConfigs.nemoTransducer(dir)
                    else -> error("modelo desconhecido: $id")
                }
                val r = OfflineRecognizer(null, cfg)
                object : Rec {
                    override fun decode(samples: FloatArray): String {
                        val s = r.createStream()
                        try { s.acceptWaveform(samples, 16000); r.decode(s); return r.getResult(s).text.trim() } finally { s.release() }
                    }
                    override fun release() = r.release()
                }
            }
        }
    }

    suspend fun run(cycles: Int = 5, only: List<String>? = null, tag: String = "") = withContext(Dispatchers.Default) {
        val wavDir = File(base, "wav")
        val outDir = File(base, "out").apply { mkdirs() }
        val wavs = wavDir.listFiles { f -> f.extension == "wav" }?.sortedBy { it.name } ?: emptyList()
        val ids = only ?: File(base, "models.txt").takeIf { it.exists() }?.readLines()?.map { it.trim() }?.filter { it.isNotEmpty() && !it.startsWith("#") }
            ?: listOf("nemo-pt")
        val am = context.getSystemService(ActivityManager::class.java)
        val mi = ActivityManager.MemoryInfo().also { am.getMemoryInfo(it) }
        out("== AsrExperiment: ${ids.size} modelos, ${wavs.size} áudios; RAM total ${mi.totalMem / 1048576} MB, disponível ${mi.availMem / 1048576} MB, limiar baixo ${mi.threshold / 1048576} MB")
        val audio = wavs.associate { it.nameWithoutExtension to Wav.resample(Wav.read(it), 16000) }
        val real = audio.keys.filter { it.startsWith("real_") }
        for (id in ids) {
            if (!File(modelsDir, id).isDirectory) { out("$id: pasta do modelo ausente"); continue }
            System.gc(); Thread.sleep(500)
            val pss0 = pssMb(); val nat0 = nativeMb()
            val t0 = SystemClock.elapsedRealtime()
            val rec = try { build(id) } catch (e: Throwable) { out("$id: FALHA ao carregar: ${e.message}"); continue }
            val loadMs = SystemClock.elapsedRealtime() - t0
            val pssLoaded = pssMb()
            var peak = pssLoaded
            val t1 = SystemClock.elapsedRealtime()
            rec.decode(audio.values.first()) // aquecimento: 1ª inferência paga a inicialização do ONNX Runtime
            val warmMs = SystemClock.elapsedRealtime() - t1
            val tsv = StringBuilder("modelo\tpassada\tid\tms\tdur_s\thip\n")
            val first = HashMap<String, String>(); var changed = 0
            val lat = arrayOf(ArrayList<Long>(), ArrayList<Long>())
            for (pass in 1..2) {
                for (k in if (pass == 1) audio.keys else real) {
                    val a = audio.getValue(k)
                    val s = SystemClock.elapsedRealtime()
                    val hyp = rec.decode(a)
                    val ms = SystemClock.elapsedRealtime() - s
                    lat[pass - 1] += ms
                    peak = maxOf(peak, pssMb())
                    tsv.append("$id\t$pass\t$k\t$ms\t${"%.2f".format(java.util.Locale.ROOT, a.size / 16000f)}\t${hyp.replace('\t', ' ')}\n")
                    if (pass == 1) first[k] = hyp else if (first[k] != hyp) changed++
                }
                out("  $id passada $pass: média ${lat[pass - 1].average().toLong()} ms (${lat[pass - 1].size} áudios)")
            }
            File(outDir, "hyp_$id$tag.tsv").writeText(tsv.toString())
            rec.release(); System.gc(); Thread.sleep(1000)
            val pssReleased = pssMb(); val natReleased = nativeMb()

            // (4) ciclos de carga/liberação: memória e tempo de carga em sessões repetidas
            val cyc = ArrayList<String>()
            val sample = real.take(5)
            for (c in 1..cycles) {
                val tc = SystemClock.elapsedRealtime()
                val r = build(id)
                val lm = SystemClock.elapsedRealtime() - tc
                var ok = 0
                for (k in sample) if (r.decode(audio.getValue(k)) == first[k]) ok++
                r.release(); System.gc(); Thread.sleep(500)
                cyc += "{\"ciclo\":$c,\"carga_ms\":$lm,\"iguais\":$ok,\"de\":${sample.size},\"pss_apos_liberar_mb\":${pssMb().toInt()}}"
            }

            // (5) convivência com o TTS Piper (voz da produção carregada e gerando fala em paralelo)
            var ttsJson = "null"
            File(modelsDir, "tts-miro-high").takeIf { it.isDirectory }?.let { v ->
                val tts = OfflineTts(null, OfflineTtsConfig(model = OfflineTtsModelConfig(
                    vits = OfflineTtsVitsModelConfig(model = v.listFiles { f -> f.extension == "onnx" }!!.first().path,
                        tokens = File(v, "tokens.txt").path, dataDir = File(modelsDir, "espeak-ng-data").path),
                    numThreads = 2, provider = "cpu")))
                val pssTts = pssMb()
                val r = build(id)
                val pssBoth = pssMb()
                val stop = java.util.concurrent.atomic.AtomicBoolean(false)
                var gens = 0
                val worker = thread { while (!stop.get()) { tts.generate("Você recebeu três mensagens. Duas de Maria e uma de João.", 0, 1f); gens++ } }
                val l = ArrayList<Long>(); var same = 0; var peakBoth = pssBoth
                for (k in real.take(10)) {
                    val s = SystemClock.elapsedRealtime(); val h = r.decode(audio.getValue(k)); l += SystemClock.elapsedRealtime() - s
                    if (h == first[k]) same++
                    peakBoth = maxOf(peakBoth, pssMb())
                }
                stop.set(true); worker.join()
                r.release(); tts.release(); System.gc()
                ttsJson = "{\"pss_com_tts_mb\":${pssTts.toInt()},\"pss_tts_mais_asr_mb\":${pssBoth.toInt()},\"pico_mb\":${peakBoth.toInt()}," +
                    "\"lat_media_ms_com_tts_falando\":${l.average().toLong()},\"iguais\":$same,\"de\":${l.size},\"geracoes_tts\":$gens}"
            }

            val sorted = lat[0].sorted()
            fun pct(p: Double) = sorted[((sorted.size - 1) * p).toInt()]
            val sum = JSONObject(
                """{"modelo":"$id","origem":"aparelho","threads":4,"carga_ms":$loadMs,"aquecimento_ms":$warmMs,
                "pss_inicial_mb":${pss0.toInt()},"pss_carregado_mb":${pssLoaded.toInt()},"pss_pico_mb":${peak.toInt()},
                "pss_apos_liberar_mb":${pssReleased.toInt()},"nativo_inicial_mb":${nat0.toInt()},"nativo_apos_liberar_mb":${natReleased.toInt()},
                "lat_media_ms":${lat[0].average().toLong()},"p50_ms":${pct(0.5)},"p95_ms":${pct(0.95)},
                "lat_media_passada2_ms":${lat[1].average().toLong()},"saidas_diferentes_entre_passadas":$changed,
                "ciclos":[${cyc.joinToString(",")}],"com_tts":$ttsJson,
                "ram_total_mb":${mi.totalMem / 1048576},"ram_disponivel_inicio_mb":${mi.availMem / 1048576}}""",
            )
            File(outDir, "sum_$id$tag.json").writeText(sum.toString(1))
            out("RESUMO $id: carga ${loadMs}ms, aquecimento ${warmMs}ms, PSS +${(pssLoaded - pss0).toInt()} MB (pico +${(peak - pss0).toInt()}), " +
                "após liberar ${(pssReleased - pss0).toInt()} MB, p50=${pct(0.5)}ms p95=${pct(0.95)}ms, instáveis=$changed")
        }
        File(outDir, "DONE$tag").writeText(System.currentTimeMillis().toString())
        out("== AsrExperiment concluído")
    }
}
