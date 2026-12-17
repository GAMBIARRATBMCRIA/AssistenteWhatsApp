# ARCHITECTURE — implementação real

Caminhos relativos a `app/src/main/java/br/com/assistentezap/`. Legenda [C]/[J]/[A]/NV em [PROJECT_SNAPSHOT.md](PROJECT_SNAPSHOT.md).
O documento de arquitetura **planejada** do projeto está em `docs/ARCHITECTURE.md`. Divergências entre os dois estão no §8.

## 1. C4 — Contexto
```mermaid
flowchart TB
  user((Pessoa com deficiência visual))
  helper((Ajudante na 1ª configuração))
  app[AssistenteZap<br/>app Android offline]
  wa[[WhatsApp com.whatsapp / w4b]]
  android[[Android: Configurações, RoleManager,<br/>NotificationManager, AudioManager, Keystore]]
  contacts[[Agenda do Android<br/>ContactsContract]]
  pc[[PC do desenvolvedor<br/>adb, modelos, logs]]
  user -->|voz, teclas de volume, tecla lateral| app
  app -->|fala TTS, bipe, vibração| user
  helper -->|concede permissões| android
  app -->|lê notificações, RemoteInput, contentIntent| wa
  app -->|acessibilidade: lê a árvore, clica, digita, gestos| wa
  app -->|wa.me por telefone| wa
  app --> contacts
  app --> android
  pc -->|instala APK, copia modelos, injeta falas de teste| app
```
Sem rede: o manifesto não declara `INTERNET` (TD-15). Nenhum servidor.

## 2. C4 — Containers (um processo Android)
```mermaid
flowchart TB
  subgraph APK["APK br.com.assistentezap (processo único)"]
    ui[UI Compose<br/>MainActivity + telas]
    svc[Componentes de sistema<br/>NotificationListener, AccessibilityService,<br/>VoiceInteractionService, TileService, FGS, BootReceiver]
    core[Núcleo Kotlin<br/>AppGraph: diálogo, NLU, gateway, anúncio]
    voice[Motor de voz nativo<br/>Sherpa-ONNX JNI + ONNX Runtime]
  end
  subgraph Store["Armazenamento local do app"]
    db[(Room assistente.db)]
    ds[(DataStore settings)]
    ks[(Android Keystore)]
    files[(files/models ~860 MB<br/>files/bench)]
  end
  ui --> core
  svc --> core
  core --> voice --> files
  core --> db
  core --> ds
  db -. texto cifrado .- ks
```

## 3. C4 — Componentes (núcleo)
```mermaid
flowchart LR
  subgraph entrada[Entradas]
    CS[ConversationScreen]
    AAS[AssistantAccessibilityService]
    WNL[WhatsAppNotificationListener]
    DBG[comandos adb: MainActivity extras / broadcast DEBUG]
  end
  subgraph graph[AppGraph]
    DM[DialogManager]
    RBI[RuleBasedInterpreter]
    CM[ContactMatcher]
    LEX["CompositeLexicon = PersonalizationRepository + RecentSenderLexicon + DemoLexicon"]
    SSR[SherpaSpeechRecognizer]
    RP[RecognizerPool]
    SQ[SpeechQueue]
    SG[SwitchingGateway]
    AWG[A11yWhatsAppGateway]
    DG[DemoGateway]
    SMS[SwitchingMessageStore]
    RMS[RoomMessageStore]
    DMS[DemoMessageStore]
    ING[MessageIngestor]
    ANN[Announcer]
    NQ[NotificationQueue]
    CT[CallTracker]
    NH[NotificationHandles]
    KEH[KeyEventHub]
    PBM[PlaybackMonitor]
    BR[A11yBridge]
    CO[ChatOpener]
    CR[ChatReader]
    AO[AudioOps]
    TO[TextOps]
    RO[RecordingOps]
    RIR[RemoteInputReplier]
    EB[(EventBus)]
  end
  CS --> DM
  DBG --> DM
  AAS --> BR
  AAS --> KEH --> DM
  KEH --> AO
  WNL --> ING
  WNL --> NH
  ING --> RMS
  ING --> CT
  ING --> EB --> ANN
  ANN --> NQ
  ANN --> SQ
  ANN -->|deliver| DM
  DM --> RBI --> CM --> LEX
  DM --> SSR --> RP
  DM --> SQ
  DM --> SMS --> RMS
  SMS --> DMS
  DM --> SG --> AWG
  SG --> DG
  AWG --> CO & CR & AO & TO & RO & RIR
  RIR --> NH
  CO --> NH
  CO & CR & AO & TO & RO --> BR
  PBM -->|mediaActive| DM
```

