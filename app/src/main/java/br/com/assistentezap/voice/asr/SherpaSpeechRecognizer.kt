package br.com.assistentezap.voice.asr

import br.com.assistentezap.core.RecognitionMode
import br.com.assistentezap.core.Utterance
import br.com.assistentezap.diagnostics.Logger
import com.k2fsa.sherpa.onnx.SileroVadModelConfig
import com.k2fsa.sherpa.onnx.Vad
import com.k2fsa.sherpa.onnx.VadModelConfig
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.withContext
import java.io.File

/** ASR offline por trecho: captura → Silero VAD → decodifica a 1ª fala completa (TD-04). */
class SherpaSpeechRecognizer(
    private val modelsDir: File,
    private val pool: RecognizerPool,
    private val capture: AudioCapture,
    private val modelFor: suspend (RecognitionMode) -> String,
) : SpeechRecognizer {

    private class Stop : RuntimeException() { override fun fillInStackTrace(): Throwable = this }

    /** endSilenceMs: silêncio que encerra a fala (antes: VAD com 0,6 s recortava sílabas e partia frases; ver Endpointer). */
    private data class Params(val endSilenceMs: Int, val noSpeechTimeoutMs: Long, val maxListenMs: Long)

    private fun params(mode: RecognitionMode) = when (mode) {
        RecognitionMode.COMMAND -> Params(endSilenceMs = 800, noSpeechTimeoutMs = 8_000, maxListenMs = 15_000)
        RecognitionMode.DICTATION -> Params(endSilenceMs = 1_200, noSpeechTimeoutMs = 10_000, maxListenMs = 60_000)
    }

    override fun listen(mode: RecognitionMode): Flow<RecognizerEvent> = flow {
        val modelId = modelFor(mode)
        val vadFile = File(modelsDir, "vad/silero_vad.onnx")
        if (!vadFile.exists() || !pool.isAvailable(modelId)) { emit(RecognizerEvent.Failed(RecognizerFailure.NO_MODEL)); return@flow }
        val rec = pool.get(modelId)
        if (rec == null) { emit(RecognizerEvent.Failed(RecognizerFailure.NO_MODEL)); return@flow }
        val p = params(mode)
        // VAD só para saber SE há fala (janela curta); o áudio decodificado é o bruto contínuo (Endpointer).
        val vad = Vad(
            null,
            VadModelConfig(
                sileroVadModelConfig = SileroVadModelConfig(
                    model = vadFile.path, threshold = 0.5f, minSilenceDuration = 0.3f,
                    minSpeechDuration = 0.25f, windowSize = 512, maxSpeechDuration = 30f,
                ),
                sampleRate = AudioCapture.RATE, numThreads = 1, provider = "cpu",
            ),
        )
        val ep = Endpointer(preMs = 400, endSilenceMs = p.endSilenceMs, tailMs = 250, maxSpeechMs = p.maxListenMs.toInt())
        val raw = FloatArray(((p.maxListenMs + 2_000) * AudioCapture.RATE / 1000).toInt())
        var total = 0
        emit(RecognizerEvent.Listening)
        val t0 = System.currentTimeMillis()
        var startedAt = 0L
        try {
            capture.frames().collect { frame ->
                val n = minOf(frame.size, raw.size - total)
                System.arraycopy(frame, 0, raw, total, n); total += n
                vad.acceptWaveform(frame)
                val now = System.currentTimeMillis()
                val wasStarted = ep.started
                val range = ep.onFrame(total, vad.isSpeechDetected()) ?: if (total >= raw.size) ep.finish(total) else null
                if (!wasStarted && ep.started) { startedAt = now; emit(RecognizerEvent.SpeechStarted) }
                if (range != null) {
                    val seg = raw.copyOfRange(range.first, minOf(total, range.last))
                    emit(decode(modelId, seg, mode, startedAt.takeIf { it > 0 } ?: now))
                    throw Stop()
                }
                if (!ep.started && now - t0 > p.noSpeechTimeoutMs) {
                    emit(RecognizerEvent.Failed(RecognizerFailure.NO_SPEECH))
                    throw Stop()
                }
            }
        } catch (_: Stop) {
        } catch (e: kotlinx.coroutines.CancellationException) {
            throw e
        } catch (e: Throwable) {
            Logger.e("Asr", "falha na captura/reconhecimento", e)
            emit(RecognizerEvent.Failed(RecognizerFailure.ERROR))
        } finally {
            vad.release()
            pool.scheduleRelease()
        }
    }

    private suspend fun decode(modelId: String, samples: FloatArray, mode: RecognitionMode, startedAt: Long): RecognizerEvent =
        withContext(Dispatchers.Default) {
            val rec = pool.get(modelId) ?: return@withContext RecognizerEvent.Failed(RecognizerFailure.NO_MODEL)
            val t1 = System.currentTimeMillis()
            val stream = rec.createStream()
            val text = try {
                stream.acceptWaveform(samples, AudioCapture.RATE)
                rec.decode(stream)
                rec.getResult(stream).text.trim()
            } finally {
                stream.release()
            }
            val durMs = samples.size * 1000L / AudioCapture.RATE
            Logger.i("Asr", "decode ${System.currentTimeMillis() - t1}ms para ${durMs}ms de fala (modelo=$modelId)")
            if (!HallucinationFilter.accept(text, durMs, HallucinationFilter.rms(samples))) {
                Logger.d("Asr", "saída descartada pelo filtro")
                RecognizerEvent.Failed(RecognizerFailure.FILTERED)
            } else {
                RecognizerEvent.Final(Utterance(text, mode, null, durMs, startedAt))
            }
        }
}
