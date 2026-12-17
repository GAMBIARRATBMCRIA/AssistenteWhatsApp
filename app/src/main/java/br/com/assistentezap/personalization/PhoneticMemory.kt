package br.com.assistentezap.personalization

import br.com.assistentezap.core.IntentType
import br.com.assistentezap.data.ContactUsageEntity
import br.com.assistentezap.data.PhoneticDao
import br.com.assistentezap.data.PhoneticEventEntity
import br.com.assistentezap.data.PhoneticVariantEntity
import br.com.assistentezap.diagnostics.Logger
import br.com.assistentezap.nlu.ContactMatcher
import br.com.assistentezap.nlu.Lexicon
import br.com.assistentezap.nlu.LexiconEntry
import br.com.assistentezap.nlu.LexiconProvider
import br.com.assistentezap.nlu.LearnedVariant
import br.com.assistentezap.nlu.Normalizer
import br.com.assistentezap.nlu.PersonalSignals
import br.com.assistentezap.nlu.Phonetics
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlin.math.pow

/** O que o usuário respondeu ao diálogo e que a memória pode aproveitar. Nunca é "o envio deu certo". */
enum class PhoneticEvidence {
    /** "Sim" a "Você quis dizer X?" (ou escolha de X entre duas opções). Prova fraca: o "sim" pode ser a uma pergunta mal ouvida. */
    CONFIRMED,
    /** "Não" a X para esta fala: suspende a associação (fala → X). */
    DENIED,
    /** "Não, Y": correção explícita. Y precisa ter sido identificado SEM a memória (nome cadastrado, nota ≥ 0,9, sem empate). */
    CORRECTED_TO,
    /** Depois de "Não achei", o mesmo pedido foi refeito e resolveu Y sem a memória. Prova fraca, como CONFIRMED. */
    RETRY_RESOLVED,
}

/** Porta do diálogo para a memória fonética e para o uso de contatos (como `AliasWriter`). */
interface PhoneticLearning {
    /**
     * [heard] = trecho que nomeava o contato, como o ASR escreveu. [viaLearned] = a proposta que o usuário respondeu veio de
     * uma variante aprendida: aceitar uma proposta da própria memória NÃO é evidência (ciclo de auto-reforço).
     */
    suspend fun record(kind: PhoneticEvidence, heard: String, contactId: Long, viaLearned: Boolean = false, intent: IntentType? = null)
    /** O usuário identificou este contato num pedido (só ordena candidatos; não prova nada). */
    suspend fun contactUsed(contactId: Long)

    companion object {
        val NONE: PhoneticLearning = object : PhoneticLearning {
            override suspend fun record(kind: PhoneticEvidence, heard: String, contactId: Long, viaLearned: Boolean, intent: IntentType?) {}
            override suspend fun contactUsed(contactId: Long) {}
        }
    }
}

interface PhoneticStore {
    suspend fun variants(): List<PhoneticVariantEntity>
    /** Insere (id = 0) ou substitui; devolve o id. */
    suspend fun saveVariant(v: PhoneticVariantEntity): Long
    suspend fun addEvent(e: PhoneticEventEntity)
    suspend fun usage(): List<ContactUsageEntity>
    suspend fun saveUsage(u: ContactUsageEntity)
    suspend fun clear()
}

class RoomPhoneticStore(private val dao: PhoneticDao) : PhoneticStore {
    override suspend fun variants() = dao.variants()
    override suspend fun saveVariant(v: PhoneticVariantEntity) = dao.upsertVariant(v)
    override suspend fun addEvent(e: PhoneticEventEntity) { dao.addEvent(e) }
    override suspend fun usage() = dao.usage()
    override suspend fun saveUsage(u: ContactUsageEntity) = dao.upsertUsage(u)
    override suspend fun clear() { dao.clearVariants(); dao.clearEvents(); dao.clearUsage() }
}

