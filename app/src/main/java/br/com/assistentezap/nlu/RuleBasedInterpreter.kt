package br.com.assistentezap.nlu

import br.com.assistentezap.core.ContactRef
import br.com.assistentezap.core.Entities
import br.com.assistentezap.core.IntentType
import br.com.assistentezap.core.Interpretation
import br.com.assistentezap.core.InterpretationSource
import br.com.assistentezap.core.MessageScope
import br.com.assistentezap.core.PreferenceChange

enum class DialogMode { IDLE, AWAITING_CONFIRMATION, LISTING, PLAYING_AUDIO, RECORDING }

/** Visão mínima do diálogo necessária para interpretar (sem depender do módulo `dialog`). */
data class InterpretationContext(
    val mode: DialogMode = DialogMode.IDLE,
    /** Quantos itens foram anunciados na última listagem (para "a segunda"). */
    val announcedCount: Int = 0,
)

interface IntentInterpreter {
    fun interpret(text: String, ctx: InterpretationContext = InterpretationContext()): Interpretation
}

/**
 * Interpretador local por regras/léxico (TD-06). Determinístico e sem Android.
 * Ordem: gravação → universais → preferência → apelido → chamada → resposta → áudio → mensagens.
 */
class RuleBasedInterpreter(private val contacts: ContactMatcher) : IntentInterpreter {

    override fun interpret(text: String, ctx: InterpretationContext): Interpretation {
        val n = fixAsrVariants(Normalizer.normalize(text))
        val t = n.tokens
        if (t.isEmpty()) return unknown()

        if (ctx.mode == DialogMode.RECORDING && t.size <= 4 && t.any { it in Lexicon.FINISH }) {
            return rules(IntentType.FINISH_AUDIO, 0.95f)
        }
        UniversalCommands.match(t)?.let {
            return if (ctx.mode == DialogMode.RECORDING && it.intent == IntentType.CONFIRM) it.copy(intent = IntentType.FINISH_AUDIO) else it
        }
        preference(t)?.let { return it }
        listContacts(n)?.let { return it }
        alias(n)?.let { return it }
        if (t.any { it in Lexicon.CALL }) return rules(IntentType.CALL_INFO, 0.85f)
        openChat(n)?.let { return it }

        val marker = bodyMarkerIndex(t)
        val head = if (marker >= 0) t.subList(0, marker) else t
        val audioInHead = head.any { it in Lexicon.AUDIO }

        if (!audioInHead && isReply(t, head, marker)) return reply(n, marker)
        if (t.any { it in Lexicon.AUDIO } && !(marker >= 0 && t.any { it in Lexicon.REPLY })) audio(n)?.let { return it }
        // "Reproduz ele", "toca esse", "toca o segundo": verbo exclusivo de reprodução sem objeto de mensagem → áudio do contexto.
        if (t.size <= 4 && t.any { it in PLAY_ONLY } && t.all { it in PLAY_ONLY || it in PLAY_PRONOUNS || it in ARTICLES || it in Lexicon.ORDINALS }) {
            return Interpretation(IntentType.PLAY_AUDIO, Entities(ordinal = ordinal(t)), 0.75f, source = InterpretationSource.CONTEXT)
        }
        return messages(n, ctx)
    }

    /** Variantes de ASR observadas em gravações reais (ex.: "responha", "respondi" → "responde"). */
    private fun fixAsrVariants(n: NormalizedText): NormalizedText =
        n.copy(tokens = n.tokens.map {
            when {
                it.startsWith("respon") && it.length in 7..10 && it != "responde" -> "responde"
                it == "envi" || it == "envie" || it == "envio" -> "envia" // "Envi um áudio para mim", "Envio mensagem para X" (ASR/fala real)
                it == "mande" || it == "mando" -> "manda"
                it == "escreva" || it == "escrevo" -> "escreve" // "Escreva uma mensagem para X" (teste real 2026-12-11)
                it == "pcure" || it == "procuri" -> "procura"
                else -> it
            }
        })

    // ---------- regras ----------

