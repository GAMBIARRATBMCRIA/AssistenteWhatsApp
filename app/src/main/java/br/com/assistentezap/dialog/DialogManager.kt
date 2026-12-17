package br.com.assistentezap.dialog

import br.com.assistentezap.core.ChatEntry
import br.com.assistentezap.core.ContactCandidate
import br.com.assistentezap.core.ContactRef
import br.com.assistentezap.core.Evidence
import br.com.assistentezap.core.IncomingMessage
import br.com.assistentezap.core.IntentType
import br.com.assistentezap.core.Interpretation
import br.com.assistentezap.core.InterpretationSource
import br.com.assistentezap.core.MessageKind
import br.com.assistentezap.core.MessageScope
import br.com.assistentezap.core.OperationResult
import br.com.assistentezap.core.OperationStatus
import br.com.assistentezap.core.RecognitionMode
import br.com.assistentezap.nlu.ContactMatcher
import br.com.assistentezap.nlu.DialogMode
import br.com.assistentezap.nlu.IntentInterpreter
import br.com.assistentezap.nlu.InterpretationContext
import br.com.assistentezap.nlu.LexiconProvider
import br.com.assistentezap.nlu.Lexicon
import br.com.assistentezap.nlu.Normalizer
import br.com.assistentezap.notifications.MessageStore
import br.com.assistentezap.personalization.AliasWriter
import br.com.assistentezap.personalization.PhoneticEvidence
import br.com.assistentezap.personalization.PhoneticLearning
import br.com.assistentezap.voice.asr.RecognizerEvent
import br.com.assistentezap.voice.asr.RecognizerFailure
import br.com.assistentezap.voice.asr.SpeechRecognizer
import br.com.assistentezap.voice.tts.SpeechEventType
import br.com.assistentezap.voice.tts.SpeechSynthesizer
import br.com.assistentezap.whatsapp.WhatsAppGateway
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first

data class ResolvedContact(val id: Long?, val name: String, val chatKey: String? = null)
data class MessageGroup(val sender: String, val messages: List<IncomingMessage>)
data class ReplyDraft(val contact: ResolvedContact, val body: String)

sealed interface DialogState {
    data object Idle : DialogState
    data class Listing(val groups: List<MessageGroup>, val index: Int) : DialogState
    data class AwaitingConfirmation(val draft: ReplyDraft) : DialogState
    data class AwaitingBody(val contact: ResolvedContact) : DialogState
    /** "Para quem?" — guarda o pedido ORIGINAL (responder, áudio, ler…) para continuar exatamente com ele. */
    data class AwaitingRecipient(val original: Interpretation) : DialogState
    data class AwaitingChoice(val options: List<ResolvedContact>, val original: Interpretation, val tries: Int = 0) : DialogState
    /** Nome parecido, não exato ("Natã" → Nonato Paraíba): nada é executado antes do "sim". */
    data class AwaitingContactConfirm(val contact: ResolvedContact, val original: Interpretation) : DialogState
    /** [about] ≠ null: lendo o histórico da conversa com esse contato (o contexto fica nele, não no remetente). */
    data class AwaitingMore(val remaining: List<IncomingMessage>, val about: ResolvedContact? = null) : DialogState
    data class AwaitingRecordStart(val contact: ResolvedContact) : DialogState
    data class Recording(val contact: ResolvedContact) : DialogState
}

data class TranscriptLine(val fromUser: Boolean, val text: String)

/**
 * Orquestra a conversa (ARCHITECTURE §7): estado explícito + contexto com expiração (2 min).
 * Comandos universais valem em qualquer estado. Escritas sempre exigem contato resolvido e (por padrão) confirmação.
 */
