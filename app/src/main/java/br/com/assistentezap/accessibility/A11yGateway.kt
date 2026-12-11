package br.com.assistentezap.accessibility

/** Operações de acessibilidade usadas pela automação do WhatsApp (implementação: [A11yBridge]). */
interface A11yGateway {
    fun isConnected(): Boolean
    /** Árvore da janela ativa se for do WhatsApp; null caso contrário. */
    fun snapshot(): UiNode?
    fun click(node: UiNode): Boolean
    fun setText(node: UiNode, text: String): Boolean
    fun scrollBackward(node: UiNode): Boolean
    fun scrollForward(node: UiNode): Boolean = false
    fun back(): Boolean
    /** Abre o WhatsApp (tela principal). */
    fun launchWhatsApp(): Boolean

    /** Área da tela em px (null = desconhecida). Gestos usam coordenadas: nó fora dela ainda está entrando na tela. */
    fun screenBounds(): Bounds? = null

    /**
     * Gesto "tocar e segurar" no centro de [node] por [holdMs]; depois, se [dy] != 0, desliza [dy] px na vertical
     * (negativo = para cima) em [swipeMs] e solta. Posições SEMPRE relativas aos bounds de um nó encontrado (TD-11).
     */
    suspend fun holdAndSwipe(node: UiNode, holdMs: Long, dy: Int, swipeMs: Long, dx: Int = 0): Boolean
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