    /** "abre a conversa da Maria", "procura o contato João", "vai para a conversa de você" (PHASE_06 item 9). */
    private fun openChat(n: NormalizedText): Interpretation? {
        val t = n.tokens
        val verb = t.indexOfFirst { it in Lexicon.OPEN_VERBS }
        val vaiPara = t.zipWithNext().indexOfFirst { (a, b) -> a in setOf("vai", "va", "ir") && b == "para" }
        val start = if (verb >= 0) verb else vaiPara
        if (start < 0) return null
        // Nunca dentro de uma resposta ("responde que vou procurar o Pedro").
        if (t.subList(0, start).any { it in Lexicon.REPLY || it in Lexicon.SAY_VERBS } || t.any { it in Lexicon.REPLY }) return null
        // Precisa de "conversa/contato" ou de um contato reconhecível; nunca quando há áudio/mensagem a ler.
        if (t.any { it in Lexicon.AUDIO || it in Lexicon.MSG && it !in Lexicon.CHAT_WORDS }) return null
        val match = contacts.find(t, start + 1, t.size)
        val self = match == null && selfRef(t)
        if (match == null && !self) {
            if (t.none { it in Lexicon.CHAT_WORDS }) return null
            // "procura o contato <nome desconhecido>": entrega o trecho cru para o diálogo dizer que não achou
            val rawStart = (t.indexOfLast { it in Lexicon.CHAT_WORDS } + 1).let { i -> var j = i; while (j < t.size && t[j] in setOf("da", "do", "de", "com", "o", "a", "chamado", "chamada", "nome")) j++; j }
            if (rawStart >= t.size) return null
            return Interpretation(IntentType.OPEN_CHAT, Entities(contact = ContactRef(n.original(rawStart, t.size))), 0.6f, source = InterpretationSource.RULES)
        }
        val ent = if (self) selfEntities(Entities()) else Entities(contact = ContactRef(n.original(match!!.start, match.end), match.candidates))
        return Interpretation(IntentType.OPEN_CHAT, ent, 0.85f, source = InterpretationSource.RULES)
    }

    /** "Quais contatos têm o nome Camila?", "tem algum contato chamado Natan?" (PHASE_08 4h): nome cru, sem resolver. */
    private fun listContacts(n: NormalizedText): Interpretation? {
        val t = n.tokens
        if (t.none { it == "contato" || it == "contatos" }) return null
        if ("contatos" !in t && t.none { it in setOf("quais", "quantos", "algum", "lista", "listar") }) return null
        val at = t.indexOfLast { it in setOf("nome", "chamado", "chamada", "chamados", "chamadas", "chama", "chamam") }
        if (at < 0) return null
        var s = at + 1
        while (s < t.size && t[s] in setOf("de", "do", "da", "o", "a")) s++
        if (s >= t.size) return null
        val raw = n.original(s, minOf(t.size, s + 3)).trimEnd('.', ',', '!', '?', ';', ':')
        return Interpretation(IntentType.LIST_CONTACTS, Entities(contact = ContactRef(raw)), 0.85f, source = InterpretationSource.RULES)
    }

    private fun preference(t: List<String>): Interpretation? {
        if (t.size > 6) return null
        if (t.any { it in Lexicon.MSG || it in Lexicon.AUDIO || it in Lexicon.NEW || it in Lexicon.SENT || it in Lexicon.REPLY }) return null
        if (t.none { it in Lexicon.PREF_CONTEXT }) return null
        val less = "menos" in t
        val value = when {
            "velocidade" in t && t.any { it in Lexicon.VOL_DOWN } -> "rate" to "slower"
            "velocidade" in t && t.any { it in Lexicon.VOL_UP } -> "rate" to "faster"
            t.any { it in Lexicon.SLOWER } -> "rate" to if (less) "faster" else "slower"
            t.any { it in Lexicon.FASTER } -> "rate" to if (less) "slower" else "faster"
            t.any { it in Lexicon.VOL_DOWN } -> "volume" to if (less) "up" else "down"
            t.any { it in Lexicon.VOL_UP } -> "volume" to if (less) "down" else "up"
            else -> return null
        }
        return Interpretation(
            IntentType.SET_PREFERENCE, Entities(preference = PreferenceChange(value.first, value.second)),
            0.9f, source = InterpretationSource.RULES,
        )
    }

    private val aliasPrefix = setOf("a", "o", "meu", "minha", "quando", "eu", "falar", "disser", "digo", "falo", "chamo", "chamar")
    private val aliasSuffixPrefix = setOf("a", "o", "de", "da", "do", "contato")

