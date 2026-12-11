package br.com.assistentezap.accessibility

import br.com.assistentezap.nlu.Normalizer

/** Busca semântica de nós (TD-11): por id curto e por rótulos normalizados (sem acento/caixa). Lógica pura. */
object NodeFinder {
    fun byId(root: UiNode, ids: List<String>): List<UiNode> = root.walk().filter { it.shortId in ids }.toList()

    fun firstById(root: UiNode, ids: List<String>): UiNode? = root.walk().firstOrNull { it.shortId in ids }

    /** Nós cujo content-description normalizado começa com algum dos prefixos. */
    fun byDescPrefix(root: UiNode, prefixes: List<String>): List<UiNode> {
        val p = prefixes.map { Normalizer.key(it) }
        return root.walk().filter { n -> n.desc?.let { d -> val k = Normalizer.key(d); p.any { k.startsWith(it) } } == true }.toList()
    }

    fun firstEditable(root: UiNode): UiNode? = root.walk().firstOrNull { it.editable }

    fun firstScrollable(root: UiNode): UiNode? = root.walk().firstOrNull { it.scrollable }

    /** Ordena de cima para baixo (no WhatsApp, a mensagem mais nova fica embaixo). */
    fun topToBottom(nodes: List<UiNode>): List<UiNode> = nodes.sortedBy { it.bounds.top }

    /** Compara nome exibido com nome procurado, tolerando sobrenome/variação. */
    fun nameMatches(shown: String?, wanted: String): Boolean {
        val a = Normalizer.key(shown ?: return false)
        val b = Normalizer.key(wanted)
        if (a.isEmpty() || b.isEmpty()) return false
        // Conversa consigo mesmo: o WhatsApp mostra "<nome> (Você)".
        if (b == "voce") return a.endsWith(" voce") || a == "voce"
        if (a == b || a.startsWith("$b ") || b.startsWith("$a ")) return true
        return br.com.assistentezap.nlu.Phonetics.similarity(a, b) >= 0.85f
    }
}
