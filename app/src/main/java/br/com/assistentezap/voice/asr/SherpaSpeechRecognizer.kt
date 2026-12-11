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

    private data class Params(val minSilence: Float, val maxSpeech: Float, val noSpeechTimeoutMs: Long, val maxListenMs: Long)

    private fun params(mode: RecognitionMode) = when (mode) {
        RecognitionMode.COMMAND -> Params(minSilence = 0.6f, maxSpeech = 12f, noSpeechTimeoutMs = 8_000, maxListenMs = 15_000)
        RecognitionMode.DICTATION -> Params(minSilence = 1.0f, maxSpeech = 28f, noSpeechTimeoutMs = 10_000, maxListenMs = 60_000)
    }

    override fun listen(mode: RecognitionMode): Flow<RecognizerEvent> = flow {
        val modelId = modelFor(mode)
        val vadFile = File(modelsDir, "vad/silero_vad.onnx")
        if (!vadFile.exists() || !pool.isAvailable(modelId)) { emit(RecognizerEvent.Failed(RecognizerFailure.NO_MODEL)); return@flow }
        val rec = pool.get(modelId)
        if (rec == null) { emit(RecognizerEvent.Failed(RecognizerFailure.NO_MODEL)); return@flow }
        val p = params(mode)
        val vad = Vad(
            null,
            VadModelConfig(
                sileroVadModelConfig = SileroVadModelConfig(
                    model = vadFile.path, threshold = 0.5f, minSilenceDuration = p.minSilence,
                    minSpeechDuration = 0.25f, windowSize = 512, maxSpeechDuration = p.maxSpeech,
                ),
                sampleRate = AudioCapture.RATE, numThreads = 1, provider = "cpu",
            ),
        )
        emit(RecognizerEvent.Listening)
        val t0 = System.currentTimeMillis()
        var started = false
        var startedAt = 0L
        try {
            capture.frames().collect { frame ->
                vad.acceptWaveform(frame)
                val now = System.currentTimeMillis()
                if (!started && vad.isSpeechDetected()) { started = true; startedAt = now; emit(RecognizerEvent.SpeechStarted) }
                val timedOutSpeaking = started && now - t0 > p.maxListenMs
                if (timedOutSpeaking) vad.flush()
                if (!vad.empty()) {
                    val seg = vad.front().samples
                    vad.pop()
                    emit(decode(modelId, seg, mode, startedAt.takeIf { it > 0 } ?: now))
                    throw Stop()
                }
                if (!started && now - t0 > p.noSpeechTimeoutMs) {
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
