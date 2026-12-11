package br.com.assistentezap.voice.bench

import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioTrack

/** Toca áudio PCM float gerado pelo TTS (para avaliação auditiva no benchmark). */
class TtsPlayer {
    private var track: AudioTrack? = null

    fun play(samples: FloatArray, sampleRate: Int) {
        stop()
        val t = AudioTrack.Builder()
            .setAudioAttributes(
                AudioAttributes.Builder()
                    .setUsage(AudioAttributes.USAGE_ASSISTANT)
                    .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH).build(),
            )
            .setAudioFormat(
                AudioFormat.Builder().setEncoding(AudioFormat.ENCODING_PCM_FLOAT)
                    .setSampleRate(sampleRate).setChannelMask(AudioFormat.CHANNEL_OUT_MONO).build(),
            )
            .setBufferSizeInBytes(samples.size * 4)
            .setTransferMode(AudioTrack.MODE_STATIC)
            .build()
        t.write(samples, 0, samples.size, AudioTrack.WRITE_BLOCKING)
        t.play()
        track = t
    }

    fun stop() {
        track?.runCatching { stop(); release() }
        track = null
    }
}
