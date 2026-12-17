# PROJECT_BLUEPRINT — AssistenteZap

Retrato técnico do estado **atual** (HEAD `768f70e`, 2026-12-11). Fontes: código em `app/src/main/java/br/com/assistentezap/`, manifesto, Gradle, `docs/` (PROJECT_STATE, PHASE_07/08, TECHNICAL_DECISIONS, KNOWN_LIMITATIONS, VALIDATION).
Legenda de evidência: **[C]** lido no código · **[D]** afirmado nos docs/registro de validação · **[J]** teste JVM (segundo os docs, não executado nesta análise) · **[A]** observado no aparelho (segundo VALIDATION.md) · **[I]** teste instrumentado · **NÃO VERIFICADA** = sem evidência.

---

## 0. Resumo

| Item | Valor |
|---|---|
| Produto | Assistente de voz 100% offline (pt-BR) que opera o WhatsApp para pessoas com deficiência visual |
| Plataforma | Android, módulo único `:app`, Kotlin + Compose, minSdk 29 / targetSdk 36 / compileSdk 37, só `arm64-v8a` |
| Tamanho | ~93 arquivos Kotlin em main (~320 KB), 13 arquivos de teste JVM (~129 `@Test`), 2 instrumentados |
| Aparelho de teste | Samsung SM-M556B, Android 15, WhatsApp 2.26.47.82 (único aparelho e versão validados) |
| Fase | PHASE_07 (integração) implementada quase toda; PHASE_08 (voz/nomes) em andamento; 09–11 só planejadas |
| Rede | Sem permissão `INTERNET` (TD-15). Modelos copiados para `filesDir/models` via adb |
| Último build instalado | "inc. 7", 15:58 de 2026-12-11 [D] |

**O que já funciona no aparelho (evidência [A], quase sempre 1–2 execuções, quase sempre na conversa própria "Você"):** reconhecimento offline (nemo-pt) → NLU por regras → diálogo; TTS Piper; ler mensagens reais da notificação; anunciar mensagem ao chegar; abrir conversa (busca/telefone/já aberta); tocar áudio + parar com volume ↓; retomar a escuta após o fim do áudio; ler o histórico da conversa ("de hoje"/"últimas"); enviar texto por digitação (E2); gravar e enviar áudio pelo botão nativo (E2); a tecla lateral abrir o app como assistente padrão.
**Ainda não comprovado:** resposta por RemoteInput, envio para contato real que não seja "Você", tela bloqueada, comportamento após reinicialização, ligações reais, notificações de áudio/foto/grupo, sessão de voz aberta pela tecla lateral (abriu, mas não ouviu), latência de ponta a ponta, qualquer outro aparelho ou versão do WhatsApp.

---

## 1. Estrutura

### 1.1 Diretórios
```
/                         CLAUDE.md, FLUXO_ASSISTENTE_COMUNICACAO_ACESSIVEL (1).md, prompt.md, f (vazio)
app/build.gradle.kts      AGP 9.5.3, Compose, KSP (Room), AAR local sherpa-onnx-1.13.8
app/libs/                 sherpa-onnx-1.13.8.aar (não versionado no git)
app/schemas/              Room schema v1
app/src/main/java/br/com/assistentezap/
  AssistenteApp.kt        Application: cria AppGraph + canal de notificação
  di/AppGraph.kt          composição manual de TODAS as dependências + orquestração entre módulos
  core/                   Contracts.kt (tipos), Events.kt (Event, EventBus), AppDispatchers (não usado)
  voice/asr/              AudioCapture, Endpointer, SherpaSpeechRecognizer, RecognizerPool, SherpaConfigs, HallucinationFilter, Wav
  voice/tts/              SpeechSynthesizer (contrato), SpeechQueue, SherpaPiperBackend, AndroidTtsBackend, AudioGain, SentenceSplitter, DiagnosticSpeaker
  voice/bench/            VoiceBench, CorpusRecorder, TtsPlayer, Wer, BenchPrompts (ferramenta de benchmark)
  nlu/                    Normalizer, Phonetics, Lexicon, UniversalCommands, ContactMatcher, RuleBasedInterpreter (Kotlin puro)
  dialog/                 DialogManager (748 linhas), Phrases, DialogSettings, SettingsDialogSettings, DemoData
  personalization/        PersonalizationRepository (+CompositeLexicon), RecentSenderLexicon, AliasWriter, ContactPhoneLookup
  notifications/          WhatsAppNotificationListener, NotificationExtractor, RawNotification, NotificationParser, NotificationShape,
                          MessageIngestor, MessageSink, MessageStore, RoomMessageStore(+SwitchingMessageStore), MessageCodec,
                          NotificationHandles, NotificationQueue, CallTracker, Announcer
  whatsapp/               WhatsAppGateway, SwitchingGateway, A11yWhatsAppGateway, ChatOpener, ChatReader, AudioOps,
                          TextOps, RecordingOps, RemoteInputReplier (ReplySender), WhatsAppSelectors
  accessibility/          AssistantAccessibilityService, A11yGateway, A11yBridge, UiNode, NodeFinder, ScreenDetector, KeyEventHub
  audio/                  PlaybackMonitor
  data/                   AppDatabase, Entities, Daos, Settings (DataStore), SecureStore (Keystore AES-GCM)
  service/                AssistantService (FGS), AssistantVoiceInteraction(+Session), AssistantRecognitionService,
                          AssistantTileService, BootReceiver, Haptics, ServiceStatus
  ui/                     MainActivity, StatusScreen, ConversationScreen, DiagnosticsScreen, BenchScreen, SystemStatusChecker
  diagnostics/            Logger (tag "AZ.<módulo>"), LogRing
app/src/test/             JVM: nlu, dialog, notifications, whatsapp, accessibility, voice, personalization (+ corpora .tsv)
app/src/androidTest/      DataLayerTest, RoomMessageStoreTest
docs/                     MASTER, ARCHITECTURE, PRODUCT, PROJECT_CONTEXT/STATE, TECHNICAL_DECISIONS, phases/PHASE_01..11, testing/*
tools/bench_pc.py         benchmark de ASR no PC (sherpa-onnx Python)
models/ (não versionado)  bench_pc/, device_backup/
```
Observação: `ARCHITECTURE.md`/`PROJECT_CONTEXT.md` citam nomes que **não existem** no código (`Vad`, `ActionExecutor`, `ConversationContext`, `CallDetector`, `GestureDispatcher`, `strings_voice.xml`). As frases faladas ficam em `dialog/Phrases.kt`; o contexto fica em campos privados do `DialogManager`.

### 1.2 Pontos de entrada
| Entrada | Classe | Efeito |
|---|---|---|
| Processo | `AssistenteApp.onCreate` | `AppGraph(this)` (quase tudo `lazy`) |
| Ícone do app | `ui/MainActivity` | `StatusScreen` (configuração/estado) |
| Assistente padrão (tecla lateral/segurar home) | `AssistantSessionService` → `AssistantSession.onShow` | `startAssistantActivity(MainActivity, chat=true)` → `ConversationScreen(autoStart)` → `dialog.runSession()` |
| Ladrilho (Configurações rápidas) | `AssistantTileService.onClick` | mesmo intent `chat=true` |
| Volume ↑+↓ por 0,8 s | `AssistantAccessibilityService.onKeyEvent` → `KeyEventHub.onActivate` | abre `MainActivity chat=true` |
| Notificação do WhatsApp | `WhatsAppNotificationListener.onNotificationPosted` | `MessageIngestor` → Room + `EventBus` |
| Conexão do listener | `onListenerConnected` | `graph.startNotificationPipeline()` (liga `Announcer`, carrega ajustes) |
| Conexão da a11y | `onServiceConnected` | `A11yBridge.attach`, receiver de depuração |
| Boot | `BootReceiver` | só registra no log |
| Depuração (adb) | extras de `MainActivity` (`sayx`, `openchat`, `rectest`, `e2e5`, `chatdump`, `readchat`, `audiotest`, `checkstore`, `footer`) e broadcast `br.com.assistentezap.DEBUG` (`say`, `click`, `settext`, `footer`) no serviço de a11y | testes no aparelho sem usar o microfone |

