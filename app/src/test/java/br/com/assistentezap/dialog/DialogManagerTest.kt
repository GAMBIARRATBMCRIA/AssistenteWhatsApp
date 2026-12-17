package br.com.assistentezap.dialog

import br.com.assistentezap.core.Evidence
import br.com.assistentezap.core.IncomingMessage
import br.com.assistentezap.core.MessageKind
import br.com.assistentezap.core.OperationResult
import br.com.assistentezap.core.OperationStatus
import br.com.assistentezap.nlu.ContactMatcher
import br.com.assistentezap.nlu.LexiconEntry
import br.com.assistentezap.nlu.LexiconProvider
import br.com.assistentezap.nlu.Normalizer
import br.com.assistentezap.nlu.RuleBasedInterpreter
import br.com.assistentezap.notifications.MessageStore
import br.com.assistentezap.nlu.LearnedVariant
import br.com.assistentezap.nlu.PersonalSignals
import br.com.assistentezap.personalization.AliasWriter
import br.com.assistentezap.personalization.InMemoryPhoneticStore
import br.com.assistentezap.personalization.PhoneticLearning
import br.com.assistentezap.personalization.PhoneticMemory
import br.com.assistentezap.voice.asr.RecognizerEvent
import br.com.assistentezap.voice.asr.SpeechRecognizer
import br.com.assistentezap.voice.tts.SpeechEvent
import br.com.assistentezap.voice.tts.SpeechEventType
import br.com.assistentezap.voice.tts.SpeechPriority
import br.com.assistentezap.voice.tts.SpeechSynthesizer
import br.com.assistentezap.whatsapp.WhatsAppGateway
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

private class FakeSpeech : SpeechSynthesizer {
    val said = ArrayList<String>()
    var stopped = 0
    override val events: SharedFlow<SpeechEvent> = MutableSharedFlow()
    override val isSpeaking: StateFlow<Boolean> = MutableStateFlow(false)
    override fun speak(text: String, priority: SpeechPriority): Long { said += text; return said.size.toLong() }
    override suspend fun speakAndWait(text: String, priority: SpeechPriority): SpeechEventType { said += text; return SpeechEventType.DONE }
    override fun stop() { stopped++ }
    override fun repeatLast(): Long? = said.lastOrNull()?.let { speak(it) }
}

private class FakeStore(var msgs: List<IncomingMessage>) : MessageStore {
    val read = ArrayList<String>()
    override suspend fun pending() = msgs.filter { it.id !in read }
    override suspend fun fromSender(displayName: String) =
        pending().filter { Normalizer.key(it.senderName) == Normalizer.key(displayName) }
    override suspend fun markRead(ids: List<String>) { read += ids }
}

private class FakeGateway(var result: OperationResult = OperationResult(OperationStatus.SUCCESS, Evidence.E2)) : WhatsAppGateway {
    val sent = ArrayList<Pair<String, String>>()
    override suspend fun reply(chatKey: String?, contactName: String, text: String): OperationResult { sent += contactName to text; return result }
}

private class RecGateway : WhatsAppGateway {
    override val supportsRecording = true
    val calls = ArrayList<String>()
    var startResult = OperationResult(OperationStatus.SUCCESS, Evidence.E2, "locked")
    var finishResult = OperationResult(OperationStatus.SUCCESS, Evidence.E2, "sent")
    override suspend fun startRecording(contactName: String): OperationResult { calls += "start:$contactName"; return startResult }
    override suspend fun finishRecording(send: Boolean): OperationResult { calls += "finish:$send"; return finishResult }
}

private class FakeAliases : AliasWriter {
    val saved = ArrayList<Pair<String, Long>>()
    override suspend fun saveAlias(alias: String, contactId: Long) { saved += alias to contactId }
}

private class FakeSettings(var confirm: Boolean = true) : DialogSettings {
    var rate = 0f; var volume = 0f
    override suspend fun confirmBeforeSend() = confirm
    override suspend fun adjustRate(delta: Float): Float { rate += delta; return rate }
    override suspend fun adjustVolume(delta: Float): Float { volume += delta; return volume }
}

private object NoRecognizer : SpeechRecognizer {
    override fun listen(mode: br.com.assistentezap.core.RecognitionMode): Flow<RecognizerEvent> = emptyFlow()
}

private fun msg(id: String, from: String, text: String?, kind: MessageKind = MessageKind.TEXT) =
    IncomingMessage(id, "chat-$from", from, false, null, kind, text, null, 0L, null, true)

class DialogManagerTest {
    private val demo = listOf(msg("1", "Maria", "Oi, tudo bem?"), msg("2", "Maria", "Você vai amanhã?"), msg("3", "João", "Estou chegando"))
    private var now = 1_000_000L

    private class Rig(
        val speech: FakeSpeech, val store: FakeStore, val gw: FakeGateway, val aliases: FakeAliases, val settings: FakeSettings, val dm: DialogManager,
        val memory: PhoneticMemory? = null,
    )

    private fun rig(
        entries: List<LexiconEntry> = listOf(LexiconEntry(1, "Maria"), LexiconEntry(2, "João"), LexiconEntry(3, "Ana", listOf("Mainha"))),
        msgs: List<IncomingMessage> = demo,
        call: (() -> br.com.assistentezap.core.CallEvent?)? = null,
        /** Liga a memória fonética real (armazenamento em memória), ligada ao matcher e ao diálogo. */
        withMemory: Boolean = false,
    ): Rig {
        val lex = object : LexiconProvider { override fun entries() = entries }
        val mem = if (withMemory) PhoneticMemory(InMemoryPhoneticStore(), lex, clock = { now }) else null
        val m = ContactMatcher(lex, mem ?: PersonalSignals.NONE)
        val speech = FakeSpeech(); val store = FakeStore(msgs); val gw = FakeGateway(); val al = FakeAliases(); val st = FakeSettings()
        val dm = DialogManager(RuleBasedInterpreter(m), m, lex, speech, NoRecognizer, store, gw, al, st, clock = { now }, callInfo = call,
            learning = mem ?: PhoneticLearning.NONE)
        return Rig(speech, store, gw, al, st, dm, mem)
    }

