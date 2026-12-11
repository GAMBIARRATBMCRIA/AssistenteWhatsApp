package br.com.assistentezap.core

import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.asSharedFlow

sealed interface Event {
    data class MessageArrived(val message: IncomingMessage) : Event
    data class NotificationRemoved(val key: String) : Event
    data class CallRinging(val call: CallEvent) : Event
    data class CallEnded(val call: CallEvent) : Event
    data class AudioPlaybackChanged(val active: Boolean) : Event
    data class A11yScreenChanged(val screen: String) : Event
    data class KeyShortcut(val kind: String) : Event
}

class EventBus {
    private val _events = MutableSharedFlow<Event>(extraBufferCapacity = 64)
    val events: SharedFlow<Event> = _events.asSharedFlow()
    fun publish(event: Event): Boolean = _events.tryEmit(event)
}