---

## 2. Diagramas (implementação atual)

### 2.1 Arquitetura geral
```mermaid
flowchart TB
  subgraph Android["Componentes Android (finos)"]
    MA[MainActivity / Compose]
    VIS[AssistantVoiceInteractionService<br/>+ SessionService]
    TILE[AssistantTileService]
    NLS[WhatsAppNotificationListener]
    A11Y[AssistantAccessibilityService]
    FGS[AssistantService FGS specialUse]
    BOOT[BootReceiver]
  end
  subgraph Graph["AppGraph (singleton no Application)"]
    DM[DialogManager]
    NLU[RuleBasedInterpreter + ContactMatcher]
    LEX[CompositeLexicon]
    ASR[SherpaSpeechRecognizer]
    TTS[SpeechQueue]
    GW[SwitchingGateway]
    RGW[A11yWhatsAppGateway]
    DGW[DemoGateway]
    MS[SwitchingMessageStore]
    ING[MessageIngestor]
    ANN[Announcer + NotificationQueue]
    BUS[(EventBus SharedFlow)]
    KEY[KeyEventHub]
    PBM[PlaybackMonitor]
    BR[A11yBridge]
  end
  subgraph Data
    ROOM[(Room assistente.db)]
    DS[(DataStore settings)]
    KS[(Keystore AES-GCM)]
    MODELS[(filesDir/models)]
  end
  WA[[WhatsApp com.whatsapp]]
  VIS --> MA
  TILE --> MA
  MA -->|runSession| DM
  NLS --> ING --> BUS
  ING --> ROOM
  BUS --> ANN --> TTS
  ANN -->|deliver| DM
  A11Y --> BR
  A11Y --> KEY --> DM
  DM --> NLU --> LEX
  DM --> ASR --> MODELS
  DM --> TTS --> MODELS
  DM --> MS
  DM --> GW
  GW --> RGW
  GW --> DGW
  RGW --> BR --> WA
  RGW -->|RemoteInput / contentIntent| WA
  PBM --> DM
  MS --> ROOM
  ROOM --- KS
  DS --> Graph
```

### 2.2 Dependências entre pacotes (imports reais)
```mermaid
flowchart LR
  ui --> di
  service --> di
  di --> dialog & nlu & voice & notifications & whatsapp & accessibility & audio & personalization & data & core
  dialog --> nlu & voice & notifications & whatsapp & personalization & core
  nlu --> core
  personalization --> nlu & data
  notifications --> core & data & nlu & voice
  whatsapp --> accessibility & notifications & nlu & core
  accessibility --> whatsapp
  accessibility --> di
  voice --> core & nlu
  audio --> core
```
Ciclos de pacote: **`accessibility ↔ whatsapp`** (`A11yBridge` importa `WhatsAppSelectors`; `whatsapp` usa `A11yGateway`) e **`accessibility → di → accessibility`** (o serviço lê `graph`). `nlu` não importa Android (ok). `notifications.Announcer` depende de `voice.tts`.

### 2.3 Comunicação entre componentes
```mermaid
flowchart LR
  NLS[Listener] -->|chamada direta| ING[MessageIngestor]
  ING -->|suspend ingest| ROOM[(RoomMessageStore)]
  ING -->|publish MessageArrived, CallRinging, CallEnded, NotificationRemoved| BUS[(EventBus)]
  BUS -->|collect| ANN[Announcer]
  BUS -->|collect MessageArrived| RSL[RecentSenderLexicon.refresh]
  ANN -->|lambda busy| G[AppGraph.busyReason]
  ANN -->|lambda deliver| DM[DialogManager]
  PBM[PlaybackMonitor.mediaActive StateFlow] -->|collect em AppGraph| AEW[watcher de fim do áudio]
  AEW -->|resumeAfterAudio → runSession| DM
  KEY[KeyEventHub] -->|lambdas| DM
  KEY -->|lambda| AO[AudioOps.stop]
  DM -->|StateFlow state, transcript| UI[ConversationScreen]
  DM -->|suspend| GW[WhatsAppGateway]
  DM -->|Flow RecognizerEvent| ASR
  DM -->|speakAndWait| TTS
  SS[ServiceStatus StateFlows] --> UI2[StatusScreen]
  DS[(DataStore Flows)] -->|onEach → @Volatile| G
```
Eventos **publicados e sem consumidor**: `CallEnded`, `NotificationRemoved`. **Declarados e nunca publicados**: `AudioPlaybackChanged`, `A11yScreenChanged`, `KeyShortcut` [C].

### 2.4 Sequência: "responde para João que estou chegando"
```mermaid
sequenceDiagram
  actor U as Usuário
  participant DM as DialogManager
  participant ASR as SherpaSpeechRecognizer
  participant NLU as RuleBasedInterpreter
  participant TTS as SpeechQueue
  participant GW as A11yWhatsAppGateway
  participant RI as RemoteInputReplier
  participant CO as ChatOpener
  participant TO as TextOps
  U->>DM: ativação (assistente/tile/teclas) → runSession
  DM->>ASR: listen(COMMAND)
  ASR-->>DM: Final(Utterance)
  DM->>NLU: interpret(texto, ctx)
  NLU-->>DM: REPLY_TEXT{contact, body}
  DM->>DM: resolve(contato): One / Uncertain→"Você quis dizer X?" / Ambiguous / NotFound
  DM->>TTS: "Enviar para João: ...?" (AwaitingConfirmation)
  U->>DM: "sim" → CONFIRM
  DM->>GW: reply(chatKey, nome, texto)
  alt notificação com RemoteInput ainda viva
    GW->>RI: reply → PendingIntent.send
    RI-->>GW: E2 se a notificação mudar em ≤6 s, senão E1
  else fallback
    GW->>CO: open(chatKey, nome)
    CO-->>GW: SUCCESS E2 (cabeçalho confere) ou FAILED(locked/not_found...)
    GW->>TO: send(texto) → setText + clicar Enviar
    TO-->>GW: E2 se surgir bolha com o mesmo texto
  end
  GW-->>DM: OperationResult
  DM->>TTS: E2 "Enviada" / E1 "não consegui confirmar" / falha
  DM->>ASR: próximo turno (loop até STOP, 2 silêncios ou 3 UNKNOWN)
```

