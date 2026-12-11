package br.com.assistentezap.voice.asr

import com.k2fsa.sherpa.onnx.FeatureConfig
import com.k2fsa.sherpa.onnx.OfflineModelConfig
import com.k2fsa.sherpa.onnx.OfflineNemoEncDecCtcModelConfig
import com.k2fsa.sherpa.onnx.OfflineRecognizerConfig
import com.k2fsa.sherpa.onnx.OfflineWhisperModelConfig
import java.io.File

/** Construtores de configuração do Sherpa-ONNX para os modelos candidatos (arquivos em disco, sem assets). */
object SherpaConfigs {

    fun nemoPt(dir: File, threads: Int = 4): OfflineRecognizerConfig = OfflineRecognizerConfig(
        featConfig = FeatureConfig(sampleRate = 16000, featureDim = 80),
        modelConfig = OfflineModelConfig(
            nemo = OfflineNemoEncDecCtcModelConfig(model = File(dir, "model.int8.onnx").path),
            tokens = File(dir, "tokens.txt").path,
            numThreads = threads,
            provider = "cpu",
        ),
    )

    /** [size]: tiny | base | small. Arquivos: `<size>-encoder.int8.onnx`, `<size>-decoder.int8.onnx`, `<size>-tokens.txt`. */
    fun whisper(dir: File, size: String, threads: Int = 4): OfflineRecognizerConfig = OfflineRecognizerConfig(
        featConfig = FeatureConfig(sampleRate = 16000, featureDim = 80),
        modelConfig = OfflineModelConfig(
            whisper = OfflineWhisperModelConfig(
                encoder = File(dir, "$size-encoder.int8.onnx").path,
                decoder = File(dir, "$size-decoder.int8.onnx").path,
                language = "pt",
                task = "transcribe",
            ),
            tokens = File(dir, "$size-tokens.txt").path,
            numThreads = threads,
            provider = "cpu",
        ),
    )
}
