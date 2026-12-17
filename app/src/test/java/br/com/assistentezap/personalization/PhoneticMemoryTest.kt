package br.com.assistentezap.personalization

import br.com.assistentezap.core.IntentType
import br.com.assistentezap.data.ContactUsageEntity
import br.com.assistentezap.data.PhoneticEventEntity
import br.com.assistentezap.data.PhoneticVariantEntity
import br.com.assistentezap.nlu.LearnedVariant
import br.com.assistentezap.nlu.LexiconEntry
import br.com.assistentezap.nlu.LexiconProvider
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** Armazenamento em memória só para testes JVM (o Room é coberto por teste instrumentado). */
class InMemoryPhoneticStore : PhoneticStore {
    val rows = LinkedHashMap<Long, PhoneticVariantEntity>()
    val events = ArrayList<PhoneticEventEntity>()
    val usageRows = HashMap<Long, ContactUsageEntity>()
    private var next = 1L
    override suspend fun variants() = rows.values.toList()
    override suspend fun saveVariant(v: PhoneticVariantEntity): Long {
        val id = if (v.id == 0L) next++ else v.id
        rows[id] = v.copy(id = id)
        return id
    }
    override suspend fun addEvent(e: PhoneticEventEntity) { events += e }
    override suspend fun usage() = usageRows.values.toList()
    override suspend fun saveUsage(u: ContactUsageEntity) { usageRows[u.contactId] = u }
    override suspend fun clear() { rows.clear(); events.clear(); usageRows.clear() }
}

/**
 * Política da memória fonética (PHONETIC_MEMORY.md). Os nomes abaixo são só dados de teste: nada é semeado no app.
 * Regra central: observação provisória não tem efeito; aceitar proposta da própria variante não é evidência;
 * recusa suspende e zera; forma que já é nome cadastrado de alguém nunca é aprendida.
 */
class PhoneticMemoryTest {
    private var now = 1_000_000_000L
    private val entries = mutableListOf(
        LexiconEntry(1, "Nyelson"), LexiconEntry(2, "Maria Silva"), LexiconEntry(3, "Natan Costa"), LexiconEntry(5, "Nilson"),
    )
    private val lex = object : LexiconProvider { override fun entries() = entries.toList() }
    private val store = InMemoryPhoneticStore()
    private var enabled = true
    private val mem = PhoneticMemory(store, lex, clock = { now }, enabled = { enabled })
    private val gap = PhoneticMemory.EPISODE_GAP_MS + 1

    private fun rec(kind: PhoneticEvidence, heard: String, id: Long, viaLearned: Boolean = false) =
        runBlocking { mem.record(kind, heard, id, viaLearned, IntentType.REPLY_TEXT) }

    private fun row(heard: String = "nee else", id: Long = 1) = mem.all().singleOrNull { it.contactId == id && it.compactKey == heard.replace(" ", "") }

    @Test fun observation_isInert_untilValidated() {
        rec(PhoneticEvidence.CONFIRMED, "Nee else", 1)
        assertEquals(PhoneticMemory.OBSERVED, row()!!.status)
        assertTrue("observação provisória não pode influenciar a recuperação", mem.variants().isEmpty())
    }

    @Test fun confirmationsInTheSameEpisode_doNotValidate() {
        rec(PhoneticEvidence.CONFIRMED, "nee else", 1)
        now += 5 * 60_000
        rec(PhoneticEvidence.CONFIRMED, "nee else", 1)
        assertEquals(1, row()!!.episodes)
        assertEquals(2, row()!!.confirmations)
        assertEquals(PhoneticMemory.OBSERVED, row()!!.status)
    }

    @Test fun twoIndependentEpisodes_validate_andShowUpInRetrieval() {
        rec(PhoneticEvidence.CONFIRMED, "nee else", 1)
        now += gap
        rec(PhoneticEvidence.CONFIRMED, "Nee else", 1)
        assertEquals(PhoneticMemory.VALIDATED, row()!!.status)
        assertEquals(listOf(LearnedVariant(1, "nee else")), mem.variants())
    }

    @Test fun retryEvidence_isWeak_likeConfirmation() {
        rec(PhoneticEvidence.RETRY_RESOLVED, "nee else", 1)
        assertEquals("RETRY", row()!!.origin)
        assertTrue(mem.variants().isEmpty())
        now += gap
        rec(PhoneticEvidence.RETRY_RESOLVED, "nee else", 1)
        assertEquals(1, mem.variants().size)
    }

    @Test fun explicitCorrection_validatesAtOnce() {
        rec(PhoneticEvidence.CORRECTED_TO, "nee else", 1)
        assertEquals(PhoneticMemory.VALIDATED, row()!!.status)
        assertEquals("CORRECTION", row()!!.origin)
    }

