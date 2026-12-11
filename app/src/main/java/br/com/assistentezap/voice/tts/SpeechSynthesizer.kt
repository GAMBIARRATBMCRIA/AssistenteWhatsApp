package br.com.assistentezap.voice.tts

import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow

enum class SpeechPriority { NORMAL, URGENT }

enum class SpeechEventType { STARTED, DONE, INTERRUPTED, ERROR }

data class SpeechEvent(val id: Long, val type: SpeechEventType)

/** Contrato de fala usado pelo `dialog` (ARCHITECTURE §6). */
interface SpeechSynthesizer {
    val events: SharedFlow<SpeechEvent>
    val isSpeaking: StateFlow<Boolean>

    /** Enfileira (NORMAL) ou interrompe tudo e fala já (URGENT). Retorna o id da fala. */
    fun speak(text: String, priority: SpeechPriority = SpeechPriority.NORMAL): Long

    /** Fala e suspende até terminar/ser interrompida; retorna o desfecho. */
    suspend fun speakAndWait(text: String, priority: SpeechPriority = SpeechPriority.NORMAL): SpeechEventType

    /** Interrompe a fala atual e descarta a fila. */
    fun stop()

    /** Repete a última fala concluída ou em andamento; null se não houver. */
    fun repeatLast(): Long?
}

/** Motor concreto de síntese+reprodução. `speak` suspende até o fim; cancelar a coroutine interrompe o som. */
interface SpeechBackend {
    val name: String
    fun isAvailable(): Boolean
    suspend fun speak(text: String, rate: Float, volume: Float)
    /** Carrega o modelo antes do primeiro uso (reduz a latência da 1ª fala). Padrão: nada. */
    suspend fun preload() = Unit

    /** Libera modelos/memória (recarrega sob demanda). */
    fun release()
}
