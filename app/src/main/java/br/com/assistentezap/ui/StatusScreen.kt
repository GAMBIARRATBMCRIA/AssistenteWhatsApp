package br.com.assistentezap.ui

import android.app.Activity
import android.content.Intent
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.Button
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.core.app.ActivityCompat
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import br.com.assistentezap.R
import br.com.assistentezap.di.AppGraph
import br.com.assistentezap.service.AssistantService
import kotlinx.coroutines.launch

@Composable
fun StatusScreen(graph: AppGraph, onShowLogs: () -> Unit, onShowBench: () -> Unit, onShowChat: () -> Unit) {
    val context = LocalContext.current
    val checker = graph.statusChecker
    var status by remember { mutableStateOf(checker.snapshot()) }
    // Item aberto nas Configurações: ao voltar (depois de ter saído da tela), fala o estado dele e o próximo pendente.
    var awaiting by remember { mutableStateOf<StatusKey?>(null) }
    var leftScreen by remember { mutableStateOf(false) }
    fun await(key: StatusKey) { awaiting = key; leftScreen = false }

    val labels = StatusKey.entries.associateWith { stringResource(it.labelRes) }
    val okText = stringResource(R.string.status_ok)
    val pendingText = stringResource(R.string.status_pending)
    val allOk = stringResource(R.string.diag_all_ok)
    val nextPrefix = stringResource(R.string.diag_next_prefix)
    val chooseAssistant = stringResource(R.string.assistant_choose)
    val sideKeyHint = stringResource(if (checker.isSamsung) R.string.assistant_side_key_samsung else R.string.assistant_side_key_generic)
    val blocked = stringResource(R.string.permission_blocked)

    fun speakResult(key: StatusKey, snap: Map<StatusKey, Boolean>) {
        val ok = snap[key] == true
        val next = StatusKey.entries.firstOrNull { it != StatusKey.WHATSAPP && snap[it] != true }
        val parts = mutableListOf("${labels.getValue(key)}: ${if (ok) okText else pendingText}.")
        if (key == StatusKey.ASSISTANT && ok) parts += sideKeyHint
        parts += if (next == null) allOk else "$nextPrefix ${labels.getValue(next)}."
        graph.diagnosticSpeaker.speak(parts.joinToString(" "))
    }

    LifecycleResumeEffect(Unit) {
        val snap = checker.snapshot()
        status = snap
        awaiting?.takeIf { leftScreen }?.let { speakResult(it, snap); awaiting = null }
        onPauseOrDispose { leftScreen = true }
    }
    val permissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions(),
    ) { result ->
        val snap = checker.snapshot()
        status = snap
        val perm = result.keys.firstOrNull() ?: return@rememberLauncherForActivityResult
        val key = StatusKey.entries.first { it.runtimePermission == perm }
        val activity = context as? Activity
        if (snap[key] != true && activity != null && !ActivityCompat.shouldShowRequestPermissionRationale(activity, perm)) {
            // Negada de vez: o diálogo não aparece mais → abrir Info do app.
            graph.diagnosticSpeaker.speak("$blocked ${labels.getValue(key)}.")
            await(key)
            context.startActivity(checker.appDetailsIntent().addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        } else {
            speakResult(key, snap)
        }
    }

    val listener by graph.serviceStatus.listenerConnected.collectAsStateWithLifecycle()
    val a11y by graph.serviceStatus.a11yConnected.collectAsStateWithLifecycle()
    val foreground by graph.serviceStatus.foregroundRunning.collectAsStateWithLifecycle()

    fun configure(key: StatusKey) {
        val perm = key.runtimePermission
        if (perm != null) {
            permissionLauncher.launch(arrayOf(perm))
            return
        }
        if (key == StatusKey.ASSISTANT) graph.diagnosticSpeaker.speak(chooseAssistant)
        val opened = checker.settingsIntents(key).any {
            runCatching { context.startActivity(it.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }.isSuccess
        }
        if (opened) await(key)
    }

    LazyColumn(
        modifier = Modifier.padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        item { Text(stringResource(R.string.status_title), style = androidx.compose.material3.MaterialTheme.typography.headlineSmall) }
        items(StatusKey.entries.toList()) { key ->
            val ok = status[key] == true
            val label = stringResource(key.labelRes)
            val state = stringResource(if (ok) R.string.status_ok else R.string.status_pending)
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Row(
                Modifier.fillMaxWidth().semantics(mergeDescendants = true) { contentDescription = "$label: $state" },
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Column(Modifier.weight(1f)) {
                    Text(label)
                    Text(state)
                }
                if (!ok && key != StatusKey.WHATSAPP && key != StatusKey.ASSISTANT) {
                    Button(
                        onClick = { configure(key) },
                        modifier = Modifier.heightIn(min = 48.dp),
                    ) { Text(stringResource(R.string.action_configure)) }
                }
            }
            if (key == StatusKey.ASSISTANT) {
                // Sempre visível: a tecla lateral é configurada à parte e o sistema não informa o estado dela.
                Button(
                    onClick = { configure(key) },
                    modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp),
                ) { Text(stringResource(R.string.action_configure_assistant)) }
                Text("$chooseAssistant $sideKeyHint")
            }
            }
        }
        item {
            RuntimeLine(stringResource(R.string.runtime_listener), listener)
            RuntimeLine(stringResource(R.string.runtime_a11y), a11y)
            RuntimeLine(stringResource(R.string.runtime_service), foreground)
        }
        item {
            val speakMissing = stringResource(R.string.diag_missing_prefix)
            Button(
                onClick = {
                    val snap = checker.snapshot()
                    status = snap
                    val missing = snap.filterValues { !it }.keys.map { labels.getValue(it) }
                    graph.diagnosticSpeaker.speak(
                        if (missing.isEmpty()) allOk else "$speakMissing ${missing.joinToString(", ")}.",
                    )
                },
                modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp),
            ) { Text(stringResource(R.string.action_speak)) }
        }
        item {
            Button(
                onClick = {
                    if (foreground) AssistantService.stop(context) else AssistantService.start(context)
                },
                modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp),
            ) {
                Text(stringResource(if (foreground) R.string.action_stop_service else R.string.action_start_service))
            }
        }
        item {
            Button(
                onClick = onShowLogs,
                modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp),
            ) { Text(stringResource(R.string.action_logs)) }
        }
        item {
            Button(
                onClick = onShowBench,
                modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp),
            ) { Text("Benchmark de voz (desenvolvimento)") }
        }
        item {
            val demo by graph.settings.demoMode.collectAsStateWithLifecycle(initialValue = true)
            Button(
                onClick = { graph.appScope.launch { graph.settings.setDemoMode(!demo) } },
                modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp),
            ) { Text(if (demo) "Modo demonstração: LIGADO (usar notificações reais)" else "Modo demonstração: DESLIGADO (usar dados fictícios)") }
        }
        item {
            val proactive by graph.settings.proactiveAnnounce.collectAsStateWithLifecycle(initialValue = false)
            Button(
                onClick = { graph.appScope.launch { graph.settings.setProactiveAnnounce(!proactive) } },
                modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp),
            ) { Text(if (proactive) "Anunciar mensagens ao chegar: LIGADO (desligar)" else "Anunciar mensagens ao chegar: DESLIGADO (ligar)") }
        }
        item {
            Button(
                onClick = onShowChat,
                modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp),
            ) { Text("Conversar (depuração)") }
        }
    }
}

@Composable
private fun RuntimeLine(label: String, connected: Boolean) {
    val state = stringResource(if (connected) R.string.service_connected else R.string.service_disconnected)
    Text(
        "$label: $state",
        modifier = Modifier.semantics(mergeDescendants = true) { contentDescription = "$label: $state" },
    )
}