### 2.5 Máquinas de estado
**DialogState** (`dialog/DialogManager.kt`):
```mermaid
stateDiagram-v2
  [*] --> Idle
  Idle --> Listing: CHECK_NEW
  Idle --> AwaitingMore: lote >5 / deliverQueued
  Listing --> Listing: SELECT_ITEM / próximo
  Idle --> AwaitingRecipient: pedido sem contato e sem selecionado
  AwaitingRecipient --> Idle: nome recebido → reexecuta o pedido original
  Idle --> AwaitingContactConfirm: score < 0.9
  AwaitingContactConfirm --> Idle: sim → executa pedido original
  AwaitingContactConfirm --> AwaitingRecipient: não → "Diga o nome de novo"
  Idle --> AwaitingChoice: 2 candidatos próximos
  AwaitingChoice --> Idle: escolha (ordinal/nome) ou 2ª falha → cancela
  Idle --> AwaitingBody: REPLY_TEXT sem corpo
  AwaitingBody --> AwaitingConfirmation: ditado recebido
  Idle --> AwaitingConfirmation: REPLY_TEXT com corpo e confirmBeforeSend
  AwaitingConfirmation --> Idle: sim → send (E2/E1)
  AwaitingConfirmation --> AwaitingBody: não / voltar
  Idle --> AwaitingRecordStart: SEND_AUDIO
  AwaitingRecordStart --> Recording: sim → gateway.startRecording SUCCESS
  AwaitingRecordStart --> Idle: não / falha
  Recording --> Idle: volume ↓ / "enviar" / volume ↑ / "cancela" / limite 5 min
  AwaitingMore --> Idle: não / leitura concluída
  note right of Idle: expira contexto após 120 s sem fala; universais (STOP, CANCEL, HELP, REPEAT) valem em todos os estados
```
**Sessão de voz** (`runSession`): `sessionActive` false → true; sai com STOP, 2× `NO_SPEECH`, 3× UNKNOWN, `NO_MODEL/ERROR`, ao tocar áudio (`playAudio` encerra e liga `resumeAfterAudio`) e ao iniciar gravação. Reaberta por: fim do áudio (watcher do `PlaybackMonitor`), volume ↓ que parou o áudio, envio/cancelamento da gravação por teclas, gravação abortada, entrega da fila (`Announcer`).

**Serviços Android:**
```mermaid
stateDiagram-v2
  state Listener {
    [*] --> Desconectado
    Desconectado --> Conectado: onListenerConnected → setListener(true), startNotificationPipeline (1× por processo)
    Conectado --> Desconectado: onListenerDisconnected → requestRebind
  }
  state A11y {
    [*] --> Off
    Off --> On: onServiceConnected → A11yBridge.attach
    On --> Off: onUnbind → detach (também por force-stop ou atualização que muda capacidades, KL-23)
  }
  state FGS {
    [*] --> Parado
    Parado --> Rodando: botão na StatusScreen → startForeground(specialUse)
    Rodando --> Parado: botão / onDestroy (START_NOT_STICKY, não religa após morte nem boot)
  }
```

### 2.6 Reconhecimento e interpretação de voz
```mermaid
flowchart TD
  A[AudioRecord VOICE_RECOGNITION 16 kHz mono, quadros de 512] --> B[buffer bruto até maxListen+2 s]
  A --> V[Silero VAD: só isSpeechDetected]
  V --> E[Endpointer: início −400 ms, fim após 800 ms cmd / 1200 ms ditado de silêncio, +250 ms de cauda]
  B --> S[trecho bruto contínuo]
  E --> S
  E -->|sem fala por 8 s cmd / 10 s ditado| NS[Failed NO_SPEECH]
  S --> P[RecognizerPool.get nemo-pt: OfflineRecognizer CTC int8, 4 threads, liberado após 60 s ocioso]
  P --> D[decode → texto]
  D --> H{HallucinationFilter}
  H -->|rejeita| F[Failed FILTERED]
  H -->|aceita| U["Utterance(text, mode, confidence = null)"]
  U --> N[Normalizer + fixAsrVariants]
  N --> R{RECORDING e palavra de fim?}
  R -->|sim| FIN[FINISH_AUDIO]
  R -->|não| UC[UniversalCommands]
  UC -->|casou| I[Interpretation source UNIVERSAL]
  UC -->|não| RU["regras na ordem: preferência → listar contatos → apelido → ligação → abrir conversa → responder → áudio → tocar esse → mensagens"]
  RU --> CM[ContactMatcher.find/resolve: chave fonética, Levenshtein, siglas faladas, nasal ã=an]
  CM --> I2[Interpretation intent + entities + confidence]
  I2 --> DM[DialogManager.dispatch]
```
Modo do próximo turno: `DICTATION` só em `AwaitingBody`. Mesmo modelo nos dois modos. `Utterance.confidence` é sempre `null`; o diálogo não usa `confidence` nem `alternatives` do NLU [C].

### 2.7 Automação do WhatsApp
```mermaid
flowchart TD
  subgraph Abrir["ChatOpener.open (TD-10)"]
    L{tela bloqueada?} -->|sim| FL[FAILED locked]
    L -->|não| C{a11y conectada?}
    C -->|não| UN[UNAVAILABLE a11y_off]
    C -->|sim| AO{já está na conversa?}
    AO -->|sim| OK[SUCCESS E2]
    AO -->|não| N1[contentIntent da notificação] -->|cabeçalho confere em 6 s| OK
    N1 -->|falhou| N2[wa.me pelo telefone ContactPhoneLookup] -->|confere| OK
    N2 -->|falhou| N3[busca: abrir WhatsApp → voltar até a lista → search_bar → setText → linha que casa → clicar] --> OK
  end
  OK --> OP{operação}
  OP --> T[TextOps: entry.setText → send → bolha nova com o mesmo texto = E2]
  OP --> AU[AudioOps.play: control_btn 'Reproduzir…' ordinal; rola até 3×; E2 se o rótulo mudar ou mídia ativa]
  OP --> RC[RecordingOps.start: espera voice_note_btn parado e dentro da tela → segurar 700 ms + deslizar 3× a altura → travado = discard+send visíveis]
  RC --> RF[finish: draft_send_v2 → nova bolha de voz = E2 / cancel_btn_v2 → sem bolha = E2]
  OP --> CR[ChatReader.read: rola até o fim, lê linhas conversation_row_*, separador de data, corta em Hoje]
  RI[RemoteInputReplier: ação da notificação, sem abrir nada] -.primeira tentativa para responder.-> T
```
Todos os seletores ficam em `whatsapp/WhatsAppSelectors.kt` (ids do WhatsApp 2.26.47.82 pt-BR). Gestos usam só posições relativas aos bounds de um nó (`A11yBridge.holdAndSwipe`).

### 2.8 Áudio e microfone
```mermaid
sequenceDiagram
  participant DM as DialogManager
  participant MIC as AudioCapture
  participant TTS as SpeechQueue
  participant WA as WhatsApp (mídia)
  participant PBM as PlaybackMonitor
  participant HAP as Haptics
  Note over DM,TTS: Turnos em sequência: o microfone fecha durante a fala (sem barge-in, KL-24)
  DM->>TTS: speakAndWait (foco GAIN_TRANSIENT_MAY_DUCK, USAGE_ASSISTANT)
  TTS-->>DM: DONE (abandona o foco ao esvaziar a fila)
  DM->>MIC: listen (AudioRecord abre) → fecha ao fim da fala
  DM->>TTS: "Vou tocar o áudio..."
  DM->>WA: playVoice → sessão encerrada (mic fechado, KL-06)
  WA-->>PBM: onPlaybackConfigChanged (mídia ativa, qualquer app)
  PBM-->>DM: inativa por 1,5 s → "Fim do áudio." → runSession
  DM->>WA: startRecording (o WhatsApp é dono do microfone)
  DM->>HAP: bipe 880 Hz USAGE_ASSISTANT + vibração (pode entrar na gravação)
  Note over DM: sessão encerrada durante a gravação; teclas de volume terminam (KL-08)
  participant ANN as Announcer
  ANN->>PBM: awaitNotificationSound (≤1 s para começar, ≤6 s para acabar)
  ANN->>TTS: "Mensagem de X." (ou fila, se ocupado) / ligação = URGENT interrompe a fala
```

---

## 3. Módulos

