package br.com.assistentezap.service

import android.content.Intent
import android.speech.RecognitionService
import android.speech.SpeechRecognizer
import br.com.assistentezap.diagnostics.Logger

/**
 * Exigido pelo Android para qualificar um VoiceInteractionService como "assistente digital padrão" (KL-19).
 * Não é oferecido como reconhecedor do sistema para outros apps: responde erro. O ASR do app é interno (TD-04).
 */
class AssistantRecognitionService : RecognitionService() {
    override fun onStartListening(recognizerIntent: Intent?, listener: Callback?) {
        Logger.d("Assist", "RecognitionService chamado por outro app; não suportado")
        listener?.error(SpeechRecognizer.ERROR_CLIENT)
    }

    override fun onCancel(listener: Callback?) = Unit
    override fun onStopListening(listener: Callback?) = Unit
}