    private fun Rig.run(vararg utterances: String) = runBlocking { utterances.forEach { dm.handleText(it) } }

    @Test fun masterExample_summary_select_reply_confirm_send() {
        val r = rig()
        r.run("Quero saber o que chegou.", "A segunda.", "Responde que estou esperando.", "Pode enviar.")
        assertEquals("Você tem três mensagens: duas de Maria e uma de João.", r.speech.said[0])
        assertEquals("João enviou: Estou chegando.", r.speech.said[1])
        assertEquals("Enviar mensagem escrita para João: Estou esperando?", r.speech.said[2])
        assertEquals(listOf("João" to "Estou esperando"), r.gw.sent)
        assertEquals("Enviada para João.", r.speech.said[3])
        assertEquals(DialogState.Idle, r.dm.state.value)
    }

    @Test fun neverSendsWithoutConfirmation() {
        val r = rig()
        r.run("Responde para Maria que estou chegando.")
        assertTrue(r.gw.sent.isEmpty())
        assertTrue(r.dm.state.value is DialogState.AwaitingConfirmation)
        r.run("Cancela")
        assertTrue(r.gw.sent.isEmpty())
        assertEquals(DialogState.Idle, r.dm.state.value)
    }

    // Teste real 2026-12-11: "Envie uma mensagem para X" / "Envio mensagem para X dizendo bom dia" liam o histórico em vez de enviar.
    @Test fun sendTextWithoutBody_asksWhatToSay_thenConfirmsAndSends() {
        val r = rig()
        r.run("Envie uma mensagem para a Maria.")
        assertEquals(Phrases.WHAT_TO_SAY, r.speech.said.last())
        assertTrue(r.dm.state.value is DialogState.AwaitingBody)
        r.run("Bom dia")
        assertTrue(r.gw.sent.isEmpty())
        r.run("Sim")
        assertEquals(listOf("Maria" to "Bom dia"), r.gw.sent)
    }

    @Test fun sendTextWithBodyInTheSameSentence_confirmsBeforeSending() {
        val r = rig()
        r.run("Envio mensagem para Maria dizendo bom dia.")
        assertTrue(r.gw.sent.isEmpty())
        assertEquals("Enviar mensagem escrita para Maria: Bom dia?", r.speech.said.last())
        r.run("Pode enviar")
        assertEquals(listOf("Maria" to "Bom dia"), r.gw.sent)
    }

    // Teste real 2026-12-11: serviço de acessibilidade desligado → "Ainda não sei fazer isso" (enganoso).
    @Test fun send_withAccessibilityOff_saysSoInsteadOfNotImplemented() {
        val r = rig()
        r.gw.result = OperationResult(OperationStatus.UNAVAILABLE, Evidence.E0, "a11y_off")
        r.run("Responde para Maria que estou chegando.", "Sim")
        assertEquals(Phrases.A11Y_OFF, r.speech.said.last())
        r.gw.result = OperationResult(OperationStatus.UNAVAILABLE, Evidence.E0, "not_implemented")
        r.run("Responde para Maria que estou chegando.", "Sim")
        assertEquals(Phrases.NOT_AVAILABLE_YET, r.speech.said.last())
    }

    @Test fun deny_asksNewBody_thenSendsAfterConfirm() {
        val r = rig()
        r.run("Responde para Maria que estou chegando.", "Não.", "Vou mais tarde", "Sim")
        assertEquals(listOf("Maria" to "Vou mais tarde"), r.gw.sent)
    }

    @Test fun bodyThatLooksLikeUniversalIsStillBody() {
        val r = rig()
        r.run("Responde para Maria", "Sim.", "Pode enviar")
        assertEquals(listOf("Maria" to "Sim"), r.gw.sent)
    }

    @Test fun ambiguousContact_asksAndResolvesByOrdinal() {
        val r = rig(listOf(LexiconEntry(1, "Maria Silva"), LexiconEntry(2, "Maria Souza")), emptyList())
        r.run("Responde para Maria que está ok.")
        assertEquals("Maria Silva ou Maria Souza?", r.speech.said[0])
        r.run("A segunda.", "Pode enviar")
        assertEquals(listOf("Maria Souza" to "Está ok"), r.gw.sent)
    }

    @Test fun exactNameBeatsLongerName() {
        val r = rig(listOf(LexiconEntry(1, "Ana"), LexiconEntry(2, "Ana Paula")), emptyList())
        r.run("Responde para Ana que sim.")
        assertEquals("Enviar mensagem escrita para Ana: Sim?", r.speech.said[0])
    }

    @Test fun universalsWorkInEveryState() {
        val r = rig()
        for (setup in listOf(
            emptyList(), listOf("Tem mensagem nova?"), listOf("Responde para Maria que ok"), listOf("Responde para Maria"), listOf("Responde que sim"),
        )) {
            r.run(*setup.toTypedArray(), "Cancela")
            assertEquals("estado após cancelar (setup=$setup)", DialogState.Idle, r.dm.state.value)
        }
        r.run("Tem mensagem nova?", "Para")
        assertEquals(DialogState.Idle, r.dm.state.value)
        assertTrue(r.speech.stopped > 0)
    }

    @Test fun confirmWithoutPendingDoesNothing() {
        val r = rig()
        r.run("Pode enviar")
        assertEquals(Phrases.NOTHING_TO_CONFIRM, r.speech.said.last())
        assertTrue(r.gw.sent.isEmpty())
    }

    @Test fun contextExpiresAfterTtl() {
        val r = rig()
        r.run("Lê as mensagens da Maria")
        now += 121_000
        r.run("Responde que sim")
        assertEquals(Phrases.WHO_TO, r.speech.said.last())
    }

    @Test fun contextKeptWithinTtl_replyGoesToLastReadContact() {
        val r = rig()
        r.run("Lê as mensagens da Maria", "Responde que sim")
        assertEquals("Enviar mensagem escrita para Maria: Sim?", r.speech.said.last())
    }

    @Test fun unknownThreeTimesEndsSession() {
        val r = rig()
        r.run("Qual a previsão do tempo?")
        assertEquals(Phrases.DIDNT_UNDERSTAND, r.speech.said.last())
        r.run("Bom dia")
        assertEquals(Phrases.EXAMPLE, r.speech.said.last())
    }

