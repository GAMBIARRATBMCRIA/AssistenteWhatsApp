package br.com.assistentezap.voice.asr

import br.com.assistentezap.diagnostics.Logger
import com.k2fsa.sherpa.onnx.OfflineRecognizer
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.File

/** Mantém reconhecedores carregados sob demanda e os libera após inatividade (TD-18). */
class RecognizerPool(
    private val modelsDir: File,
    private val scope: CoroutineScope,
    private val idleMs: Long = 60_000,
) {
    private val mutex = Mutex()
    private val loaded = HashMap<String, OfflineRecognizer>()
    private var idleJob: Job? = null

    fun isAvailable(id: String): Boolean = when {
        id == "nemo-pt" -> File(modelsDir, "nemo-pt/model.int8.onnx").exists()
        id.startsWith("whisper-") -> File(modelsDir, "$id/${id.removePrefix("whisper-")}-encoder.int8.onnx").exists()
        id in EXPERIMENTAL_TRANSDUCERS -> File(modelsDir, "$id/encoder.int8.onnx").exists()
        else -> false
    }

    suspend fun get(id: String): OfflineRecognizer? = mutex.withLock {
        idleJob?.cancel()
        try {
            loaded[id] ?: if (!isAvailable(id)) null else withContext(Dispatchers.Default) {
                val t0 = System.currentTimeMillis()
                val cfg = when {
                    id == "nemo-pt" -> SherpaConfigs.nemoPt(File(modelsDir, id))
                    id in EXPERIMENTAL_TRANSDUCERS -> SherpaConfigs.nemoTransducer(File(modelsDir, id))
                    else -> SherpaConfigs.whisper(File(modelsDir, id), id.removePrefix("whisper-"))
                }
                OfflineRecognizer(null, cfg).also {
                    Logger.i("Asr", "modelo $id carregado em ${System.currentTimeMillis() - t0}ms")
                }
            }?.also { loaded[id] = it }
        } finally {
            scheduleRelease()
        }
    }

    /** Agenda liberação após [idleMs] sem uso (reagendado a cada `get`/`touch`). */
    fun scheduleRelease() {
        idleJob?.cancel()
        idleJob = scope.launch {
            delay(idleMs)
            releaseAll()
        }
    }

    suspend fun releaseAll() = mutex.withLock {
        loaded.values.forEach { it.release() }
        if (loaded.isNotEmpty()) Logger.d("Asr", "modelos de ASR liberados")
        loaded.clear()
    }

    companion object {
        /** EXPERIMENTO ASR temporário (ASR_MODEL_COMPARISON.md): só carregados se escolhidos por depuração (`--es asrmodel`). */
        val EXPERIMENTAL_TRANSDUCERS = setOf("parakeet-v3", "parakeet-ptbr")
    }
}
