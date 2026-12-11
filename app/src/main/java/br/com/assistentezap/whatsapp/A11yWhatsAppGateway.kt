package br.com.assistentezap.whatsapp

import br.com.assistentezap.core.ChatHistory
import br.com.assistentezap.core.Evidence
import br.com.assistentezap.core.MessageKind
import br.com.assistentezap.core.OperationResult
import br.com.assistentezap.core.OperationStatus
import br.com.assistentezap.diagnostics.Logger
import br.com.assistentezap.notifications.MessageStore
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/**
 * Gateway real (Fases 04–05). Responder: 1) RemoteInput da notificação; 2) digitar na conversa (tela desbloqueada).
 * Áudio: abrir conversa + gravar (gesto) + enviar/descartar. Gravação tem limite de [maxRecordingMs]: ao estourar
 * é DESCARTADA (nunca enviada sem comando explícito) e [onRecordingAborted] avisa.
 */
class A11yWhatsAppGateway(
    private val opener: ChatOpener,
    private val audio: AudioOps,
    private val messages: MessageStore,
    private val reply: ReplySender,
    private val text: TextOps,
    private val recording: RecordingOps,
    private val scope: CoroutineScope,
    private val maxRecordingMs: Long = 5 * 60_000L,
    private val onRecordingAborted: (reason: String) -> Unit = {},
    /** PHASE_07 item 8; null = sem leitura do histórico. */
    private val chatReader: ChatReader? = null,
) : WhatsAppGateway {
    override val supportsAudio = true
    override val supportsRecording = true
    override val supportsHistory: Boolean get() = chatReader != null

    override suspend fun readChat(contactName: String, todayOnly: Boolean): ChatHistory {
        val reader = chatReader ?: return ChatHistory(WhatsAppGateway.unavailable())
        val opened = opener.open(messages.fromSender(contactName).lastOrNull()?.chatKey, contactName)
        if (opened.status != OperationStatus.SUCCESS) return ChatHistory(opened)
        return reader.read(todayOnly)
    }
    private var watchdog: Job? = null

    override suspend fun playVoice(contactName: String?, ordinal: Int?): OperationResult {
        val target = contactName ?: messages.pending().lastOrNull { it.kind == MessageKind.VOICE }?.senderName
        if (target != null) {
            val chatKey = messages.fromSender(target).lastOrNull()?.chatKey
            val opened = opener.open(chatKey, target)
            if (opened.status != OperationStatus.SUCCESS) return opened
        }
        return audio.play(ordinal)
    }

    override suspend fun stopVoice(): OperationResult = audio.stop()

    override suspend fun openChat(contactName: String): OperationResult =
        opener.open(messages.fromSender(contactName).lastOrNull()?.chatKey, contactName)

    override suspend fun reply(chatKey: String?, contactName: String, text: String): OperationResult {
        if (chatKey != null && reply.available(chatKey)) {
            val r = reply.reply(chatKey, text)
            Logger.d("Gateway", "reply por notificação → ${r.status} ${r.evidence} ${r.reason}")
            if (r.status == OperationStatus.SUCCESS || r.status == OperationStatus.UNCONFIRMED) return r
        }
        // Fallback: abrir a conversa e digitar (tela precisa estar desbloqueada; o opener devolve "locked").
        val opened = opener.open(chatKey, contactName)
        if (opened.status != OperationStatus.SUCCESS) return opened
        val r = this.text.send(text)
        Logger.d("Gateway", "reply por digitação → ${r.status} ${r.evidence} ${r.reason}")
        return r
    }

    override suspend fun startRecording(contactName: String): OperationResult {
        val chatKey = messages.fromSender(contactName).lastOrNull()?.chatKey
        val opened = opener.open(chatKey, contactName)
        if (opened.status != OperationStatus.SUCCESS) return opened
        val r = recording.start()
        Logger.d("Gateway", "gravação → ${r.status} ${r.evidence} ${r.reason}")
        if (r.status == OperationStatus.SUCCESS) {
            watchdog?.cancel()
            watchdog = scope.launch {
                delay(maxRecordingMs)
                if (recording.recording) {
                    val d = recording.finish(send = false)
                    Logger.w("Gateway", "gravação descartada por limite de tempo → ${d.status}")
                    onRecordingAborted("limit")
                }
            }
        }
        return r
    }

    override suspend fun finishRecording(send: Boolean): OperationResult {
        watchdog?.cancel()
        val r = recording.finish(send)
        Logger.d("Gateway", "finalizar gravação (enviar=$send) → ${r.status} ${r.evidence} ${r.reason}")
        return r
    }

    override suspend fun cancelRecording(): OperationResult = finishRecording(false)

    val isRecording: Boolean get() = recording.recording
}
