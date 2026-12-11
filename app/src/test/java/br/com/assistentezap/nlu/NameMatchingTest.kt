package br.com.assistentezap.nlu

import br.com.assistentezap.core.IntentType
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * PHASE_08 4e/4f/4h com as transcrições REAIS do teste de 2026-12-11 13:33–13:40 (nomes como estavam no aparelho).
 * Regra de segurança: correspondência não exata fica abaixo de 0,9 (o diálogo confirma antes de agir).
 */
class NameMatchingTest {
    private val lex = object : LexiconProvider {
        override fun entries() = listOf(
            LexiconEntry(1, "Natan CTF"), LexiconEntry(2, "Nonato"), LexiconEntry(3, "Nonato Paraiba"),
            LexiconEntry(4, "Camila CTF Brito"), LexiconEntry(-1000, "Camila CTF Novo"), LexiconEntry(5, "Bernan"),
            LexiconEntry(6, "MARIA SILVA"),
        )
    }
    private val m = ContactMatcher(lex)
    private fun top(spoken: String) = m.resolve(Normalizer.key(spoken)).firstOrNull()

    @Test fun nasalFinalA_isAn_soNataNeverBecomesNonato() {
        assertEquals("natan", Normalizer.clean("Natã"))
        assertEquals("nao", Normalizer.clean("não"))
        assertEquals(1L, top("Natã")?.contactId)
        for (s in listOf("Nataã", "Nathã")) {
            val c = top(s)!!
            assertEquals(s, 1L, c.contactId)
            assertTrue("$s precisa de confirmação", c.score < 0.9f)
        }
        assertEquals(5L, top("Bernã")?.contactId)
        assertEquals(5L, top("Berlã")?.contactId)
        assertTrue(top("Berlã")!!.score < 0.9f)
    }

    @Test fun spokenAcronym_isGeneratedFromTheContactName() {
        assertEquals("Natan cetefe", ContactMatcher.spokenAcronyms("Natan CTF"))
        assertNull("nome todo em maiúsculas não é sigla", ContactMatcher.spokenAcronyms("MARIA SILVA"))
        assertNull(ContactMatcher.spokenAcronyms("Ana Paula"))
    }

    @Test fun transcribedAcronyms_reachTheRightContact_alwaysWithConfirmation() {
        val cases = mapOf(
            "Camilla Set Novo" to -1000L, "Camilo Seteff Novo" to -1000L, "Camila Cet Novo" to -1000L,
            "Camila Set Brito" to 4L, "Natan Seteff" to 1L,
        )
        for ((s, id) in cases) {
            val c = top(s)!!
            assertEquals(s, id, c.contactId)
            assertTrue("$s ≥ limiar de busca", c.score >= ContactMatcher.FIND_THRESHOLD)
            assertTrue("$s precisa de confirmação", c.score < 0.9f)
        }
    }

    @Test fun commonWordInsideAContactName_isPartOfTheName() {
        val i = RuleBasedInterpreter(m).interpret("Lê as mensagens da Camilo Seteff Novo")
        assertEquals(IntentType.READ_FROM_CONTACT, i.intent)
        assertEquals(-1000L, i.entities.contact?.candidates?.first()?.contactId)
        val a = RuleBasedInterpreter(m).interpret("Camilinha é a Camila CTF Brito")
        assertEquals(IntentType.ASSIGN_ALIAS, a.intent)
        val n = RuleBasedInterpreter(m).interpret("Camilinha é a Camila CTF Novo")
        assertEquals(IntentType.ASSIGN_ALIAS, n.intent)
        assertEquals(-1000L, n.entities.aliasTarget?.candidates?.first()?.contactId)
        // "novo" fora do nome continua sendo "mensagem nova"
        assertEquals(IntentType.CHECK_NEW, RuleBasedInterpreter(m).interpret("Tem algo novo?").intent)
    }

    @Test fun whichContactsHaveTheName() {
        val i = RuleBasedInterpreter(m).interpret("Quais os contatos com o nome Camila?")
        assertEquals(IntentType.LIST_CONTACTS, i.intent)
        assertEquals("Camila", i.entities.contact?.raw)
        assertEquals(listOf("Camila CTF Brito", "Camila CTF Novo"), m.withName(Normalizer.key("Camila")).map { it.displayName })
        assertEquals(listOf("Natan CTF"), m.withName(Normalizer.key("Natã")).map { it.displayName })
        assertEquals(IntentType.LIST_CONTACTS, RuleBasedInterpreter(m).interpret("Tem algum contato chamado Natan?").intent)
        assertEquals(IntentType.OPEN_CHAT, RuleBasedInterpreter(m).interpret("Procura o contato Nonato").intent)
    }
}
