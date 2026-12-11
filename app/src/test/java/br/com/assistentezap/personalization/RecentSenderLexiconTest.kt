package br.com.assistentezap.personalization

import br.com.assistentezap.nlu.LexiconEntry
import br.com.assistentezap.nlu.LexiconProvider
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class RecentSenderLexiconTest {
    @Test fun sendersOutsideTheContactsBecomeEntriesWithStableNegativeIds() = runBlocking {
        val contacts = object : LexiconProvider { override fun entries() = listOf(LexiconEntry(1, "Natan CTF")) }
        var source = listOf("Natan CTF", "Camila CTF Novo", "Você", " ")
        val lex = RecentSenderLexicon(contacts) { source }
        assertTrue("nada antes de carregar", lex.entries().isEmpty())

        lex.refresh()
        val first = lex.entries()
        assertEquals("contato da agenda, conversa própria e vazio ficam de fora", listOf("Camila CTF Novo"), first.map { it.displayName })
        val camila = first.single().contactId
        assertTrue(camila <= RecentSenderLexicon.FIRST_ID)

        source = listOf("Mercado Pago", "Camila CTF Novo")
        lex.refresh()
        val byName = lex.entries().associate { it.displayName to it.contactId }
        assertEquals("id estável entre atualizações", camila, byName["Camila CTF Novo"])
        assertTrue(byName.getValue("Mercado Pago") <= RecentSenderLexicon.FIRST_ID && byName.getValue("Mercado Pago") != camila)
    }
}