    private fun alias(n: NormalizedText): Interpretation? {
        val t = n.tokens
        if (t.size < 3 || t.size > 9) return null
        val busy = Lexicon.READ_STRONG + Lexicon.READ_WEAK + Lexicon.MSG + Lexicon.NEW + Lexicon.SENT +
            Lexicon.REPLY + Lexicon.AUDIO + Lexicon.CALL + Lexicon.PLAY + Lexicon.STOP_VERBS
        val quer = t.indexOf("quer")
        val busyAt = t.indices.filter { i -> t[i] in busy && t[i] !in aliasPrefix && !(t[i] == "dizer" && i > 0 && t[i - 1] == "quer" && quer >= 0) }
        var kw = -1
        var kwLen = 1
        for (i in 1 until t.size - 1) {
            if (t[i] == "e" || t[i] == "significa") { kw = i; break }
            if (t[i] == "quer" && t[i + 1] == "dizer") { kw = i; kwLen = 2; break }
        }
        if (kw < 0) return null
        var ls = 0
        while (ls < kw && t[ls] in aliasPrefix) ls++
        var rs = kw + kwLen
        while (rs < t.size && t[rs] in aliasSuffixPrefix) rs++
        val left = t.subList(ls, kw)
        val right = t.subList(rs, t.size)
        if (left.size !in 1..2 || right.size !in 1..3) return null
        if (left.any { it in Lexicon.STOP }) return null
        val target = contacts.resolve(right.joinToString(" "))
        // Palavra de comando ("novo", "áudio"…) só é aceita à direita e se faz parte do nome do contato ("Camila CTF Novo").
        val busyRight = busyAt.filter { it >= rs }.map { t[it] }
        if (busyAt.any { it < rs } || (busyRight.isNotEmpty() && target.firstOrNull()?.let { contacts.nameHasAll(it.contactId, busyRight) } != true)) return null
        return Interpretation(
            IntentType.ASSIGN_ALIAS,
            Entities(
                contact = ContactRef(n.original(ls, kw), emptyList()),
                aliasTarget = ContactRef(n.original(rs, t.size), target),
            ),
            if (target.isNotEmpty()) 0.85f else 0.6f, source = InterpretationSource.RULES,
        )
    }

    /** Verbos que só fazem sentido para áudio (sem "ouve"/"escuta", que também servem para ler mensagens). */
    private val PLAY_ONLY = setOf("toca", "tocar", "toque", "troca", "trocar", "reproduz", "reproduzir", "reproduza", "play", "produz")

    private val PLAY_PRONOUNS = setOf("ele", "esse", "isso", "este", "o", "de", "novo", "aqui", "ai", "pode", "por", "favor")

    private val SELF_PREPS = setOf("de", "do", "da", "para", "com", "no", "na", "em", "por")
    private val SELF_WORDS = setOf("voce", "mim", "eu")

    private val TODAY_WORDS = setOf("hoje", "hj")

    private val NAME_PREPS = setOf("de", "da", "do", "das", "dos", "para", "com")
    private val ARTICLES = setOf("o", "a", "os", "as")
    /** Palavras que, depois de "de/para…", não são nome de pessoa. */
    private val NOT_NAME = setOf(
        "hoje", "hj", "ontem", "anteontem", "manha", "tarde", "noite", "semana", "dia", "mes", "grupo", "grupos",
        "alguem", "ninguem", "gente", "pessoa", "pessoas", "mundo", "contatos", "ti",
    ) + Lexicon.CHAT_WORDS + SELF_WORDS

    /**
     * Nome dito que não está nos contatos ("toca o áudio do Natan", "o áudio que o Natan mandou"): devolve o trecho cru,
     * sem candidatos, para o diálogo dizer "Não achei" — nunca usar a conversa selecionada no lugar (PHASE_07 item 6).
     */
    private fun unmatchedName(n: NormalizedText, to: Int = n.tokens.size): ContactRef? {
        val t = n.tokens
        fun isName(w: String) = w !in Lexicon.STOP && w !in NOT_NAME && w.none { it.isDigit() }
        fun raw(s: Int, e: Int) = ContactRef(n.original(s, e).trimEnd('.', ',', '!', '?', ';', ':'))
        for (p in to - 2 downTo 0) {
            if (t[p] !in NAME_PREPS) continue
            var s = p + 1
            while (s < to && t[s] in ARTICLES) s++
            var e = s
            while (e < to && e - s < 3 && isName(t[e])) e++
            if (e > s) return raw(s, e)
        }
        val v = t.subList(0, to).indexOfFirst { it in Lexicon.SENT }
        if (v > 0) {
            var s = v
            while (s > 0 && v - s < 3 && isName(t[s - 1])) s--
            if (s < v) return raw(s, v)
        }
        return null
    }

