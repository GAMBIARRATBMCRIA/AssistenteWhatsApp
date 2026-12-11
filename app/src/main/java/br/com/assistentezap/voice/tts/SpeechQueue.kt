package br.com.assistentezap.voice.tts

import android.content.Context
import android.media.AudioAttributes
import android.media.AudioFocusRequest
import android.media.AudioManager
import br.com.assistentezap.diagnostics.Logger
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

/**
 * Fila de falas com prioridade, interrupção, foco de áudio e descarga de modelos por inatividade (TD-18).
 * Usa o 1º backend disponível; se ele falhar, tenta o próximo.
 */
class SpeechQueue(
    context: Context,
    private val scope: CoroutineScope,
    private val backends: List<SpeechBackend>,
    private val rate: () -> Float,
    private val volume: () -> Float,
    private val idleReleaseMs: Long = 60_000,
) : SpeechSynthesizer {

    private data class Item(val id: Long, val text: String)

    private val audioManager = context.getSystemService(AudioManager::class.java)
    private val lock = Any()
    private val pending = ArrayDeque<Item>()
    private val wake = Channel<Unit>(Channel.CONFLATED)
    private val waiters = HashMap<Long, CompletableDeferred<SpeechEventType>>()
    private var nextId = 1L
    private var current: Job? = null
    private var currentId = 0L
    private var lastText: String? = null
    private var idleJob: Job? = null
    private var focus: AudioFocusRequest? = null

    private val _events = MutableSharedFlow<SpeechEvent>(extraBufferCapacity = 64)
    override val events: SharedFlow<SpeechEvent> = _events.asSharedFlow()
    private val _speaking = MutableStateFlow(false)
    override val isSpeaking: StateFlow<Boolean> = _speaking.asStateFlow()

    init {
        scope.launch { worker() }
    }

    override fun speak(text: String, priority: SpeechPriority): Long = enqueue(text, priority, null)

    override suspend fun speakAndWait(text: String, priority: SpeechPriority): SpeechEventType {
        val d = CompletableDeferred<SpeechEventType>()
        enqueue(text, priority, d)
        return d.await()
    }

    override fun stop() {
        val dropped: List<Item>
        synchronized(lock) {
            dropped = pending.toList(); pending.clear()
            current?.cancel()
        }
        dropped.forEach { finish(it.id, SpeechEventType.INTERRUPTED) }
    }

    /** Aquece o 1º backend disponível (chamar ao abrir a sessão de voz). */
    suspend fun preload() { idleJob?.cancel(); backends.firstOrNull { it.isAvailable() }?.preload() }

    override fun repeatLast(): Long? = lastText?.let { speak(it, SpeechPriority.NORMAL) }

    private fun enqueue(text: String, priority: SpeechPriority, waiter: CompletableDeferred<SpeechEventType>?): Long {
        val dropped: List<Item>
        val id: Long
        synchronized(lock) {
            id = nextId++
            if (waiter != null) waiters[id] = waiter
            if (priority == SpeechPriority.URGENT) {
                dropped = pending.toList(); pending.clear()
                current?.cancel()
                pending.addFirst(Item(id, text))
            } else {
                dropped = emptyList()
                pending.addLast(Item(id, text))
            }
        }
        dropped.forEach { finish(it.id, SpeechEventType.INTERRUPTED) }
        wake.trySend(Unit)
        return id
    }

    private fun finish(id: Long, type: SpeechEventType) {
        _events.tryEmit(SpeechEvent(id, type))
        synchronized(lock) { waiters.remove(id) }?.complete(type)
    }

    private suspend fun worker() {
        for (signal in wake) {
            while (true) {
                val item = synchronized(lock) { pending.removeFirstOrNull() } ?: break
                idleJob?.cancel()
                requestFocus()
                _speaking.value = true
                run(item)
            }
            _speaking.value = false
            abandonFocus()
            idleJob = scope.launch {
                delay(idleReleaseMs)
                backends.forEach { it.release() }
                Logger.d("Tts", "modelos de voz liberados por inatividade")
            }
        }
    }

    private suspend fun run(item: Item) {
        var type = SpeechEventType.ERROR
        coroutineScope {
            val job = launch {
                _events.tryEmit(SpeechEvent(item.id, SpeechEventType.STARTED))
                val usable = backends.filter { it.isAvailable() }
                Logger.d("Tts", "falando ${item.text.length} caracteres; backends=${usable.map { it.name }}")
                for (b in usable) {
                    try {
                        val t0 = System.currentTimeMillis()
                        b.speak(item.text, rate(), volume())
                        Logger.d("Tts", "${b.name} terminou em ${System.currentTimeMillis() - t0}ms")
                        type = SpeechEventType.DONE
                        lastText = item.text
                        return@launch
                    } catch (e: CancellationException) {
                        throw e
                    } catch (e: Throwable) {
                        Logger.w("Tts", "backend ${b.name} falhou", e)
                    }
                }
            }
            synchronized(lock) { current = job; currentId = item.id }
            job.join()
            if (job.isCancelled) { type = SpeechEventType.INTERRUPTED; lastText = item.text }
            synchronized(lock) { current = null }
        }
        finish(item.id, type)
    }

    private fun requestFocus() {
        if (focus != null) return
        val req = AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN_TRANSIENT_MAY_DUCK)
            .setAudioAttributes(
                AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_ASSISTANT)
                    .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH).build(),
            ).build()
        audioManager.requestAudioFocus(req)
        focus = req
    }

    private fun abandonFocus() {
        focus?.let { audioManager.abandonAudioFocusRequest(it) }
        focus = null
    }
}
