package br.com.assistentezap.voice.bench

import android.annotation.SuppressLint
import android.media.AudioFormat
import android.media.AudioRecord
import android.media.MediaRecorder
import br.com.assistentezap.diagnostics.Logger
import br.com.assistentezap.voice.asr.Wav
import java.io.File
import kotlin.concurrent.thread

/** Grava frases do corpus (16 kHz mono) para o benchmark. Requer RECORD_AUDIO. */
class CorpusRecorder(private val benchDir: File) {
    @Volatile private var recording = false
    private var worker: Thread? = null

    val isRecording: Boolean get() = recording

    @SuppressLint("MissingPermission")
    fun start(id: String, promptText: String, onDone: (File) -> Unit) {
        if (recording) return
        benchDir.mkdirs()
        val rate = 16000
        val minBuf = AudioRecord.getMinBufferSize(rate, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT)
        val rec = AudioRecord(
            MediaRecorder.AudioSource.VOICE_RECOGNITION, rate,
            AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT, maxOf(minBuf, rate),
        )
        if (rec.state != AudioRecord.STATE_INITIALIZED) {
            Logger.e("Bench", "AudioRecord não inicializou")
            rec.release()
            return
        }
        recording = true
        worker = thread(name = "corpus-rec") {
            val chunks = ArrayList<ShortArray>()
            val buf = ShortArray(rate / 10)
            rec.startRecording()
            while (recording) {
                val n = rec.read(buf, 0, buf.size)
                if (n > 0) chunks += buf.copyOf(n)
            }
            rec.stop(); rec.release()
            val total = chunks.sumOf { it.size }
            val samples = FloatArray(total)
            var o = 0
            for (c in chunks) for (s in c) samples[o++] = s / 32768f
            val wav = File(benchDir, "$id.wav")
            Wav.write(wav, samples, rate)
            File(benchDir, "$id.txt").writeText(promptText)
            Logger.i("Bench", "gravado $id (${total / rate.toFloat()} s)")
            onDone(wav)
        }
    }

    fun stop() {
        recording = false
        worker?.join(2000)
    }
}