## 4. Estrutura real dos módulos (pacotes)
| Pacote | Arquivos | Linhas aprox. | Android? | Testado em JVM |
|---|---|---|---|---|
| `nlu` | 6 | ~750 | não | sim (golden, nomes, robustez ASR) |
| `dialog` | 5 | ~970 | não (só interfaces) | sim (53 testes) |
| `voice/asr` | 8 | ~410 | sim (AudioRecord, Sherpa) | Endpointer, filtro |
| `voice/tts` | 7 | ~470 | sim | parcial |
| `voice/bench` | 5 | ~430 | sim | Wer |
| `notifications` | 15 | ~720 | listener, extractor | parser, fila |
| `whatsapp` | 10 | ~640 | RemoteInputReplier | sim, com A11yGateway falso |
| `accessibility` | 7 | ~360 | service, bridge | NodeFinder, ScreenDetector, KeyEventHub |
| `personalization` | 4 | ~150 | ContactsContract | RecentSenderLexicon |
| `data` | 5 | ~300 | sim | instrumentado (Room) |
| `service` | 7 | ~250 | sim | não |
| `ui` | 6 | ~720 | sim | não |
| `di`, `core`, `audio`, `diagnostics` | 7 | ~600 | parcial | não |

Regra documentada e cumprida: `nlu` não importa Android [C]. `dialog` depende só de interfaces [C].

## 5. Serviços Android e ciclos de vida
| Componente | Declaração (manifesto) | Iniciado por | Ciclo de vida real | Liga a | Arquivo |
|---|---|---|---|---|---|
| `AssistenteApp` | `application` | processo | cria `AppGraph` (quase tudo `lazy`) e o canal `assistant_service` | — | `AssistenteApp.kt` |
| `MainActivity` | launcher, `singleTop` | ícone, intents `chat=true`, adb | Compose; `onNewIntent` reabre a conversa | `StatusScreen` / `ConversationScreen` / `BenchScreen` / `DiagnosticsScreen` | `ui/MainActivity.kt` |
| `WhatsAppNotificationListener` | `BIND_NOTIFICATION_LISTENER_SERVICE` | sistema, após o usuário conceder | `onListenerConnected` → `startNotificationPipeline()` (**uma vez por processo**); `onListenerDisconnected` → `requestRebind` | `MessageIngestor`, `NotificationHandles` | `notifications/WhatsAppNotificationListener.kt` |
| `AssistantAccessibilityService` | `BIND_ACCESSIBILITY_SERVICE`, `packageNames=com.whatsapp`, gestos, filtro de teclas | sistema, após o usuário conceder | `onServiceConnected` → `A11yBridge.attach`, `setA11y(true)`, receiver DEBUG (só debug); `onUnbind` → detach; `onAccessibilityEvent` vazio | `A11yBridge`, `KeyEventHub` | `accessibility/AssistantAccessibilityService.kt` |
| `AssistantVoiceInteractionService` | `BIND_VOICE_INTERACTION`, `supportsAssist` | sistema, se o app for o assistente padrão | `onReady` só registra no log | — | `service/AssistantVoiceInteraction.kt` |
| `AssistantSessionService` / `AssistantSession` | `BIND_VOICE_INTERACTION` | gesto do assistente (tecla lateral, segurar home) | `onShow` → `startAssistantActivity(MainActivity chat=true)` → `hide()` | `MainActivity` | idem |
| `AssistantRecognitionService` | `RecognitionService` | outros apps (nunca usado) | responde `ERROR_CLIENT`; existe só para o sistema aceitar o app como assistente (KL-19) | — | `service/AssistantRecognitionService.kt` |
| `AssistantTileService` | `BIND_QUICK_SETTINGS_TILE` | toque no ladrilho | `startActivityAndCollapse(MainActivity chat=true)` | `MainActivity` | `service/AssistantTileService.kt` |
| `AssistantService` | FGS `specialUse` | **somente** o botão na `StatusScreen` | `startForeground`; `START_NOT_STICKY`; não é usado pelo fluxo de voz | `ServiceStatus` | `service/AssistantService.kt` |
| `BootReceiver` | `BOOT_COMPLETED` | boot | só registra no log | — | `service/BootReceiver.kt` |

Após reboot: o sistema religa o listener e a acessibilidade. O FGS não volta. Caches em memória recomeçam vazios. Comportamento real **NV**.