| Módulo | Responsabilidade | Arquivos/classes principais | Entradas | Saídas | Depende de | Usado por | Estado | Problemas conhecidos |
|---|---|---|---|---|---|---|---|---|
| `core` | Contratos e barramento | `Contracts.kt` (Utterance, Interpretation, IntentType, Entities, IncomingMessage, ChatEntry/ChatHistory, OperationResult, Evidence E0–E3, BusyReason, QueuedNotices, CallEvent), `Events.kt` (EventBus) | — | tipos, SharedFlow (buffer 64, `tryEmit`) | coroutines | todos | estável | 3 eventos nunca publicados; `AppDispatchers` não usado; `tryEmit` descarta evento em silêncio se o buffer encher |
| `di` | Composição + **orquestração** | `AppGraph` | Context, Flows do DataStore | singletons `lazy`, lambdas entre módulos | todos | services, ui | funcional | Concentra lógica de negócio (fim do áudio, retomada da sessão, `busyReason`, `healthIssues`); `demoMode` em cache (ver B1); 245 linhas, nomes totalmente qualificados |
| `voice.asr` | Fala → texto offline | `AudioCapture`, `Endpointer`, `SherpaSpeechRecognizer`, `RecognizerPool`, `SherpaConfigs`, `HallucinationFilter` | microfone, `models/nemo-pt`, `models/vad/silero_vad.onnx` | `Flow<RecognizerEvent>` | Sherpa-ONNX 1.13.8 | DialogManager, bench | [A] ao vivo; WER 22,9–23,5% | sem confiança/N-best; nomes próprios erram (KL-05); um modelo CTC sem hotwords; VAD criado a cada `listen` |
| `voice.tts` | Texto → fala | `SpeechQueue`, `SherpaPiperBackend` (miro-high), `AndroidTtsBackend`, `AudioGain` | texto, rate/volume | áudio, `events`, `isSpeaking` | Sherpa, AudioManager | DialogManager, Announcer, AppGraph | [A] | recarga do Piper ~3,7 s após 60 s ocioso; Sherpa fixado em 1.13.8 (KL-22) |
| `voice.bench` | Benchmark WER/latência | `VoiceBench`, `CorpusRecorder` | corpus gravado | TSV/log | asr, tts | `BenchScreen` | ferramenta | — |
| `nlu` | Texto → intenção + entidades | `RuleBasedInterpreter` (IntentInterpreter), `UniversalCommands`, `ContactMatcher` (LexiconProvider), `Normalizer`, `Phonetics`, `Lexicon` | texto, `InterpretationContext` (modo + nº de itens) | `Interpretation` | core | DialogManager | [J] golden 220/220; [A] intenções certas na maioria | sem contexto do pedido anterior ("e da Ana?"); `fixAsrVariants` com variantes fixas; corpus dourado escrito pelo assistente (viés otimista) |
| `dialog` | Estado da conversa, confirmações, orquestração | `DialogManager`, `Phrases`, `DialogSettings`/`SettingsDialogSettings`, `DemoData` (DemoLexicon/DemoMessageStore/DemoGateway) | Utterance/texto, callbacks do AppGraph | falas, chamadas ao gateway, `StateFlow` | nlu, asr, tts, notifications.MessageStore, whatsapp.WhatsAppGateway, personalization.AliasWriter | AppGraph, UI, debug | [J] 53 testes; [A] parcial | classe grande com muitas responsabilidades; estado mutável sem sincronização (B4); `resumeAfterAudio` público e alterado de fora |
| `personalization` | Léxico de contatos/apelidos | `PersonalizationRepository` (+`CompositeLexicon`), `RecentSenderLexicon`, `ContactPhoneLookup` | ContactsContract, Room, cache de remetentes | `LexiconEntry`, apelido salvo, intent wa.me | data, nlu | nlu, dialog, ChatOpener | [A] parcial | léxico só é carregado pela `ConversationScreen` (B2); tabelas `phrase`, `alias LEARNED` e `correction` (só escrita) sem uso real |
| `notifications` | Notificações → mensagens/ligações; anúncio | `WhatsAppNotificationListener`, `NotificationExtractor`, `NotificationParser`, `MessageIngestor`, `RoomMessageStore`, `NotificationHandles`, `CallTracker`, `Announcer`, `NotificationQueue` | `StatusBarNotification` | Room cifrado, eventos, PendingIntents em memória, falas | core, data, nlu, voice.tts | AppGraph, gateway, dialog | texto individual [A]; demais tipos NÃO VERIFICADOS | marcadores de voz/foto/grupo/ligação são suposição (KL-14); `seen` cresce sem limite; handles perdidos se o processo morrer |
| `whatsapp` | Agir no WhatsApp | `WhatsAppGateway`, `SwitchingGateway`, `A11yWhatsAppGateway`, `ChatOpener`, `ChatReader`, `AudioOps`, `TextOps`, `RecordingOps`, `RemoteInputReplier`, `WhatsAppSelectors` | nome/chatKey, árvore a11y | `OperationResult` com evidência | accessibility, notifications | dialog, AppGraph | [A] 1–2× por operação, conversa "Você" | 1 versão do WhatsApp; `AudioOps.playing` pode ficar preso (B5); `RemoteInput` nunca testado ao vivo |
| `accessibility` | Ponte com a UI do WhatsApp + teclas | `AssistantAccessibilityService`, `A11yBridge` (A11yGateway), `UiNode`, `NodeFinder`, `ScreenDetector`, `KeyEventHub` | eventos de tecla, `rootInActiveWindow` | snapshot `UiNode`, cliques, gestos | whatsapp.WhatsAppSelectors, di | whatsapp, AppGraph | [A] | `snapshot()` converte a árvore toda a cada consulta (polling de 120 ms); `onAccessibilityEvent` ignorado (só polling); receiver de depuração `RECEIVER_EXPORTED` em builds debug |
| `audio` | Saber se há mídia tocando | `PlaybackMonitor` | `AudioPlaybackCallback` | `mediaActive`, `awaitNotificationSound` | AudioManager | AppGraph, Announcer, AudioOps | [A] | não sabe de qual app vem a mídia (qualquer player conta) |
| `data` | Persistência | `AppDatabase` v1 (contact, alias, phrase, correction, message_cache, operation_log), `Daos`, `Settings`, `SecureStore` | — | DAOs, Flows | Room, DataStore, Keystore | todos | [A] cifrar/decifrar ok | `operation_log` e `phrase` sem uso; sem migrations (v1) |
| `service` | Componentes de sistema | `AssistantService`, `AssistantVoiceInteractionService`/`AssistantSessionService`/`AssistantSession`, `AssistantRecognitionService` (stub), `AssistantTileService`, `BootReceiver`, `Haptics`, `ServiceStatus` | intents do sistema | Activity, FGS | di, ui | sistema | parcial | FGS só manual; boot não faz nada; sessão pela tecla lateral não ouviu [A] |
| `ui` | Configuração, depuração | `MainActivity` (navegação + ~10 comandos adb), `StatusScreen`, `ConversationScreen`, `DiagnosticsScreen`, `BenchScreen`, `SystemStatusChecker` | toques, intents | chamadas ao grafo | di | usuário/sistema | funcional | a sessão de voz depende da `ConversationScreen` "de demonstração"; `MainActivity` mistura UI e harness de teste |

**Acoplamentos e duplicações:**
- `AppGraph` faz orquestração (watcher de fim de áudio, retomada da sessão, ocupado/livre, aviso de saúde): lógica de fluxo dividida entre `AppGraph` e `DialogManager`.
- Duplicados: `WHATSAPP_PACKAGES` em `WhatsAppNotificationListener` e `NotificationParser`; dump do rodapé em `MainActivity` (`footer`) e no receiver de depuração da a11y; "abrir conversa por chatKey do cache" repetido em 4 métodos de `A11yWhatsAppGateway`.
- Estado de "tocando/gravando" em 3 lugares: `AudioOps.playing`, `RecordingOps.recording` e `DialogState.Recording` (sincronizados à mão).
- Estado de demonstração ligado em 3 trocas (`SwitchingMessageStore`, `SwitchingGateway`, léxico demo), todas lendo `AppGraph.demoMode`.

---

## 4. Rastreamento das funcionalidades

