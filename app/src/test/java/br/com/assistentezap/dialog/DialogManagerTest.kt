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
import br.com.assistentezap.personalization.AliasWriter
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
    )

    private fun rig(
        entries: List<LexiconEntry> = listOf(LexiconEntry(1, "Maria"), LexiconEntry(2, "João"), LexiconEntry(3, "Ana", listOf("Mainha"))),
        msgs: List<IncomingMessage> = demo,
        call: (() -> br.com.assistentezap.core.CallEvent?)? = null,
    ): Rig {
        val lex = object : LexiconProvider { override fun entries() = entries }
        val m = ContactMatcher(lex)
        val speech = FakeSpeech(); val store = FakeStore(msgs); val gw = FakeGateway(); val al = FakeAliases(); val st = FakeSettings()
        val dm = DialogManager(RuleBasedInterpreter(m), m, lex, speech, NoRecognizer, store, gw, al, st, clock = { now }, callInfo = call)
        return Rig(speech, store, gw, al, st, dm)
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
        assertEquals("Gravar um áudio para Maria? Fale após a vibração. Volume baixo envia, volume alto cancela.", speech.said.last())
        assertTrue("não grava antes de confirmar", g.first.calls.isEmpty())
        dm.handleText("Sim")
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
        assertEquals("Abri a conversa com Maria.", speech.said.last())
        assertEquals(1, speech.said.count { it == Phrases.HEALTH_A11Y })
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
}
