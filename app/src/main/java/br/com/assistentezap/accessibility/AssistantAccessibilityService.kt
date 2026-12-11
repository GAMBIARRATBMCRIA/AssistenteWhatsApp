package br.com.assistentezap.accessibility

import android.accessibilityservice.AccessibilityService
import android.view.KeyEvent
import android.view.accessibility.AccessibilityEvent
import br.com.assistentezap.di.graph
import br.com.assistentezap.diagnostics.Logger
import kotlinx.coroutines.launch

/** Serviço fino (ARCHITECTURE §3): registra o [A11yBridge] e repassa teclas ao [KeyEventHub]. */
class AssistantAccessibilityService : AccessibilityService() {

    /** Só em app depurável: comandos de diagnóstico por `adb shell am broadcast -a br.com.assistentezap.DEBUG`. */
    private val debugReceiver = object : android.content.BroadcastReceiver() {
        override fun onReceive(c: android.content.Context, i: android.content.Intent) {
            val g = graph
            when (i.getStringExtra("cmd")) {
                "footer" -> g.a11y.snapshot()?.walk()?.filter { it.bounds.top >= 1900 && it.shortId?.startsWith("conversation_row") != true }?.forEach {
                    Logger.i("Debug", "footer ${it.shortId} ${it.className?.substringAfterLast('.')} ${if (it.clickable) "C" else "-"}${if (it.longClickable) "L" else "-"} " +
                        "desc='${it.desc?.take(40).orEmpty()}' txt[${it.text?.length ?: 0}] ${it.bounds.left},${it.bounds.top},${it.bounds.right},${it.bounds.bottom}")
                } ?: Logger.i("Debug", "sem janela do WhatsApp")
                "settext" -> {
                    val e = g.a11y.snapshot()?.walk()?.firstOrNull { it.shortId == "entry" }
                    Logger.i("Debug", "settext → ${e?.let { n -> g.a11y.setText(n, i.getStringExtra("text").orEmpty()) }}")
                }
                // Injeta uma fala no diálogo real SEM trazer o app para a frente nem tocar na tela (não atrapalha a gravação do WhatsApp).
                "say" -> g.appScope.launch {
                    g.dialog.handleText(i.getStringExtra("text").orEmpty())
                    Logger.i("Debug", "say → estado=${g.dialog.state.value::class.simpleName}")
                }
                "click" -> {
                    val id = i.getStringExtra("id")
                    val n = g.a11y.snapshot()?.walk()?.firstOrNull { it.shortId == id }
                    Logger.i("Debug", "click $id → ${n?.let { g.a11y.click(it.clickableSelfOrAncestor() ?: it) }}")
                }
            }
        }
    }

    override fun onServiceConnected() {
        if (applicationInfo.flags and android.content.pm.ApplicationInfo.FLAG_DEBUGGABLE != 0) {
            androidx.core.content.ContextCompat.registerReceiver(
                this, debugReceiver, android.content.IntentFilter("br.com.assistentezap.DEBUG"),
                androidx.core.content.ContextCompat.RECEIVER_EXPORTED,
            )
        }
        graph.a11y.attach(this)
        graph.serviceStatus.setA11y(true)
        Logger.i("A11y", "onServiceConnected")
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent?) = Unit

    override fun onKeyEvent(event: KeyEvent): Boolean {
        if (event.keyCode == KeyEvent.KEYCODE_VOLUME_UP || event.keyCode == KeyEvent.KEYCODE_VOLUME_DOWN) {
            Logger.d("A11y", "tecla ${KeyEvent.keyCodeToString(event.keyCode)} ação=${event.action}")
        }
        return handleKey(event)
    }

    private fun handleKey(event: KeyEvent): Boolean = graph.keyHub.onKey(
        isVolumeUp = event.keyCode == KeyEvent.KEYCODE_VOLUME_UP,
        isVolumeDown = event.keyCode == KeyEvent.KEYCODE_VOLUME_DOWN,
        isPress = event.action == KeyEvent.ACTION_DOWN,
        timeMs = event.eventTime,
    )

    override fun onInterrupt() = Unit

    override fun onUnbind(intent: android.content.Intent?): Boolean {
        runCatching { unregisterReceiver(debugReceiver) }
        graph.a11y.detach(this)
        graph.serviceStatus.setA11y(false)
        Logger.w("A11y", "onUnbind")
        return super.onUnbind(intent)
    }
}
