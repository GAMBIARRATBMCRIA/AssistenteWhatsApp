package br.com.assistentezap.ui

import android.os.Handler
import android.os.Looper
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import br.com.assistentezap.voice.asr.Wav
import br.com.assistentezap.voice.bench.BenchPrompts
import br.com.assistentezap.voice.bench.CorpusRecorder
import br.com.assistentezap.voice.bench.TtsPlayer
import br.com.assistentezap.voice.bench.VoiceBench
import kotlinx.coroutines.launch
import java.io.File

/** Ferramenta de desenvolvimento da Fase 02 (benchmark de voz). Textos em pt-BR fixos de propósito (tela de debug). */
@Composable
fun BenchScreen(autoRun: String?, onBack: () -> Unit) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    val main = remember { Handler(Looper.getMainLooper()) }
    val lines = remember { mutableStateListOf<String>() }
    val bench = remember { VoiceBench(ctx) { s -> main.post { lines.add(s) } } }
    val recorder = remember { CorpusRecorder(bench.benchDir) }
    val player = remember { TtsPlayer() }
    var busy by remember { mutableStateOf(false) }
    var idx by remember { mutableIntStateOf(0) }
    var recording by remember { mutableStateOf(false) }
    var savedTick by remember { mutableIntStateOf(0) }

    fun run(block: suspend () -> Unit) {
        if (busy) return
        busy = true
        scope.launch { try { block() } catch (e: Throwable) { lines.add("ERRO: ${e.javaClass.simpleName}: ${e.message}") } finally { busy = false } }
    }

    LaunchedEffect(autoRun) {
        when (autoRun) {
            "asr" -> run { bench.runAsr() }
            "tts" -> run { bench.runTts() }
            "vad" -> run { bench.runVadAblation() }
            // EXPERIMENTO ASR temporário (ASR_MODEL_COMPARISON.md): `am start ... --es bench asrexp`
            "asrexp" -> run { br.com.assistentezap.voice.bench.AsrExperiment(ctx) { s -> main.post { lines.add(s) } }.run() }
        }
    }

    val (promptId, promptText) = BenchPrompts.all[idx]
    val recorded = remember(idx, savedTick) { File(bench.benchDir, "$promptId.wav").exists() }
    val count = remember(savedTick) { BenchPrompts.all.count { File(bench.benchDir, "${it.first}.wav").exists() } }

    Column(Modifier.fillMaxSize().padding(16.dp).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text("Benchmark de voz (Fase 02)", style = MaterialTheme.typography.headlineSmall)
        Button(onClick = onBack, modifier = Modifier.heightIn(min = 48.dp)) { Text("Voltar") }

        Text("Corpus: grave cada frase com voz natural ($count/${BenchPrompts.all.size} gravadas)")
        Text("${idx + 1}/${BenchPrompts.all.size} [$promptId]${if (recorded) " ✔" else ""}")
        Text("“$promptText”", style = MaterialTheme.typography.titleMedium)
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Button(
                enabled = !busy,
                onClick = {
                    if (recording) {
                        recorder.stop(); recording = false; savedTick++
                    } else {
                        recording = true
                        recorder.start(promptId, promptText) { }
                    }
                },
                modifier = Modifier.heightIn(min = 48.dp),
            ) { Text(if (recording) "Parar" else "Gravar") }
            Button(enabled = !recording && idx > 0, onClick = { idx-- }, modifier = Modifier.heightIn(min = 48.dp)) { Text("Anterior") }
            Button(enabled = !recording && idx < BenchPrompts.all.size - 1, onClick = { idx++ }, modifier = Modifier.heightIn(min = 48.dp)) { Text("Próxima") }
        }

        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Button(enabled = !busy && !recording, onClick = { run { bench.runAsr() } }, modifier = Modifier.heightIn(min = 48.dp)) { Text("Rodar ASR") }
            Button(enabled = !busy && !recording, onClick = { run { bench.runTts() }; savedTick++ }, modifier = Modifier.heightIn(min = 48.dp)) { Text("Rodar TTS") }
        }
        val ttsWavs = remember(savedTick, lines.size) { bench.benchDir.listFiles { f -> f.name.startsWith("tts_") && f.extension == "wav" }?.sortedBy { it.name } ?: emptyList() }
        ttsWavs.forEach { f ->
            Button(onClick = { val w = Wav.read(f); player.play(w.samples, w.sampleRate) }, modifier = Modifier.heightIn(min = 48.dp)) {
                Text("Ouvir ${f.nameWithoutExtension.removePrefix("tts_")}")
            }
        }
        if (busy) Text("Executando…")
        lines.forEach { Text(it, style = MaterialTheme.typography.bodySmall) }
    }
}
