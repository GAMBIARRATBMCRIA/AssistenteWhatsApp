package br.com.assistentezap.audio

import android.content.Context
import android.media.AudioAttributes
import android.media.AudioManager
import android.media.AudioPlaybackConfiguration
import android.os.Handler
import android.os.Looper
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withTimeoutOrNull

/**
 * Indica se há reprodução de mídia ativa no aparelho (sem saber de qual app — API pública anonimiza).
 * Usado como evidência auxiliar de início/fim de áudio do WhatsApp (EXPERIMENTAL; PHASE_04 item 6).
 * Ignora a fala do próprio assistente (USAGE_ASSISTANT).
 */
class PlaybackMonitor(context: Context) {
    private val am = context.getSystemService(AudioManager::class.java)
    private val _active = MutableStateFlow(false)
    val mediaActive: StateFlow<Boolean> = _active.asStateFlow()
    private val _notificationSound = MutableStateFlow(false)
    private var started = false

    private val callback = object : AudioManager.AudioPlaybackCallback() {
        override fun onPlaybackConfigChanged(configs: MutableList<AudioPlaybackConfiguration>) { update(configs) }
    }

    @Synchronized fun start() {
        if (started) return
        started = true
        am.registerAudioPlaybackCallback(callback, Handler(Looper.getMainLooper()))
        update(am.activePlaybackConfigurations)
    }

    private fun update(configs: List<AudioPlaybackConfiguration>) {
        _active.value = configs.any {
            val u = it.audioAttributes.usage
            u != AudioAttributes.USAGE_ASSISTANT && u != AudioAttributes.USAGE_ASSISTANCE_SONIFICATION &&
                u != AudioAttributes.USAGE_NOTIFICATION && u != AudioAttributes.USAGE_ASSISTANCE_NAVIGATION_GUIDANCE
        }
        _notificationSound.value = configs.any { it.audioAttributes.usage in NOTIFICATION_USAGES }
    }

    /**
     * Espera o toque de notificação do sistema começar (até [startMs]) e terminar (até [maxMs]).
     * Retorna false se nenhum toque começou (aparelho no silencioso/vibrar).
     */
    suspend fun awaitNotificationSound(startMs: Long = 1_000, maxMs: Long = 6_000): Boolean {
        if (withTimeoutOrNull(startMs) { _notificationSound.first { it } } == null) return false
        withTimeoutOrNull(maxMs) { _notificationSound.first { !it } }
        return true
    }

    private companion object {
        @Suppress("DEPRECATION")
        val NOTIFICATION_USAGES = setOf(
            AudioAttributes.USAGE_NOTIFICATION, AudioAttributes.USAGE_NOTIFICATION_EVENT,
            AudioAttributes.USAGE_NOTIFICATION_COMMUNICATION_INSTANT,
            AudioAttributes.USAGE_NOTIFICATION_COMMUNICATION_REQUEST,
            AudioAttributes.USAGE_NOTIFICATION_COMMUNICATION_DELAYED,
        )
    }
}
