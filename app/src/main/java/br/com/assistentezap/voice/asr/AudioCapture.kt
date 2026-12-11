package br.com.assistentezap.voice.asr

import android.annotation.SuppressLint
import android.media.AudioFormat
import android.media.AudioRecord
import android.media.MediaRecorder
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.isActive

/** Captura PCM 16 kHz mono (fonte VOICE_RECOGNITION) em quadros de 512 amostras (~32 ms). Requer RECORD_AUDIO. */
class AudioCapture {
    @SuppressLint("MissingPermission")
    fun frames(frameSize: Int = 512): Flow<FloatArray> = flow {
        val minBuf = AudioRecord.getMinBufferSize(RATE, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT)
        val rec = AudioRecord(
            MediaRecorder.AudioSource.VOICE_RECOGNITION, RATE,
            AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT, maxOf(minBuf, RATE),
        )
        check(rec.state == AudioRecord.STATE_INITIALIZED) { "AudioRecord não inicializou" }
        val buf = ShortArray(frameSize)
        try {
            rec.startRecording()
            while (currentCoroutineContext().isActive) {
                var read = 0
                while (read < frameSize) {
                    val n = rec.read(buf, read, frameSize - read)
                    if (n <= 0) error("falha de leitura do microfone ($n)")
                    read += n
                }
                emit(FloatArray(frameSize) { buf[it] / 32768f })
            }
        } finally {
            runCatching { rec.stop() }
            rec.release()
        }
    }.flowOn(Dispatchers.IO)

    companion object { const val RATE = 16000 }
}