## 6. Dependências entre componentes
```mermaid
flowchart LR
  ui --> di
  service --> di
  accessibility -->|graph| di
  notifications -->|graph| di
  di --> dialog & nlu & voice & notifications & whatsapp & accessibility & audio & personalization & data & core & ui
  dialog --> nlu & voice & notifications & whatsapp & personalization & core
  personalization --> nlu & data
  notifications --> core & data & nlu & voice
  whatsapp --> accessibility & notifications & nlu & core
  accessibility --> whatsapp
  voice --> core & nlu
```
**Ciclos de pacote [C]:**
- `accessibility ↔ whatsapp`: `A11yBridge.snapshot` usa `WhatsAppSelectors.PACKAGE`; `whatsapp/*` usa `A11yGateway`.
- `di ↔ accessibility / notifications / ui`: os serviços leem `context.graph` e o `AppGraph` constrói os objetos desses pacotes. `di` também importa `ui.SystemStatusChecker` e `ui.MainActivity`.
- `di ↔ dialog` em tempo de execução: `DialogManager` chama lambdas do `AppGraph` e o `AppGraph` chama o `DialogManager`.

## 7. Problemas de integração
| # | Categoria | Problema | Arquivos / métodos | Evidência |
|---|---|---|---|---|
| I1 | Ativação | Sessão pela tecla lateral não abriu o microfone (a Activity saiu da frente 3,6 s depois) | `AssistantSession.onShow`, `MainActivity.onCreate/onNewIntent`, `ConversationScreen.start` | [A] 15:03:35, causa NV |
| I2 | Módulo isolado | A sessão de produção depende da `ConversationScreen` ("demonstração"). Não há coordenador de sessão fora da UI | `ui/ConversationScreen.kt` | [C] |
| I3 | Estado | `demoMode` em cache começa `true` e só segue o DataStore depois de `startNotificationPipeline` | `di/AppGraph.kt` (`demoMode`, `startNotificationPipeline`, `healthIssues`) | [C] |
| I4 | Estado | Com I3, `DemoGateway.reply` responde `SUCCESS E2` → "Enviada" sem envio; `HEALTH_LISTENER` exige `!demoMode` e nunca é falado | `dialog/DemoData.kt` `DemoGateway`, `AppGraph.healthIssues` | [C], NV no aparelho |
| I5 | Contexto | Léxico (`PersonalizationRepository.snapshot`) vazio até `importSystemContacts`, chamado só na `ConversationScreen` | `personalization/PersonalizationRepository.kt`, `ui/ConversationScreen.kt` | [C] |
| I6 | Concorrência | `runSession` com check-then-set não atômico, chamado de 6 lugares; `DialogManager` com campos mutáveis sem sincronização (`selected`, `lastGroups`, `rejected`, `historyAudios`, `unknownStreak`) | `DialogManager.runSession/handleText`; chamadas em `AppGraph` (`announcer.deliver`, `startAudioEndWatch`, `keyHub`, `realGateway.onRecordingAborted`) e `AssistantAccessibilityService.debugReceiver` | [C] |
| I7 | Microfone | Duas sessões simultâneas abririam dois `AudioRecord` | `voice/asr/AudioCapture.frames` | [C], NV |
| I8 | Estado | `AudioOps.playing=true` também em UNCONFIRMED. O watcher de fim só reage depois de ver mídia ativa, então pode ficar `true` para sempre: fila de notificações presa, volume ↓ capturado, escuta não volta | `whatsapp/AudioOps.play`, `AppGraph.startAudioEndWatch`, `AppGraph.busyReason`, `KeyEventHub.volumeDownIsStop` | [C] |
| I9 | Estado | "Ocupado" vem de quatro fontes: `RecordingOps.recording`, `DialogState.Recording`, `AudioOps.playing`, `sessionActive` | `AppGraph.busyReason` | [C] |
| I10 | Ciclo de vida | Só em memória: `NotificationHandles` (contentIntent/RemoteInput), `MessageIngestor.seen`, ids de `RecentSenderLexicon`, `demoMode`. Depois que o processo morre, responder cai na digitação (exige tela desbloqueada) | `notifications/NotificationHandles.kt`, `MessageIngestor.kt` | [C] |
| I11 | Ciclo de vida | `startNotificationPipeline` só roda quando o listener conecta. Sem o listener, `Announcer` e ajustes em cache não sobem | `AppGraph.startNotificationPipeline` | [C] |
| I12 | Segundo plano | Escuta e fala reabertas sem Activity nem FGS de microfone; funcionou no SM-M556B com a acessibilidade ligada (hipótese KL-09). No Android 17, áudio em segundo plano exige FGS (KL-26) | `AppGraph` callbacks → `DialogManager.runSession`; `AssistantService` (specialUse, manual) | [A] 1 aparelho |
| I13 | Áudio | Fala do app × áudio do WhatsApp: o diálogo encerra a sessão antes de tocar. A ligação (`URGENT`) fala mesmo com áudio tocando | `DialogManager.playAudio`, `Announcer.start` | [C] |
| I14 | Áudio | Bipe de início toca com a gravação já travada e pode ser gravado | `DialogManager.startRecording` → `signal()` → `Haptics.startSignal` | [D] |
| I15 | Áudio | `PlaybackMonitor` não identifica o app da mídia; outra mídia conta como áudio do WhatsApp | `audio/PlaybackMonitor.update` | [C] |
| I16 | Comunicação | `EventBus.publish` = `tryEmit` com buffer 64; o retorno é ignorado | `core/Events.kt` | [C] |
| I17 | Comunicação | Eventos sem consumidor (`CallEnded`, `NotificationRemoved`) ou nunca publicados (`AudioPlaybackChanged`, `A11yScreenChanged`, `KeyShortcut`) | `core/Events.kt`, `MessageIngestor.onRemoved` | [C] |
| I18 | Evidência | E2 do RemoteInput = "notificação da conversa mudou em ≤ 6 s". Mensagem nova do contato nesse intervalo vira falso E2 | `whatsapp/RemoteInputReplier.reply`, `NotificationHandles.lastChange` | [C] |
| I19 | Anúncio | N mensagens numa notificação → N falas "Mensagem de X." | `Announcer.route` por `MessageArrived` | [C] |
| I20 | Permissões | Sem a acessibilidade, gateway → `UNAVAILABLE a11y_off`. Sem o listener: sem mensagens, sem RemoteInput, `demoMode` preso. Sem contatos: sem `wa.me` e sem léxico (só remetentes recentes). Sem microfone: `AudioRecord` falha → `ERROR` | `ChatOpener.open`, `AppGraph`, `ContactPhoneLookup`, `AudioCapture` | [C] |
| I21 | Plataforma | Automação só com tela desbloqueada (KL-03); seletores de uma versão (KL-13); `force-stop`/`uiautomator` desligam a acessibilidade [A]; config. restrita do Android 13+ (KL-04); DSP de palavra de ativação só para apps de sistema (KL-25) | `ChatOpener`, `WhatsAppSelectors` | [D]/[A] |
| I22 | Segurança (debug) | Receiver `br.com.assistentezap.DEBUG` exportado, sem permissão: qualquer app injeta `say`/`click`/`settext` em build debug | `AssistantAccessibilityService.onServiceConnected` | [C] |