| Funcionalidade | Módulo | Classe/arquivo | Dependências | Estado | Evidência |
|---|---|---|---|---|---|
| ASR offline pt-BR (comando/ditado) | voice.asr | `SherpaSpeechRecognizer`, `Endpointer` | nemo-pt, Silero VAD | Implementada e validada | [A] sessões ao vivo; WER 22,9% (TD-04), 23,5% com endpointing (TD-21, offline) |
| Filtro de alucinação | voice.asr | `HallucinationFilter` | — | Implementada, mas não validada | [J] `VoiceLogicTest`; criada para o Whisper, que não é usado |
| TTS Piper + fallback Android TTS | voice.tts | `SpeechQueue`, `SherpaPiperBackend`, `AndroidTtsBackend` | tts-miro-high | Implementada e validada | [A] |
| Pré-carga da voz | di/tts | `AppGraph.warmUpVoice`, `SpeechQueue.preload` | — | Implementada, mas não validada | [D] log `voz pronta=` previsto |
| NLU por regras (22 intenções) | nlu | `RuleBasedInterpreter`, `UniversalCommands` | léxico | Implementada e validada (JVM); parcial ao vivo | [J] golden 220/220, ASR-robustez 24/25; [A] |
| Resolução de nomes (fonética, siglas, ã=an) | nlu | `ContactMatcher`, `Phonetics`, `Normalizer` | contatos | Implementada parcialmente | [J] `NameMatchingTest`; [A] falhas reais "Natan", "Lucídio", "CTF" |
| Destinatário seguro (confirmar se score < 0,9; "Não achei") | dialog | `DialogManager.resolve/announced/correctContact` | ContactMatcher | Implementada e validada (parcial) | [A] 13:04 e 13:33 sem ação para contato errado; [J] |
| Remetentes fora da agenda no léxico | personalization | `RecentSenderLexicon` | message_cache | Implementada, mas não validada | [J] `RecentSenderLexiconTest` |
| Listar contatos por nome | nlu/dialog | `LIST_CONTACTS`, `ContactMatcher.withName` | — | Implementada, mas não validada | [J] |
| Apelidos explícitos ("X é a Maria") | personalization/dialog | `assignAlias`, `PersonalizationRepository.saveAlias` | Room | Implementada, mas não validada | [J]; aparelho NÃO VERIFICADA |
| Aprendizado de nomes (alias LEARNED) | personalization | tabela `alias.source` | — | Não implementada | [C] coluna sem uso (PHASE_08 item 4c) |
| Velocidade/volume da voz por voz | dialog/data | `preference`, `SettingsDialogSettings` | DataStore | Implementada, mas não validada | [J] |
| "Tem mensagem nova?" / ler / próximo | dialog/notifications | `checkNew`, `readAll`, `select`, `RoomMessageStore` | listener, Room | Implementada e validada | [A] 13:33 resumo real e navegação |
| Captura de notificação de texto individual | notifications | `NotificationParser`, `MessageIngestor` | listener | Implementada e validada | [A] |
| Notificação de áudio/foto/vídeo/doc/grupo | notifications | `NotificationParser.classify` | — | Implementada, mas não validada | [D] KL-14; só texto observado |
| Cache cifrado com TTL | data/notifications | `RoomMessageStore`, `SecureStore` | Keystore | Implementada e validada | [A] cifrar/decifrar; [I] `RoomMessageStoreTest` |
| Anúncio "Mensagem de X" ao chegar | notifications | `Announcer` | `proactiveAnnounce` | Implementada e validada | [A] Fase 06 inc. 2 |
| Fila durante áudio/gravação/conversa + resumo único | notifications/dialog | `NotificationQueue`, `Announcer.route`, `DialogManager.deliverQueued` | busyReason | Implementada, mas não validada | [J] `NotificationQueueTest` |
| Anúncio de ligação | notifications | `CallTracker`, `Announcer.callPhrase` | parser de ligação | Implementada, mas não validada | [D] só log "chamada tocando"; fala e tempo não medidos |
| "Quem está ligando?" | dialog | `callInfoPhrase` | CallTracker | Implementada, mas não validada | [J] |
| Abrir conversa (notificação → telefone → busca) | whatsapp | `ChatOpener` | a11y, contatos | Implementada e validada | [A] `already_open`/`search`/`phone`; falha `whatsapp_ui` não investigada |
| OPEN_CHAT por voz | dialog | `dispatch OPEN_CHAT` | ChatOpener | Implementada, mas não validada | VALIDATION: "Não verificado" |
| Ler histórico da conversa ("de hoje", "últimas") | whatsapp/dialog | `ChatReader`, `readHistory` | a11y | Implementada e validada (parcial) | [A] conversa própria e com outras pessoas; mensagens recebidas (`fromMe`) inferidas |
| Tocar áudio da conversa | whatsapp | `AudioOps.play` | a11y | Implementada e validada | [A] SUCCESS E2 |
| Tocar "esse/o segundo" após ler o histórico | dialog | `historyAudios` | ChatReader | Implementada, mas não validada | [J] |
| Parar áudio (volume ↓) | accessibility/whatsapp | `KeyEventHub`, `AudioOps.stop` | a11y | Implementada e validada | [A] 2× E2 |
| Parar áudio por voz | dialog | `STOP_AUDIO` | — | Com falha conhecida | o microfone fica fechado durante o áudio (KL-06): só funciona reativando |
| Retomar a escuta após o fim do áudio | di | watcher `startAudioEndWatch` | PlaybackMonitor | Implementada e validada | [A] 13:02 e 13:37 confirmados pelo usuário |
| Escuta contínua após tarefas | dialog/di | `runSession` reaberto por callbacks | mic em segundo plano (hipótese KL-09) | Implementada parcialmente | [A] só neste aparelho; tela bloqueada/reboot NÃO VERIFICADAS |
| Responder por RemoteInput | whatsapp | `RemoteInputReplier` | `NotificationHandles` | Implementada, mas não validada | [J]; nunca executada no aparelho |
| Responder digitando (fallback) | whatsapp | `TextOps` | ChatOpener | Implementada e validada (parcial) | [A] E2, só na conversa "Você" |
| Gravar e enviar áudio (botão nativo) | whatsapp | `RecordingOps`, `A11yBridge.holdAndSwipe` | a11y gestos | Implementada e validada (parcial) | [A] E2 locked + sent, só na conversa "Você"; correção do caso wa.me sem reprodução |
| Terminar a gravação por teclas | accessibility | `KeyEventHub` (↓ envia, ↑ cancela) | — | Implementada e validada | [A] volume ↓ enviou |
| Terminar a gravação por voz | dialog | `FINISH_AUDIO` | — | Implementada parcialmente | [A] por fala injetada (broadcast); microfone real durante a gravação não medido (KL-08) |
| Descartar a gravação após 5 min | whatsapp | watchdog em `A11yWhatsAppGateway` | — | Implementada, mas não validada | [C] |
| Sinal bipe + vibração | service | `Haptics.startSignal` | — | Implementada, mas não validada | [D] risco de o bipe entrar na gravação |
| Assistente padrão (tecla lateral) | service | `AssistantVoiceInteractionService`, `AssistantSession` | ROLE_ASSISTANT | Com falha conhecida | [A] abriu o app às 15:03, mas o microfone não abriu (causa não determinada) |
| Ladrilho | service | `AssistantTileService` | — | Implementada, mas não validada | nunca executado |
| Atalho volume ↑+↓ | accessibility | `KeyEventHub.onActivate` | a11y | Implementada, mas não validada | [J] `AutomationTest` |
| Configuração inicial guiada (status + fala) | ui | `StatusScreen`, `SystemStatusChecker` | RoleManager, Settings | Implementada, mas não validada | build ok; UI não testada |
| Aviso de saúde (a11y/listener desligado) | di/dialog | `healthIssues` | demoMode | Implementada parcialmente | [J]; ver B1 (não avisa se o listener nunca conectou) |
| Modo demonstração | dialog/di | `DemoData`, `Switching*` | DataStore `demo_mode` (padrão true) | Implementada e validada | [A] |
| FGS | service | `AssistantService` | — | Implementada parcialmente | só pelo botão; não usado pelo fluxo de voz |
| Comportamento após reinicialização | service | `BootReceiver` | — | Não implementada | só registra no log |
| Interromper a fala ("parar" enquanto fala) | — | — | — | Não implementada | PHASE_09 |
| Contexto conversacional ("e da Ana?") | — | — | — | Não implementada | PHASE_10 |
| Palavra de ativação | — | — | — | Não implementada | PHASE_11 |
| Atender/rejeitar ligações | — | — | — | Não implementada | KL-16 (fora do escopo) |

