package br.com.assistentezap.accessibility

/** Operações de acessibilidade usadas pela automação do WhatsApp (implementação: [A11yBridge]). */
interface A11yGateway {
    fun isConnected(): Boolean
    /** Árvore da janela ativa se for do WhatsApp; null caso contrário. */
    fun snapshot(): UiNode?
    fun click(node: UiNode): Boolean
    fun setText(node: UiNode, text: String): Boolean
    fun scrollBackward(node: UiNode): Boolean
    fun back(): Boolean
    /** Abre o WhatsApp (tela principal). */
    fun launchWhatsApp(): Boolean
}

/** Espera até [predicate] valer sobre a árvore (polling 120 ms; sem `sleep` fixo entre ações). */
suspend fun A11yGateway.awaitTree(timeoutMs: Long, predicate: (UiNode) -> Boolean): UiNode? {
    val end = System.currentTimeMillis() + timeoutMs
    while (System.currentTimeMillis() < end) {
        snapshot()?.let { if (predicate(it)) return it }
        kotlinx.coroutines.delay(120)
    }
    return null
}
