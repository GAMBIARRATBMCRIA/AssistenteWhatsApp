package br.com.assistentezap.voice

import br.com.assistentezap.dialog.DialogManager
import br.com.assistentezap.nlu.ContactMatcher
import br.com.assistentezap.nlu.DialogMode
import br.com.assistentezap.nlu.InterpretationContext
import br.com.assistentezap.nlu.LexiconEntry
import br.com.assistentezap.nlu.LexiconProvider
import br.com.assistentezap.nlu.RuleBasedInterpreter
import org.junit.Assume.assumeTrue
import org.junit.Test
import java.io.File

/**
 * Ferramenta do experimento ASR (tools/asr_bench, ASR_MODEL_COMPARISON.md) — não é teste de regressão.
 * Passa cada hipótese de ASR pelo NLU REAL e pela mesma regra de decisão de destinatário do DialogManager
 * (sem o contexto "recém-anunciado"): ONE = age direto; UNCERTAIN = "Você quis dizer X?"; AMBIG = "Qual deles?";
 * NOTFOUND = "Não achei"; NOCONTACT = sem nome falado.
 * Entrada: app/build/asr_bench/nlu_in.tsv (chave, agenda, modo, texto). Sem o arquivo, o teste é ignorado.
 */
class AsrBenchNluHarness {
    @Test fun run() {
        val input = File("build/asr_bench/nlu_in.tsv")
        assumeTrue("sem entrada do experimento ASR", input.exists())
        val agendaRows = File("../tools/asr_bench/agenda.tsv").readLines(Charsets.UTF_8)
            .filter { it.isNotBlank() && !it.startsWith("#") }.map { it.split('\t') }
        fun agenda(name: String): List<LexiconEntry> = agendaRows
            .filter { it[0] == "A" || it[0] == name }
            .map { r -> LexiconEntry(r[1].toLong(), r[2], r.getOrNull(3).orEmpty().split('|').filter { it.isNotBlank() }) }
        val interpreters = mapOf("A" to "A", "B" to "B").mapValues { (_, a) ->
            val entries = agenda(a)
            RuleBasedInterpreter(ContactMatcher(object : LexiconProvider { override fun entries() = entries }))
        }
        val out = StringBuilder("chave\tintent\tdecisao\ttop_id\ttop_score\tsegundo_id\tordinal\tcorpo\n")
        for (line in input.readLines(Charsets.UTF_8).drop(1)) {
            if (line.isBlank()) continue
            val (key, ag, mode, text) = line.split('\t').let { it + List(4 - minOf(4, it.size)) { "" } }
            val ctx = when (mode) {
                "CONF" -> InterpretationContext(DialogMode.AWAITING_CONFIRMATION)
                "LIST" -> InterpretationContext(DialogMode.LISTING, announcedCount = 5)
                "PLAY" -> InterpretationContext(DialogMode.PLAYING_AUDIO)
                "REC" -> InterpretationContext(DialogMode.RECORDING)
                else -> InterpretationContext()
            }
            val i = interpreters.getValue(ag.ifBlank { "A" }).interpret(text, ctx)
            val ref = i.entities.contact
            val cands = ref?.candidates.orEmpty().filter { it.score >= DialogManager.MIN_CONTACT_SCORE }
            val top = cands.firstOrNull()
            val second = cands.drop(1).firstOrNull { it.contactId != top?.contactId }
            val decision = when {
                ref == null -> "NOCONTACT"
                top == null -> "NOTFOUND"
                second != null && top.score < DialogManager.EXACT_SCORE && top.score - second.score < DialogManager.AMBIGUITY_GAP -> "AMBIG"
                top.score >= DialogManager.CERTAIN_SCORE -> "ONE"
                else -> "UNCERTAIN"
            }
            out.append(listOf(key, i.intent.name, decision, top?.contactId ?: "-", top?.score?.let { "%.2f".format(java.util.Locale.ROOT, it) } ?: "-",
                second?.contactId ?: "-", i.entities.ordinal ?: "-", i.entities.messageBody?.replace('\t', ' ') ?: "-").joinToString("\t")).append('\n')
        }
        File("build/asr_bench/nlu_out.tsv").writeText(out.toString(), Charsets.UTF_8)
        println("ASR-BENCH NLU: ${out.lines().size - 2} linhas")
    }
}