    @Test fun failedSend_keepsDraftForRetry_unconfirmedIsHonest() {
        val r = rig()
        r.gw.result = OperationResult(OperationStatus.FAILED, Evidence.E0, "x")
        r.run("Responde para Maria que oi", "Sim")
        assertEquals(Phrases.SEND_FAILED, r.speech.said.last())
        assertTrue(r.dm.state.value is DialogState.AwaitingConfirmation)
        r.gw.result = OperationResult(OperationStatus.UNCONFIRMED, Evidence.E1)
        r.run("Sim")
        assertEquals(Phrases.SEND_UNCONFIRMED, r.speech.said.last())
    }

    @Test fun e1SuccessIsNotAnnouncedAsSent() {
        val r = rig()
        r.gw.result = OperationResult(OperationStatus.SUCCESS, Evidence.E1)
        r.run("Responde para Maria que oi", "Sim")
        assertEquals(Phrases.SEND_UNCONFIRMED, r.speech.said.last())
    }

    @Test fun aliasAssignmentIsSavedAndSpoken() {
        val r = rig()
        r.run("Mainha é Ana.")
        assertEquals(listOf("Mainha" to 3L), r.aliases.saved)
        assertEquals("Certo, Mainha é Ana.", r.speech.said.last())
    }

    @Test fun preferenceChangesSettings() {
        val r = rig()
        r.run("Fala mais devagar.", "Mais alto")
        assertTrue(r.settings.rate < 0)
        assertTrue(r.settings.volume > 0)
    }

    @Test fun readingMarksAsReadAndLimitsBatch() {
        val many = (1..7).map { msg("m$it", "Maria", "texto $it") }
        val r = rig(msgs = many)
        r.run("Lê as mensagens")
        assertEquals(5, r.store.read.size)
        assertEquals(Phrases.READ_MORE, r.speech.said.last())
        r.run("Sim")
        assertEquals(7, r.store.read.size)
    }

    // Teste real 2026-12-11: "lê as outras" depois de "Quer ouvir as outras?" ia ao cache e dizia "Nada novo.".
    @Test fun readTheOthersContinuesTheSameList() {
        val many = (1..7).map { msg("m$it", "Maria", "texto $it") }
        val r = rig(msgs = many)
        r.run("Lê as mensagens")
        assertEquals(Phrases.READ_MORE, r.speech.said.last())
        r.run("Lê as outras")
        assertEquals(7, r.store.read.size)
        assertEquals("Maria enviou: texto 7.", r.speech.said.last())
    }

    @Test fun nonTextMessagesAreAnnouncedByKind() {
        val r = rig(msgs = listOf(msg("a", "Maria", null, MessageKind.VOICE), msg("b", "João", null, MessageKind.IMAGE)))
        r.run("Lê as mensagens")
        assertEquals("Maria enviou um áudio.", r.speech.said[0])
        assertEquals("João enviou uma foto.", r.speech.said[1])
    }

    @Test fun audioFeaturesReportUnavailableInPhase02() {
        val r = rig()
        r.run("Toca o último áudio")
        assertEquals(Phrases.NOT_AVAILABLE_YET, r.speech.said.last())
        assertFalse(r.gw.sent.isNotEmpty())
    }

    @Test fun callInfo_withoutProviderSaysUnavailable_withProviderReportsCaller() {
        val none = rig(); none.run("Quem está ligando?")
        assertEquals(Phrases.CALLS_UNAVAILABLE, none.speech.said.last())
        val ev = br.com.assistentezap.core.CallEvent("Maria", false, "com.whatsapp", br.com.assistentezap.core.CallState.RINGING, 0L)
        val ringing = rig(call = { ev }); ringing.run("Quem está ligando?")
        assertEquals("Está tocando uma ligação de Maria.", ringing.speech.said.last())
        val idle = rig(call = { null }); idle.run("Quem ligou?")
        assertEquals(Phrases.NO_CALL, idle.speech.said.last())
        val numberOnly = rig(call = { ev.copy(callerName = null, isNumberOnly = true, state = br.com.assistentezap.core.CallState.ENDED) }); numberOnly.run("Quem ligou?")
        assertEquals("A última ligação foi de número não identificado.", numberOnly.speech.said.last())
    }

    @Test fun ordinalWithContactReadsOnlyThatMessage() {
        val r = rig()
        r.run("Reproduz a segunda mensagem da Maria")
        assertEquals(listOf("Maria enviou: Você vai amanhã?"), r.speech.said)
    }

    private fun recRig(gw: RecGateway = RecGateway()): Triple<DialogManager, FakeSpeech, Pair<RecGateway, IntArray>> {
        val lex = object : LexiconProvider { override fun entries() = listOf(LexiconEntry(1, "Maria"), LexiconEntry(2, "João")) }
        val m = ContactMatcher(lex)
        val speech = FakeSpeech(); val pulses = IntArray(1)
        val dm = DialogManager(RuleBasedInterpreter(m), m, lex, speech, NoRecognizer, FakeStore(emptyList()), gw, FakeAliases(), FakeSettings(), clock = { now }, signal = { pulses[0]++ })
        return Triple(dm, speech, gw to pulses)
    }

    @Test fun audioFlow_confirmRecipient_thenRecording_thenVolumeSendsOrVoiceCancels() = runBlocking {
        val (dm, speech, g) = recRig()
        dm.handleText("Manda um áudio pra Maria")
        assertEquals("Gravar um áudio para Maria? Diga sim.", speech.said.last())
        assertTrue("não grava antes de confirmar", g.first.calls.isEmpty())
        dm.handleText("Sim")
        assertEquals(Phrases.RECORD_HOWTO, speech.said.last()) // instruções ANTES do bipe, nunca durante a gravação
        assertEquals(listOf("start:Maria"), g.first.calls); assertEquals(1, g.second[0]); assertTrue(dm.state.value is DialogState.Recording)
        val said = speech.said.size
        dm.finishRecording(send = true)
        assertEquals(listOf("start:Maria", "finish:true"), g.first.calls)
        assertEquals("Áudio enviado para Maria.", speech.said.last()); assertEquals(DialogState.Idle, dm.state.value)
        assertEquals(said + 1, speech.said.size)

        dm.handleText("Manda um áudio pra Maria"); dm.handleText("Sim")
        dm.handleText("Cancela")
        assertEquals("finish:false", g.first.calls.last()); assertEquals(Phrases.AUDIO_DISCARDED, speech.said.last())
    }

