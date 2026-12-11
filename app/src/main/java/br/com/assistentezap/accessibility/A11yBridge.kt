package br.com.assistentezap.accessibility

import android.accessibilityservice.AccessibilityService
import android.accessibilityservice.GestureDescription
import android.graphics.Path
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlin.coroutines.resume
import android.content.Intent
import android.graphics.Rect
import android.os.Bundle
import android.view.accessibility.AccessibilityNodeInfo
import br.com.assistentezap.whatsapp.WhatsAppSelectors

/** Implementação Android do [A11yGateway]; o serviço se registra em [attach] ao conectar. */
class A11yBridge : A11yGateway {
    @Volatile private var service: AccessibilityService? = null

    fun attach(s: AccessibilityService) { service = s }
    fun detach(s: AccessibilityService) { if (service === s) service = null }

    override fun isConnected() = service != null

    override fun snapshot(): UiNode? {
        val root = service?.rootInActiveWindow ?: return null
        if (root.packageName?.toString() != WhatsAppSelectors.PACKAGE) return null
        return convert(root, 0)
    }

    private fun convert(n: AccessibilityNodeInfo, depth: Int): UiNode {
        val kids = if (depth > 40) emptyList() else (0 until n.childCount).mapNotNull { i -> n.getChild(i)?.let { convert(it, depth + 1) } }
        val r = Rect().also { n.getBoundsInScreen(it) }
        return UiNode(
            n.viewIdResourceName, n.className?.toString(), n.text?.toString(), n.contentDescription?.toString(),
            n.isClickable, n.isLongClickable, n.isEditable, n.isScrollable, Bounds(r.left, r.top, r.right, r.bottom), kids, n,
        )
    }

    private fun act(node: UiNode, action: Int, args: Bundle? = null) =
        (node.handle as? AccessibilityNodeInfo)?.performAction(action, args) == true

    override fun click(node: UiNode) = act(node, AccessibilityNodeInfo.ACTION_CLICK)

    override fun setText(node: UiNode, text: String) = act(
        node, AccessibilityNodeInfo.ACTION_SET_TEXT,
        Bundle().apply { putCharSequence(AccessibilityNodeInfo.ACTION_ARGUMENT_SET_TEXT_CHARSEQUENCE, text) },
    )

    override fun scrollBackward(node: UiNode) = act(node, AccessibilityNodeInfo.ACTION_SCROLL_BACKWARD)
    override fun scrollForward(node: UiNode) = act(node, AccessibilityNodeInfo.ACTION_SCROLL_FORWARD)

    override fun back() = service?.performGlobalAction(AccessibilityService.GLOBAL_ACTION_BACK) == true

    override fun launchWhatsApp(): Boolean {
        val s = service ?: return false
        val i = s.packageManager.getLaunchIntentForPackage(WhatsAppSelectors.PACKAGE) ?: return false
        // Serviço de acessibilidade vinculado pelo sistema: isento da restrição de abrir activity em segundo plano.
        return runCatching { s.startActivity(i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }.isSuccess
    }

    override fun screenBounds(): Bounds? =
        service?.resources?.displayMetrics?.let { Bounds(0, 0, it.widthPixels, it.heightPixels) }

    override suspend fun holdAndSwipe(node: UiNode, holdMs: Long, dy: Int, swipeMs: Long, dx: Int): Boolean {
        val s = service ?: return false
        val x = node.bounds.centerX.toFloat()
        val y = node.bounds.centerY.toFloat()
        suspend fun dispatch(g: GestureDescription): Boolean {
            val t0 = System.currentTimeMillis()
            val r = suspendCancellableCoroutine { cont ->
                val ok = s.dispatchGesture(g, object : AccessibilityService.GestureResultCallback() {
                    override fun onCompleted(d: GestureDescription?) { if (cont.isActive) cont.resume(true) }
                    override fun onCancelled(d: GestureDescription?) { if (cont.isActive) cont.resume(false) }
                }, null)
                if (!ok && cont.isActive) cont.resume(false)
            }
            br.com.assistentezap.diagnostics.Logger.d("Gesture", "dispatch → $r em ${System.currentTimeMillis() - t0}ms")
            return r
        }
        val hold = GestureDescription.StrokeDescription(Path().apply { moveTo(x, y) }, 0, holdMs, dy != 0 || dx != 0)
        if (dy == 0 && dx == 0) return dispatch(GestureDescription.Builder().addStroke(hold).build())
        val t0 = System.currentTimeMillis()
        if (!dispatch(GestureDescription.Builder().addStroke(hold).build())) return false
        // Com willContinue o callback volta quase na hora (observado: 15 ms para um toque de 3,5 s) — o dedo continua
        // "apoiado" até a continuação chegar. Esperar o tempo de segurar ANTES de continuar, senão não há toque longo.
        val wait = holdMs - (System.currentTimeMillis() - t0)
        if (wait > 0) kotlinx.coroutines.delay(wait)
        val up = hold.continueStroke(Path().apply { moveTo(x, y); lineTo(x + dx, y + dy) }, 0, swipeMs, false)
        return dispatch(GestureDescription.Builder().addStroke(up).build())
    }

    /** Abre uma activity a partir do serviço (ex.: atalho de teclas → conversa). */
    fun startActivity(intent: Intent): Boolean =
        service?.let { s -> runCatching { s.startActivity(intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }.isSuccess } == true
}