---

## 5. Integração entre módulos

| Mecanismo | Onde | Uso real | Situação |
|---|---|---|---|
| Interfaces | `SpeechRecognizer`, `SpeechSynthesizer`/`SpeechBackend`, `IntentInterpreter`, `LexiconProvider`, `AliasWriter`, `MessageStore`/`MessageSink`, `WhatsAppGateway`, `ReplySender`, `A11yGateway`, `DialogSettings` | o `DialogManager` só conhece interfaces → testável em JVM com fakes | funciona |
| Eventos (`EventBus` SharedFlow) | `MessageIngestor` → `Announcer`, `AppGraph` (refresh do léxico) | só `MessageArrived` e `CallRinging` têm consumidor | parcial |
| Callbacks/lambdas | `AppGraph` injeta `busy`, `deliver`, `takeQueued`, `signal`, `healthIssues`, `isAudioPlaying`, `callInfo`, `onRecordingAborted`, lambdas do `KeyEventHub` | principal forma de ligar os módulos | funciona; dificulta ver o fluxo |
| Flows/StateFlow | `DialogManager.state/transcript` (UI), `ServiceStatus` (UI), `PlaybackMonitor.mediaActive` (watcher), `Settings.*` (cache @Volatile), `RecognizerEvent` (Flow frio por fala), `SpeechQueue.events/isSpeaking` | — | funciona |
| Estado compartilhado | `@Volatile`: `AppGraph.demoMode/proactive/retentionHours/rate/volume/ttsVoice`, `AudioOps.playing`, `RecordingOps.recording`, `DialogManager.sessionActive/resumeAfterAudio` | flags lidas por vários módulos | frágil (B1, B4, B5) |
| Contexto Android | `context.graph` (extensão), `A11yBridge` segura a instância do serviço; `AppGraph` guarda `applicationContext` | services finos | funciona |
| Erros | `OperationResult(status, evidence, reason)` em toda ação no WhatsApp; `runCatching` no listener/announcer/ingestor; `RecognizerFailure`; `SpeechEventType.ERROR/INTERRUPTED` | o diálogo traduz `reason` em falas | funciona; parte das falhas é engolida só com log |
| Concorrência | um `appScope` (SupervisorJob + Default); `SpeechQueue` (worker + lock); `RecognizerPool` (Mutex); `NotificationQueue`/`CallTracker` (`@Synchronized`); polling (`awaitTree` 120 ms, watcher da fila 500 ms) | — | o `DialogManager` não é thread-safe e é chamado de várias corrotinas (B4) |
| Ciclo de vida | grafo vive com o processo; listener/a11y religados pelo sistema; FGS manual; `startNotificationPipeline` só ao conectar o listener; modelos ASR/TTS liberados após 60 s | — | sem plano para morte do processo/boot |

**Integrações completas:** listener → parser → Room → anúncio; voz → NLU → diálogo → gateway → a11y → WhatsApp (texto, áudio, histórico); fim do áudio → retomada; teclas → gravação/parada.
**Incompletas:** RemoteInput (não exercitado); ligação → fala (não medida); fila → resumo (só JVM); ativação pelo assistente padrão (abre, mas não ouve); confiança do ASR → diálogo (inexistente); `phrase`/`alias LEARNED`/`operation_log` (sem uso); eventos sem consumidor.

---

## 6. Android e recursos do dispositivo

| Recurso | Implementação | Observações |
|---|---|---|
| Permissões (manifesto) | `RECORD_AUDIO`, `READ_CONTACTS`, `POST_NOTIFICATIONS`, `FOREGROUND_SERVICE`, `FOREGROUND_SERVICE_SPECIAL_USE`, `RECEIVE_BOOT_COMPLETED`, `VIBRATE`, `REQUEST_IGNORE_BATTERY_OPTIMIZATIONS`; `<queries>` com.whatsapp + TTS_SERVICE. **Sem INTERNET.** | Concessão guiada por `StatusScreen`/`SystemStatusChecker`; listener e a11y só manualmente (KL-01); "configurações restritas" do Android 13+ (KL-04) |
| NotificationListenerService | `WhatsAppNotificationListener` (com.whatsapp, w4b) | `requestRebind` ao desconectar |
| AccessibilityService | `AssistantAccessibilityService`; config: `packageNames=com.whatsapp`, `flagReportViewIds`, `flagRetrieveInteractiveWindows`, `flagRequestFilterKeyEvents`, `canPerformGestures`, `isAccessibilityTool=true` | eventos ignorados; usado como ponte (polling) e filtro de teclas de volume (só dentro do WhatsApp? **NÃO VERIFICADA**: `packageNames` pode limitar eventos, as teclas funcionaram com o WhatsApp na frente [A]) |
| VoiceInteractionService | `AssistantVoiceInteractionService` + `AssistantSessionService` + `AssistantRecognitionService` (stub que responde ERROR_CLIENT, só para o sistema aceitar o app como assistente) | `supportsAssist=true`; a sessão só abre a Activity e se esconde |
| Foreground service | `AssistantService` `specialUse` | só pelo botão; `START_NOT_STICKY`; não tem tipo `microphone` |
| Microfone | `AudioRecord` `VOICE_RECOGNITION` 16 kHz, aberto só durante `listen` | fechado durante a fala do app, a reprodução e a gravação do WhatsApp; captura com o WhatsApp na frente funcionou sem FGS de microfone (hipótese: a11y ativa isenta; KL-09) |
| Reconhecimento offline | Sherpa-ONNX 1.13.8, `nemo-pt` CTC int8 (+ Whisper possível via ajuste) | pool com liberação após 60 s |
| Síntese | Piper miro-high (Sherpa) → Android TTS | foco `GAIN_TRANSIENT_MAY_DUCK`, `USAGE_ASSISTANT` |
| Gravação/reprodução | o app não grava nem reproduz mensagens: usa os controles do WhatsApp via a11y | `PlaybackMonitor` para saber início/fim (anônimo) |
| Sinais | `Haptics`: vibração + bipe `AudioTrack` estático | — |
| Teclas | `KeyEventHub` (↑+↓ 0,8 s ativa; ↓ para áudio; ↓/↑ durante a gravação) | só funciona com a a11y ligada |
| Segundo plano | escuta reaberta por callbacks no `appScope` sem Activity visível | Android 17: falar em segundo plano exige FGS/Activity (KL-26); fabricantes matam processos (KL-09) |
| Reinicialização | listener/a11y religados pelo sistema; `BootReceiver` só registra; FGS não religa; caches em memória (`NotificationHandles`, `seen`, `RecentSenderLexicon`, `demoMode`) recomeçam do zero | NÃO VERIFICADA no aparelho |
| Backup | `allowBackup=false`, regras de extração excluem tudo | — |