class DialogManager(
    private val interpreter: IntentInterpreter,
    private val contacts: ContactMatcher,
    private val lexicon: LexiconProvider,
    private val speech: SpeechSynthesizer,
    private val recognizer: SpeechRecognizer,
    private val messages: MessageStore,
    private val gateway: WhatsAppGateway,
    private val aliases: AliasWriter,
    private val settings: DialogSettings,
    private val clock: () -> Long = System::currentTimeMillis,
    private val ttlMs: Long = 120_000,
    /** Fase 03: ligação atual/recente (null = recurso ausente → "ainda não consigo ver ligações"). */
    private val callInfo: (() -> br.com.assistentezap.core.CallEvent?)? = null,
    /** Fase 04: há áudio do WhatsApp tocando (STOP também o interrompe). */
    private val isAudioPlaying: () -> Boolean = { false },
    /** Problemas que impedem funções (ex.: acessibilidade desligada após atualização, KL-23). Falado 1× por sessão. */
    private val healthIssues: suspend () -> List<String> = { emptyList() },
    /** Sinal de "pode falar" ao iniciar a gravação (bipe curto + vibração; pedido do usuário 2026-12-11). */
    private val signal: () -> Unit = {},
    /** PHASE_07 item 5: mensagens que chegaram durante áudio/gravação/conversa (fila do `Announcer`). */
    private val takeQueued: () -> br.com.assistentezap.core.QueuedNotices? = { null },
    /** Memória fonética individual e uso de contatos (PHONETIC_MEMORY.md). Só recebe respostas do usuário; nunca decide. */
    private val learning: PhoneticLearning = PhoneticLearning.NONE,
) {
    private val _state = MutableStateFlow<DialogState>(DialogState.Idle)
    val state: StateFlow<DialogState> = _state.asStateFlow()
    private val _transcript = MutableStateFlow<List<TranscriptLine>>(emptyList())
    val transcript: StateFlow<List<TranscriptLine>> = _transcript.asStateFlow()

    private var selected: ResolvedContact? = null
    private var lastGroups: List<MessageGroup> = emptyList()
    /** Contatos que o usuário recusou ("não é ele") no pedido em curso: não são oferecidos de novo. */
    private val rejected = HashSet<Long>()
    /** Último "Não achei X": se o mesmo pedido for refeito e resolver um contato, X vira observação provisória (não prova). */
    private data class Miss(val raw: String, val intent: IntentType, val at: Long)
    private var lastMiss: Miss? = null
    /** Histórico lido (item 8): áudio → posição contada do fim da conversa; e os do último lote lido. */
    private var historyVoiceFromEnd: Map<String, Int> = emptyMap()
    private var historyAudios: List<Int> = emptyList()
    private var historyOf: String? = null
    private var lastActivity = clock()
    private var unknownStreak = 0
    @Volatile private var sessionActive = false

    val nextListenMode: RecognitionMode
        get() = if (_state.value is DialogState.AwaitingBody) RecognitionMode.DICTATION else RecognitionMode.COMMAND

    // ---------- sessão por voz ----------

    val isSessionActive: Boolean get() = sessionActive

    /** Uma ativação: ouve → entende → age, até STOP, silêncio repetido ou erro. */
    suspend fun runSession() {
        if (sessionActive) return
        sessionActive = true
        try { sessionLoop() } finally { sessionActive = false }
    }

    private suspend fun sessionLoop() {
        var silences = 0
        healthIssues().takeIf { it.isNotEmpty() }?.let { say(it.joinToString(" ")) }
        while (sessionActive) {
            deliverQueued()
            val ev = recognizer.listen(nextListenMode).first { it is RecognizerEvent.Final || it is RecognizerEvent.Failed }
            when (ev) {
                is RecognizerEvent.Final -> { silences = 0; handleText(ev.utterance.text) }
                is RecognizerEvent.Failed -> when (ev.reason) {
                    RecognizerFailure.NO_SPEECH -> if (++silences >= 2) sessionActive = false else say("Estou ouvindo.")
                    RecognizerFailure.FILTERED -> say(Phrases.DIDNT_UNDERSTAND)
                    RecognizerFailure.NO_MODEL, RecognizerFailure.ERROR -> {
                        say("Não consegui ouvir. Verifique o microfone e os modelos de voz."); sessionActive = false
                    }
                }
                else -> Unit
            }
        }
        if (_state.value is DialogState.Idle) selected = selected // contexto expira só por tempo
    }

    fun endSession() { sessionActive = false; speech.stop() }

    // ---------- entrada de texto (testável) ----------

    suspend fun handleText(text: String) {
        val now = clock()
        if (now - lastActivity > ttlMs) resetContext()
        lastActivity = now
        _transcript.value = (_transcript.value + TranscriptLine(true, text)).takeLast(60)
        val st = _state.value
        if (st !is DialogState.AwaitingContactConfirm && st !is DialogState.AwaitingRecipient && st !is DialogState.AwaitingChoice) rejected.clear()

        when (val s = _state.value) {
            is DialogState.AwaitingBody -> {
                val i = interpreter.interpret(text, InterpretationContext())
                val preempt = i.source == InterpretationSource.UNIVERSAL &&
                    i.intent in setOf(IntentType.CANCEL, IntentType.STOP, IntentType.HELP, IntentType.REPEAT)
                if (!preempt) { receiveBody(s.contact, text.trim()); return }
            }
            is DialogState.AwaitingRecipient -> {
                val i = interpreter.interpret(text, InterpretationContext())
                if (i.source != InterpretationSource.UNIVERSAL || i.intent !in setOf(IntentType.CANCEL, IntentType.STOP, IntentType.HELP, IntentType.REPEAT)) {
                    receiveRecipient(s, text); return
                }
            }
            is DialogState.AwaitingChoice -> {
                val i = interpreter.interpret(text, InterpretationContext())
                if (i.source != InterpretationSource.UNIVERSAL || i.intent !in setOf(IntentType.CANCEL, IntentType.STOP, IntentType.HELP, IntentType.REPEAT)) {
                    receiveChoice(s, text); return
                }
            }
            is DialogState.AwaitingContactConfirm -> {
                val i = interpreter.interpret(text, interpretationContext())
                if (i.source != InterpretationSource.UNIVERSAL && correctContact(s, text, i)) return
            }
            else -> Unit
        }
        val interp = interpreter.interpret(text, interpretationContext())
        br.com.assistentezap.diagnostics.Logger.d("Dialog", "intent=${interp.intent} conf=${"%.2f".format(interp.confidence)} estado=${_state.value::class.simpleName}")
        dispatch(interp)
    }

    private fun interpretationContext(): InterpretationContext = when (val s = _state.value) {
        is DialogState.AwaitingConfirmation, is DialogState.AwaitingMore, is DialogState.AwaitingRecordStart,
        is DialogState.AwaitingContactConfirm -> InterpretationContext(DialogMode.AWAITING_CONFIRMATION)
        is DialogState.Listing -> InterpretationContext(DialogMode.LISTING, s.groups.size)
        is DialogState.Recording -> InterpretationContext(DialogMode.RECORDING)
        else -> InterpretationContext(DialogMode.IDLE, lastGroups.size)
    }

    private fun resetContext() {
        selected = null; lastGroups = emptyList(); historyAudios = emptyList(); _state.value = DialogState.Idle
    }

    private suspend fun say(text: String): SpeechEventType {
        _transcript.value = (_transcript.value + TranscriptLine(false, text)).takeLast(60)
        return speech.speakAndWait(text)
    }

    // ---------- despacho ----------

    private suspend fun dispatch(i: Interpretation) {
        if (i.intent == IntentType.UNKNOWN) { onUnknown(); return }
        unknownStreak = 0
        // Pedido novo abandona confirmações pendentes: um "sim" depois NÃO pode disparar a ação antiga.
        val pending = _state.value
        // "Sim, manda o áudio" respondendo a "Gravar um áudio para X?" confirma; só outro contato é pedido novo.
        if (pending is DialogState.AwaitingRecordStart && i.intent == IntentType.SEND_AUDIO &&
            (i.entities.contact?.candidates?.any { it.contactId == pending.contact.id } ?: true)
        ) { startRecording(pending.contact); return }
        // "Lê as outras" respondendo a "Quer ouvir as outras?" continua a MESMA lista (teste real 2026-12-11: ia ao cache → "Nada novo.").
        if (pending is DialogState.AwaitingMore && i.intent == IntentType.READ_MESSAGES) { readMessages(pending.remaining, pending.about); return }
        if ((pending is DialogState.AwaitingRecordStart || pending is DialogState.AwaitingMore || pending is DialogState.AwaitingContactConfirm ||
                (pending is DialogState.AwaitingConfirmation && i.intent != IntentType.REPLY_TEXT)) &&
            i.source != InterpretationSource.UNIVERSAL
        ) _state.value = DialogState.Idle
        when (i.intent) {
            IntentType.STOP -> {
                speech.stop(); _state.value = DialogState.Idle; sessionActive = false
                if (isAudioPlaying()) gateway.stopVoice()
            }
            IntentType.CANCEL -> if (_state.value is DialogState.Recording) finishRecording(send = false) else {
                val had = _state.value != DialogState.Idle
                _state.value = DialogState.Idle
                say(if (had) Phrases.CANCELLED else Phrases.OK)
            }
            IntentType.REPEAT -> if (speech.repeatLast() == null) say(Phrases.DIDNT_UNDERSTAND)
            IntentType.HELP -> say(when (_state.value) {
                is DialogState.AwaitingConfirmation -> Phrases.HELP_CONFIRM
                is DialogState.Listing -> Phrases.HELP_LISTING
                else -> Phrases.HELP_IDLE
            })
            IntentType.BACK -> back()
            IntentType.CONFIRM -> confirm()
            IntentType.DENY -> deny()
            IntentType.CHECK_NEW -> checkNew()
            IntentType.READ_MESSAGES -> readAll()
            IntentType.READ_FROM_CONTACT -> withContact(i) { readFrom(it, i) }
            IntentType.SELECT_ITEM -> select(i)
            IntentType.REPLY_TEXT -> reply(i)
            IntentType.ASSIGN_ALIAS -> assignAlias(i)
            IntentType.SET_PREFERENCE -> preference(i)
            IntentType.CALL_INFO -> say(callInfoPhrase())
            IntentType.PLAY_AUDIO -> playAudio(i)
            IntentType.OPEN_CHAT -> withContact(i) { c ->
                val r = gateway.openChat(c.name)
                when (r.status) {
                    // PHASE_07 item 4: a conversa segue (o microfone capta com o WhatsApp na frente — teste real 2026-12-11).
                    OperationStatus.SUCCESS -> { selected = c; _state.value = DialogState.Idle; say(Phrases.chatOpened(c.name)) }
                    OperationStatus.UNAVAILABLE -> say(if (r.reason == "not_implemented") Phrases.NOT_AVAILABLE_YET else Phrases.A11Y_OFF)
                    else -> say(Phrases.openFailure(r.reason))
                }
            }
            IntentType.STOP_AUDIO -> {
                val r = gateway.stopVoice()
                if (r.status == OperationStatus.UNAVAILABLE) say(Phrases.NOT_AVAILABLE_YET)
                else if (r.status == OperationStatus.FAILED) say(Phrases.audioFailure(r.reason)) else say(Phrases.OK)
            }
            IntentType.SEND_AUDIO -> withContact(i) { askRecord(it) }
            IntentType.LIST_CONTACTS -> {
                val raw = i.entities.contact?.raw.orEmpty()
                say(if (raw.isBlank()) Phrases.DIDNT_UNDERSTAND else Phrases.contactsNamed(raw, contacts.withName(Normalizer.key(raw)).map { it.displayName }))
            }
            IntentType.FINISH_AUDIO -> if (_state.value is DialogState.Recording) finishRecording(send = true) else say(Phrases.NOT_RECORDING)
            IntentType.UNKNOWN -> onUnknown()
        }
    }

    private fun callInfoPhrase(): String {
        val provider = callInfo ?: return Phrases.CALLS_UNAVAILABLE
        val c = provider() ?: return Phrases.NO_CALL
        val who = c.callerName?.let { "de $it" } ?: "de número não identificado"
        return if (c.state == br.com.assistentezap.core.CallState.RINGING) "Está tocando uma ligação $who." else "A última ligação foi $who."
    }

    /**
     * Avisa ANTES de tocar (falar durante a reprodução tiraria o foco de áudio do WhatsApp) e encerra a sessão:
     * com o WhatsApp em primeiro plano o microfone do app não escuta (KL-06/09). Parar: volume ↓ ou reativar e dizer "para".
     */
    private suspend fun playAudio(i: Interpretation) {
        val ref = i.entities.contact
        val name: String? = if (ref == null) selected?.name else when (val r = resolve(ref)) {
            is Resolution.One -> { identified(ref, r.c, i.intent); r.c.name }
            is Resolution.Ambiguous -> { askChoice(listOf(r.a, r.b), i); return }
            is Resolution.Uncertain -> { askContactConfirm(r.c, i); return }
            is Resolution.NotFound -> { missed(r.raw, i.intent); _state.value = DialogState.Idle; say(Phrases.contactNotFound(r.raw)); return }
        }
        if (!gateway.supportsAudio) { say(Phrases.NOT_AVAILABLE_YET); return }
        // Logo após ler o histórico (item 8): "toca esse" / "toca o segundo" = áudios desse lote, na ordem lida.
        val o = i.entities.ordinal
        val ordinal = if (ref == null && historyAudios.isNotEmpty() && selected?.name == historyOf) {
            when {
                o == null || o == 0 -> historyAudios.last()
                o > 0 -> historyAudios.getOrNull(o - 1)
                else -> historyAudios.getOrNull(historyAudios.size + o)
            } ?: run { say(Phrases.audioFailure("no_option")); return }
        } else o
        say(Phrases.willPlay(name))
        val r = gateway.playVoice(name, ordinal)
        when (r.status) {
            OperationStatus.SUCCESS, OperationStatus.UNCONFIRMED -> { _state.value = DialogState.Idle; sessionActive = false; resumeAfterAudio = true }
            OperationStatus.UNAVAILABLE -> say(Phrases.A11Y_OFF)
            OperationStatus.FAILED -> say(Phrases.audioFailure(r.reason))
        }
    }

    // ---------- gravação de áudio (Fase 05) ----------

    private suspend fun askRecord(c: ResolvedContact) {
        if (!gateway.supportsRecording) { say(Phrases.NOT_AVAILABLE_YET); return }
        _state.value = DialogState.AwaitingRecordStart(c)
        say(Phrases.askRecord(c.name))
    }

    private suspend fun startRecording(c: ResolvedContact) {
        _state.value = DialogState.Idle
        if (say(Phrases.RECORD_HOWTO) == SpeechEventType.INTERRUPTED) return
        val r = gateway.startRecording(c.name)
        if (r.status == OperationStatus.SUCCESS) {
            _state.value = DialogState.Recording(c)
            sessionActive = false // nada é falado durante a gravação; envio/cancelamento por teclas de volume (KL-08)
            signal()
        } else {
            _state.value = DialogState.Idle
            say(if (r.status == OperationStatus.UNAVAILABLE) Phrases.A11Y_OFF else Phrases.audioFailure(r.reason))
        }
    }

    /** send=true envia; false descarta. Chamável por voz ou pelas teclas de volume. */
    suspend fun finishRecording(send: Boolean) {
        val s = _state.value as? DialogState.Recording ?: run { say(Phrases.NOT_RECORDING); return }
        val r = gateway.finishRecording(send)
        _state.value = DialogState.Idle
        when {
            !send && r.status != OperationStatus.FAILED -> say(Phrases.AUDIO_DISCARDED)
            r.status == OperationStatus.SUCCESS && r.evidence >= Evidence.E2 -> say(Phrases.audioSent(s.contact.name))
            r.status == OperationStatus.SUCCESS || r.status == OperationStatus.UNCONFIRMED -> say(Phrases.AUDIO_UNCONFIRMED)
            else -> say(Phrases.audioFailure(r.reason))
        }
    }

    /** O gateway descartou a gravação (limite de tempo). */
    suspend fun onRecordingAborted() {
        if (_state.value is DialogState.Recording) { _state.value = DialogState.Idle; say(Phrases.RECORD_ABORTED) }
    }

    val isRecording: Boolean get() = _state.value is DialogState.Recording

    /** true quando um áudio foi tocado a pedido por voz: ao terminar, a escuta deve recomeçar sozinha. */
    @Volatile var resumeAfterAudio = false

    private suspend fun sayResult(r: OperationResult, ok: String) {
        say(if (r.status == OperationStatus.UNAVAILABLE) Phrases.NOT_AVAILABLE_YET else if (r.status == OperationStatus.FAILED) Phrases.SEND_FAILED else ok)
    }

    private suspend fun onUnknown() {
        unknownStreak++
        when {
            unknownStreak == 1 -> say(Phrases.DIDNT_UNDERSTAND)
            unknownStreak == 2 -> say(Phrases.EXAMPLE)
            else -> { unknownStreak = 0; _state.value = DialogState.Idle; sessionActive = false }
        }
    }

    // ---------- confirmação / negação / voltar ----------

    private suspend fun confirm() {
        when (val s = _state.value) {
            is DialogState.AwaitingConfirmation -> send(s.draft)
            is DialogState.AwaitingMore -> readMessages(s.remaining, s.about)
            is DialogState.AwaitingRecordStart -> startRecording(s.contact)
            is DialogState.Recording -> finishRecording(send = true)
            is DialogState.AwaitingChoice -> say("Qual deles?")
            is DialogState.AwaitingContactConfirm -> {
                learnAnswer(s.contact, s.original, confirmed = true)
                _state.value = DialogState.Idle; withChosen(s.original, s.contact)?.let { dispatch(it) }
            }
            else -> say(Phrases.NOTHING_TO_CONFIRM)
        }
    }

    private suspend fun deny() {
        when (val s = _state.value) {
            is DialogState.AwaitingConfirmation -> { _state.value = DialogState.AwaitingBody(s.draft.contact); say("Tudo bem. ${Phrases.WHAT_TO_SAY}") }
            is DialogState.AwaitingMore -> { _state.value = DialogState.Idle; say(Phrases.OK) }
            is DialogState.AwaitingRecordStart -> { _state.value = DialogState.Idle; say(Phrases.CANCELLED) }
            is DialogState.Recording -> finishRecording(send = false)
            is DialogState.AwaitingContactConfirm -> if (s.original.intent == IntentType.ASSIGN_ALIAS) {
                _state.value = DialogState.Idle; say(Phrases.CANCELLED)
            } else {
                learnAnswer(s.contact, s.original, confirmed = false)
                s.contact.id?.let { rejected += it }
                _state.value = DialogState.AwaitingRecipient(s.original.copy(entities = s.original.entities.copy(contact = null)))
                say(Phrases.SAY_NAME_AGAIN)
            }
            else -> say("Ok.")
        }
    }

    private suspend fun back() {
        when (val s = _state.value) {
            is DialogState.Listing -> say(Phrases.summary(s.groups.map { it.sender to it.messages.size }))
            is DialogState.AwaitingConfirmation -> { _state.value = DialogState.AwaitingBody(s.draft.contact); say(Phrases.WHAT_TO_SAY) }
            else -> say(Phrases.NO_WHERE_BACK)
        }
    }

    // ---------- mensagens que chegaram durante uma operação (PHASE_07 item 5) ----------

    /**
     * Resumo único das mensagens da fila, que vira a lista atual ("a primeira", "responde a Maria"; "sim" lê todas).
     * Na sessão só entre turnos sem pergunta pendente; fora da sessão sempre (pergunta antiga sem ninguém ouvindo é
     * descartada — mais seguro que um "sim" tardio enviar algo). true se falou.
     */
    suspend fun deliverQueued(): Boolean {
        val s = _state.value
        if (sessionActive && s !is DialogState.Idle && s !is DialogState.Listing) return false
        val q = takeQueued() ?: return false
        val groups = group(q.messages)
        lastGroups = groups
        lastActivity = clock()
        _state.value = DialogState.AwaitingMore(q.messages)
        say(Phrases.queuedSummary(q.reason, groups.map { it.sender to it.messages.size }))
        return true
    }

    // ---------- leitura ----------

    private fun group(msgs: List<IncomingMessage>): List<MessageGroup> =
        msgs.groupBy { Normalizer.key(it.senderName) }.values.map { MessageGroup(it.first().senderName, it) }

    private suspend fun checkNew() {
        val groups = group(messages.pending())
        if (groups.isEmpty()) { say(Phrases.NOTHING_NEW); return }
        lastGroups = groups
        _state.value = DialogState.Listing(groups, 0)
        say(Phrases.summary(groups.map { it.sender to it.messages.size }))
    }

    private suspend fun readAll() {
        val pending = messages.pending()
        if (pending.isEmpty()) { say(Phrases.NOTHING_NEW); return }
        lastGroups = group(pending)
        readMessages(pending)
    }

    /**
     * Lê até [MAX_READ] mensagens seguidas; se sobrar, oferece continuar. [about] ≠ null: histórico da conversa
     * com esse contato (não é cache: nada a marcar como lido; os áudios lidos viram alvo de "toca esse/o segundo").
     */
    private suspend fun readMessages(list: List<IncomingMessage>, about: ResolvedContact? = null, max: Int = MAX_READ) {
        val batch = list.take(max)
        historyAudios = emptyList()
        for (m in batch) {
            if (say(Phrases.message(m)) == SpeechEventType.INTERRUPTED) { _state.value = DialogState.Idle; return }
        }
        if (about == null) {
            messages.markRead(batch.map { it.id })
            batch.lastOrNull()?.let { selected = resolveSender(it) }
        } else {
            selected = about
            historyOf = about.name
            historyAudios = batch.mapNotNull { historyVoiceFromEnd[it.id] }
        }
        val rest = list.drop(max)
        if (rest.isEmpty()) _state.value = DialogState.Idle
        else { _state.value = DialogState.AwaitingMore(rest, about); say(Phrases.READ_MORE) }
    }

    /**
     * PHASE_07 item 8: lê da própria conversa no WhatsApp (o cache só tem o que chegou por notificação).
     * "Últimas" = as [MAX_READ] mais recentes; "de hoje" = todas desde o separador, sem pausa.
     */
    private suspend fun readHistory(c: ResolvedContact, i: Interpretation) {
        val today = i.entities.scope == MessageScope.TODAY
        val h = gateway.readChat(c.name, today)
        selected = c
        _state.value = DialogState.Idle
        when (h.result.status) {
            OperationStatus.SUCCESS, OperationStatus.UNCONFIRMED -> Unit
            OperationStatus.UNAVAILABLE -> { say(if (h.result.reason == "not_implemented") Phrases.NOT_AVAILABLE_YET else Phrases.A11Y_OFF); return }
            OperationStatus.FAILED -> { say(Phrases.openFailure(h.result.reason)); return }
        }
        if (h.entries.isEmpty()) { say(if (today) Phrases.noMessagesToday(c.name) else Phrases.noMessagesFrom(c.name)); return }
        // Posição de cada áudio contada do fim da conversa (-1 = último): é o que `playVoice` entende.
        var voices = 0
        val fromEnd = HashMap<String, Int>()
        val all = h.entries.mapIndexed { k, e -> e.toMessage("$HISTORY_ID$k", c.name) }
        for (k in h.entries.indices.reversed()) if (h.entries[k].kind == MessageKind.VOICE) fromEnd[all[k].id] = -(++voices)
        historyVoiceFromEnd = fromEnd
        val ord = i.entities.ordinal
        val list = when {
            i.entities.scope == MessageScope.LAST || ord == -1 -> listOf(all.last())
            ord != null && ord > 0 -> listOf(all.getOrNull(ord - 1) ?: run { say(Phrases.NO_OPTION); return })
            today -> all
            else -> all.takeLast(MAX_READ)
        }
        // O que foi pedido é lido inteiro: "de hoje" parava no 5º item e perguntava (teste real 2026-12-11).
        readMessages(list, about = c, max = list.size)
    }

    private fun ChatEntry.toMessage(id: String, contactName: String) = IncomingMessage(
        id = id, chatKey = "", senderName = if (fromMe == true) Phrases.SELF_NAME else contactName,
        isGroup = false, groupName = null, kind = kind, text = text, voiceDurationSec = voiceDurationSec,
        postedAt = 0L, notifKey = null, replyAvailable = false,
    )

    private suspend fun readFrom(c: ResolvedContact, i: Interpretation) {
        var list = messages.fromSender(c.name)
        // Sem nada no cache (ou "de hoje"): lê a conversa no WhatsApp, se o gateway souber.
        if (gateway.supportsHistory && (list.isEmpty() || i.entities.scope == MessageScope.TODAY)) { readHistory(c, i); return }
        if (list.isEmpty()) { selected = c; _state.value = DialogState.Idle; say(Phrases.noMessagesFrom(c.name)); return }
        val ord = i.entities.ordinal
        if (i.entities.scope == MessageScope.LAST || ord == -1) list = listOf(list.last())
        else if (ord != null && ord > 0) {
            val pick = list.getOrNull(ord - 1) ?: run { say(Phrases.NO_OPTION); return }
            list = listOf(pick)
        }
        selected = c
        readMessages(list)
    }

    private suspend fun select(i: Interpretation) {
        val s = _state.value
        val groups = (s as? DialogState.Listing)?.groups ?: lastGroups
        if (groups.isEmpty()) { say(Phrases.NO_LIST); return }
        val ord = i.entities.ordinal ?: return
        val idx = when {
            ord == -1 -> groups.lastIndex
            ord == 0 -> ((s as? DialogState.Listing)?.index ?: -1) + 1
            else -> ord - 1
        }
        if (idx !in groups.indices) { say(Phrases.NO_OPTION); return }
        _state.value = DialogState.Listing(groups, idx)
        val g = groups[idx]
        selected = resolveSender(g.messages.first())
        readMessages(g.messages)
        // após ler, mantém a lista disponível para "a próxima"
        _state.value = if (_state.value is DialogState.AwaitingMore) _state.value else DialogState.Listing(groups, idx)
    }

    // ---------- responder ----------

    private suspend fun reply(i: Interpretation) {
        val body = i.entities.messageBody?.takeIf { it.isNotBlank() }
        val ref = i.entities.contact
        if (ref == null) {
            val ctx = selected ?: lastGroups.singleOrNull()?.let { resolveSender(it.messages.first()) }
            if (ctx == null) {
                _state.value = DialogState.AwaitingRecipient(
                    Interpretation(IntentType.REPLY_TEXT, br.com.assistentezap.core.Entities(messageBody = body), 0.9f, source = InterpretationSource.CONTEXT),
                )
                say(Phrases.WHO_TO); return
            }
            draftOrAsk(ctx, body); return
        }
        withContact(i) { draftOrAsk(it, body) }
    }

    private suspend fun draftOrAsk(c: ResolvedContact, body: String?) {
        if (body == null) { _state.value = DialogState.AwaitingBody(c); say(Phrases.WHAT_TO_SAY); return }
        val draft = ReplyDraft(c, cleanBody(body))
        if (settings.confirmBeforeSend()) {
            _state.value = DialogState.AwaitingConfirmation(draft)
            say(Phrases.confirmSend(c.name, draft.body))
        } else send(draft)
    }

    /** O ASR costuma terminar frases com ponto; em mensagens curtas isso soa artificial. Mantém ? e !. */
    private fun cleanBody(b: String): String = b.trim().trimEnd('.').trim()

    private suspend fun receiveBody(c: ResolvedContact, body: String) { draftOrAsk(c, body) }

    private suspend fun receiveRecipient(s: DialogState.AwaitingRecipient, text: String) {
        val cands = contacts.resolve(Normalizer.key(text))
        val tokens = Normalizer.normalize(text).tokens
        val self = cands.isEmpty() && tokens.any { it in setOf("voce", "mim", "eu") }
        val ref = if (self) ContactRef(Phrases.SELF_NAME, listOf(ContactCandidate(ContactCandidate.SELF_ID, 1f))) else ContactRef(text, cands)
        _state.value = DialogState.Idle
        // Continua o MESMO pedido (bug real de 2026-12-11: "enviar um áudio" → "Para quem?" virava resposta de texto).
        dispatch(s.original.copy(entities = s.original.entities.copy(contact = ref)))
    }

    private suspend fun send(d: ReplyDraft) {
        val r = gateway.reply(d.contact.chatKey, d.contact.name, d.body)
        when {
            r.status == OperationStatus.SUCCESS && r.evidence >= Evidence.E2 -> { _state.value = DialogState.Idle; selected = d.contact; say(Phrases.sent(d.contact.name)) }
            r.status == OperationStatus.SUCCESS || r.status == OperationStatus.UNCONFIRMED -> { _state.value = DialogState.Idle; say(Phrases.SEND_UNCONFIRMED) }
            // Acessibilidade desligada ≠ "não sei fazer isso" (teste real 2026-12-11: o serviço estava desligado e o app disse "Ainda não sei fazer isso").
            r.status == OperationStatus.UNAVAILABLE -> { _state.value = DialogState.Idle; say(if (r.reason == "not_implemented") Phrases.NOT_AVAILABLE_YET else Phrases.A11Y_OFF) }
            else -> { _state.value = DialogState.AwaitingConfirmation(d); say(Phrases.SEND_FAILED) }
        }
    }

    // ---------- apelidos e preferências ----------

    private suspend fun assignAlias(i: Interpretation) {
        val alias = i.entities.contact?.raw?.trim().orEmpty()
        val target = i.entities.aliasTarget
        if (alias.isEmpty() || target == null) { say(Phrases.DIDNT_UNDERSTAND); return }
        when (val r = resolve(target)) {
            // Só contatos da agenda guardam apelido (ids ≤ 0 = conversa própria ou remetente fora da agenda: o apelido se perderia).
            is Resolution.One -> {
                val id = r.c.id?.takeIf { it > 0 } ?: run { say(Phrases.ALIAS_NEEDS_CONTACT); return }
                aliases.saveAlias(alias, id); say(Phrases.contactSaved(alias, r.c.name))
            }
            is Resolution.Ambiguous -> askChoice(listOf(r.a, r.b), i)
            is Resolution.Uncertain -> askContactConfirm(r.c, i)
            is Resolution.NotFound -> say(Phrases.contactNotFound(r.raw))
        }
    }

    private suspend fun preference(i: Interpretation) {
        val p = i.entities.preference ?: return
        when (p.key to p.value) {
            "rate" to "faster" -> { settings.adjustRate(+0.15f); say(Phrases.rateChanged(true)) }
            "rate" to "slower" -> { settings.adjustRate(-0.15f); say(Phrases.rateChanged(false)) }
            "volume" to "up" -> { settings.adjustVolume(+0.15f); say(Phrases.volumeChanged(true)) }
            "volume" to "down" -> { settings.adjustVolume(-0.15f); say(Phrases.volumeChanged(false)) }
        }
    }

    // ---------- resolução de contato / desambiguação ----------

    private sealed interface Resolution {
        data class One(val c: ResolvedContact) : Resolution
        data class Ambiguous(val a: ResolvedContact, val b: ResolvedContact) : Resolution
        /** Só parecido (pronúncia, sobrenome): exige confirmação antes de qualquer ação. */
        data class Uncertain(val c: ResolvedContact) : Resolution
        data class NotFound(val raw: String) : Resolution
    }

    private fun nameOf(id: Long): String? =
        if (id == ContactCandidate.SELF_ID) Phrases.SELF_NAME else lexicon.entries().firstOrNull { it.contactId == id }?.displayName

    private fun resolve(ref: ContactRef): Resolution {
        val cands = ref.candidates.filter { it.score >= MIN_CONTACT_SCORE && it.contactId !in rejected }
        val top = cands.firstOrNull() ?: return announced(ref) ?: Resolution.NotFound(ref.raw)
        val second = cands.drop(1).firstOrNull { it.contactId != top.contactId }
        val a = ResolvedContact(top.contactId, nameOf(top.contactId) ?: ref.raw)
        if (second != null && top.score < EXACT_SCORE && top.score - second.score < AMBIGUITY_GAP) {
            return announced(ref) ?: Resolution.Ambiguous(a, ResolvedContact(second.contactId, nameOf(second.contactId) ?: ref.raw))
        }
        // Variante aprendida nunca autoriza sozinha: sempre "Você quis dizer X?" (a nota já fica < 0,9; esta é a trava explícita).
        return if (top.score >= CERTAIN_SCORE && !top.learned) Resolution.One(a) else announced(ref) ?: Resolution.Uncertain(a)
    }

    /**
     * Nomes que o assistente acabou de anunciar (resumo, leitura, conversa atual) têm preferência quando a resolução normal
     * não é certa: "Camilla Set Novo" logo após "três de Camila CTF Novo" pergunta por Camila CTF Novo, não por outra
     * Camila nem "Não achei" (teste real 2026-12-11). Abaixo de [EXACT_SCORE] sempre pergunta antes de agir.
     */
    private fun announced(ref: ContactRef): Resolution? {
        if (ref.raw.isBlank()) return null
        val keys = (lastGroups.map { it.sender } + listOfNotNull(selected?.name)).mapTo(HashSet()) { Normalizer.key(it) }
        if (keys.isEmpty()) return null
        val spoken = Normalizer.key(ref.raw)
        val (e, score) = lexicon.entries()
            .filter { Normalizer.key(it.displayName) in keys && it.contactId !in rejected }
            .map { it to contacts.looseScore(spoken, it) }
            .maxByOrNull { it.second } ?: return null
        if (score < ANNOUNCED_MIN_SCORE) return null
        val c = ResolvedContact(e.contactId, e.displayName)
        return if (score >= EXACT_SCORE) Resolution.One(c) else Resolution.Uncertain(c)
    }

    private suspend fun withContact(i: Interpretation, block: suspend (ResolvedContact) -> Unit) {
        val ref = i.entities.contact
        if (ref == null) {
            val ctx = selected
            if (ctx != null) { block(ctx); return }
            _state.value = DialogState.AwaitingRecipient(i)
            say(Phrases.WHO_TO); return
        }
        when (val r = resolve(ref)) {
            is Resolution.One -> { identified(ref, r.c, i.intent); block(r.c) }
            is Resolution.Ambiguous -> askChoice(listOf(r.a, r.b), i)
            is Resolution.Uncertain -> askContactConfirm(r.c, i)
            is Resolution.NotFound -> { missed(r.raw, i.intent); _state.value = DialogState.Idle; say(Phrases.contactNotFound(r.raw)) }
        }
    }

    // ---------- memória fonética: o diálogo só informa o que o usuário respondeu ----------

    private fun missed(raw: String, intent: IntentType) { lastMiss = raw.takeIf { it.isNotBlank() }?.let { Miss(it, intent, clock()) } }

    /** O usuário identificou [c] neste pedido: uso do contato (só ordena) e, se refez um pedido que falhou, observação provisória. */
    private suspend fun identified(ref: ContactRef, c: ResolvedContact, intent: IntentType) {
        val id = c.id ?: return
        learning.contactUsed(id)
        val miss = lastMiss ?: return
        lastMiss = null
        if (miss.intent == intent && clock() - miss.at <= RETRY_WINDOW_MS && Normalizer.key(miss.raw) != Normalizer.key(ref.raw)) {
            learning.record(PhoneticEvidence.RETRY_RESOLVED, miss.raw, id, intent = intent)
        }
    }

    /** "Sim"/"não" a "Você quis dizer [c]?" para o trecho que o usuário disse no pedido [original]. */
    private suspend fun learnAnswer(c: ResolvedContact, original: Interpretation, confirmed: Boolean) {
        if (original.intent == IntentType.ASSIGN_ALIAS) return
        val id = c.id ?: return
        val heard = original.entities.contact?.raw?.takeIf { it.isNotBlank() } ?: return
        learning.record(if (confirmed) PhoneticEvidence.CONFIRMED else PhoneticEvidence.DENIED, heard, id, isLearnedMatch(heard, id), original.intent)
    }

    /** "Não, Y": só vira correção se Y foi identificado sem a memória (nome cadastrado, nota ≥ 0,9, sem empate próximo). */
    private suspend fun learnCorrection(original: Interpretation, cands: List<ContactCandidate>) {
        if (original.intent == IntentType.ASSIGN_ALIAS) return
        val heard = original.entities.contact?.raw?.takeIf { it.isNotBlank() } ?: return
        val top = cands.firstOrNull() ?: return
        val second = cands.getOrNull(1)
        if (top.score >= CERTAIN_SCORE && !top.learned && (second == null || top.score - second.score >= AMBIGUITY_GAP)) {
            learning.record(PhoneticEvidence.CORRECTED_TO, heard, top.contactId, false, original.intent)
        }
    }

    /** A proposta de [id] para [heard] veio de uma variante aprendida? (aceitá-la não pode reforçar a própria variante) */
    private fun isLearnedMatch(heard: String, id: Long) =
        contacts.resolve(Normalizer.key(heard)).firstOrNull { it.contactId == id }?.learned == true

    private suspend fun askContactConfirm(c: ResolvedContact, original: Interpretation) {
        _state.value = DialogState.AwaitingContactConfirm(c, original)
        say(Phrases.confirmContact(c.name))
    }

    /**
     * "Não, Natan", "não, é o Natan" ou só "Natan" respondendo a "Você quis dizer X?" (teste real 2026-12-11):
     * refaz o MESMO pedido com o nome novo, sem o contato recusado (o ASR repetir "Natã" vira "Não achei Natã").
     * Nome sem "não" só conta se casar com algum contato; senão segue o fluxo normal ("Não entendi").
     */
    private suspend fun correctContact(s: DialogState.AwaitingContactConfirm, text: String, i: Interpretation): Boolean {
        val n = Normalizer.normalize(text)
        val t = n.tokens
        val denied = t.firstOrNull() == "nao"
        if (!denied && i.intent != IntentType.UNKNOWN) return false
        var from = if (denied) 1 else 0
        while (from < t.size && t[from] in CORRECTION_FILLERS) from++
        if (t.size - from !in 1..3) return false
        val name = n.original(from, t.size).trim().trimEnd('.', ',', '!', '?', ';', ':')
        val cands = contacts.resolve(Normalizer.key(name)).filter { it.contactId != s.contact.id }
        if (!denied && cands.none { it.score >= MIN_CONTACT_SCORE }) return false
        learnAnswer(s.contact, s.original, confirmed = false) // o recusado perde a associação, se havia
        if (denied) learnCorrection(s.original, cands)
        s.contact.id?.let { rejected += it }
        _state.value = DialogState.Idle
        val ref = ContactRef(name, cands)
        val e = s.original.entities
        dispatch(s.original.copy(entities = if (s.original.intent == IntentType.ASSIGN_ALIAS) e.copy(aliasTarget = ref) else e.copy(contact = ref)))
        return true
    }

    /** O pedido original com o contato escolhido/confirmado (nota 1 → resolve como certo). */
    private fun withChosen(original: Interpretation, c: ResolvedContact): Interpretation? {
        val chosen = ContactRef(c.name, listOf(ContactCandidate(c.id ?: return null, 1f)))
        return if (original.intent == IntentType.ASSIGN_ALIAS) original.copy(entities = original.entities.copy(aliasTarget = chosen))
        else original.copy(entities = original.entities.copy(contact = chosen))
    }

    private suspend fun askChoice(options: List<ResolvedContact>, original: Interpretation, tries: Int = 0) {
        _state.value = DialogState.AwaitingChoice(options, original, tries)
        say(Phrases.askWhich(options[0].name, options[1].name))
    }

    private suspend fun receiveChoice(s: DialogState.AwaitingChoice, text: String) {
        val tokens = Normalizer.normalize(text).tokens
        var pick: ResolvedContact? = tokens.firstNotNullOfOrNull { Lexicon.ORDINALS[it] }?.let { s.options.getOrNull(if (it == -1) s.options.lastIndex else it - 1) }
        if (pick == null) {
            val ids = s.options.mapNotNull { it.id }.toSet()
            val best = contacts.resolve(Normalizer.key(text)).firstOrNull { it.contactId in ids }
            pick = best?.let { b -> s.options.first { it.id == b.contactId } }
        }
        if (pick == null) {
            if (s.tries >= 1) { _state.value = DialogState.Idle; say(Phrases.CANCELLED); return }
            askChoice(s.options, s.original, s.tries + 1); return
        }
        _state.value = DialogState.Idle
        s.options.forEach { learnAnswer(it, s.original, confirmed = it === pick) }
        dispatch(withChosen(s.original, pick) ?: return)
    }

    private fun resolveSender(m: IncomingMessage): ResolvedContact {
        val c = contacts.resolve(Normalizer.key(m.senderName)).firstOrNull()?.takeIf { it.score >= 0.85f }
        return ResolvedContact(c?.contactId, c?.let { nameOf(it.contactId) } ?: m.senderName, m.chatKey)
    }

    companion object {
        const val MAX_READ = 5
        /** Refazer o mesmo pedido até este tempo depois de um "Não achei" liga as duas falas (observação provisória). */
        const val RETRY_WINDOW_MS = 60_000L
        private const val HISTORY_ID = "chat:"
        const val MIN_CONTACT_SCORE = 0.7f
        const val AMBIGUITY_GAP = 0.1f
        const val EXACT_SCORE = 0.99f
        /** Nome completo, apelido ou primeiro nome (0,9); abaixo disso é só parecido e pede confirmação. */
        const val CERTAIN_SCORE = 0.9f
        /** Mínimo para preferir um nome recém-anunciado (sempre com confirmação). */
        const val ANNOUNCED_MIN_SCORE = 0.6f
        private val CORRECTION_FILLERS = setOf("e", "o", "a", "eu", "quis", "quero", "dizer", "falei", "disse", "era")
    }
}
