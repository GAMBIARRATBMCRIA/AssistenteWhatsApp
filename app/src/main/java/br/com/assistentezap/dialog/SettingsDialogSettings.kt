package br.com.assistentezap.dialog

import br.com.assistentezap.data.Settings
import kotlinx.coroutines.flow.first

class SettingsDialogSettings(private val settings: Settings) : DialogSettings {
    override suspend fun confirmBeforeSend(): Boolean = settings.confirmBeforeSend.first()

    override suspend fun adjustRate(delta: Float): Float {
        val v = (settings.ttsRate.first() + delta).coerceIn(0.6f, 1.6f)
        settings.setTtsRate(v); return v
    }

    override suspend fun adjustVolume(delta: Float): Float {
        val v = (settings.ttsVolume.first() + delta).coerceIn(0.3f, 1.0f)
        settings.setTtsVolume(v); return v
    }
}
