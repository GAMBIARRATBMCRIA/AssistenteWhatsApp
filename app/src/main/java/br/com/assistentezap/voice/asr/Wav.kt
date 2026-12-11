package br.com.assistentezap.voice.asr

import java.io.File
import java.io.RandomAccessFile
import java.nio.ByteBuffer
import java.nio.ByteOrder

class WavData(val samples: FloatArray, val sampleRate: Int) {
    val durationSec: Float get() = samples.size.toFloat() / sampleRate
}

/** Leitura/escrita mínima de WAV PCM 16-bit. */
object Wav {
    fun read(file: File): WavData {
        val bytes = file.readBytes()
        val bb = ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN)
        require(bytes.size > 44 && String(bytes, 0, 4) == "RIFF") { "WAV inválido: ${file.name}" }
        var pos = 12
        var rate = 16000
        var channels = 1
        var bits = 16
        var dataStart = -1
        var dataLen = 0
        while (pos + 8 <= bytes.size) {
            val id = String(bytes, pos, 4)
            val len = bb.getInt(pos + 4)
            if (id == "fmt ") {
                channels = bb.getShort(pos + 10).toInt()
                rate = bb.getInt(pos + 12)
                bits = bb.getShort(pos + 22).toInt()
            } else if (id == "data") {
                dataStart = pos + 8
                dataLen = minOf(len, bytes.size - dataStart)
                break
            }
            pos += 8 + len + (len and 1)
        }
        require(dataStart >= 0 && bits == 16) { "somente PCM 16-bit: ${file.name}" }
        val frames = dataLen / 2 / channels
        val out = FloatArray(frames)
        for (i in 0 until frames) {
            out[i] = bb.getShort(dataStart + i * 2 * channels) / 32768f // primeiro canal
        }
        return WavData(out, rate)
    }

    /** Reamostragem linear simples (suficiente para benchmark). */
    fun resample(data: WavData, targetRate: Int): FloatArray {
        if (data.sampleRate == targetRate) return data.samples
        val ratio = data.sampleRate.toDouble() / targetRate
        val n = (data.samples.size / ratio).toInt()
        return FloatArray(n) { i ->
            val src = i * ratio
            val i0 = src.toInt().coerceAtMost(data.samples.size - 1)
            val i1 = (i0 + 1).coerceAtMost(data.samples.size - 1)
            val f = (src - i0).toFloat()
            data.samples[i0] * (1 - f) + data.samples[i1] * f
        }
    }

    fun write(file: File, samples: FloatArray, sampleRate: Int) {
        RandomAccessFile(file, "rw").use { raf ->
            raf.setLength(0)
            val dataLen = samples.size * 2
            val bb = ByteBuffer.allocate(44 + dataLen).order(ByteOrder.LITTLE_ENDIAN)
            bb.put("RIFF".toByteArray()).putInt(36 + dataLen).put("WAVE".toByteArray())
            bb.put("fmt ".toByteArray()).putInt(16).putShort(1).putShort(1)
                .putInt(sampleRate).putInt(sampleRate * 2).putShort(2).putShort(16)
            bb.put("data".toByteArray()).putInt(dataLen)
            for (s in samples) bb.putShort((s.coerceIn(-1f, 1f) * 32767f).toInt().toShort())
            raf.write(bb.array())
        }
    }
}
