package br.com.assistentezap.accessibility

data class Bounds(val left: Int, val top: Int, val right: Int, val bottom: Int) {
    val centerX get() = (left + right) / 2
    val centerY get() = (top + bottom) / 2
    val width get() = right - left
    val height get() = bottom - top
}

/**
 * Cópia imutável (sem Android) de um nó de acessibilidade: permite testar a lógica de automação na JVM.
 * [handle] guarda o AccessibilityNodeInfo original para executar ações (null em testes).
 */
class UiNode(
    val viewId: String?,
    val className: String?,
    val text: String?,
    val desc: String?,
    val clickable: Boolean,
    val longClickable: Boolean,
    val editable: Boolean,
    val scrollable: Boolean,
    val bounds: Bounds,
    val children: List<UiNode> = emptyList(),
    val handle: Any? = null,
) {
    var parent: UiNode? = null
        private set

    init { children.forEach { it.parent = this } }

    /** Id sem o prefixo do pacote ("com.whatsapp:id/entry" → "entry"). */
    val shortId: String? get() = viewId?.substringAfter(":id/")

    fun walk(): Sequence<UiNode> = sequence {
        yield(this@UiNode)
        for (c in children) yieldAll(c.walk())
    }

    /** O próprio nó, se clicável, ou o ancestral clicável mais próximo. */
    fun clickableSelfOrAncestor(): UiNode? {
        var n: UiNode? = this
        while (n != null) { if (n.clickable) return n; n = n.parent }
        return null
    }
}