    @Test fun acceptingTheMemorysOwnProposal_isUse_notEvidence() {
        rec(PhoneticEvidence.CORRECTED_TO, "nee else", 1)
        val before = row()!!
        repeat(10) { now += gap; rec(PhoneticEvidence.CONFIRMED, "nee else", 1, viaLearned = true) }
        val after = row()!!
        assertEquals(10, after.uses)
        assertEquals("uso não reforça a variante", before.confirmations, after.confirmations)
        assertEquals(before.episodes, after.episodes)
        assertEquals(before.lastEvidenceAt, after.lastEvidenceAt)
        // e nunca cria uma variante nova a partir de proposta que veio da memória
        rec(PhoneticEvidence.CONFIRMED, "outra forma", 1, viaLearned = true)
        assertEquals(1, mem.all().size)
    }

    @Test fun denial_suspends_resetsProofs_andRevalidationNeedsFreshEvidence() {
        rec(PhoneticEvidence.CORRECTED_TO, "nee else", 1)
        repeat(5) { rec(PhoneticEvidence.CONFIRMED, "nee else", 1, viaLearned = true) } // muito usada, mas errada
        rec(PhoneticEvidence.DENIED, "nee else", 1, viaLearned = true)
        val r = row()!!
        assertEquals(PhoneticMemory.SUSPENDED, r.status)
        assertEquals(1, r.rejections)
        assertEquals(0, r.corrections); assertEquals(0, r.episodes)
        assertTrue("suspensa sai da recuperação, mesmo muito usada", mem.variants().isEmpty())
        rec(PhoneticEvidence.CONFIRMED, "nee else", 1)
        assertEquals("uma prova fraca não reativa", PhoneticMemory.SUSPENDED, row()!!.status)
        now += gap
        rec(PhoneticEvidence.CONFIRMED, "nee else", 1)
        assertEquals(PhoneticMemory.VALIDATED, row()!!.status)
        assertEquals("a recusa fica no histórico", 1, row()!!.rejections)
    }

    @Test fun denial_ofAProvisionalObservation_resetsIt() {
        rec(PhoneticEvidence.CONFIRMED, "nee else", 1)
        rec(PhoneticEvidence.DENIED, "nee else", 1)
        assertEquals(PhoneticMemory.SUSPENDED, row()!!.status)
        assertEquals(0, row()!!.episodes)
    }

    @Test fun denial_withoutAnyAssociation_createsNothing() {
        rec(PhoneticEvidence.DENIED, "nee else", 1)
        assertTrue(mem.all().isEmpty())
    }

    @Test fun auditTrail_keepsCorrectionsAndInvalidations() {
        rec(PhoneticEvidence.CORRECTED_TO, "nee else", 1)
        rec(PhoneticEvidence.DENIED, "nee else", 1)
        assertEquals(listOf("CORRECTED", "VALIDATED", "REJECTED", "SUSPENDED"), store.events.map { it.kind })
        assertTrue(store.events.all { it.intent == "REPLY_TEXT" })
    }

    // ---------- o que nunca pode ser aprendido ----------

    @Test fun neverLearnsSelfOrSyntheticIds_orUnknownContacts() {
        for (id in listOf(-100L, -1000L, 0L, 99L)) rec(PhoneticEvidence.CORRECTED_TO, "nee else", id)
        assertTrue(mem.all().isEmpty())
    }

    @Test fun neverLearnsAFormThatIsAlreadyARegisteredName() {
        // "nilson" é o nome cadastrado de outro contato: o ASR escrever "Nilson" é um nome exato, não uma variante de Nyelson.
        rec(PhoneticEvidence.CORRECTED_TO, "Nilson", 1)
        // nem o próprio nome (já é tratado pelo matcher) nem um apelido
        rec(PhoneticEvidence.CORRECTED_TO, "nyelson", 1)
        rec(PhoneticEvidence.CORRECTED_TO, "Natan Costa", 3)
        assertTrue(mem.all().isEmpty())
    }

    @Test fun neverLearnsAFragmentOfARegisteredName_soPopularityCannotBreakNameTies() {
        entries += LexiconEntry(6, "Natan Silva")
        // "natan" (Natan Costa / Natan Silva) e "silva" (Maria Silva / Natan Silva) são ambíguos pela estrutura dos nomes.
        for ((form, id) in listOf("natan" to 3L, "natan" to 6L, "Silva" to 2L, "silva" to 6L, "maria" to 2L)) rec(PhoneticEvidence.CORRECTED_TO, form, id)
        assertTrue(mem.all().isEmpty())
    }

    @Test fun homophonesAreNeverSeparatedByLearning() {
        entries += LexiconEntry(6, "Nathan Silva"); entries += LexiconEntry(7, "Natan Silva")
        rec(PhoneticEvidence.CORRECTED_TO, "Nathan Silva", 7)
        rec(PhoneticEvidence.CORRECTED_TO, "Natan Silva", 6)
        assertTrue("grafia de outro contato nunca vira variante", mem.all().isEmpty())
    }

