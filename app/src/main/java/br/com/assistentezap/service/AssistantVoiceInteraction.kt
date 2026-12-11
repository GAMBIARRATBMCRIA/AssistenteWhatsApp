package br.com.assistentezap.service

import android.app.assist.AssistContent
import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.service.voice.VoiceInteractionService
import android.service.voice.VoiceInteractionSession
import android.service.voice.VoiceInteractionSessionService
import br.com.assistentezap.diagnostics.Logger
import br.com.assistentezap.ui.MainActivity

/**
 * Ativação (TD-08): quando o app é o "assistente digital padrão", o gesto do sistema (segurar power/home)
 * abre uma sessão; esta abre a tela de conversa já escutando. Funcionamento com tela bloqueada: A VALIDAR (KL-19).
 */
class AssistantVoiceInteractionService : VoiceInteractionService() {
    override fun onReady() {
        super.onReady()
        Logger.i("Assist", "VoiceInteractionService pronto")
    }
}

class AssistantSessionService : VoiceInteractionSessionService() {
    override fun onNewSession(args: Bundle?): VoiceInteractionSession = AssistantSession(this)
}

class AssistantSession(context: Context) : VoiceInteractionSession(context) {
    override fun onShow(args: Bundle?, showFlags: Int) {
        super.onShow(args, showFlags)
        Logger.i("Assist", "sessão de assistente aberta (flags=$showFlags)")
        startAssistantActivity(
            Intent(context, MainActivity::class.java)
                .putExtra("chat", true)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP),
        )
        hide()
    }

    @Deprecated("Deprecated in Java")
    override fun onHandleAssist(data: Bundle?, structure: android.app.assist.AssistStructure?, content: AssistContent?) = Unit
}