    /** Teste real 2026-12-11: respostas naturais a "Gravar um áudio para X?" repetiam a pergunta em laço. */
    @Test fun audioFlow_naturalAnswersStartTheRecording() = runBlocking {
        for (answer in listOf("Grava", "Pode gravar", "Sim, quero", "Pode começar", "Sim, manda o áudio", "Sim, grava o áudio para a Maria")) {
            val (dm, _, g) = recRig()
            dm.handleText("Manda um áudio pra Maria"); dm.handleText(answer)
            assertEquals(answer, listOf("start:Maria"), g.first.calls)
            assertTrue(answer, dm.state.value is DialogState.Recording)
        }
        val (dm, speech, g) = recRig()
        dm.handleText("Manda um áudio pra Maria"); dm.handleText("Manda um áudio pro João")
        assertTrue("outro contato é pedido novo, não confirmação", g.first.calls.isEmpty())
        assertTrue(speech.said.last().startsWith("Gravar um áudio para João?"))
    }

    @Test fun audioFlow_declineNeverStarts_andUnconfirmedSendIsHonest() = runBlocking {
        val (dm, speech, g) = recRig()
        dm.handleText("Manda um áudio pra João"); dm.handleText("Não")
        assertTrue(g.first.calls.isEmpty()); assertEquals(DialogState.Idle, dm.state.value)
        g.first.finishResult = OperationResult(OperationStatus.UNCONFIRMED, Evidence.E1, "clicked")
        dm.handleText("Manda um áudio pra João"); dm.handleText("Sim"); dm.finishRecording(true)
        assertEquals(Phrases.AUDIO_UNCONFIRMED, speech.said.last())
    }

    @Test fun audioFlow_failedStartDoesNotEnterRecording_andWatchdogAbort() = runBlocking {
        val (dm, speech, g) = recRig()
        g.first.startResult = OperationResult(OperationStatus.FAILED, Evidence.E0, "locked")
        dm.handleText("Manda um áudio pra Maria"); dm.handleText("Sim")
        assertEquals(DialogState.Idle, dm.state.value); assertEquals("Desbloqueie o celular para eu continuar.", speech.said.last())
        g.first.startResult = OperationResult(OperationStatus.SUCCESS, Evidence.E2, "locked")
        dm.handleText("Manda um áudio pra Maria"); dm.handleText("Sim")
        dm.onRecordingAborted()
        assertEquals(Phrases.RECORD_ABORTED, speech.said.last()); assertEquals(DialogState.Idle, dm.state.value)
    }

    @Test fun openChatSpeaksAndHealthCheckWarnsOncePerSession() = runBlocking {
        val gw = object : WhatsAppGateway {
            val opened = ArrayList<String>()
            override suspend fun openChat(contactName: String): OperationResult { opened += contactName; return OperationResult(OperationStatus.SUCCESS, Evidence.E2, "search") }
        }
        val lex = object : LexiconProvider { override fun entries() = listOf(LexiconEntry(1, "Maria")) }
        val m = ContactMatcher(lex); val speech = FakeSpeech()
        val events = listOf(RecognizerEvent.Final(br.com.assistentezap.core.Utterance("Abre a conversa da Maria", br.com.assistentezap.core.RecognitionMode.COMMAND, null, 1000, 0)))
        val rec = object : SpeechRecognizer {
            var i = 0
            override fun listen(mode: br.com.assistentezap.core.RecognitionMode) =
                kotlinx.coroutines.flow.flowOf(events.getOrElse(i++) { RecognizerEvent.Failed(br.com.assistentezap.voice.asr.RecognizerFailure.NO_SPEECH) })
        }
        val dm = DialogManager(RuleBasedInterpreter(m), m, lex, speech, rec, FakeStore(emptyList()), gw, FakeAliases(), FakeSettings(),
            clock = { now }, healthIssues = { listOf(Phrases.HEALTH_A11Y) })
        dm.runSession()
        assertEquals(Phrases.HEALTH_A11Y, speech.said.first())
        assertEquals(listOf("Maria"), gw.opened)
        val i = speech.said.indexOf("Abri a conversa com Maria.")
        assertTrue(i > 0)
        assertEquals("PHASE_07 item 4: depois de abrir, continua ouvindo", "Estou ouvindo.", speech.said.getOrNull(i + 1))
        assertEquals(1, speech.said.count { it == Phrases.HEALTH_A11Y })
    }

    @Test fun openChatFailureNeverTalksAboutAudio() = runBlocking {
        val gw = object : WhatsAppGateway {
            override suspend fun openChat(contactName: String) = OperationResult(OperationStatus.FAILED, Evidence.E0, "whatsapp_ui")
        }
        val lex = object : LexiconProvider { override fun entries() = listOf(LexiconEntry(1, "Maria")) }
        val m = ContactMatcher(lex); val speech = FakeSpeech()
        val dm = DialogManager(RuleBasedInterpreter(m), m, lex, speech, NoRecognizer, FakeStore(emptyList()), gw, FakeAliases(), FakeSettings(), clock = { now })
        dm.handleText("Abre a conversa da Maria")
        assertEquals("Não consegui abrir a conversa.", speech.said.last())
    }

    @Test fun regression_audioRequestWithoutRecipientStaysAudio_neverBecomesText() = runBlocking {
        val (dm, speech, g) = recRig()
        dm.handleText("Eu quero enviar um áudio")
        assertEquals(Phrases.WHO_TO, speech.said.last())
        dm.handleText("Maria")
        assertTrue("deve perguntar sobre ÁUDIO", speech.said.last().startsWith("Gravar um áudio para Maria"))
        dm.handleText("Sim")
        assertEquals(listOf("start:Maria"), g.first.calls)
    }

