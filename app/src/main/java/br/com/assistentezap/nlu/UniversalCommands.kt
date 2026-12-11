package br.com.assistentezap.nlu

import br.com.assistentezap.core.Interpretation
import br.com.assistentezap.core.InterpretationSource
import br.com.assistentezap.core.IntentType

/**
 * Comandos universais (MASTER §8.1): avaliados antes de qualquer classificador e em qualquer estado.
 * Casam somente quando a fala INTEIRA (sem palavras de cortesia) é uma das frases — assim "para" como
 * preposição ("responde para a Maria") nunca é confundido com "Parar".
 */
object UniversalCommands {
    private val polite = setOf("por", "favor", "obrigado", "obrigada", "valeu", "agora", "ja", "entao")

    private val phrases: Map<IntentType, List<String>> = mapOf(
        IntentType.CONFIRM to listOf(
            "sim", "pode", "pode enviar", "pode mandar", "pode sim", "manda", "envia", "enviar", "confirma", "confirmar",
            "confirmado", "isso", "isso mesmo", "ok", "certo", "beleza", "positivo", "claro", "com certeza", "manda ver",
            "pode ser", "sim pode", "sim pode enviar", "sim manda", "sim envia", "exato", "correto", "aham", "uhum",
            "esta bom", "tudo bem", "sim por favor", "pode enviar sim", "isso ai", "bora",
            "e isso", "e ele", "e ela", "e esse", "e essa", "ele mesmo", "ela mesma", "esse mesmo", "essa mesma", "sim e ele", "sim e ela",
            // respostas a "Gravar um áudio para X?" / "Quer ouvir as outras?" (teste real 2026-12-11)
            "grava", "gravar", "pode gravar", "sim grava", "sim gravar", "sim pode gravar", "grava sim",
            "comeca", "comecar", "pode comecar", "sim comeca", "sim pode comecar",
            "quero", "sim quero", "quero sim", "quero gravar", "sim quero gravar",
        ),
        IntentType.DENY to listOf(
            "nao", "nao quero", "negativo", "nao precisa", "de jeito nenhum", "nem pensar", "nao manda", "nao envia",
            "errado", "nao e isso", "nao nao", "nada disso", "nao pode", "nao obrigado",
            "nao e ele", "nao e ela", "nao e esse", "nao e essa", "pessoa errada", "contato errado",
            "depois", "mais tarde", "deixa para depois", "agora nao", // resposta a "Quer ouvir ou responder?" (PHASE_07 item 5)
        ),
        IntentType.CANCEL to listOf(
            "cancela", "cancelar", "cancele", "cancela isso", "cancela tudo", "desiste", "desistir", "esquece",
            "esquece isso", "deixa para la", "deixa quieto", "aborta", "abortar", "deixa isso", "nao cancela tudo",
        ),
        IntentType.REPEAT to listOf(
            "repete", "repetir", "repita", "de novo", "fala de novo", "repete de novo", "como", "o que", "nao entendi",
            "nao ouvi", "pode repetir", "repete isso", "mais uma vez", "outra vez", "fala outra vez", "como assim", "hein",
            "repete a ultima", "fala novamente", "novamente",
        ),
        IntentType.BACK to listOf("volta", "voltar", "volte", "anterior", "volta atras", "voltar atras", "volta para tras"),
        IntentType.STOP to listOf(
            "para", "parar", "pare", "chega", "silencio", "fica quieto", "cala", "cala a boca", "para tudo", "pausa",
            "pausar", "para de falar", "pare de falar", "tchau", "ate logo", "pode parar", "para com isso", "chega disso",
        ),
        IntentType.HELP to listOf(
            "ajuda", "ajudar", "me ajuda", "socorro", "o que posso falar", "o que eu posso falar", "o que voce faz",
            "como funciona", "quais comandos", "o que voce sabe fazer", "help", "preciso de ajuda", "quais sao os comandos",
        ),
    )

    fun match(tokens: List<String>): Interpretation? {
        val t = tokens.filter { it !in polite || tokens.size == 1 }.ifEmpty { tokens }
        if (t.isEmpty() || t.size > 6) return null
        var fuzzy: Interpretation? = null
        for ((intent, list) in phrases) {
            for (p in list) {
                val pt = p.split(' ')
                if (pt == t) return Interpretation(intent, confidence = 1f, source = InterpretationSource.UNIVERSAL)
                if (fuzzy == null && pt.size == t.size && closeEnough(pt, t)) {
                    fuzzy = Interpretation(intent, confidence = 0.9f, source = InterpretationSource.UNIVERSAL)
                }
            }
        }
        return fuzzy
    }

    /** No máximo uma troca de 1 caractere, em palavra com ≥ 5 letras (tolera erro de ASR sem confundir "sim"/"nao"). */
    private fun closeEnough(a: List<String>, b: List<String>): Boolean {
        var diffs = 0
        for (i in a.indices) {
            if (a[i] == b[i]) continue
            if (a[i].length < 5 || Phonetics.levenshtein(a[i], b[i]) > 1) return false
            diffs++
        }
        return diffs <= 1
    }
}
