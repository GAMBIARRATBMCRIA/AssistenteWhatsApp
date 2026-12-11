package br.com.assistentezap.notifications

import android.content.ComponentName
import android.service.notification.NotificationListenerService
import android.service.notification.StatusBarNotification
import br.com.assistentezap.di.graph
import br.com.assistentezap.diagnostics.Logger

/** Fase 01: conecta/desconecta e registra eventos do WhatsApp sem conteúdo. Parser é da Fase 03. */
class WhatsAppNotificationListener : NotificationListenerService() {

    override fun onListenerConnected() {
        graph.serviceStatus.setListener(true)
        graph.startNotificationPipeline()
        Logger.i("Listener", "onListenerConnected")
    }

    override fun onListenerDisconnected() {
        graph.serviceStatus.setListener(false)
        Logger.w("Listener", "onListenerDisconnected; solicitando rebind")
        requestRebind(ComponentName(this, WhatsAppNotificationListener::class.java))
    }

    override fun onNotificationPosted(sbn: StatusBarNotification) {
        if (sbn.packageName !in WHATSAPP_PACKAGES) return
        Logger.d("Listener", "posted ${sbn.packageName}")
        runCatching { graph.ingestor.onPosted(NotificationExtractor.extract(sbn)) }
            .onFailure { Logger.e("Listener", "falha ao processar notificação", it) }
    }

    override fun onNotificationRemoved(sbn: StatusBarNotification) {
        if (sbn.packageName !in WHATSAPP_PACKAGES) return
        Logger.d("Listener", "removed ${sbn.packageName}")
        graph.ingestor.onRemoved(sbn.key)
    }

    companion object {
        val WHATSAPP_PACKAGES = setOf("com.whatsapp", "com.whatsapp.w4b")
    }
}
