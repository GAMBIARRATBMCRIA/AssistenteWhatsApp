package br.com.assistentezap.di

import android.content.Context
import br.com.assistentezap.AssistenteApp
import br.com.assistentezap.core.AppDispatchers
import br.com.assistentezap.core.EventBus
import br.com.assistentezap.data.AppDatabase
import br.com.assistentezap.data.SecureStore
import br.com.assistentezap.data.Settings
import br.com.assistentezap.diagnostics.Logger
import br.com.assistentezap.service.ServiceStatus
import br.com.assistentezap.ui.SystemStatusChecker
import br.com.assistentezap.dialog.DemoGateway
import br.com.assistentezap.dialog.DemoLexicon
import br.com.assistentezap.dialog.DemoMessageStore
import br.com.assistentezap.dialog.DialogManager
import br.com.assistentezap.dialog.SettingsDialogSettings
import br.com.assistentezap.nlu.ContactMatcher
import br.com.assistentezap.nlu.RuleBasedInterpreter
import br.com.assistentezap.personalization.CompositeLexicon
import br.com.assistentezap.personalization.PersonalizationRepository
import br.com.assistentezap.voice.asr.AudioCapture
import br.com.assistentezap.voice.asr.RecognizerPool
import br.com.assistentezap.voice.asr.SherpaSpeechRecognizer
import br.com.assistentezap.voice.asr.SpeechRecognizer
import br.com.assistentezap.voice.tts.AndroidTtsBackend
import br.com.assistentezap.voice.tts.DiagnosticSpeaker
import br.com.assistentezap.voice.tts.SherpaPiperBackend
import br.com.assistentezap.voice.tts.SpeechQueue
import br.com.assistentezap.voice.tts.SpeechSynthesizer
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlinx.coroutines.flow.launchIn
import kotlinx.coroutines.flow.onEach
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.filterIsInstance
import br.com.assistentezap.notifications.Announcer
import br.com.assistentezap.notifications.CallTracker
import br.com.assistentezap.notifications.MessageIngestor
import br.com.assistentezap.notifications.RoomMessageStore
import br.com.assistentezap.notifications.SwitchingMessageStore
import java.io.File

/** Composição manual de dependências (TD-03). Acesso: `context.graph`. */
class AppGraph(private val appContext: Context) {
    val dispatchers = AppDispatchers()
    val eventBus = EventBus()
    val logRing = Logger.ring
    val serviceStatus = ServiceStatus()
    val database: AppDatabase by lazy { AppDatabase.create(appContext) }
    val settings: Settings by lazy { Settings(appContext) }
    val secureStore: SecureStore by lazy { SecureStore() }
    val statusChecker: SystemStatusChecker by lazy { SystemStatusChecker(appContext) }
    val diagnosticSpeaker: DiagnosticSpeaker by lazy { DiagnosticSpeaker(appContext) }

    val appScope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    /** Modelos de voz (copiados por `models/push.sh`; sem INTERNET, TD-15). */
    val modelsDir = File(appContext.filesDir, "models")

    @Volatile private var rate = 1.0f
    @Volatile private var volume = 1.0f
    @Volatile private var ttsVoice = "tts-miro-high"

    val speech: SpeechSynthesizer by lazy {
        settings.ttsRate.onEach { rate = it }.launchIn(appScope)
        settings.ttsVolume.onEach { volume = it }.launchIn(appScope)
        settings.ttsVoice.onEach { ttsVoice = it }.launchIn(appScope)
        SpeechQueue(
            appContext, appScope,
            listOf(SherpaPiperBackend(modelsDir) { ttsVoice }, AndroidTtsBackend(appContext)),
            rate = { rate }, volume = { volume },
        )
    }

    val recognizerPool by lazy { RecognizerPool(modelsDir, appScope) }
    val recognizer: SpeechRecognizer by lazy {
        SherpaSpeechRecognizer(modelsDir, recognizerPool, AudioCapture()) { mode ->
            if (mode == br.com.assistentezap.core.RecognitionMode.COMMAND) settings.asrCommandModel.first() else settings.asrDictationModel.first()
        }
    }

    /** Aquece ASR e TTS em paralelo ao abrir a conversa: evita ~4 s de carga na primeira resposta. */
    fun warmUpVoice() {
        appScope.launch { runCatching { recognizerPool.get(settings.asrCommandModel.first()) } }
        appScope.launch { runCatching { (speech as? SpeechQueue)?.preload() } }
    }