## 8. Componentes compartilhados, acoplamentos e duplicações
**Compartilhados (singletons no `AppGraph`):** `SpeechQueue` (diálogo, anúncio, fim do áudio), `SherpaSpeechRecognizer`, `CompositeLexicon`, `A11yBridge`, `NotificationHandles`, `PlaybackMonitor`, `appScope`, `EventBus`, `Settings`.

**Acoplamentos:**
- A orquestração está dividida entre `AppGraph` (retomar sessão, ocupado, fim do áudio, saúde) e `DialogManager`.
- `DialogManager.resumeAfterAudio` é público e alterado pelo `AppGraph`.
- `AppGraph` importa a UI (`ui.SystemStatusChecker`, `ui.MainActivity`).
- `MainActivity.handleDebugExtras` (~180 linhas) mistura navegação com o harness de teste e acessa os internos do grafo.

**Duplicações:**
| O quê | Onde |
|---|---|
| `WHATSAPP_PACKAGES` | `WhatsAppNotificationListener`, `NotificationParser` |
| dump do rodapé da tela | `MainActivity` (`footer`) e `AssistantAccessibilityService.debugReceiver` (`footer`) |
| `opener.open(messages.fromSender(nome).lastOrNull()?.chatKey, nome)` | 4 métodos de `A11yWhatsAppGateway` |
| injeção de fala | `MainActivity` `say`/`sayx` e broadcast `say` |
| "Switching" demo × real | `SwitchingGateway`, `SwitchingMessageStore`, lambda do léxico demo |

**Temporário/depuração no código de produção:** `DemoData.kt`, `ConversationScreen` ("Conversa de demonstração"), extras `rectest`/`e2e5`/`chatdump`/`readchat`/`audiotest`/`checkstore`/`footer`/`openchat`/`sayx` em `MainActivity`, receiver DEBUG, `fixAsrVariants` no NLU (marcado como provisório), `HallucinationFilter` (feito para o Whisper, que não é usado), `AppDispatchers` (não usado), tabelas `phrase` e `operation_log` (sem uso).

**Divergências em relação a `docs/ARCHITECTURE.md`:** não existem `Vad`, `ActionExecutor`, `ConversationContext`, `CallDetector`, `GestureDispatcher`, `IntentClassifier`/`EntityExtractor` (é tudo `RuleBasedInterpreter`) nem `strings_voice.xml` (as falas ficam em `dialog/Phrases.kt`).