**Conflitos possíveis entre serviços/recursos:**
- Microfone: AudioRecord do app × gravação do WhatsApp (o app fecha o mic; medido: nível ≈ metade, inteligibilidade não medida, KL-08); duas sessões simultâneas abrindo o `AudioRecord` (B4).
- Foco de áudio: fala do app × áudio do WhatsApp (o diálogo fala antes de tocar; a ligação URGENT fala sempre); TalkBack × fala do app e gestos (KL-17, NÃO VERIFICADA).
- A11y: `uiautomator`/`input swipe`/`am force-stop` desligam ou desconectam o serviço [A]; atualização do app que muda capacidades desliga a a11y (KL-23).
- `PlaybackMonitor` conta qualquer mídia de qualquer app como "áudio do WhatsApp".

---

## 7. Bugs e riscos

### 7.1 Bugs reproduzidos/observados (registrados em VALIDATION)
| # | Problema | Componente | Causa | Impacto | Afeta | Evidência |
|---|---|---|---|---|---|---|
| R1 | Nomes transcritos errado ("Natan"→"Natã/nota", "CTF"→"Set/Cet", "Lucídio"→"sídio") | `voice.asr` + `ContactMatcher` | CTC sem viés contextual; fonética limitada | pedidos bloqueados em confirmação ou "Não achei"; impediu testar enviar áudio | todas as ações com contato | [A] 13:33, 14:51; parcialmente mitigado em JVM (PHASE_08 inc. 1) |
| R2 | Sessão aberta pela tecla lateral não chegou a ouvir (o app saiu da frente 3,6 s depois) | `AssistantSession` → `MainActivity` → `ConversationScreen` | não determinada | ativação principal sem prova | uso sem telas | [A] 15:03 |
| R3 | Busca da conversa falhou com `whatsapp_ui` (o WhatsApp não mostrou lista nem conversa em 6 s) | `ChatOpener.openBySearch` | não investigada | "Não consegui abrir a conversa" | abrir/ler/tocar/enviar | [A] 13:33 |
| R4 | Gesto de gravar caiu fora da tela (conversa aberta pelo wa.me ainda deslizando) | `RecordingOps` | coordenadas lidas antes da animação acabar | não gravou | enviar áudio | [A] 14:51; corrigido (espera de 2 s), correção **não reproduzida** com wa.me |
| R5 | Leitura longa não pode ser interrompida | `DialogManager.readMessages` + sem barge-in | microfone fechado durante a fala; volume ↓ só para áudio do WhatsApp | usuário preso ouvindo | leitura | [D] KL-24 → PHASE_09 |
| R6 | Pergunta "Gravar…?" ficou sem resposta 2× | diálogo/ASR | hipótese: usuário esperando o bipe | não gravou | enviar áudio | [A] 15:37; frase mudada, não revalidada ao vivo |
| R7 | `am force-stop` desliga a acessibilidade | Android | comportamento do sistema | automação some em silêncio | toda automação | [A] |

### 7.2 Riscos encontrados no código (NÃO reproduzidos; hipóteses desta análise)
| # | Problema | Componente | Causa | Impacto | Afeta | Evidência |
|---|---|---|---|---|---|---|
| B1 | `demoMode` começa `true` e só segue o ajuste depois que o **listener conecta** (`startNotificationPipeline`) | `AppGraph` | `@Volatile var demoMode = true`, assinatura do Flow só em `startNotificationPipeline` | com o listener desligado/ainda não conectado o diálogo usa dados fictícios e o `DemoGateway`, que responde SUCCESS E2 a `reply` → pode dizer "Enviada" sem enviar (viola TD-12); o aviso `HEALTH_LISTENER` exige `!demoMode`, então **nunca avisa** que o listener está desligado; o `Announcer` fica mudo | envio, aviso de saúde, anúncio | [C] `di/AppGraph.kt` (demoMode, healthIssues), `dialog/DemoData.kt` |
| B2 | Léxico de contatos só carrega em `ConversationScreen.start()` (`importSystemContacts`) | `PersonalizationRepository` | `refresh()` não é chamado em outro lugar | sessão aberta por fila/fim do áudio/teclas/broadcast num processo novo → contatos vazios → "Não achei X" | resolução de contatos | [C] grep `importSystemContacts`; `snapshot` começa vazio |
| B3 | Reimportação dos contatos a cada sessão (lê `ContactsContract` inteiro + consulta por nome) | `PersonalizationRepository.importSystemContacts` | chamado em cada `start()`; não remove contatos apagados nem atualiza renomeados | latência ao abrir; léxico desatualizado | início da sessão | [C] |
| B4 | `runSession` usa check-then-set não atômico; `DialogManager` tem campos mutáveis (`selected`, `lastGroups`, `rejected` HashSet, `historyAudios`) sem sincronização e é chamado de várias corrotinas (UI, `Announcer.deliver`, watcher de áudio, `KeyEventHub`, broadcast de depuração) | `DialogManager` | `if (sessionActive) return; sessionActive = true` em `Dispatchers.Default` | duas sessões → dois `AudioRecord`/falas sobrepostas; estado corrompido | voz | [C] `DialogManager.kt` linhas 110–114 |
| B5 | `AudioOps.playing = true` mesmo quando o toque não é confirmado (UNCONFIRMED) | `AudioOps.play` + watcher | o watcher de fim exige mídia ativa antes (`wasActive`) | se nada tocar: `busyReason` fica AUDIO (notificações presas na fila), volume ↓ fica capturado para "parar", `resumeAfterAudio` nunca dispara → escuta não volta | fila, teclas, sessão | [C] `whatsapp/AudioOps.kt`, `di/AppGraph.kt` `startAudioEndWatch` |
| B6 | "Parar" da tela não cancela sessões abertas fora da tela | `ConversationScreen` | `job?.cancel()` só cancela o job da tela; `endSession` só baixa a flag | o microfone segue aberto até o fim da fala atual | UI de depuração | [C] |
| B7 | Microfone e fala em segundo plano dependem de isenção não documentada | `AppGraph` callbacks → `runSession` sem Activity/FGS | hipótese KL-09 (a11y ativa) | em outros aparelhos/Android 17 a escuta/anúncio podem falhar em silêncio (KL-26) | escuta contínua, anúncio, ligação | [D] KL-09/KL-26; [A] funcionou só no SM-M556B |
| B8 | Estado em memória perdido quando o processo morre | `NotificationHandles`, `MessageIngestor.seen`, `RecentSenderLexicon` | só em RAM | sem `contentIntent`/RemoteInput para mensagens antigas (cai para busca/digitação, exige tela desbloqueada); repost da notificação pode reanunciar mensagens | responder, anúncio | [C] |
| B9 | Uma notificação com N mensagens novas gera N anúncios "Mensagem de X." | `Announcer.route` por `MessageArrived` | sem agrupamento fora da fila | falas repetidas | anúncio | [C] |
| B10 | Bipe de início toca com a gravação já travada | `Haptics` / `DialogManager.startRecording` | ordem: gesto → `signal()` | bipe audível no começo do áudio enviado | áudio enviado | [D] VALIDATION 12:50 |
| B11 | `PlaybackMonitor` não distingue o app de origem | `audio` | API anonimiza | outra mídia tocando = "áudio tocando" (fila, teclas, fim do áudio errados) | áudio | [C] |
| B12 | `EventBus.publish` usa `tryEmit` (buffer 64) e ignora o retorno | `core/Events.kt` | — | evento perdido em rajada | anúncio, léxico | [C] |
| B13 | Seletores de uma única versão/idioma do WhatsApp; sem selftest | `WhatsAppSelectors` | TD-11 | qualquer atualização pode quebrar toda a automação | whatsapp | [D] KL-13 |
| B14 | `RemoteInput` com E2 por "notificação mudou" | `RemoteInputReplier` | sem recibo oficial (KL-18) | outra mensagem chegando na mesma conversa vira falso E2 → "Enviada" | responder | [C] + KL-18 |
| B15 | Receiver de depuração exportado aceita `say`/`click`/`settext` de qualquer app em build debug | `AssistantAccessibilityService` | `RECEIVER_EXPORTED` sem permissão | outro app pode injetar comandos (só em debug) | segurança em debug | [C] |
| B16 | RAM no aparelho final desconhecido; candidatos melhores (Parakeet 670 MB) mais pesados | voice | KL-21 | inviabilidade em aparelho mais fraco | ASR/TTS | [D] |