/**
 * Memória fonética individual (docs/contact_resolution/PHONETIC_MEMORY.md): aprende COMO O USUÁRIO é transcrito ao dizer o
 * nome de um contato e usa isso só para recuperar candidatos. Não decide identidade e não autoriza envio.
 *
 *  - OBSERVED: observação provisória. Não aparece em [variants]: não altera nada.
 *  - VALIDATED: uma correção explícita, ou ≥ [MIN_EPISODES] ocasiões independentes (≥ [EPISODE_GAP_MS] entre elas) de
 *    confirmação/refazer do pedido, sem recusa no meio. Entra na recuperação com nota < 0,9: o diálogo sempre confirma.
 *  - SUSPENDED: o usuário recusou. Sai da recuperação, zera as provas e só volta com prova nova.
 * Aceitar uma proposta que veio da própria variante ([PhoneticLearning.record] com `viaLearned`) só conta como uso.
 */
class PhoneticMemory(
    private val store: PhoneticStore,
    private val lexicon: LexiconProvider,
    private val clock: () -> Long = System::currentTimeMillis,
    /** false no modo demonstração: contatos fictícios nunca entram no banco. */
    private val enabled: () -> Boolean = { true },
) : PersonalSignals, PhoneticLearning {

    @Volatile private var rows: List<PhoneticVariantEntity> = emptyList()
    @Volatile private var usageById: Map<Long, ContactUsageEntity> = emptyMap()
    private val writes = Mutex()
    /** Só nomes cadastrados, sem sinais pessoais: é contra eles que a forma ouvida é conferida. */
    private val registered = ContactMatcher(lexicon)

    suspend fun load() = writes.withLock {
        rows = store.variants()
        usageById = store.usage().associateBy { it.contactId }
    }

    /** Todas as linhas (auditoria, testes, futura tela). */
    fun all(): List<PhoneticVariantEntity> = rows

    // ---------- leitura síncrona (matcher) ----------

    override fun variants(): List<LearnedVariant> {
        val validated = rows.filter { it.status == VALIDATED }
        if (validated.isEmpty()) return emptyList()
        val current = lexicon.entries().associate { it.contactId to Normalizer.key(it.displayName) }
        // Contato renomeado/removido: a associação era com OUTRO nome cadastrado; deixa de valer.
        return validated.filter { current[it.contactId] == it.registeredKey }.map { LearnedVariant(it.contactId, it.heardKey) }
    }

    override fun usage(contactId: Long): Float {
        val u = usageById[contactId] ?: return 0f
        return decayed(u.weight, clock() - u.updatedAt)
    }

    // ---------- escrita ----------

    override suspend fun contactUsed(contactId: Long) {
        if (!enabled() || contactId <= 0) return
        writes.withLock {
            val now = clock()
            val prev = usageById[contactId]
            val u = ContactUsageEntity(contactId, (prev?.let { decayed(it.weight, now - it.updatedAt) } ?: 0f) + 1f, now)
            store.saveUsage(u)
            usageById = usageById + (contactId to u)
        }
    }

    override suspend fun record(kind: PhoneticEvidence, heard: String, contactId: Long, viaLearned: Boolean, intent: IntentType?) {
        if (!enabled() || contactId <= 0) return
        writes.withLock {
            val entry = lexicon.entries().firstOrNull { it.contactId == contactId } ?: return@withLock
            val h = Normalizer.key(heard)
            val compact = h.replace(" ", "")
            if (compact.isEmpty()) return@withLock
            val now = clock()
            val existing = rows.firstOrNull { it.contactId == contactId && it.compactKey == compact }
            when {
                kind == PhoneticEvidence.DENIED -> existing?.let { suspendVariant(it, REASON_DENIED, now, intent) }
                viaLearned -> if (kind == PhoneticEvidence.CONFIRMED && existing?.status == VALIDATED) markUsed(existing, now, intent)
                else -> addEvidence(kind, entry, h, heard, existing, now, intent)
            }
        }
    }

    /** Apaga tudo (privacidade). */
    suspend fun clear() = writes.withLock { store.clear(); rows = emptyList(); usageById = emptyMap() }

    // ---------- política ----------

    private suspend fun addEvidence(
        kind: PhoneticEvidence, entry: LexiconEntry, h: String, raw: String, existing: PhoneticVariantEntity?, now: Long, intent: IntentType?,
    ) {
        refusal(entry, h)?.let { Logger.d("PhoneticMemory", "ignorado: $it"); return }
        val key = Normalizer.key(entry.displayName)
        // Linha de outro nome cadastrado (contato renomeado): recomeça, sem herdar provas.
        var v = existing?.takeIf { it.registeredKey == key } ?: PhoneticVariantEntity(
            id = existing?.id ?: 0, contactId = entry.contactId, registeredName = entry.displayName, registeredKey = key,
            heardKey = h, compactKey = h.replace(" ", ""), rawHeard = raw.trim(), status = OBSERVED, origin = originOf(kind),
            confirmations = 0, corrections = 0, retries = 0, episodes = 0, rejections = existing?.rejections ?: 0, uses = 0,
            firstSeenAt = now, lastEvidenceAt = now, lastUsedAt = null, validatedAt = null, suspendedAt = null, suspendReason = null,
        )
        if (v.status == OBSERVED && v.episodes > 0 && now - v.lastEvidenceAt > OBSERVED_TTL_MS) {
            v = v.copy(confirmations = 0, corrections = 0, retries = 0, episodes = 0, firstSeenAt = now) // observação antiga caduca
        }
        val newEpisode = v.episodes == 0 || now - v.lastEvidenceAt >= EPISODE_GAP_MS
        v = v.copy(
            confirmations = v.confirmations + if (kind == PhoneticEvidence.CONFIRMED) 1 else 0,
            corrections = v.corrections + if (kind == PhoneticEvidence.CORRECTED_TO) 1 else 0,
            retries = v.retries + if (kind == PhoneticEvidence.RETRY_RESOLVED) 1 else 0,
            episodes = v.episodes + if (newEpisode) 1 else 0,
            lastEvidenceAt = now, rawHeard = raw.trim(),
        )
        val promote = v.status != VALIDATED && (v.corrections >= 1 || v.episodes >= MIN_EPISODES) && !conflictsWithValidated(v)
        if (promote) v = v.copy(status = VALIDATED, validatedAt = now, suspendedAt = null, suspendReason = null)
        v = persist(v)
        event(v.id, when (kind) {
            PhoneticEvidence.CORRECTED_TO -> "CORRECTED"
            PhoneticEvidence.RETRY_RESOLVED -> "RETRY"
            else -> "CONFIRMED"
        }, intent, now)
        if (promote) event(v.id, "VALIDATED", intent, now)
        Logger.d("PhoneticMemory", "evidência $kind id=${v.contactId} estado=${v.status} ocasiões=${v.episodes}")
    }

    private suspend fun suspendVariant(v: PhoneticVariantEntity, reason: String, now: Long, intent: IntentType?) {
        if (v.status == SUSPENDED && v.episodes == 0) return // nada a zerar
        val s = persist(v.copy(
            status = SUSPENDED, suspendedAt = now, suspendReason = reason, rejections = v.rejections + 1,
            confirmations = 0, corrections = 0, retries = 0, episodes = 0,
        ))
        event(s.id, "REJECTED", intent, now)
        if (v.status != SUSPENDED) event(s.id, "SUSPENDED", intent, now)
        Logger.d("PhoneticMemory", "suspensa id=${s.contactId} motivo=$reason")
    }

    private suspend fun markUsed(v: PhoneticVariantEntity, now: Long, intent: IntentType?) {
        val u = persist(v.copy(uses = v.uses + 1, lastUsedAt = now))
        event(u.id, "USED", intent, now)
    }

    /** Motivo pelo qual esta forma NÃO pode virar variante do contato (null = pode receber evidência). */
    private fun refusal(entry: LexiconEntry, h: String): String? {
        val tokens = h.split(' ')
        val compact = h.replace(" ", "")
        if (tokens.size > MAX_TOKENS || compact.length < MIN_LETTERS || compact.any { it.isDigit() }) return "FORMA_INVALIDA"
        // Palavra comum só vale se faz parte do nome do contato (mesma regra de `ContactMatcher.find`).
        val nameTokens = registered.names(entry).flatMap { it.split(' ') }.toSet()
        if (tokens.any { it in Lexicon.STOP && it !in nameTokens }) return "PALAVRA_COMUM"
        // Forma que já é nome/apelido cadastrado (de qualquer contato): o matcher já a trata; aprendê-la só criaria risco.
        val all = lexicon.entries()
        if (all.any { e -> registered.names(e).any { it.replace(" ", "") == compact } }) return "NOME_CADASTRADO"
        // Só pedaço de nome ("natan", "silva"): quem trata é a regra de nome parcial, que pergunta quando há mais de um.
        // Aprender isso transformaria "o que o usuário mais escolhe" em desempate de homônimos.
        if (all.any { e -> val t = registered.names(e).flatMap { it.split(' ') }.toSet(); tokens.all { it in t } }) return "PARTE_DE_NOME"
        if (!plausible(h, entry)) return "IMPLAUSIVEL"
        if (conflictsWithValidated(contactId = entry.contactId, compact = compact)) return "CONFLITO"
        return null
    }

    /** A forma ouvida lembra o nome (ou o começo do nome) do contato? Filtro grosseiro contra "mudei de ideia". */
    private fun plausible(h: String, entry: LexiconEntry): Boolean {
        val compact = h.replace(" ", "")
        val key = Phonetics.key(h)
        val forms = registered.names(entry).flatMap { n -> val t = n.split(' '); (1..t.size).map { t.take(it).joinToString(" ") } }.distinct()
        return forms.any { f ->
            val kf = Phonetics.key(f)
            val bySpelling = Phonetics.similarity(compact, f.replace(" ", ""))
            val bySkeleton = if (key.length >= 2 && kf.length >= 2) Phonetics.similarity(key, kf) else 0f
            maxOf(bySpelling, bySkeleton) >= PLAUSIBLE_MIN
        }
    }

    private fun conflictsWithValidated(v: PhoneticVariantEntity) = conflictsWithValidated(v.contactId, v.compactKey)

    private fun conflictsWithValidated(contactId: Long, compact: String) =
        rows.any { it.contactId != contactId && it.compactKey == compact && it.status == VALIDATED }

    private suspend fun persist(v: PhoneticVariantEntity): PhoneticVariantEntity {
        val saved = v.copy(id = store.saveVariant(v))
        rows = rows.filterNot { it.id == saved.id } + saved
        return saved
    }

    private suspend fun event(variantId: Long, kind: String, intent: IntentType?, at: Long) =
        store.addEvent(PhoneticEventEntity(variantId = variantId, kind = kind, intent = intent?.name, at = at))

    private fun originOf(kind: PhoneticEvidence) = when (kind) {
        PhoneticEvidence.CORRECTED_TO -> "CORRECTION"
        PhoneticEvidence.RETRY_RESOLVED -> "RETRY"
        else -> "CONFIRMATION"
    }

    private fun decayed(weight: Float, ageMs: Long): Float =
        weight * 0.5.pow(ageMs.coerceAtLeast(0) / USAGE_HALF_LIFE_MS.toDouble()).toFloat()

    companion object {
        const val OBSERVED = "OBSERVED"
        const val VALIDATED = "VALIDATED"
        const val SUSPENDED = "SUSPENDED"
        private const val REASON_DENIED = "USER_DENIED"

        /** Ocasiões independentes de prova fraca (confirmação / refazer o pedido) para validar sem correção explícita. */
        const val MIN_EPISODES = 2
        /** Duas provas só são "independentes" se separadas por pelo menos isto (uma conversa dura ~2 min). */
        const val EPISODE_GAP_MS = 60 * 60_000L
        /** Observação provisória sem prova nova por este tempo caduca. */
        const val OBSERVED_TTL_MS = 60 * 24 * 60 * 60_000L
        /** Meia-vida do uso de contatos. */
        const val USAGE_HALF_LIFE_MS = 30 * 24 * 60 * 60_000L
        const val MAX_TOKENS = 3
        const val MIN_LETTERS = 4
        /** Similaridade mínima (grafia ou esqueleto) entre a forma ouvida e o nome do contato. Valor inicial; E5 calibra. */
        const val PLAUSIBLE_MIN = 0.6f
    }
}