    @Test fun regression_staleRecordConfirmationIsAbandonedByANewRequest() = runBlocking {
        val (dm, _, g) = recRig()
        dm.handleText("Manda um áudio pra Maria")
        dm.handleText("Tem mensagem nova?")
        dm.handleText("Sim")
        assertTrue("um 'sim' depois de outro pedido não pode iniciar a gravação antiga", g.first.calls.isEmpty())
    }

    @Test fun recipientFollowUpKeepsReadIntent() = runBlocking {
        val r = rig()
        r.run("Lê as mensagens da", "Maria")
        assertTrue(r.speech.said.any { it.startsWith("Maria enviou") })
    }

    // ---------- PHASE_07 item 6: destinatário seguro (caso real: "Natã" executado para "Nonato Paraíba") ----------

    private val natanContacts = listOf(LexiconEntry(1, "Nonato Paraíba"), LexiconEntry(2, "Natanael Ramos"))

    @Test fun safeRecipient_similarNameIsConfirmedBeforeAnyAction() {
        val r = rig(natanContacts, listOf(msg("n1", "Nonato Paraíba", "Bom dia")))
        r.run("Lê as mensagens do Nota")
        assertEquals("Você quis dizer Nonato Paraíba?", r.speech.said.last())
        assertTrue(r.dm.state.value is DialogState.AwaitingContactConfirm)
        assertTrue("nada é lido antes do sim", r.store.read.isEmpty())
        r.run("Sim")
        assertEquals("Nonato Paraíba enviou: Bom dia.", r.speech.said.last())
    }

    @Test fun safeRecipient_denyAsksTheNameAgainAndKeepsTheRequest() {
        val r = rig(natanContacts, listOf(msg("n1", "Natanael Ramos", "Oi")))
        r.run("Lê as mensagens do Nota", "Não é ele")
        assertEquals(Phrases.SAY_NAME_AGAIN, r.speech.said.last())
        assertTrue(r.store.read.isEmpty())
        r.run("Natanael")
        assertEquals("Natanael Ramos enviou: Oi.", r.speech.said.last())
    }

    @Test fun safeRecipient_replyToSimilarNameNeedsBothConfirmations() {
        val r = rig(natanContacts, emptyList())
        r.run("Responde pro Nota que já vou")
        assertEquals("Você quis dizer Nonato Paraíba?", r.speech.said.last())
        r.run("É ele")
        assertEquals("Enviar mensagem escrita para Nonato Paraíba: Já vou?", r.speech.said.last())
        assertTrue("nada enviado antes da 2ª confirmação", r.gw.sent.isEmpty())
        r.run("Sim")
        assertEquals(listOf("Nonato Paraíba" to "Já vou"), r.gw.sent)
    }

    @Test fun safeRecipient_newRequestAbandonsThePendingNameQuestion() {
        val r = rig(natanContacts, emptyList())
        r.run("Responde pro Nota que já vou", "Tem mensagem nova?", "Sim")
        assertTrue(r.gw.sent.isEmpty())
        assertTrue(r.dm.state.value !is DialogState.AwaitingConfirmation)
    }

    @Test fun safeRecipient_unknownNameSaysNotFound_neverUsesTheSelectedChat() {
        val r = rig()
        r.run("Lê as mensagens da Maria")
        r.run("Responde pro Natan que já vou")
        assertEquals("Não achei Natan nos seus contatos.", r.speech.said.last())
        assertEquals(DialogState.Idle, r.dm.state.value)
        r.run("Toca o último áudio do Natan")
        assertEquals("Não achei Natan nos seus contatos.", r.speech.said.last())
        r.run("Sim")
        assertTrue(r.gw.sent.isEmpty())
    }

    /** Teste real 2026-12-11: a resposta "Não, Natan" à pergunta virava "Não entendi" 5×. */
    @Test fun safeRecipient_answerWithAnotherNameRedoesTheSameRequest() {
        val r = rig(natanContacts, listOf(msg("n2", "Natanael Ramos", "Oi")))
        r.run("Lê as mensagens do Nota", "Não, Natanael")
        assertEquals("Natanael Ramos enviou: Oi.", r.speech.said.last())

        val r2 = rig(natanContacts, listOf(msg("n2", "Natanael Ramos", "Oi")))
        r2.run("Lê as mensagens do Nota", "Natanael")
        assertEquals("só o nome também corrige", "Natanael Ramos enviou: Oi.", r2.speech.said.last())

        val r3 = rig(natanContacts, emptyList())
        r3.run("Responde pro Nota que já vou", "Não, eu quis dizer Natan")
        assertEquals("Não achei Natan nos seus contatos.", r3.speech.said.last())
        assertEquals(DialogState.Idle, r3.dm.state.value)

        val r4 = rig(natanContacts, emptyList())
        r4.run("Responde pro Nota que já vou", "Não, é o Nota")
        assertEquals("o contato recusado não volta", "Não achei Nota nos seus contatos.", r4.speech.said.last())
        r4.run("Sim")
        assertTrue(r4.gw.sent.isEmpty())
    }

    // ---------- PHASE_07: nomes recém-anunciados têm preferência (teste real 2026-12-11, nomes reais) ----------

    /** -1000 = remetente fora da agenda, vindo do RecentSenderLexicon. */
    private val ctfContacts = listOf(LexiconEntry(1, "Camila CTF Brito"), LexiconEntry(2, "Nonato Paraiba"), LexiconEntry(3, "Natan CTF"), LexiconEntry(-1000, "Camila CTF Novo"))
    private val ctfMsgs = listOf(msg("a", "Natan CTF", "Bora"), msg("b", "Camila CTF Novo", "Deu certo?"))

    @Test fun announced_senderOutsideContactsIsPreferredAndStillConfirmed() {
        val r = rig(ctfContacts, ctfMsgs)
        r.run("Tem mensagem nova?", "Lê as mensagens de Camilla Set Novo")
        assertEquals("Você quis dizer Camila CTF Novo?", r.speech.said.last())
        r.run("Sim")
        assertEquals("Camila CTF Novo enviou: Deu certo?", r.speech.said.last())
    }

