package br.com.assistentezap.ui

import android.content.Intent
import android.os.Bundle
import kotlinx.coroutines.launch
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import br.com.assistentezap.di.graph

class MainActivity : ComponentActivity() {
    private var chatRequested by mutableStateOf(false)
    private var chatTick by mutableIntStateOf(0)

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        if (intent.getBooleanExtra("chat", false)) { chatRequested = true; chatTick++ }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val graph = applicationContext.graph
        // Depuração silenciosa (sem fala): `--ez checkstore true` resume o cache real de mensagens SEM conteúdo.
        if (intent.getBooleanExtra("checkstore", false)) graph.appScope.launch {
            val p = graph.messageStore.pending()
            br.com.assistentezap.diagnostics.Logger.i(
                "Check",
                "demo=${graph.demoMode} pendentes=${p.size} tipos=${p.groupingBy { it.kind }.eachCount()} " +
                    "conversas=${p.map { it.chatKey }.toSet().size} comTextoDecifrado=${p.count { !it.text.isNullOrBlank() }} " +
                    "respostaDisponivel=${p.count { it.replyAvailable }}",
            )
        }
        setContent {
            MaterialTheme {
                var showLogs by rememberSaveable { mutableStateOf(false) }
                var showBench by rememberSaveable { mutableStateOf(intent.hasExtra("bench")) }
                var showChat by rememberSaveable { mutableStateOf(intent.hasExtra("chat") || intent.hasExtra("say")) }
                if (chatRequested) { showChat = true; chatRequested = false }
                if (showChat) {
                    androidx.compose.runtime.key(chatTick) {
                        ConversationScreen(graph, autoStart = intent.getBooleanExtra("chat", false), sayText = intent.getStringExtra("say"), onBack = { showChat = false })
                    }
                } else if (showBench) {
                    BenchScreen(intent.getStringExtra("bench"), onBack = { showBench = false })
                } else if (showLogs) {
                    DiagnosticsScreen(graph.logRing, onBack = { showLogs = false })
                } else {
                    StatusScreen(graph, onShowLogs = { showLogs = true }, onShowBench = { showBench = true }, onShowChat = { showChat = true })
                }
            }
        }
    }
}
