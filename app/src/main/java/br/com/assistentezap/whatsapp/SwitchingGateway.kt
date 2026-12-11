package br.com.assistentezap.whatsapp

/**
 * Usa o gateway de demonstração só com o modo demonstração LIGADO. Com dados reais, toda ação vai ao gateway real —
 * que responde UNAVAILABLE para o que ainda não existe (nunca "Enviada" falso; TD-12).
 */
class SwitchingGateway(
    private val demo: WhatsAppGateway,
    private val real: WhatsAppGateway,
    private val isDemo: () -> Boolean,
) : WhatsAppGateway {
    private fun cur() = if (isDemo()) demo else real
    override val supportsAudio: Boolean get() = cur().supportsAudio
    override val supportsRecording: Boolean get() = cur().supportsRecording
    override val supportsHistory: Boolean get() = cur().supportsHistory
    override suspend fun readChat(contactName: String, todayOnly: Boolean) = cur().readChat(contactName, todayOnly)
    override suspend fun reply(chatKey: String?, contactName: String, text: String) = cur().reply(chatKey, contactName, text)
    override suspend fun openChat(contactName: String) = cur().openChat(contactName)
    override suspend fun playVoice(contactName: String?, ordinal: Int?) = cur().playVoice(contactName, ordinal)
    override suspend fun stopVoice() = cur().stopVoice()
    override suspend fun startRecording(contactName: String) = cur().startRecording(contactName)
    override suspend fun finishRecording(send: Boolean) = cur().finishRecording(send)
    override suspend fun cancelRecording() = cur().cancelRecording()
}
