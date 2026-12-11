package br.com.assistentezap.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import br.com.assistentezap.di.AppGraph
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch

/** Conversa de demonstração (Fase 02): mensagens fictícias, sem WhatsApp. Textos de debug em pt-BR. */
@Composable
fun ConversationScreen(graph: AppGraph, autoStart: Boolean, sayText: String? = null, onBack: () -> Unit) {
    val scope = rememberCoroutineScope()
    val transcript by graph.dialog.transcript.collectAsStateWithLifecycle()
    val state by graph.dialog.state.collectAsStateWithLifecycle()
    var job by remember { mutableStateOf<Job?>(null) }
    var running by remember { mutableStateOf(false) }

    fun start() {
        if (job?.isActive == true) return
        running = true
        graph.warmUpVoice()
        job = scope.launch {
            try {
                graph.personalization.importSystemContacts()
                graph.dialog.runSession()
            } finally {
                running = false
            }
        }
    }
    LaunchedEffect(autoStart) { if (autoStart) start() }
    // Depuração: `--es say "frase"` injeta texto como se tivesse sido falado (isola diálogo+voz do microfone).
    LaunchedEffect(sayText) { sayText?.let { graph.personalization.importSystemContacts(); graph.dialog.handleText(it) } }

    Column(Modifier.fillMaxSize().padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text("Conversa de demonstração", style = MaterialTheme.typography.headlineSmall)
        Text("Mensagens fictícias: 2 de Maria (uma é áudio) e 1 de João. Estado: ${state::class.simpleName}")
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Button(onClick = { start() }, enabled = !running, modifier = Modifier.heightIn(min = 48.dp)) { Text("Falar") }
            Button(onClick = { graph.dialog.endSession(); job?.cancel(); graph.speech.stop(); running = false }, enabled = running, modifier = Modifier.heightIn(min = 48.dp)) { Text("Parar") }
            Button(onClick = { graph.demoMessages.reset() }, modifier = Modifier.heightIn(min = 48.dp)) { Text("Reiniciar mensagens") }
            Button(onClick = onBack, modifier = Modifier.heightIn(min = 48.dp)) { Text("Voltar") }
        }
        LazyColumn(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            items(transcript) { Text((if (it.fromUser) "Você: " else "Assistente: ") + it.text) }
        }
    }
}