    @Test fun announced_transcribedNameGoesToTheAnnouncedContact_andARejectedOneIsNotOfferedAgain() {
        val r = rig(ctfContacts, ctfMsgs)
        r.run("Tem mensagem nova?", "Lê as mensagens do Nataã")
        assertEquals("Você quis dizer Natan CTF?", r.speech.said.last())
        r.run("Não, Nataã")
        assertEquals("Não achei Nataã nos seus contatos.", r.speech.said.last())
    }

    /** PHASE_08 4e: "Natã" soa igual a "Natan" → primeiro nome, sem pergunta; nunca mais Nonato Paraíba. */
    @Test fun nasalName_natA_isNatan() {
        val r = rig(ctfContacts, ctfMsgs)
        r.run("Lê as mensagens do Natã")
        assertEquals("Natan CTF enviou: Bora.", r.speech.said.last())
    }

    @Test fun announced_neverOverridesACertainContact() {
        val r = rig(listOf(LexiconEntry(1, "Maria"), LexiconEntry(-1000, "Mariana Souza")), listOf(msg("m", "Mariana Souza", "Oi")))
        r.run("Tem mensagem nova?", "Lê as mensagens da Maria")
        assertEquals("Nenhuma mensagem de Maria.", r.speech.said.last())
    }

    @Test fun announced_aliasNeedsASavedContact() {
        val r = rig(listOf(LexiconEntry(1, "Maria"), LexiconEntry(-1000, "Paula Lima")), emptyList())
        r.run("Paulinha é Paula Lima")
        assertEquals(Phrases.ALIAS_NEEDS_CONTACT, r.speech.said.last())
        assertTrue(r.aliases.saved.isEmpty())
    }

    // ---------- PHASE_07 item 5: mensagens que chegaram durante uma operação ----------

    private fun queueRig(queued: List<IncomingMessage>, reason: br.com.assistentezap.core.BusyReason): Rig {
        val lex = object : LexiconProvider { override fun entries() = listOf(LexiconEntry(1, "Maria"), LexiconEntry(2, "João")) }
        val m = ContactMatcher(lex)
        val speech = FakeSpeech(); val store = FakeStore(queued); val gw = FakeGateway(); val al = FakeAliases(); val st = FakeSettings()
        var q: br.com.assistentezap.core.QueuedNotices? = br.com.assistentezap.core.QueuedNotices(reason, queued)
        val dm = DialogManager(RuleBasedInterpreter(m), m, lex, speech, NoRecognizer, store, gw, al, st, clock = { now },
            takeQueued = { q.also { q = null } })
        return Rig(speech, store, gw, al, st, dm)
    }

    @Test fun queued_singleSummaryBecomesTheCurrentList() = runBlocking {
        val r = queueRig(demo, br.com.assistentezap.core.BusyReason.AUDIO)
        assertTrue(r.dm.deliverQueued())
        assertEquals("Enquanto você ouvia o áudio, chegaram três mensagens: duas de Maria e uma de João. Quer ouvir ou responder?", r.speech.said.last())
        assertFalse("um resumo só", r.dm.deliverQueued())
        r.dm.handleText("A segunda")
        assertEquals("João enviou: Estou chegando.", r.speech.said.last())
    }

    @Test fun queued_yesReadsThem_andReplyGoesToTheSender() = runBlocking {
        val one = listOf(msg("9", "Maria", "Já cheguei"))
        val r = queueRig(one, br.com.assistentezap.core.BusyReason.RECORDING)
        r.dm.deliverQueued()
        assertEquals("Enquanto você gravava o áudio, chegou uma mensagem de Maria. Quer ouvir ou responder?", r.speech.said.last())
        r.dm.handleText("Sim")
        assertEquals("Maria enviou: Já cheguei.", r.speech.said.last())
        val r2 = queueRig(one, br.com.assistentezap.core.BusyReason.CONVERSATION)
        r2.dm.deliverQueued(); r2.dm.handleText("Responder")
        assertEquals(Phrases.WHAT_TO_SAY, r2.speech.said.last())
    }

    @Test fun queued_outsideTheSessionAStaleConfirmationIsDropped_neverSent() = runBlocking {
        val r = queueRig(listOf(msg("9", "Maria", "Oi")), br.com.assistentezap.core.BusyReason.AUDIO)
        r.dm.handleText("Responde pra João que já vou")
        assertTrue(r.dm.state.value is DialogState.AwaitingConfirmation)
        r.dm.deliverQueued()
        r.dm.handleText("Sim")
        assertTrue("o 'sim' respondeu ao resumo, não à confirmação antiga", r.gw.sent.isEmpty())
        assertEquals("Maria enviou: Oi.", r.speech.said.last())
    }

    @Test fun safeRecipient_uniqueFirstNameNeedsNoExtraQuestion() {
        val r = rig(listOf(LexiconEntry(1, "Maria Silva")), listOf(msg("m1", "Maria Silva", "Oi")))
        r.run("Lê as mensagens da Maria")
        assertEquals(listOf("Maria Silva enviou: Oi."), r.speech.said)
    }

    @Test fun listContactsByName_speaksTheMatchesWithoutActing() {
        val r = rig(listOf(LexiconEntry(1, "Camila CTF Brito"), LexiconEntry(2, "Camila Souza"), LexiconEntry(3, "João")))
        r.run("Quais contatos têm o nome Camila?", "Tem algum contato chamado Pedro?")
        assertEquals("Dois contatos: Camila CTF Brito e Camila Souza.", r.speech.said[0])
        assertEquals("Não achei contatos com o nome Pedro.", r.speech.said[1])
        assertEquals(DialogState.Idle, r.dm.state.value)
        assertTrue(r.gw.sent.isEmpty())
    }

    // ---------- PHASE_07 item 8: histórico da conversa ----------

    private class HistoryGateway(var history: br.com.assistentezap.core.ChatHistory) : WhatsAppGateway {
        override val supportsAudio = true
        override val supportsHistory = true
        val reads = ArrayList<Pair<String, Boolean>>()
        val plays = ArrayList<Pair<String?, Int?>>()
        override suspend fun readChat(contactName: String, todayOnly: Boolean): br.com.assistentezap.core.ChatHistory { reads += contactName to todayOnly; return history }
        override suspend fun playVoice(contactName: String?, ordinal: Int?): OperationResult { plays += contactName to ordinal; return OperationResult(OperationStatus.SUCCESS, Evidence.E2) }
    }

