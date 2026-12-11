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

/**
 * Indica se há reprodução de mídia ativa no aparelho (sem saber de qual app — API pública anonimiza).
 * Usado como evidência auxiliar de início/fim de áudio do WhatsApp (EXPERIMENTAL; PHASE_04 item 6).
 * Ignora a fala do próprio assistente (USAGE_ASSISTANT).
 */
class PlaybackMonitor(context: Context) {
    private val am = context.getSystemService(AudioManager::class.java)
    private val _active = MutableStateFlow(false)
    val mediaActive: StateFlow<Boolean> = _active.asStateFlow()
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
    }
}
