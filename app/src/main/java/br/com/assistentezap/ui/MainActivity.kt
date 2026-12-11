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
        handleDebugExtras(intent)
        if (intent.getBooleanExtra("chat", false)) { chatRequested = true; chatTick++ }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val graph = applicationContext.graph
        handleDebugExtras(intent)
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

    /** Extras de depuração silenciosa (adb): `openchat`, `checkstore`. */
    private fun handleDebugExtras(i: Intent) {
        val g = applicationContext.graph
        // Depuração silenciosa: `--es openchat "Nome"` abre a conversa pela automação e registra o resultado.
        i.getStringExtra("openchat")?.let { name ->
            g.appScope.launch {
                val r = g.chatOpener.open(null, name)
                br.com.assistentezap.diagnostics.Logger.i("Check", "openchat → ${r.status} ${r.evidence} ${r.reason}")
            }
        }
        // Experimento (adb): `--es rectest "Nome"` abre a conversa, faz o gesto de gravar travado e NÃO envia.
        i.getStringExtra("rectest")?.let { name ->
            g.appScope.launch {
                val L = br.com.assistentezap.diagnostics.Logger
                val o = g.chatOpener.open(null, name); L.i("Check", "rectest abrir → ${o.status} ${o.reason}")
                val root = g.a11y.snapshot() ?: return@launch
                val mic = br.com.assistentezap.accessibility.NodeFinder.firstById(root, br.com.assistentezap.whatsapp.WhatsAppSelectors.VOICE_NOTE_BUTTON)
                    ?: return@launch L.i("Check", "rectest sem botão de voz")
                if (i.getBooleanExtra("cancelhold", false)) {
                    val watcher = launch {
                        repeat(14) { k ->
                            kotlinx.coroutines.delay(300)
                            val r = g.a11y.snapshot() ?: return@repeat
                            val foot = r.walk().filter { it.bounds.top >= 2000 && (it.clickable || !it.desc.isNullOrBlank() || it.shortId?.contains("record") == true || it.shortId?.contains("lock") == true) }
                                .map { (it.shortId ?: "?") + (it.desc?.let { d -> ":" + d.take(18) } ?: "") }.toList()
                            L.i("Check", "hold t=${(k + 1) * 300}ms rodapé=$foot")
                        }
                    }
                    val ok2 = g.a11y.holdAndSwipe(mic, 3500, 0, 500, dx = -400)
                    L.i("Check", "cancelhold gesto=$ok2")
                    watcher.join(); return@launch
                }
                val dy = -(i.getIntExtra("dy", 3 * mic.bounds.height))
                val ok = g.a11y.holdAndSwipe(mic, i.getIntExtra("hold", 500).toLong(), dy, 600)
                L.i("Check", "rectest gesto=$ok dy=$dy")
                // Observa a UI por ~12 s: quantas bolhas de voz e quais controles de rodapé aparecem (sem conteúdo).
                repeat(30) { k ->
                    kotlinx.coroutines.delay(400)
                    val r = g.a11y.snapshot() ?: return@repeat
                    val voices = r.walk().count { it.shortId == "conversation_row_voice_note" }
                    val foot = r.walk().filter { it.bounds.top >= 2100 && (it.clickable || !it.desc.isNullOrBlank()) }
                        .map { (it.shortId ?: "?") + (it.desc?.let { d -> ":" + d.take(24) } ?: "") }.toList()
                    L.i("Check", "rectest t=${(k + 1) * 400}ms bolhasVoz=$voices rodapé=$foot")
                    if (k == 3 || k == 9) r.walk().filter { it.bounds.top >= 1900 && it.shortId?.startsWith("conversation_row") != true && it.shortId !in setOf("main_layout", "picture", "control_btn", "audio_seekbar", "description", "date", "status") }.forEach {
                        L.i("Check", "  nó ${it.shortId} ${it.className?.substringAfterLast('.')} ${if (it.clickable) "C" else "-"}${if (it.longClickable) "L" else "-"} desc='${it.desc?.take(40).orEmpty()}' ${it.bounds.left},${it.bounds.top},${it.bounds.right},${it.bounds.bottom}")
                    }
                }
            }
        }
        // Teste ponta a ponta da Fase 05 na conversa PRÓPRIA (adb): `--es e2e5 "Você"` envia 1 texto e 1 áudio de teste
        // para si mesmo e mede se o microfone do app recebe áudio enquanto o WhatsApp grava (KL-08).
        i.getStringExtra("e2e5")?.let { name ->
            g.appScope.launch {
                val L = br.com.assistentezap.diagnostics.Logger
                suspend fun amp(ms: Long): String {
                    var peak = 0f; var sum = 0.0; var n = 0L
                    kotlinx.coroutines.withTimeoutOrNull(ms) {
                        br.com.assistentezap.voice.asr.AudioCapture().frames().collect { f -> for (v in f) { peak = maxOf(peak, kotlin.math.abs(v)); sum += v * v; n++ } }
                    }
                    return "pico=${"%.4f".format(peak)} rms=${"%.5f".format(if (n > 0) kotlin.math.sqrt(sum / n) else 0.0)} amostras=$n"
                }
                val t = g.realGateway.reply(null, name, "teste_fase5_texto")
                L.i("Check", "e2e5 texto → ${t.status} ${t.evidence} ${t.reason}")
                L.i("Check", "e2e5 mic ANTES da gravação: ${amp(1500)}")
                val s = g.realGateway.startRecording(name)
                L.i("Check", "e2e5 gravar → ${s.status} ${s.evidence} ${s.reason}")
                if (s.status == br.com.assistentezap.core.OperationStatus.SUCCESS) {
                    L.i("Check", "e2e5 mic DURANTE gravação do WhatsApp: ${amp(2500)}")
                    val f = g.realGateway.finishRecording(send = i.getBooleanExtra("send", true))
                    L.i("Check", "e2e5 finalizar → ${f.status} ${f.evidence} ${f.reason}")
                }
            }
        }
        // Estrutura do rodapé (sem conteúdo): `--ez footer true` lista id/classe/clicável/descrição curta.
        if (i.getBooleanExtra("footer", false)) g.appScope.launch {
            val r = g.a11y.snapshot() ?: return@launch br.com.assistentezap.diagnostics.Logger.i("Check", "footer: sem janela do WhatsApp")
            r.walk().filter { it.bounds.top >= 1900 && it.shortId?.startsWith("conversation_row") != true }.forEach {
                br.com.assistentezap.diagnostics.Logger.i(
                    "Check",
                    "footer ${it.shortId} ${it.className?.substringAfterLast('.')} ${if (it.clickable) "C" else "-"}${if (it.longClickable) "L" else "-"} " +
                        "desc='${it.desc?.take(40).orEmpty()}' txt[${it.text?.length ?: 0}] ${it.bounds.left},${it.bounds.top},${it.bounds.right},${it.bounds.bottom}",
                )
            }
        }
        // Autoteste de áudio (adb): `--es audiotest "Nome"` abre a conversa, toca o último áudio, espera, para e registra.
        i.getStringExtra("audiotest")?.let { name ->
            g.appScope.launch {
                val L = br.com.assistentezap.diagnostics.Logger
                val o = g.chatOpener.open(null, name)
                L.i("Check", "audiotest abrir → ${o.status} ${o.reason}")
                if (o.status != br.com.assistentezap.core.OperationStatus.SUCCESS) return@launch
                val p = g.audioOps.play(null)
                L.i("Check", "audiotest tocar → ${p.status} ${p.evidence} ${p.reason}")
                if (i.getBooleanExtra("nostop", false)) return@launch
                kotlinx.coroutines.delay(900)
                val root = g.a11y.snapshot()
                val labels = root?.walk()?.filter { it.shortId == "control_btn" }?.map { it.desc }?.toList()
                L.i("Check", "audiotest rótulos durante reprodução: $labels; mídia ativa=${g.playbackMonitor.mediaActive.value}")
                val st = g.audioOps.stop()
                L.i("Check", "audiotest parar → ${st.status} ${st.evidence} ${st.reason}")
            }
        }
        // Depuração silenciosa (sem fala): `--ez checkstore true` resume o cache real de mensagens SEM conteúdo.
        if (i.getBooleanExtra("checkstore", false)) g.appScope.launch {
            val p = g.messageStore.pending()
            br.com.assistentezap.diagnostics.Logger.i(
                "Check",
                "demo=${g.demoMode} pendentes=${p.size} tipos=${p.groupingBy { it.kind }.eachCount()} " +
                    "conversas=${p.map { it.chatKey }.toSet().size} comTextoDecifrado=${p.count { !it.text.isNullOrBlank() }} " +
                    "respostaDisponivel=${p.count { it.replyAvailable }}",
            )
        }
    }
}
