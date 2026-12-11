package br.com.assistentezap.service

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/** Estado de execução real (conectado) dos serviços Android. */
class ServiceStatus {
    private val _listener = MutableStateFlow(false)
    private val _a11y = MutableStateFlow(false)
    private val _foreground = MutableStateFlow(false)
    val listenerConnected: StateFlow<Boolean> = _listener.asStateFlow()
    val a11yConnected: StateFlow<Boolean> = _a11y.asStateFlow()
    val foregroundRunning: StateFlow<Boolean> = _foreground.asStateFlow()

    fun setListener(v: Boolean) { _listener.value = v }
    fun setA11y(v: Boolean) { _a11y.value = v }
    fun setForeground(v: Boolean) { _foreground.value = v }
}