    private fun text(t: String, me: Boolean? = false) = br.com.assistentezap.core.ChatEntry(MessageKind.TEXT, t, null, me)
    private fun voice(s: Int) = br.com.assistentezap.core.ChatEntry(MessageKind.VOICE, null, s, false)
    private fun ok(vararg e: br.com.assistentezap.core.ChatEntry) = br.com.assistentezap.core.ChatHistory(OperationResult(OperationStatus.SUCCESS, Evidence.E2), e.toList())

    private fun historyRig(h: br.com.assistentezap.core.ChatHistory, msgs: List<IncomingMessage> = emptyList()): Triple<DialogManager, FakeSpeech, HistoryGateway> {
        val lex = object : LexiconProvider { override fun entries() = listOf(LexiconEntry(1, "Maria"), LexiconEntry(2, "João")) }
        val m = ContactMatcher(lex); val speech = FakeSpeech(); val gw = HistoryGateway(h)
        return Triple(DialogManager(RuleBasedInterpreter(m), m, lex, speech, NoRecognizer, FakeStore(msgs), gw, FakeAliases(), FakeSettings(), clock = { now }), speech, gw)
    }

    @Test fun history_lastMessagesComeFromTheChatWhenNothingWasNotified() = runBlocking {
        val (dm, speech, gw) = historyRig(ok(text("Antiga"), text("Oi"), text("Tudo bem?", me = true), voice(12), text("Chego às 5"), text("Até")))
        dm.handleText("Abrir as últimas mensagens de Maria")
        assertEquals(listOf("Maria" to false), gw.reads)
        assertEquals(
            listOf("Maria enviou: Oi.", "Você enviou: Tudo bem?", "Maria enviou um áudio de 12 segundos.", "Maria enviou: Chego às 5.", "Maria enviou: Até."),
            speech.said,
        )
        assertEquals(DialogState.Idle, dm.state.value)
    }

    // Teste real 2026-12-11: 8 itens de hoje, o 5º um áudio — parava nele e perguntava "Quer ouvir as outras?".
    @Test fun history_todayReadsEverythingWithoutPausing_evenWithNotifiedMessages() = runBlocking {
        val (dm, speech, gw) = historyRig(ok(*Array(4) { text("m$it") }, voice(10), *Array(3) { text("n$it") }), msgs = listOf(msg("n1", "Maria", "Só a notificada")))
        dm.handleText("Leia as mensagens de hj de Maria")
        assertEquals(listOf("Maria" to true), gw.reads)
        assertEquals(8, speech.said.size)
        assertEquals("Maria enviou um áudio de 10 segundos.", speech.said[4])
        assertEquals("Maria enviou: n2.", speech.said.last())
        assertEquals(DialogState.Idle, dm.state.value)
    }

    @Test fun history_playTheSecondAudioOfWhatWasRead() = runBlocking {
        // áudios contados do fim da conversa: 5 s = -1, 20 s = -2, 10 s = -3
        val (dm, speech, gw) = historyRig(ok(text("Oi"), voice(10), text("Ouve"), voice(20), voice(5)))
        dm.handleText("Lê as últimas mensagens da Maria")
        dm.handleText("Toca o segundo")
        assertEquals("Maria" to -2, gw.plays.last())
        dm.handleText("Toca esse")
        assertEquals("Maria" to -1, gw.plays.last())
        dm.handleText("Toca o quarto")
        assertEquals(Phrases.audioFailure("no_option"), speech.said.last())
        assertEquals(2, gw.plays.size)
    }

    @Test fun history_failuresAndEmptyTodaySayWhatHappened() = runBlocking {
        val (dm, speech, gw) = historyRig(br.com.assistentezap.core.ChatHistory(OperationResult(OperationStatus.FAILED, Evidence.E0, "locked")))
        dm.handleText("Lê as mensagens de hoje da Maria")
        assertEquals("Desbloqueie o celular para eu continuar.", speech.said.last())
        gw.history = ok()
        dm.handleText("Lê as mensagens de hoje da Maria")
        assertEquals("Nenhuma mensagem de hoje na conversa com Maria.", speech.said.last())
    }

    // ---------- memória fonética individual (PHONETIC_MEMORY.md): a variante só propõe, nunca autoriza ----------

    private val gapMs = PhoneticMemory.EPISODE_GAP_MS + 1

    @Test fun phonetic_retriesTeachASplitForm_andTheVariantOnlyEverProposes() {
        val r = rig(listOf(LexiconEntry(1, "Nyelson"), LexiconEntry(2, "Maria")), emptyList(), withMemory = true)
        val mem = r.memory!!
        fun miss() = r.run("Manda mensagem para nee else dizendo oi")
        fun retry() = r.run("Manda mensagem para Nyelson dizendo oi", "Cancela")

        miss()
        assertEquals("Não achei nee else nos seus contatos.", r.speech.said.last())
        retry()
        assertEquals("uma tentativa é só observação provisória", PhoneticMemory.OBSERVED, mem.all().single().status)
        assertTrue(mem.variants().isEmpty())
        miss()
        assertEquals("observação provisória não muda a decisão", "Não achei nee else nos seus contatos.", r.speech.said.last())

        now += gapMs // 2ª ocasião independente
        retry()
        miss()
        retry()
        assertEquals(PhoneticMemory.VALIDATED, mem.all().single().status)

        r.run("Manda mensagem para nee else dizendo oi")
        assertEquals("Você quis dizer Nyelson?", r.speech.said.last())
        assertTrue(r.dm.state.value is DialogState.AwaitingContactConfirm)
        assertTrue("variante aprendida nunca envia", r.gw.sent.isEmpty())
        r.run("Sim")
        assertEquals("Enviar mensagem escrita para Nyelson: Oi?", r.speech.said.last())
        assertTrue("o 'sim' à variante não envia; só a confirmação final", r.gw.sent.isEmpty())
        r.run("Pode enviar")
        assertEquals(listOf("Nyelson" to "Oi"), r.gw.sent)
        val v = mem.all().single()
        assertEquals("aceitar a proposta da própria memória é uso, não prova", 1, v.uses)
        assertEquals(0, v.confirmations)
    }