    @Test fun commonWordsAndImplausibleForms_areRefused() {
        entries += LexiconEntry(8, "Camila Novo")
        rec(PhoneticEvidence.CORRECTED_TO, "camilo novo", 8) // "novo" faz parte do nome: vale
        assertEquals(1, mem.all().size)
        rec(PhoneticEvidence.CORRECTED_TO, "camilo novo", 1)   // não lembra Nyelson
        rec(PhoneticEvidence.CORRECTED_TO, "nelsa para mim", 1) // "para" é palavra comum fora do nome
        rec(PhoneticEvidence.CORRECTED_TO, "joana", 1)          // mudou de ideia: não é variante
        rec(PhoneticEvidence.CORRECTED_TO, "um dois tres quatro", 1)
        rec(PhoneticEvidence.CORRECTED_TO, "nel 5", 1)
        rec(PhoneticEvidence.CORRECTED_TO, "nel", 1) // curta demais
        assertEquals(1, mem.all().size)
    }

    @Test fun aFormCannotPointToTwoContacts() {
        rec(PhoneticEvidence.CORRECTED_TO, "nee else", 1)
        rec(PhoneticEvidence.CORRECTED_TO, "nee else", 5) // Nilson: plausível, mas a forma já é validada para Nyelson
        assertTrue(row(id = 5) == null)
        // o usuário recusa a associação antiga e corrige: só então a forma muda de dono
        rec(PhoneticEvidence.DENIED, "nee else", 1, viaLearned = true)
        rec(PhoneticEvidence.CORRECTED_TO, "nee else", 5)
        assertEquals(listOf(LearnedVariant(5, "nee else")), mem.variants())
    }

    // ---------- identidade do contato ----------

    @Test fun renamedContact_variantStopsApplying_untilTheNameIsTheSameAgain() {
        rec(PhoneticEvidence.CORRECTED_TO, "nee else", 1)
        entries[0] = LexiconEntry(1, "Nyelson Souza")
        assertTrue(mem.variants().isEmpty())
        entries[0] = LexiconEntry(1, "Nyelson")
        assertEquals(1, mem.variants().size)
    }

    @Test fun renamedContact_newEvidenceRestartsTheRow_withoutInheritingProofs() {
        rec(PhoneticEvidence.CORRECTED_TO, "nee else", 1)
        entries[0] = LexiconEntry(1, "Nyelson Souza")
        rec(PhoneticEvidence.CONFIRMED, "nee else", 1)
        val r = row()!!
        assertEquals("Nyelson Souza", r.registeredName)
        assertEquals(PhoneticMemory.OBSERVED, r.status)
        assertEquals(1, mem.all().size)
    }

    @Test fun staleObservation_expires() {
        rec(PhoneticEvidence.CONFIRMED, "nee else", 1)
        now += PhoneticMemory.OBSERVED_TTL_MS + 1
        rec(PhoneticEvidence.CONFIRMED, "nee else", 1)
        assertEquals("a observação antiga caducou: recomeça", 1, row()!!.episodes)
        assertEquals(PhoneticMemory.OBSERVED, row()!!.status)
    }

    // ---------- persistência e privacidade ----------

    @Test fun persistence_roundTrip() {
        rec(PhoneticEvidence.CORRECTED_TO, "nee else", 1)
        runBlocking { mem.contactUsed(1) }
        val again = PhoneticMemory(store, lex, clock = { now })
        assertTrue(again.variants().isEmpty()) // antes de carregar
        runBlocking { again.load() }
        assertEquals(mem.variants(), again.variants())
        assertEquals(mem.usage(1), again.usage(1), 1e-6f)
    }

    @Test fun clear_erasesEverything() {
        rec(PhoneticEvidence.CORRECTED_TO, "nee else", 1)
        runBlocking { mem.contactUsed(1); mem.clear() }
        assertTrue(mem.all().isEmpty() && mem.variants().isEmpty() && store.rows.isEmpty() && store.events.isEmpty() && store.usageRows.isEmpty())
        assertEquals(0f, mem.usage(1), 0f)
    }

    @Test fun demoMode_writesNothing() {
        enabled = false
        rec(PhoneticEvidence.CORRECTED_TO, "nee else", 1)
        runBlocking { mem.contactUsed(1) }
        assertTrue(store.rows.isEmpty() && store.usageRows.isEmpty())
    }

    // ---------- frequência ----------

    @Test fun usage_decaysWithAHalfLife_andAccumulates() {
        runBlocking { mem.contactUsed(1) }
        assertEquals(1f, mem.usage(1), 1e-4f)
        now += PhoneticMemory.USAGE_HALF_LIFE_MS
        assertEquals(0.5f, mem.usage(1), 1e-3f)
        runBlocking { mem.contactUsed(1) }
        assertEquals(1.5f, mem.usage(1), 1e-3f)
        assertEquals(0f, mem.usage(2), 0f)
    }

    @Test fun usage_ignoresSelfAndSyntheticIds() {
        runBlocking { mem.contactUsed(-100); mem.contactUsed(-1000); mem.contactUsed(0) }
        assertTrue(store.usageRows.isEmpty())
    }
}
