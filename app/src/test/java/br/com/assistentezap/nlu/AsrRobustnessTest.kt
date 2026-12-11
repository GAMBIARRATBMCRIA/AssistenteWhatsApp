package br.com.assistentezap.nlu

import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Mede quanto o interpretador resiste a erros REAIS de ASR: compara a intenção obtida da frase de referência
 * com a obtida da saída do nemo-pt (gravações do usuário). Não é regressão de comportamento: registra o estado.
 */
class AsrRobustnessTest {
    private val lexicon = object : LexiconProvider {
        override fun entries() = listOf(
            LexiconEntry(1, "Maria"), LexiconEntry(2, "João"), LexiconEntry(3, "Ana", listOf("Mainha")),
            LexiconEntry(4, "Pedro"), LexiconEntry(5, "Carlos"), LexiconEntry(6, "Ana Paula"),
        )
    }
    private val interpreter = RuleBasedInterpreter(ContactMatcher(lexicon))

    @Test fun intentSurvivesRealAsrErrors() {
        val rows = javaClass.getResourceAsStream("/nlu/asr_nemo_commands.tsv")!!.bufferedReader(Charsets.UTF_8).readLines()
            .filter { it.isNotBlank() && !it.startsWith("#") }.map { it.split('\t') }
        var same = 0
        for ((id, ref, hyp) in rows) {
            val a = interpreter.interpret(ref).intent
            val b = interpreter.interpret(hyp).intent
            if (a == b) same++ else println("  ASR-ROBUSTEZ $id: '$ref' → $a  |  '$hyp' → $b")
        }
        println("ASR-ROBUSTEZ: $same/${rows.size} intenções preservadas (${100 * same / rows.size}%)")
        assertTrue("robustez caiu abaixo de 40%", 100 * same / rows.size >= 40)
    }
}
