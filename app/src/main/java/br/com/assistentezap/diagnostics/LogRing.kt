package br.com.assistentezap.diagnostics

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

data class LogEntry(val time: Long, val level: Char, val tag: String, val message: String) {
    fun format(): String =
        "${SimpleDateFormat("HH:mm:ss.SSS", Locale.US).format(Date(time))} $level/$tag: $message"
}

/** Buffer circular em memória. Convenção: nunca registrar conteúdo de mensagens. */
class LogRing(private val capacity: Int = 500) {
    private val _entries = MutableStateFlow<List<LogEntry>>(emptyList())
    val entries: StateFlow<List<LogEntry>> = _entries.asStateFlow()

    fun add(entry: LogEntry) {
        _entries.value = (_entries.value + entry).takeLast(capacity)
    }

    fun clear() {
        _entries.value = emptyList()
    }
}
