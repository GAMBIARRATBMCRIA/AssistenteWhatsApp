package br.com.assistentezap.service

import android.content.Context
import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioTrack
import android.os.VibrationEffect
import android.os.Vibrator
import kotlin.math.PI
import kotlin.math.sin

/**
 * Sinais curtos ao usuário. `startSignal` = "pode falar" ao iniciar a gravação: bipe + vibração juntos
 * (pedido do usuário 2026-12-11). O bipe sai como USAGE_ASSISTANT (mesmo volume da fala do assistente e
 * ignorado pelo `PlaybackMonitor`); por ser tocado com a gravação já travada, pode ficar audível no início do áudio.
 */
class Haptics(context: Context) {
    private val vibrator = context.getSystemService(Vibrator::class.java)
    private val tone: AudioTrack? by lazy { runCatching { buildTone() }.getOrNull() }

    fun pulse(ms: Long = 250) { runCatching { vibrator?.vibrate(VibrationEffect.createOneShot(ms, VibrationEffect.DEFAULT_AMPLITUDE)) } }

    fun startSignal() {
        pulse()
        runCatching { tone?.run { stop(); reloadStaticData(); play() } }
    }

    /** 880 Hz por 150 ms, com rampa de 10 ms nas pontas (sem estalo). */
    private fun buildTone(): AudioTrack {
        val rate = 22050
        val n = rate * 150 / 1000
        val ramp = rate * 10 / 1000
        val pcm = ShortArray(n) { i ->
            val env = minOf(1.0, minOf(i, n - 1 - i).toDouble() / ramp)
            (sin(2 * PI * 880 * i / rate) * env * 0.6 * Short.MAX_VALUE).toInt().toShort()
        }
        val track = AudioTrack.Builder()
            .setAudioAttributes(
                AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_ASSISTANT)
                    .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION).build(),
            )
            .setAudioFormat(
                AudioFormat.Builder().setEncoding(AudioFormat.ENCODING_PCM_16BIT).setSampleRate(rate)
                    .setChannelMask(AudioFormat.CHANNEL_OUT_MONO).build(),
            )
            .setTransferMode(AudioTrack.MODE_STATIC)
            .setBufferSizeInBytes(n * 2)
            .build()
        track.write(pcm, 0, n)
        return track
    }
}
