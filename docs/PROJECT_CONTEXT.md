# PROJECT_CONTEXT.md
Contexto operacional compacto. Leia junto com PROJECT_STATE.md e o PHASE_XX.md atual. Princípios: `../MASTER.md` (raiz do repo). Detalhes: ARCHITECTURE.md (só se necessário).

## Produto em 1 linha
Assistente de voz 100% offline para Android que opera o WhatsApp (ler notificações, tocar áudios, responder, enviar áudio, anunciar ligações) para usuários com deficiência visual.

## Decisões vigentes (resumo; detalhes em TECHNICAL_DECISIONS.md `TD-xx`)
| Tema | Decisão |
|---|---|
| Linguagem/UI | Kotlin, Compose (UI mínima: onboarding, ajustes, diagnóstico). Interação principal = voz. |
| SDK | minSdk 29, targetSdk/compileSdk = última estável na Fase 01 (TD-01) |
| Módulos Gradle | **Um único `:app`**; fronteiras por pacote + interfaces (TD-02) |
| DI | Manual (`AppGraph` no `Application`), sem Hilt (TD-03) |
| ASR | Sherpa-ONNX 1.13.8 atrás de `SpeechRecognizer`; modelo decidido por benchmark (TD-04, candidatos: nemo-pt, whisper tiny/base/small) |
| TTS | `SpeechSynthesizer` com 2 backends: Sherpa/Piper pt-BR e Android TTS (TD-05) |
| NLU | Sem LLM. Normalização → comandos universais → classificador por regras/léxico ponderado → extração de entidades (TD-06) |
| Contexto | Máquina de estados explícita (`DialogManager`) (TD-07) |
| Ativação | Sem wake-word no MVP. Assistente padrão do sistema (botão power/home) + atalhos (TD-08) |
| Responder | 1º `RemoteInput` da notificação; 2º automação a11y (TD-09) |
| Abrir conversa | 1º `contentIntent` da notificação; 2º deep link por telefone; 3º busca via a11y (TD-10) |
| Automação | `AccessibilityService`, nós semânticos; gestos só relativos aos bounds de um nó (TD-11) |
| Conclusão | Escala de evidência E0–E3; só anunciar "enviado" com E2+ (TD-12) |
| Dados | Room + DataStore; texto de mensagens só em memória + cache curto criptografado (Keystore) (TD-13) |
| Distribuição | Sideload/Android Studio agora; Play Store depois (exige declaração de a11y) (TD-14) |

## Mapa de pacotes (`app/src/main/java/br/com/assistentezap/`)
```
AssistenteApp.kt        Application; guarda AppGraph
di/AppGraph.kt          composição manual de dependências
core/                   Contracts.kt (tipos de contrato), Events.kt (Event, EventBus), AppDispatchers
voice/asr/              AudioCapture, Vad, SpeechRecognizer(+SherpaRecognizer)
voice/tts/              SpeechSynthesizer(+SherpaTts, AndroidTts), SpeechQueue (foco de áudio)
nlu/                    Normalizer, Phonetics, Lexicon, UniversalCommands, ContactMatcher (+`PersonalSignals`: variantes validadas e uso, só recuperação/ordem), RuleBasedInterpreter (implementa IntentInterpreter) [Kotlin puro; feito]
dialog/                 DialogManager, DialogState, ConversationContext, ActionExecutor
personalization/        Lexicon, Aliases, CorrectionLog, PhoneticMemory (memória fonética individual + uso de contatos; TD-22)
notifications/          WhatsAppNotificationListener, NotificationParser, MessageStore, CallDetector
whatsapp/               WhatsAppGateway (+supportsAudio), SwitchingGateway (demo×real), A11yWhatsAppGateway, ChatOpener, AudioOps, WhatsAppSelectors (RemoteInputReplier: Fase 05)
accessibility/          AssistantAccessibilityService, A11yBridge (impl. de A11yGateway), UiNode, NodeFinder, ScreenDetector, KeyEventHub (GestureDispatcher: Fase 05)
audio/                  PlaybackMonitor (AudioPlaybackCallback)
data/                   Room (AppDatabase v2, DAOs, `MIGRATION_1_2`), DataStore (Settings), SecureStore (Keystore)
service/                AssistantService (foreground), BootReceiver, AssistantVoiceInteraction*
ui/                     Compose: onboarding, settings, diagnostics
diagnostics/            Logger (objeto, tag por módulo), LogRing (buffer em memória)
```
Regra de dependência: `nlu` não importa Android. `dialog` só conhece interfaces (`WhatsAppGateway`, `SpeechSynthesizer`, `SpeechRecognizer`, `MessageStore`). Services Android são finos: delegam ao `AppGraph`.