    val personalization: PersonalizationRepository by lazy { PersonalizationRepository(appContext, database) }
    private val demoLexicon = DemoLexicon()
    /** Contatos fictícios só no modo demonstração: no modo real "Ana" nunca pode virar um contato inexistente. */
    /** Remetentes das notificações que não estão na agenda (PHASE_07): o assistente os anuncia, então precisam ser resolvíveis. */
    val recentSenders by lazy {
        br.com.assistentezap.personalization.RecentSenderLexicon(personalization) {
            database.messageCache().recentSenders(System.currentTimeMillis())
        }
    }
    val lexicon by lazy {
        CompositeLexicon(personalization, recentSenders, object : br.com.assistentezap.nlu.LexiconProvider {
            override fun entries() = if (demoMode) demoLexicon.entries() else emptyList()
        })
    }
    /** Memória fonética individual + uso de contatos (PHONETIC_MEMORY.md). Carrega em segundo plano; até lá o matcher age como antes. */
    val phoneticMemory by lazy {
        br.com.assistentezap.personalization.PhoneticMemory(
            br.com.assistentezap.personalization.RoomPhoneticStore(database.phonetics()), lexicon, enabled = { !demoMode },
        ).also { m -> appScope.launch { runCatching { m.load() } } }
    }
    val contactMatcher by lazy { ContactMatcher(lexicon, phoneticMemory) }
    val demoMessages = DemoMessageStore()

    // ---- Fase 03: notificações reais ----
    @Volatile var demoMode = true
        private set
    @Volatile private var proactive = false
    @Volatile private var retentionHours = 24
    val callTracker = CallTracker()
    val realMessages: RoomMessageStore by lazy {
        RoomMessageStore(database.messageCache(), secureStore, retentionMs = { retentionHours * 3_600_000L })
    }
    val messageStore by lazy { SwitchingMessageStore(demoMessages, realMessages) { demoMode } }
    val ingestor by lazy { MessageIngestor(realMessages, eventBus, callTracker, appScope) }
    /** PHASE_07 item 5: mensagens que chegam durante áudio/gravação/conversa esperam e viram um resumo único. */
    val notificationQueue = br.com.assistentezap.notifications.NotificationQueue()
    val announcer by lazy {
        Announcer(
            eventBus, { speech }, { proactive }, { demoMode }, appScope,
            awaitNotificationSound = { playbackMonitor.awaitNotificationSound() },
            busy = { busyReason() },
            queue = notificationQueue,
            deliver = { if (dialog.deliverQueued()) dialog.runSession() },
            preloadVoice = { (speech as? SpeechQueue)?.preload() },
        )
    }

    private fun busyReason(): br.com.assistentezap.core.BusyReason? = when {
        recordingOps.recording || dialog.isRecording -> br.com.assistentezap.core.BusyReason.RECORDING
        audioOps.playing -> br.com.assistentezap.core.BusyReason.AUDIO
        dialog.isSessionActive -> br.com.assistentezap.core.BusyReason.CONVERSATION
        else -> null
    }

    /** Chamado pelo listener ao conectar: carrega ajustes em cache e liga o anunciador. */
    private var pipelineStarted = false

    @Synchronized fun startNotificationPipeline() {
        if (pipelineStarted) return
        pipelineStarted = true
        settings.demoMode.onEach { demoMode = it }.launchIn(appScope)
        settings.proactiveAnnounce.onEach { proactive = it }.launchIn(appScope)
        settings.retentionHours.onEach { retentionHours = it }.launchIn(appScope)
        appScope.launch { runCatching { recentSenders.refresh() } }
        eventBus.events.filterIsInstance<br.com.assistentezap.core.Event.MessageArrived>()
            .onEach { runCatching { recentSenders.refresh() } }.launchIn(appScope)
        announcer.start()
    }
    // ---- Fase 04: automação por acessibilidade ----
    val a11y = br.com.assistentezap.accessibility.A11yBridge()
    val notificationHandles = br.com.assistentezap.notifications.NotificationHandles()
    val playbackMonitor by lazy { br.com.assistentezap.audio.PlaybackMonitor(appContext).also { it.start() } }
    private val phoneLookup by lazy { br.com.assistentezap.personalization.ContactPhoneLookup(appContext) }
    val chatOpener by lazy {
        br.com.assistentezap.whatsapp.ChatOpener(
            a11y,
            openByNotification = { key -> notificationHandles.open(key) },
            openByPhone = { name -> phoneLookup.open(name) { i -> a11y.startActivity(i) } },
            isLocked = { appContext.getSystemService(android.app.KeyguardManager::class.java).isKeyguardLocked },
        )
    }
    val audioOps by lazy {
        br.com.assistentezap.whatsapp.AudioOps(a11y, mediaActive = { playbackMonitor.mediaActive.value }).also { startAudioEndWatch(it) }
    }

