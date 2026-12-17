package br.com.assistentezap.nlu

import br.com.assistentezap.core.IntentType
import br.com.assistentezap.dialog.DialogManager
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Recuperação com variantes aprendidas e uso de contatos (PHONETIC_MEMORY.md). Nomes só de teste.
 * Os primeiros testes CARACTERIZAM o que o matcher já fazia, para que mudar a tolerância global apareça aqui.
 */
class PhoneticVariantMatchingTest {
    private fun lexOf(vararg e: LexiconEntry) = object : LexiconProvider { override fun entries() = e.toList() }
    private fun signals(variants: List<LearnedVariant> = emptyList(), usage: Map<Long, Float> = emptyMap()) = object : PersonalSignals {
        override fun variants() = variants
        override fun usage(contactId: Long) = usage[contactId] ?: 0f
    }
    private val nyelson = lexOf(LexiconEntry(1, "Nyelson"), LexiconEntry(2, "Maria Silva"))

    // ---------- o que já existia (sem memória) ----------

    @Test fun baseline_skeletonAlreadyReachesSpellingAndSegmentationVariants_withConfirmation() {
        val m = ContactMatcher(nyelson)
        for (s in listOf("Neelsen", "Nelson", "Nilson", "Nelsom", "Nel son", "Ni elson")) {
            val c = m.resolve(Normalizer.key(s)).firstOrNull()
            assertEquals(s, 1L, c?.contactId)
            assertTrue("$s precisa de confirmação", c!!.score < DialogManager.CERTAIN_SCORE)
            assertFalse(c.learned)
        }
    }

    @Test fun baseline_splitFormThatChangesTheSkeleton_isNotReachable_withoutMemory() {
        // "Nee else": nenhuma regra segura chega a Nyelson. Afrouxar o limiar global traria falsos positivos; só a memória individual resolve.
        assertTrue(ContactMatcher(nyelson).resolve("nee else").none { it.contactId == 1L })
    }

    // ---------- com variante validada ----------

    @Test fun learnedVariant_recoversTheSplitForm_butNeverReachesCertainty() {
        val m = ContactMatcher(nyelson, signals(listOf(LearnedVariant(1, "nee else"))))
        val c = m.resolve("nee else").first()
        assertEquals(1L, c.contactId)
        assertTrue(c.learned)
        assertEquals(ContactMatcher.LEARNED_EXACT, c.score, 0f)
        assertTrue("variante aprendida exige confirmação", c.score < DialogManager.CERTAIN_SCORE)
    }

    @Test fun learnedVariant_isInsensitiveToHowTheAsrSegmentsTheName() {
        val m = ContactMatcher(nyelson, signals(listOf(LearnedVariant(1, "nee else"))))
        for (s in listOf("nee else", "neeelse", "ne e else")) assertEquals(s, 1L, m.resolve(Normalizer.key(s)).firstOrNull()?.contactId)
        // quase igual (1 letra em 7) ainda recupera, com nota menor
        val near = m.resolve("ne else").first()
        assertEquals(ContactMatcher.LEARNED_NEAR, near.score, 0f)
        assertTrue(near.learned)
    }

    @Test fun learnedVariant_doesNotGeneralizeToOtherWords() {
        val m = ContactMatcher(nyelson, signals(listOf(LearnedVariant(1, "nee else"))))
        for (s in listOf("else", "nee", "nelsa maria", "ele", "mercado")) assertTrue(s, m.resolve(s).none { it.learned })
    }

    @Test fun learnedVariant_neverBeatsARegisteredName() {
        // Mesmo que uma variante "nelson" → Nyelson existisse, quem se chama Nelson continua sendo o candidato exato.
        val m = ContactMatcher(lexOf(LexiconEntry(1, "Nyelson"), LexiconEntry(2, "Nelson")), signals(listOf(LearnedVariant(1, "nelson"))))
        val top = m.resolve("nelson").first()
        assertEquals(2L, top.contactId); assertEquals(1f, top.score, 0f); assertFalse(top.learned)
    }

    @Test fun learnedVariant_doesNotCreateAnotherDecisionPath_inTheInterpreter() {
        val m = ContactMatcher(nyelson, signals(listOf(LearnedVariant(1, "nee else"))))
        val i = RuleBasedInterpreter(m).interpret("Manda mensagem para nee else dizendo oi")
        assertEquals(IntentType.REPLY_TEXT, i.intent)
        assertEquals(1L, i.entities.contact?.candidates?.first()?.contactId)
        assertTrue(i.entities.contact!!.candidates.first().learned)
        // sem a variante, o mesmo texto não acha ninguém (nada é aprendido sozinho)
        val none = RuleBasedInterpreter(ContactMatcher(nyelson)).interpret("Manda mensagem para nee else dizendo oi")
        assertTrue(none.entities.contact!!.candidates.isEmpty())
    }

    @Test fun safetyConstants_stayInSyncWithTheDialogPolicy() {
        assertTrue(ContactMatcher.LEARNED_EXACT < DialogManager.CERTAIN_SCORE)
        assertTrue(ContactMatcher.LEARNED_EXACT > 0.85f) // acima do melhor "parecido" fonético
        assertEquals(DialogManager.EXACT_SCORE, ContactMatcher.NO_TIEBREAK_FROM, 0f)
    }

    // ---------- frequência: só ordena ----------

    private val natans = lexOf(LexiconEntry(1, "Natan Silva"), LexiconEntry(2, "Natan Costa"), LexiconEntry(3, "Natan Souza"), LexiconEntry(4, "Natan Lima"))

    @Test fun usage_breaksTiesBelowExact_withoutChangingAnyScore() {
        val plain = ContactMatcher(natans).resolve("natan")
        assertEquals(listOf(1L, 2L, 3L), plain.map { it.contactId })
        val used = ContactMatcher(natans, signals(usage = mapOf(4L to 5f, 2L to 1f))).resolve("natan")
        assertEquals(listOf(4L, 2L, 1L), used.map { it.contactId })
        assertEquals(plain.map { it.score }, used.map { it.score })
        assertTrue(used.none { it.learned })
    }

    @Test fun usage_neverBreaksExactTies_homonymsStayInLexiconOrder() {
        val m = ContactMatcher(lexOf(LexiconEntry(1, "Ana"), LexiconEntry(2, "Ana")), signals(usage = mapOf(2L to 1000f)))
        assertEquals(listOf(1L, 2L), m.resolve("ana").map { it.contactId })
    }

    @Test fun usage_neverOverridesAHigherScore() {
        val m = ContactMatcher(lexOf(LexiconEntry(1, "Natan Silva"), LexiconEntry(2, "Natan Silvio")), signals(usage = mapOf(2L to 1000f)))
        val r = m.resolve("natan silva")
        assertEquals(1L, r.first().contactId)
        assertTrue(r.first().score > r[1].score)
    }

    @Test fun withoutSignals_theMatcherIsExactlyTheOldOne() {
        val lex = lexOf(LexiconEntry(1, "Natan CTF"), LexiconEntry(2, "Nonato"), LexiconEntry(3, "Camila CTF Novo"))
        for (s in listOf("natan", "natan seteff", "nonato", "camila set novo", "nata")) {
            assertEquals(s, ContactMatcher(lex).resolve(s), ContactMatcher(lex, PersonalSignals.NONE).resolve(s))
        }
        assertNull(ContactMatcher(lex).resolve("zzzz").firstOrNull())
    }
}