    private val markers = setOf("que", "dizendo", "falando", "escrevendo", "perguntando", "avisando")
    private val notBeforeMarker = setOf("o", "quem", "qual", "quanto", "quantas", "quantos", "ja")

    /** Índice do marcador que introduz o corpo ("... que X", "... dizendo X"); -1 se não há. */
    private fun bodyMarkerIndex(t: List<String>): Int {
        for (i in t.indices) {
            if (t[i] !in markers || i == t.lastIndex) continue
            if (t[i] == "que" && i > 0 && t[i - 1] in notBeforeMarker) continue
            return i
        }
        return -1
    }

    private val sendVerbs = setOf("manda", "mandar", "envia", "enviar", "escreve", "escrever", "avisa", "pergunta")

    private fun isReply(t: List<String>, head: List<String>, marker: Int): Boolean {
        if (head.any { it in Lexicon.REPLY }) return true
        if (head.any { it in Lexicon.READ_STRONG }) return false
        if (marker < 0) {
            // "Envie uma mensagem para X", "Eu quero enviar uma mensagem de texto para X": ainda sem corpo → o diálogo pergunta
            // "O que você quer dizer?" (teste real 2026-12-11: virava leitura do histórico).
            val v = head.indexOfFirst { it in sendVerbs }
            return v >= 0 && head.drop(v + 1).any { it in Lexicon.MSG || it == "para" || it == "pra" }
        }
        val say = head.firstOrNull { it in Lexicon.SAY_VERBS } ?: return false
        return say in sendVerbs || "para" in head || head.size <= 2
    }

    private fun reply(n: NormalizedText, marker: Int): Interpretation {
        val t = n.tokens
        val headEnd = if (marker >= 0) marker else t.size
        var bodyStart = if (marker >= 0) marker + 1 else -1
        if (bodyStart in 0 until t.size && t[bodyStart] == "que") bodyStart++
        val match = contacts.find(t, 0, headEnd)
        val verbIdx = t.subList(0, headEnd).indexOfFirst { it in Lexicon.REPLY || it in Lexicon.SAY_VERBS }
        val body: String? = if (bodyStart in 0 until t.size) {
            n.original(bodyStart, t.size)
        } else if (marker < 0 && t[verbIdx] !in Lexicon.REPLY) {
            null // "manda mensagem para X": o resto da frase não é o texto (só vem depois de "dizendo/que")
        } else if (marker < 0) {
            // "responde sim" / "responde para Maria sim": resto após verbo e contato.
            var s = verbIdx + 1
            if (match != null && match.start >= s) {
                s = match.end
            }
            while (s < t.size && t[s] in setOf("para", "a", "o", "ao", "que", "com")) s++
            if (s < t.size) n.original(s, t.size) else null
        } else null
        // "Manda uma mensagem para mim / para você": a própria conversa (contato de testes do usuário).
        val ref = match?.let { ContactRef(n.original(it.start, it.end), it.candidates) }
            ?: if (selfRef(t.subList(0, headEnd))) selfEntities(Entities()).contact else unmatchedName(n, headEnd)
        val conf = when {
            body.isNullOrBlank() -> 0.6f
            else -> 0.9f
        }
        return Interpretation(
            IntentType.REPLY_TEXT,
            Entities(contact = ref, messageBody = body?.replaceFirstChar { it.uppercase() }),
            conf, source = InterpretationSource.RULES,
        )
    }

    private fun ordinal(t: List<String>): Int? {
        for ((i, w) in t.withIndex()) {
            Lexicon.ORDINALS[w]?.let { return it }
            if (w == "numero" && i + 1 < t.size) {
                (t[i + 1].toIntOrNull() ?: Lexicon.NUMBER_WORDS[t[i + 1]])?.let { return it }
            }
        }
        return null
    }

    /** "de você", "para mim", "mim mesmo": a conversa do próprio usuário. */
    private fun selfRef(t: List<String>): Boolean =
        t.zipWithNext().any { (a, b) -> a in SELF_PREPS && b in SELF_WORDS } || ("mim" in t) || ("mesmo" in t && "eu" in t) ||
            t.zipWithNext().any { (a, b) -> a == "meu" && b in setOf("proprio", "numero") }

    private fun selfEntities(base: Entities) = base.copy(
        contact = ContactRef("você", listOf(br.com.assistentezap.core.ContactCandidate(br.com.assistentezap.core.ContactCandidate.SELF_ID, 1f))),
    )

