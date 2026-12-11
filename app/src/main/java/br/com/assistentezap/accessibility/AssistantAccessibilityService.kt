package br.com.assistentezap.accessibility

import android.accessibilityservice.AccessibilityService
import android.view.accessibility.AccessibilityEvent
import br.com.assistentezap.di.graph
import br.com.assistentezap.diagnostics.Logger

/** Fase 01: só ciclo de vida. Automação do WhatsApp é da Fase 04. */
class AssistantAccessibilityService : AccessibilityService() {

    override fun onServiceConnected() {
        graph.serviceStatus.setA11y(true)
        Logger.i("A11y", "onServiceConnected")
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent?) = Unit

    override fun onInterrupt() = Unit

    override fun onUnbind(intent: android.content.Intent?): Boolean {
        graph.serviceStatus.setA11y(false)
        Logger.w("A11y", "onUnbind")
        return super.onUnbind(intent)
    }
}
