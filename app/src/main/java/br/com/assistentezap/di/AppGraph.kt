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

    private val recognizerPool by lazy { RecognizerPool(modelsDir, appScope) }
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
    val lexicon by lazy { CompositeLexicon(personalization, DemoLexicon()) }
    val contactMatcher by lazy { ContactMatcher(lexicon) }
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
    val announcer by lazy { Announcer(eventBus, { speech }, { proactive }, { demoMode }, appScope) }

    /** Chamado pelo listener ao conectar: carrega ajustes em cache e liga o anunciador. */
    private var pipelineStarted = false

    @Synchronized fun startNotificationPipeline() {
        if (pipelineStarted) return
        pipelineStarted = true
        settings.demoMode.onEach { demoMode = it }.launchIn(appScope)
        settings.proactiveAnnounce.onEach { proactive = it }.launchIn(appScope)
        settings.retentionHours.onEach { retentionHours = it }.launchIn(appScope)
        announcer.start()
    }
    /** Real = ainda nada implementado (Fases 04/05) → UNAVAILABLE; nunca o DemoGateway com dados reais. */
    val gateway by lazy { br.com.assistentezap.whatsapp.SwitchingGateway(DemoGateway(), br.com.assistentezap.whatsapp.WhatsAppGateway.NOT_YET) { demoMode } }

    val dialog: DialogManager by lazy {
        DialogManager(
            RuleBasedInterpreter(contactMatcher), contactMatcher, lexicon, speech, recognizer,
            messageStore, gateway, personalization, SettingsDialogSettings(settings),
            callInfo = { callTracker.current() },
        )
    }
}

val Context.graph: AppGraph
    get() = (applicationContext as AssistenteApp).graph
