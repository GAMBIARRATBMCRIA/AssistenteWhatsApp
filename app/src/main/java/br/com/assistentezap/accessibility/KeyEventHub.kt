package br.com.assistentezap.accessibility

/**
 * Atalhos por teclas de volume (PHASE_04 item 7). Lógica pura (testável):
 * - volume ↑ + ↓ segurados juntos por [comboMs] → [onActivate] (abre a conversa por voz);
 * - volume ↓ enquanto [volumeDownIsStop] for verdadeiro (áudio tocando) → [onStop].
 * Fora desses casos não consome a tecla (o volume continua funcionando normalmente).
 */
class KeyEventHub(
    private val volumeDownIsStop: () -> Boolean,
    private val onStop: () -> Unit,
    private val onActivate: () -> Unit,
    private val comboMs: Long = 800,
    /** Durante uma gravação: volume ↓ = enviar, volume ↑ = cancelar (o microfone pode não ouvir comandos de voz; KL-08). */
    private val isRecording: () -> Boolean = { false },
    private val onRecordSend: () -> Unit = {},
    private val onRecordCancel: () -> Unit = {},
) {
    private var recKeyArmed = 0 // 1 = ↓ pressionada, 2 = ↑ pressionada

    private var upSince = -1L
    private var downSince = -1L
    private var comboFired = false
    private var stopArmed = false

    /** @return true se a tecla foi consumida. */
    fun onKey(isVolumeUp: Boolean, isVolumeDown: Boolean, isPress: Boolean, timeMs: Long): Boolean {
        if (!isVolumeUp && !isVolumeDown) return false
        if (isRecording() || recKeyArmed != 0) {
            if (isPress) { if (recKeyArmed == 0) recKeyArmed = if (isVolumeDown) 1 else 2; return true }
            val armed = recKeyArmed
            recKeyArmed = 0
            when { armed == 1 && isVolumeDown -> onRecordSend(); armed == 2 && isVolumeUp -> onRecordCancel() }
            return true
        }
        if (isPress) {
            if (isVolumeUp && upSince < 0) upSince = timeMs
            if (isVolumeDown && downSince < 0) downSince = timeMs
            if (upSince >= 0 && downSince >= 0) {
                if (!comboFired && timeMs - maxOf(upSince, downSince) >= comboMs) { comboFired = true; onActivate() }
                return true
            }
            if (isVolumeDown && volumeDownIsStop()) { stopArmed = true; return true }
            return false
        } else {
            val wasCombo = upSince >= 0 && downSince >= 0
            if (isVolumeUp) upSince = -1
            if (isVolumeDown) downSince = -1
            if (upSince < 0 && downSince < 0) comboFired = false
            if (isVolumeDown && stopArmed) { stopArmed = false; onStop(); return true }
            return wasCombo
        }
    }
}