## Contratos centrais (definição completa em ARCHITECTURE.md §6)
- `Utterance(text, mode: COMMAND|DICTATION, confidence?, durationMs)` — saída do ASR.
- `ContactCandidate(contactId, score, learned)`: `learned` = o score veio de variante fonética aprendida; candidato aprendido nunca autoriza ação direta (nota < 0,9 e trava no diálogo).
- `Interpretation(intent, entities, confidence, alternatives)` — saída do NLU. `entities.contact` sem candidatos = nome falado mas desconhecido (nunca usar a conversa selecionada no lugar).
- Destinatário: candidato único com score < 0.9 → `AwaitingContactConfirm` ("Você quis dizer X?") antes de qualquer ação.
- `QueuedNotices(BusyReason, messages)`: mensagens que chegam durante áudio/gravação/conversa viram um resumo único depois (PHASE_07 item 5).
- `IncomingMessage(id, chatKey, senderName, isGroup, kind, text?, postedAt, notifKey)`.
- `ChatHistory(result, entries: ChatEntry(kind, text?, voiceDurationSec?, fromMe?))`: o que está na conversa aberta (`WhatsAppGateway.readChat`, PHASE_07 item 8); `MessageScope.TODAY` = "de hoje".
- `WhatsAppGateway`: `readQueue()`, `openChat()`, `reply()`, `playAudio()`, `stopAudio()`, `startRecording()`, `finishRecording(send)`, `cancelRecording()` → `OperationResult(status, evidence, reason?)`.
- `Event` (Flow): `MessageArrived`, `CallRinging`, `NotificationRemoved`, `AudioPlaybackChanged`, `A11yScreenChanged`.

## Convenções
- Kotlin, Coroutines/Flow, sem threads manuais. Logs via `Logger` com tag por módulo; nunca logar texto de mensagem em release.
- Strings faladas em `res/values/strings_voice.xml` (pt-BR), curtas (≤ 2 frases).
- Qualquer mudança em contrato → atualizar este arquivo + ARCHITECTURE.md §6 no mesmo commit.
- Testes proporcionais ao risco (TEST_STRATEGY.md). Nunca declarar teste não executado.

## Dependências aprovadas (adicionar outras exige registro em TECHNICAL_DECISIONS.md)
AndroidX core/lifecycle/activity-compose, Compose BOM, Room (KSP), DataStore, Coroutines, Sherpa-ONNX (libs nativas + API Kotlin), JUnit/Truth/Turbine (teste).

## Build
Gradle wrapper 9.8.2 · AGP 9.5.3 (Kotlin embutido; plugins: android.application, kotlin.compose, ksp) · Kotlin 2.4.21 · compileSdk 37 / targetSdk 36 / minSdk 29 · Compose BOM 2026.09.00 (não subir sem plataforma 37.1) · versões em `gradle/libs.versions.toml`. Sherpa-ONNX 1.13.8 via AAR local (`app/libs`, ver `models/fetch.sh`). Compilar: `./gradlew :app:assembleDebug`; testes JVM: `:app:testDebugUnitTest`; instrumentados: `:app:connectedDebugAndroidTest` (desinstala o app ao terminar — reinstalar e reconceder permissões). Acesso ao grafo: `context.graph` (`di/AppGraph.kt`). Services expõem estado de conexão em `graph.serviceStatus`.

## Onde está o quê
Estado/pendências: `PROJECT_STATE.md` · Fases: `phases/PHASE_0X.md` · Riscos a validar: `testing/KNOWN_LIMITATIONS.md` · Testes: `testing/TEST_STRATEGY.md`, `testing/VALIDATION.md`.
