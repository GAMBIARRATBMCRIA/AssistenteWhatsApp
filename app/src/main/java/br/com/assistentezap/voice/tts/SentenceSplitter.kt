package br.com.assistentezap.voice.tts

/** Divide texto em frases curtas para síntese incremental. Frases muito longas são quebradas em vírgulas. */
object SentenceSplitter {
    private val boundary = Regex("(?<=[.!?…;:])\\s+")
    private const val MAX_LEN = 160

    fun split(text: String): List<String> {
        val out = ArrayList<String>()
        for (s in text.trim().split(boundary)) {
            val t = s.trim()
            if (t.isEmpty() || t.none { it.isLetterOrDigit() }) continue
            if (t.length <= MAX_LEN) { out += t; continue }
            var cur = StringBuilder()
            for (part in t.split(Regex("(?<=,)\\s+"))) {
                if (cur.isNotEmpty() && cur.length + part.length > MAX_LEN) { out += cur.toString().trim(); cur = StringBuilder() }
                cur.append(part).append(' ')
            }
            if (cur.isNotBlank()) out += cur.toString().trim()
        }
        return out
    }
}