    private fun audio(n: NormalizedText): Interpretation? {
        val t = n.tokens
        val match = contacts.find(t)
        val ord = ordinal(t)
        val scope = if (t.any { it in Lexicon.LAST }) MessageScope.LAST else null
        val ent0 = Entities(
            contact = match?.let { ContactRef(t.subList(it.start, it.end).joinToString(" "), it.candidates) },
            ordinal = ord ?: if (scope == MessageScope.LAST) -1 else null, scope = scope,
        )
        val ent = when {
            match != null -> ent0
            selfRef(t) -> selfEntities(ent0)
            else -> ent0.copy(contact = unmatchedName(n))
        }
        val stop = t.withIndex().any { (i, w) ->
            w in Lexicon.STOP_VERBS && (w != "para" || (i == 0 && t.getOrNull(1) in setOf("o", "a", "de", "com", "tudo", "isso")))
        }
        val play = t.any { it in Lexicon.PLAY }
        val send = t.any { it in Lexicon.SEND_AUDIO_VERBS }
        return when {
            stop && !play -> Interpretation(IntentType.STOP_AUDIO, Entities(), 0.9f, source = InterpretationSource.RULES)
            play -> Interpretation(IntentType.PLAY_AUDIO, ent, 0.9f, source = InterpretationSource.RULES)
            send -> Interpretation(IntentType.SEND_AUDIO, ent.copy(ordinal = null, scope = null), 0.85f, source = InterpretationSource.RULES)
            else -> Interpretation(IntentType.PLAY_AUDIO, ent, 0.65f, source = InterpretationSource.RULES)
        }
    }

    private fun messages(n: NormalizedText, ctx: InterpretationContext): Interpretation {
        val t = n.tokens
        val match = contacts.find(t)
        val ord = ordinal(t)
        // "reproduz/toca" vale como "ler" só quando o objeto são mensagens ("reproduz elas", "toca as mensagens").
        val playRead = t.any { it in PLAY_ONLY } && t.any { it in Lexicon.MSG || it in setOf("elas", "eles", "todas", "todos") }
        val strong = t.any { it in Lexicon.READ_STRONG } || playRead
        val weak = t.any { it in Lexicon.READ_WEAK }
        val msg = t.any { it in Lexicon.MSG }
        val new = t.any { it in Lexicon.NEW }
        val sent = t.any { it in Lexicon.SENT }
        val askish = t.any { it in setOf("tem", "ha", "algo", "alguma", "quantas", "quantos", "novidade") }
        val scope = when {
            t.any { it in Lexicon.LAST } -> MessageScope.LAST
            t.any { it in TODAY_WORDS } -> MessageScope.TODAY
            else -> null
        }

        if (match != null && (strong || weak || msg || new || sent || askish)) {
            val ref = ContactRef(t.subList(match.start, match.end).joinToString(" "), match.candidates)
            return Interpretation(
                IntentType.READ_FROM_CONTACT,
                Entities(contact = ref, ordinal = ord ?: if (scope == MessageScope.LAST) -1 else null, scope = scope ?: MessageScope.RECENT),
                if (strong || sent) 0.9f else 0.8f, source = InterpretationSource.RULES,
            )
        }
        if (match == null && (strong || weak || msg || new || sent || askish)) {
            unmatchedName(n)?.let { raw ->
                return Interpretation(
                    IntentType.READ_FROM_CONTACT,
                    Entities(contact = raw, ordinal = ord ?: if (scope == MessageScope.LAST) -1 else null, scope = scope ?: MessageScope.RECENT),
                    0.6f, source = InterpretationSource.RULES,
                )
            }
        }
        if (ord != null && (t.size <= 5 || ctx.announcedCount > 0)) {
            return Interpretation(IntentType.SELECT_ITEM, Entities(ordinal = ord), 0.85f, source = InterpretationSource.RULES)
        }
        if (strong && (msg || new || sent)) return rules(IntentType.READ_MESSAGES, 0.9f, Entities(scope = MessageScope.ALL_UNREAD))
        if (strong) return rules(IntentType.READ_MESSAGES, 0.6f, Entities(scope = MessageScope.ALL_UNREAD))
        if (new || sent || msg || askish) return rules(IntentType.CHECK_NEW, 0.85f)
        if (weak) return rules(IntentType.CHECK_NEW, 0.5f)
        return unknown()
    }

    private fun rules(i: IntentType, c: Float, e: Entities = Entities()) =
        Interpretation(i, e, c, source = InterpretationSource.RULES)

    private fun unknown() = Interpretation(IntentType.UNKNOWN, Entities(), 0f, source = InterpretationSource.RULES)
}