---

## 8. Decisões arquiteturais

### 8.1 Tecnologias e versões
| Item | Versão |
|---|---|
| Gradle wrapper | 9.8.2 (docs) |
| AGP | 9.5.3 (Kotlin embutido) |
| Kotlin | 2.4.21 · KSP 2.3.15 |
| JVM alvo | 17 |
| Compose BOM | 2026.09.00 (material3, ui) |
| Room | 2.8.5 (schema v1 exportado) |
| DataStore Preferences | 1.3.0 |
| Coroutines | 1.11.0 |
| AndroidX core 1.19.1 · lifecycle 2.11.1 · activity-compose 1.13.0 | — |
| Sherpa-ONNX | 1.13.8, AAR local (2.x quebra o Piper) |
| Modelos | ASR `nemo-pt` (NeMo FastConformer híbrido pt, ramo CTC, int8); VAD Silero; TTS Piper pt-BR `miro-high` int8 |
| Testes | JUnit 4.13.2; androidx.test runner 1.7.0 / ext 1.3.0; room-testing |

### 8.2 Decisões vigentes (TECHNICAL_DECISIONS)
| TD | Decisão | Status |
|---|---|---|
| 01 | minSdk 29, target/compile mais recentes | vigente |
| 02 | módulo único `:app`, `nlu` em Kotlin puro | vigente |
| 03 | DI manual (`AppGraph`) | vigente |
| 04 | ASR = Sherpa + `nemo-pt` para comando e ditado (Whisper descartado: WER e latência piores) | vigente; PHASE_08 reavalia (Parakeet TDT, Kroko, ramo transducer) |
| 05 | TTS Piper miro-high + Android TTS de reserva | vigente |
| 06 | NLU por regras/léxico, sem LLM | vigente; LLM local opcional só como experimento na PHASE_10 |
| 07 | máquina de estados explícita, contexto expira em 2 min | vigente |
| 08 | ativação: assistente padrão + teclas + ladrilho; sem palavra de ativação no MVP | pendente de validação |
| 09 | responder: RemoteInput → digitação | vigente |
| 10 | abrir conversa: contentIntent → wa.me → busca | vigente |
| 11 | a11y por ids/semântica, seletores num arquivo, gestos relativos | vigente |
| 12 | escala de evidência E0–E3; "enviado" só com E2+ | vigente |
| 13 | Room + DataStore; texto cifrado (Keystore AES-GCM) com TTL; SQLCipher descartado | vigente |
| 14 | sideload; Play Store depois | vigente |
| 15 | sem permissão INTERNET | vigente |
| 16 | sem fine-tuning no aparelho | vigente |
| 17 | áudio pelo botão nativo do WhatsApp (plano B MediaRecorder+compartilhar dispensado) | vigente, validado 1× |
| 18 | modelos carregados sob demanda, liberados após 60 s | vigente |
| 19 | configuração inicial assume ajuda de terceiro/TalkBack | vigente |
| 20 | testes por risco | vigente |
| 21 | endpointing com áudio bruto (não segmentos do VAD) | vigente |

**Descartadas (documentadas):** Hilt/Koin; multi-módulo; `SpeechRecognizer` do Android (pode usar nuvem); Whisper como padrão; Sherpa 2.x; SQLCipher; coordenadas fixas; DSP de palavra de ativação (só apps de sistema, KL-25); FGS `microphone` por ora (regras de início do Android 14+); Bixby/assistente do fabricante; Qwen3-ASR (pesado).

### 8.3 Decisões que merecem revisão (avaliação desta análise)
1. **Orquestração dentro do `AppGraph`**: o fluxo (retomar a sessão, ocupado/livre, fim do áudio) está espalhado entre `AppGraph` e `DialogManager` em lambdas. Um coordenador de sessão único, com um dono do microfone, reduziria B4/B5.
2. **Concorrência do `DialogManager`**: sem confinamento num único dispatcher/Mutex.
3. **`demoMode` com padrão `true` e trocas dinâmicas** (B1): a demonstração pode vazar para o uso real.
4. **Escuta em segundo plano sem FGS `microphone`**: apoiada numa observação de um aparelho (KL-09/26).
5. **Ativação pela `ConversationScreen` de depuração**: a sessão real depende de uma tela chamada "demonstração".
6. **ASR CTC sem confiança nem hotwords**: limita nomes; a escolha do modelo está em aberto (PHASE_08).
7. **Automação por polling da árvore inteira** (`snapshot` a cada 120 ms) em vez de eventos de a11y.
8. **Docs × código**: ARCHITECTURE/PROJECT_CONTEXT citam classes inexistentes (§1.1).

---

## 9. O que falta para funcionar integralmente
1. Validar no aparelho, com contatos reais: RemoteInput, envio de texto e áudio a outra pessoa, ligação anunciada, fila + resumo, tela bloqueada, após reinicialização (critérios abertos da PHASE_07).
2. Resolver a ativação pela tecla lateral que abre e não ouve (R2) e tirar a sessão da tela de demonstração.
3. Garantir que o modo real não dependa da conexão do listener (B1) e que o léxico carregue fora da tela (B2).
4. Reconhecimento de nomes (PHASE_08): corpus com nomes reais, modelo decidido com RAM/latência do aparelho, hotwords se transducer, aprendizado por confirmação (`alias LEARNED`), `Utterance.confidence`.
5. Interromper a fala por voz (PHASE_09) ou reserva por tecla (decisão do usuário pendente, KL-24).
6. Disponibilidade em segundo plano: FGS adequado ao Android 14–17, boot, fabricantes (KL-09/KL-26).
7. Selftest dos seletores para atualizações do WhatsApp (KL-13) e teste em outro aparelho/versão (KL-21).
8. Testes com mais de um usuário/voz; latência de ponta a ponta medida.

---

## 10. Respostas rápidas ao avaliador
| Pergunta | Resposta curta |
|---|---|
| O que já faz? | §0 e §4 (linhas "validada"): ler/anunciar mensagens, abrir conversa, ler histórico, tocar/parar áudio, enviar texto e áudio na conversa própria, tudo offline por voz |
| Como está organizado? | §1: um `:app`, pacotes por domínio, DI manual em `AppGraph` |
| Como os módulos se comunicam? | §2.3/§5: interfaces suspend + lambdas do `AppGraph` + `EventBus` + StateFlows |
| Como uma solicitação percorre o sistema? | §2.4, §2.6, §2.7 |
| O que funciona de fato? | evidência [A] em §4; quase tudo com 1–2 execuções num só aparelho |
| Gargalos de integração? | ativação → sessão (R2), nomes (R1), escuta em segundo plano (B7), estado compartilhado/concorrência (B1, B4, B5) |
| Decisões a rever? | §8.3 |
| O que falta? | §9 |

**Itens NÃO VERIFICADOS nesta análise:** números de testes e resultados (vêm dos docs; testes não executados aqui); comportamento de `packageNames` sobre o filtro de teclas; conteúdo de `docs/MASTER.md` e `PRODUCT.md` (não lidos por inteiro); existência de `models/fetch.sh`/`push.sh` (docs dizem que não existem neste PC); localização do `MASTER.md` (o CLAUDE.md cita `MASTER.md`; o arquivo está em `docs/MASTER.md`).