    @Test fun phonetic_retryOfADifferentRequest_orAfterTheWindow_isNotEvidence() {
        val r = rig(listOf(LexiconEntry(1, "Nyelson"), LexiconEntry(2, "Maria")), emptyList(), withMemory = true)
        r.run("Manda mensagem para nee else dizendo oi", "Lê as mensagens de Nyelson")
        assertTrue("outra intenção", r.memory!!.all().isEmpty())
        r.run("Manda mensagem para nee else dizendo oi")
        now += DialogManager.RETRY_WINDOW_MS + 1
        r.run("Manda mensagem para Nyelson dizendo oi")
        assertTrue("fora da janela de 1 min", r.memory!!.all().isEmpty())
    }

    @Test fun phonetic_explicitCorrection_validatesAtOnce_andADenialSuspendsIt() {
        val r = rig(listOf(LexiconEntry(1, "Natan CTF"), LexiconEntry(2, "Nonato")), emptyList(), withMemory = true)
        val mem = r.memory!!
        r.run("Manda mensagem para Nataã dizendo oi")
        assertEquals("Você quis dizer Natan CTF?", r.speech.said.last())
        r.run("Não, Nonato")
        assertEquals("Enviar mensagem escrita para Nonato: Oi?", r.speech.said.last())
        assertEquals(listOf(LearnedVariant(2, "nataan")), mem.variants())
        assertEquals("CORRECTION", mem.all().single().origin)
        r.run("Cancela")

        r.run("Manda mensagem para Nataã dizendo oi")
        assertEquals("Você quis dizer Nonato?", r.speech.said.last())
        assertTrue(r.gw.sent.isEmpty())
        r.run("Não")
        assertEquals(PhoneticMemory.SUSPENDED, mem.all().single().status)
        assertTrue("recusada, a variante sai da recuperação", mem.variants().isEmpty())
        r.run("Cancela", "Manda mensagem para Nataã dizendo oi")
        assertEquals("Você quis dizer Natan CTF?", r.speech.said.last())
        assertTrue(r.gw.sent.isEmpty())
    }

    @Test fun phonetic_aCorrectionNeedsAnIndependentIdentification_notAWeakOrTiedOne() {
        // "Não, Nonatu": o nome corrigido só chega por semelhança (0,8) → ainda vira pergunta, e nada é aprendido.
        val weak = rig(listOf(LexiconEntry(1, "Natan CTF"), LexiconEntry(2, "Nonato")), emptyList(), withMemory = true)
        weak.run("Manda mensagem para Nataã dizendo oi", "Não, Nonatu")
        assertEquals("Você quis dizer Nonato?", weak.speech.said.last())
        assertTrue(weak.memory!!.all().isEmpty())
        // "Não, Natalia": duas Natalias empatam (0,9) → o nome corrigido não identifica ninguém, nada é aprendido.
        val tied = rig(listOf(LexiconEntry(1, "Natan CTF"), LexiconEntry(2, "Natalia Souza"), LexiconEntry(3, "Natalia Dias")), emptyList(), withMemory = true)
        tied.run("Manda mensagem para Nataã dizendo oi", "Não, Natalia")
        assertEquals("Natalia Souza ou Natalia Dias?", tied.speech.said.last())
        assertTrue(tied.memory!!.all().isEmpty())
    }

    @Test fun phonetic_confirmingABaseProposal_isOnlyProvisionalEvidence() {
        val r = rig(listOf(LexiconEntry(1, "Natan CTF"), LexiconEntry(2, "Nonato")), emptyList(), withMemory = true)
        r.run("Manda mensagem para Nataã dizendo oi", "Sim")
        val v = r.memory!!.all().single()
        assertEquals(1L, v.contactId)
        assertEquals(PhoneticMemory.OBSERVED, v.status)
        assertTrue(r.memory!!.variants().isEmpty())
    }

    @Test fun phonetic_usageOnlyReordersTheQuestion_neverTheDecision() {
        val r = rig(listOf(LexiconEntry(1, "Natan Silva"), LexiconEntry(2, "Natan Costa")), emptyList(), withMemory = true)
        r.run("Manda mensagem para Natan dizendo oi")
        assertEquals("Natan Silva ou Natan Costa?", r.speech.said.last())
        r.run("Cancela")
        repeat(3) { runBlocking { r.memory!!.contactUsed(2) } }
        r.run("Manda mensagem para Natan dizendo oi")
        assertEquals("a pergunta continua sendo feita; só a ordem muda", "Natan Costa ou Natan Silva?", r.speech.said.last())
        assertTrue(r.dm.state.value is DialogState.AwaitingChoice)
        assertTrue(r.gw.sent.isEmpty())
        r.run("O segundo")
        assertEquals("Enviar mensagem escrita para Natan Silva: Oi?", r.speech.said.last())
    }

    @Test fun phonetic_choosingBetweenNamesWithTheSameFirstName_learnsNothing() {
        val r = rig(listOf(LexiconEntry(1, "Natan Silva"), LexiconEntry(2, "Natan Costa")), emptyList(), withMemory = true)
        r.run("Manda mensagem para Natan dizendo oi", "O segundo")
        assertTrue("a escolha entre homônimos não vira popularidade", r.memory!!.all().isEmpty())
        assertTrue(r.memory!!.usage(1) + r.memory!!.usage(2) > 0f) // só o uso, que apenas ordena
    }

    @Test fun phonetic_disabledMemory_changesNothingInTheDialog() {
        val a = rig(listOf(LexiconEntry(1, "Natan CTF"), LexiconEntry(2, "Nonato")), emptyList())
        val b = rig(listOf(LexiconEntry(1, "Natan CTF"), LexiconEntry(2, "Nonato")), emptyList(), withMemory = true)
        val script = arrayOf("Manda mensagem para Nataã dizendo oi", "Não, Nonato", "Pode enviar")
        a.run(*script); b.run(*script)
        assertEquals(a.speech.said, b.speech.said)
        assertEquals(a.gw.sent, b.gw.sent)
    }
}
