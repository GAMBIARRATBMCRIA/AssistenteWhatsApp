package br.com.assistentezap.nlu

import br.com.assistentezap.core.IntentType
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class GoldenCorpusTest {

    private val lexicon = object : LexiconProvider {
        override fun entries() = listOf(
            LexiconEntry(1, "Maria"), LexiconEntry(2, "João"), LexiconEntry(3, "Ana", listOf("Mainha")),
            LexiconEntry(4, "Pedro"), LexiconEntry(5, "Carlos"), LexiconEntry(6, "Ana Paula"),
        )
    }
    private val interpreter = RuleBasedInterpreter(ContactMatcher(lexicon))

    private data class Case(val mode: String, val text: String, val intent: IntentType, val contact: Long?, val ordinal: Int?, val body: String?)

    private fun load(): List<Case> =
        javaClass.getResourceAsStream("/nlu/golden_intents.tsv")!!.bufferedReader(Charsets.UTF_8).readLines()
            .filter { it.isNotBlank() && !it.startsWith("#") }
            .map {
                val c = it.split('\t')
                Case(c[0], c[1], IntentType.valueOf(c[2]), c[3].toLongOrNull(), c[4].toIntOrNull(), c[5].takeIf { b -> b != "-" })
            }

    private fun ctx(mode: String) = when (mode) {
        "CONF" -> InterpretationContext(DialogMode.AWAITING_CONFIRMATION)
        "LIST" -> InterpretationContext(DialogMode.LISTING, announcedCount = 3)
        "PLAY" -> InterpretationContext(DialogMode.PLAYING_AUDIO)
        "REC" -> InterpretationContext(DialogMode.RECORDING)
        else -> InterpretationContext()
    }

    private fun bodyNorm(s: String?) = s?.let { Normalizer.key(it) }

    @Test
    fun goldenCorpus() {
        val cases = load()
        val failures = ArrayList<String>()
        var universalTotal = 0
        var universalFail = 0
        val universal = setOf(IntentType.CONFIRM, IntentType.DENY, IntentType.CANCEL, IntentType.REPEAT, IntentType.BACK, IntentType.STOP, IntentType.HELP)
        for (c in cases) {
            val r = interpreter.interpret(c.text, ctx(c.mode))
            val problems = ArrayList<String>()
            if (r.intent != c.intent) problems += "intent ${r.intent} != ${c.intent}"
            else {
                val cid = if (c.intent == IntentType.ASSIGN_ALIAS) r.entities.aliasTarget?.candidates?.firstOrNull()?.contactId
                          else r.entities.contact?.candidates?.firstOrNull()?.contactId
                if (c.contact != null && cid != c.contact) problems += "contato $cid != ${c.contact}"
                if (c.ordinal != null && r.entities.ordinal != c.ordinal) problems += "ordinal ${r.entities.ordinal} != ${c.ordinal}"
                if (c.body != null && bodyNorm(r.entities.messageBody) != bodyNorm(c.body)) problems += "corpo '${r.entities.messageBody}' != '${c.body}'"
            }
            if (c.intent in universal) { universalTotal++; if (problems.isNotEmpty()) universalFail++ }
            if (problems.isNotEmpty()) failures += "[${c.mode}] \"${c.text}\": ${problems.joinToString("; ")}"
        }
        val pct = 100.0 * (cases.size - failures.size) / cases.size
        println("GOLDEN: ${cases.size - failures.size}/${cases.size} (${"%.1f".format(pct)}%); universais falhas=$universalFail/$universalTotal")
        failures.forEach { println("  FALHA $it") }
        assertEquals("comandos universais devem passar 100%", 0, universalFail)
        assertTrue("taxa ${"%.1f".format(pct)}% < 90%", pct >= 90.0)
    }

    /** PHASE_07 item 6: nome dito e fora dos contatos vira contato cru (sem candidatos), nunca some. */
    @Test
    fun spokenButUnknownNameIsKeptRaw() {
        val raw = mapOf(
            "Toca o último áudio do Natan" to "Natan",
            "Quero ouvir todos os áudios de hoje de Berlã." to "Berlã",
            "Reproduz o último áudio de Bernã." to "Bernã",
            "Responde pro Natan que já vou" to "Natan",
            "Lê as mensagens do Natan" to "Natan",
            "Toca o áudio que o Natan mandou" to "Natan",
            "Manda um áudio para o Natan" to "Natan",
        )
        for ((text, name) in raw) {
            val c = interpreter.interpret(text).entities.contact
            assertEquals(text, name, c?.raw)
            assertTrue(text, c!!.candidates.isEmpty())
        }
        for (text in listOf(
            "Leia as mensagens para mim", "Toca o áudio de novo", "Lê as mensagens de hoje", "Tem mensagem de alguém?",
            "Toca o último áudio", "Responde que estou esperando", "Lê as mensagens do grupo", "Verifique minha mensagem.",
        )) {
            assertEquals(text, null, interpreter.interpret(text).entities.contact?.takeIf { it.candidates.isEmpty() }?.raw)
        }
    }
}