    /** Fim do áudio: mídia inativa por 1,5 s depois de ter tocado → avisa (sem falar durante a reprodução). */
    private fun startAudioEndWatch(ops: br.com.assistentezap.whatsapp.AudioOps) = appScope.launch {
        var wasActive = false
        playbackMonitor.mediaActive.collect { active ->
            if (active) { wasActive = true; return@collect }
            if (!wasActive || !ops.playing) return@collect
            kotlinx.coroutines.delay(1_500)
            if (!playbackMonitor.mediaActive.value && ops.playing) {
                ops.markEnded(); wasActive = false
                speech.speakAndWait("Fim do áudio.")
                // Pedido do usuário (2026-12-11): depois do áudio, voltar a escutar sem precisar tocar em "Falar".
                if (dialog.resumeAfterAudio) { dialog.resumeAfterAudio = false; dialog.runSession() }
            }
        }
    }

    private val remoteInputReplier by lazy { br.com.assistentezap.whatsapp.RemoteInputReplier(appContext, notificationHandles) }
    private val textOps by lazy { br.com.assistentezap.whatsapp.TextOps(a11y) }
    val recordingOps by lazy { br.com.assistentezap.whatsapp.RecordingOps(a11y) }
    val haptics by lazy { br.com.assistentezap.service.Haptics(appContext) }

    val realGateway by lazy {
        br.com.assistentezap.whatsapp.A11yWhatsAppGateway(
            chatOpener, audioOps, realMessages, remoteInputReplier, textOps, recordingOps, appScope,
            onRecordingAborted = { appScope.launch { dialog.onRecordingAborted(); dialog.runSession() } },
            chatReader = br.com.assistentezap.whatsapp.ChatReader(a11y),
        )
    }

    /** Demo só com modo demonstração LIGADO; com dados reais nunca o DemoGateway (envio falso). */
    val gateway by lazy { br.com.assistentezap.whatsapp.SwitchingGateway(DemoGateway(), realGateway) { demoMode } }

    val keyHub by lazy {
        br.com.assistentezap.accessibility.KeyEventHub(
            volumeDownIsStop = { audioOps.playing },
            isRecording = { recordingOps.recording },
            // PHASE_07 item 4: terminada a tarefa que tirou o microfone (gravação, áudio parado), volta a ouvir sozinho.
            onRecordSend = { appScope.launch { dialog.finishRecording(send = true); dialog.runSession() } },
            onRecordCancel = { appScope.launch { dialog.finishRecording(send = false); dialog.runSession() } },
            onStop = {
                appScope.launch {
                    val r = audioOps.stop()
                    br.com.assistentezap.diagnostics.Logger.i("Keys", "volume ↓ parou o áudio → ${r.status} ${r.evidence}")
                    if (dialog.resumeAfterAudio) { dialog.resumeAfterAudio = false; dialog.runSession() }
                }
            },
            onActivate = {
                a11y.startActivity(
                    android.content.Intent(appContext, br.com.assistentezap.ui.MainActivity::class.java)
                        .putExtra("chat", true).addFlags(android.content.Intent.FLAG_ACTIVITY_SINGLE_TOP),
                )
            },
        )
    }

    val dialog: DialogManager by lazy {
        DialogManager(
            RuleBasedInterpreter(contactMatcher), contactMatcher, lexicon, speech, recognizer,
            messageStore, gateway, personalization, SettingsDialogSettings(settings),
            callInfo = { callTracker.current() },
            isAudioPlaying = { audioOps.playing },
            signal = { haptics.startSignal() },
            takeQueued = { notificationQueue.takeAll() },
            learning = phoneticMemory,
            healthIssues = {
                // Conexão real do serviço (logo após abrir o app ela pode levar ~1 s): evita aviso falso.
                if (!a11y.isConnected()) kotlinx.coroutines.withTimeoutOrNull(2_000) { while (!a11y.isConnected()) kotlinx.coroutines.delay(100) }
                buildList {
                    if (!demoMode && !a11y.isConnected()) add(br.com.assistentezap.dialog.Phrases.HEALTH_A11Y)
                    if (!demoMode && !statusChecker.isGranted(br.com.assistentezap.ui.StatusKey.NOTIFICATION_ACCESS)) add(br.com.assistentezap.dialog.Phrases.HEALTH_LISTENER)
                }
            },
        )
    }
}

val Context.graph: AppGraph
    get() = (applicationContext as AssistenteApp).graph
