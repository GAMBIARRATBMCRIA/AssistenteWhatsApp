package br.com.assistentezap.voice.asr

import br.com.assistentezap.core.RecognitionMode
import br.com.assistentezap.core.Utterance
import kotlinx.coroutines.flow.Flow

enum class RecognizerFailure { NO_SPEECH, FILTERED, NO_MODEL, ERROR }

sealed interface RecognizerEvent {
    data object Listening : RecognizerEvent
    data object SpeechStarted : RecognizerEvent
    data class Final(val utterance: Utterance) : RecognizerEvent
    data class Failed(val reason: RecognizerFailure) : RecognizerEvent
}

/** Uma chamada a [listen] captura UMA fala e termina (ARCHITECTURE §6). Cancelar o Flow para o microfone. */
interface SpeechRecognizer {
    fun listen(mode: RecognitionMode): Flow<RecognizerEvent>
}
