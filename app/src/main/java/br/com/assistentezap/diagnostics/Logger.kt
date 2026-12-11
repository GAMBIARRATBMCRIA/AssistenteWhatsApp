package br.com.assistentezap.diagnostics

import android.util.Log

/** Logger com tag por módulo. Nunca passar conteúdo de mensagens. */
object Logger {
    val ring = LogRing()
    private const val PREFIX = "AZ."

    fun d(tag: String, msg: String) = log('D', tag, msg, null)
    fun i(tag: String, msg: String) = log('I', tag, msg, null)
    fun w(tag: String, msg: String, t: Throwable? = null) = log('W', tag, msg, t)
    fun e(tag: String, msg: String, t: Throwable? = null) = log('E', tag, msg, t)

    private fun log(level: Char, tag: String, msg: String, t: Throwable?) {
        val full = if (t != null) "$msg (${t.javaClass.simpleName})" else msg
        ring.add(LogEntry(System.currentTimeMillis(), level, tag, full))
        // Log nunca deve derrubar o app nem os testes JVM (android.util.Log não existe lá).
        runCatching {
            when (level) {
                'D' -> Log.d(PREFIX + tag, msg, t)
                'I' -> Log.i(PREFIX + tag, msg, t)
                'W' -> Log.w(PREFIX + tag, msg, t)
                else -> Log.e(PREFIX + tag, msg, t)
            }
        }
    }
}
