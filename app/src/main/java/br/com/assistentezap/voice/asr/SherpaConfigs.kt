package br.com.assistentezap.voice.asr

import com.k2fsa.sherpa.onnx.FeatureConfig
import com.k2fsa.sherpa.onnx.OfflineModelConfig
import com.k2fsa.sherpa.onnx.OfflineNemoEncDecCtcModelConfig
import com.k2fsa.sherpa.onnx.OfflineRecognizerConfig
import com.k2fsa.sherpa.onnx.OfflineTransducerModelConfig
import com.k2fsa.sherpa.onnx.OfflineWhisperModelConfig
import com.k2fsa.sherpa.onnx.OnlineModelConfig
import com.k2fsa.sherpa.onnx.OnlineRecognizerConfig
import com.k2fsa.sherpa.onnx.OnlineTransducerModelConfig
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

    /**
     * EXPERIMENTO ASR (ASR_MODEL_COMPARISON.md): transducer NeMo (Parakeet TDT 0.6B v3 e fine-tune pt-BR), int8, greedy.
     * Arquivos: encoder.int8.onnx, decoder.int8.onnx, joiner.int8.onnx, tokens.txt. Não é usado pela produção por padrão.
     */
    fun nemoTransducer(dir: File, threads: Int = 4): OfflineRecognizerConfig = OfflineRecognizerConfig(
        featConfig = FeatureConfig(sampleRate = 16000, featureDim = 80),
        modelConfig = OfflineModelConfig(
            transducer = OfflineTransducerModelConfig(
                encoder = File(dir, "encoder.int8.onnx").path,
                decoder = File(dir, "decoder.int8.onnx").path,
                joiner = File(dir, "joiner.int8.onnx").path,
            ),
            tokens = File(dir, "tokens.txt").path,
            modelType = "nemo_transducer",
            numThreads = threads,
            provider = "cpu",
        ),
    )

    /** EXPERIMENTO ASR: Kroko PT (Zipformer2 streaming, comunidade). Arquivos: encoder/decoder/joiner.onnx, tokens.txt. */
    fun krokoStreaming(dir: File, threads: Int = 4): OnlineRecognizerConfig = OnlineRecognizerConfig(
        featConfig = FeatureConfig(sampleRate = 16000, featureDim = 80),
        modelConfig = OnlineModelConfig(
            transducer = OnlineTransducerModelConfig(
                encoder = File(dir, "encoder.onnx").path,
                decoder = File(dir, "decoder.onnx").path,
                joiner = File(dir, "joiner.onnx").path,
            ),
            tokens = File(dir, "tokens.txt").path,
            numThreads = threads,
            provider = "cpu",
        ),
        decodingMethod = "greedy_search",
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
