# DATA_CONTRACTS — contratos e dados

Só as assinaturas e estruturas relevantes. Caminhos relativos a `app/src/main/java/br/com/assistentezap/`.

## 1. Tipos centrais (`core/Contracts.kt`)
```kotlin
enum RecognitionMode { COMMAND, DICTATION }
data class Utterance(text, mode, confidence: Float? /* sempre null hoje */, durationMs, startedAt)

enum IntentType { CHECK_NEW, READ_MESSAGES, READ_FROM_CONTACT, SELECT_ITEM, REPLY_TEXT, PLAY_AUDIO, STOP_AUDIO,
  SEND_AUDIO, FINISH_AUDIO, CALL_INFO, ASSIGN_ALIAS, SET_PREFERENCE, OPEN_CHAT, LIST_CONTACTS,
  CONFIRM, DENY, CANCEL, REPEAT, BACK, STOP, HELP, UNKNOWN }
enum MessageScope { RECENT, ALL_UNREAD, LAST, TODAY }
data class ContactCandidate(contactId: Long, score: Float)   // SELF_ID = -100 (conversa própria)
data class ContactRef(raw: String, candidates: List<ContactCandidate> = [])  // sem candidatos = nome dito e desconhecido
data class Entities(contact?, ordinal? /* 1..n; 0=próximo; -1 último; -2 penúltimo */, messageBody?, scope?, aliasTarget?, preference?)
data class Interpretation(intent, entities, confidence: Float, alternatives: List<Pair<IntentType,Float>>, source: UNIVERSAL|RULES|CONTEXT)

enum MessageKind { TEXT, VOICE, IMAGE, VIDEO, DOC, OTHER }
data class IncomingMessage(id, chatKey, senderName, isGroup, groupName?, kind, text?, voiceDurationSec?, postedAt, notifKey?, replyAvailable)
data class ChatEntry(kind, text?, voiceDurationSec?, fromMe: Boolean?)      // histórico lido pela a11y
data class ChatHistory(result: OperationResult, entries: List<ChatEntry>)

enum BusyReason { AUDIO, RECORDING, CONVERSATION }
data class QueuedNotices(reason, messages: List<IncomingMessage>)
data class CallEvent(callerName?, isNumberOnly, app, state: RINGING|ENDED, postedAt)

enum OperationStatus { SUCCESS, UNCONFIRMED, FAILED, UNAVAILABLE }
enum Evidence { E0 /*nada*/, E1 /*despachado*/, E2 /*mudança observada*/, E3 /*confirmação independente: nunca produzida*/ }
data class OperationResult(status, evidence, reason: String?)
```
Formatos de chave [C]:
- `chatKey = "<pkg>:<nome normalizado do grupo ou remetente>"`.
- `IncomingMessage.id = "<pkg>|<chatKey>|<timestamp>|<remetente>|<hash do texto>"` (`NotificationParser.build`).
- Itens do histórico: `id = "chat:<k>"`.

Valores de `reason` usados pela UI de voz: `locked`, `a11y_off`, `not_implemented`, `no_voice`, `no_option`, `whatsapp_ui`, `not_chat_list`, `not_found`, `mic_not_settled`, `not_locked`, `sent_unintentionally`, `already_open`, `notification`, `phone`, `search`, `bubble`, `sent`, `discarded`, `remoteinput+notification_changed`.

## 2. Interfaces entre módulos
| Interface | Assinatura (resumo) | Implementações | Consumidor |
|---|---|---|---|
| `voice/asr/SpeechRecognizer` | `listen(mode): Flow<RecognizerEvent>`; eventos `Listening`, `SpeechStarted`, `Final(Utterance)`, `Failed(NO_SPEECH/FILTERED/NO_MODEL/ERROR)`; uma fala por chamada | `SherpaSpeechRecognizer` | `DialogManager` |
| `voice/tts/SpeechSynthesizer` | `events: SharedFlow<SpeechEvent>`, `isSpeaking: StateFlow`, `speak(text, NORMAL/URGENT): Long`, `suspend speakAndWait(): STARTED/DONE/INTERRUPTED/ERROR`, `stop()`, `repeatLast()` | `SpeechQueue` | `DialogManager`, `Announcer`, `AppGraph` |
| `voice/tts/SpeechBackend` | `name`, `isAvailable()`, `suspend speak(text, rate, volume)`, `suspend preload()`, `release()` | `SherpaPiperBackend`, `AndroidTtsBackend` | `SpeechQueue` |
| `nlu/IntentInterpreter` | `interpret(text, InterpretationContext(mode: IDLE/AWAITING_CONFIRMATION/LISTING/PLAYING_AUDIO/RECORDING, announcedCount)): Interpretation` | `RuleBasedInterpreter` | `DialogManager` |
| `nlu/LexiconProvider` | `entries(): List<LexiconEntry(contactId, displayName, aliases)>` (snapshot síncrono) | `PersonalizationRepository`, `RecentSenderLexicon`, `DemoLexicon`, `CompositeLexicon` | `ContactMatcher`, `DialogManager` |
| `personalization/AliasWriter` | `suspend saveAlias(alias, contactId)` | `PersonalizationRepository` | `DialogManager` |
| `notifications/MessageStore` | `suspend pending()`, `fromSender(displayName)`, `markRead(ids)` | `RoomMessageStore`, `DemoMessageStore`, `SwitchingMessageStore` | `DialogManager`, `A11yWhatsAppGateway` |
| `notifications/MessageSink` | `suspend ingest(messages)` | `RoomMessageStore` | `MessageIngestor` |
| `whatsapp/WhatsAppGateway` | `supportsAudio/Recording/History`; `reply(chatKey?, nome, texto)`, `openChat(nome)`, `playVoice(nome?, ordinal?)`, `stopVoice()`, `startRecording(nome)`, `finishRecording(send)`, `cancelRecording()`, `readChat(nome, todayOnly): ChatHistory`. O padrão de cada um é `UNAVAILABLE not_implemented` | `A11yWhatsAppGateway`, `DemoGateway`, `SwitchingGateway`, `NOT_YET` | `DialogManager` |
| `whatsapp/ReplySender` | `available(chatKey?)`, `suspend reply(chatKey, text)` | `RemoteInputReplier` | `A11yWhatsAppGateway` |
| `accessibility/A11yGateway` | `isConnected`, `snapshot(): UiNode?` (só se a janela ativa for do WhatsApp), `click`, `setText`, `scrollBackward/Forward`, `back`, `launchWhatsApp`, `screenBounds`, `suspend holdAndSwipe(node, holdMs, dy, swipeMs, dx)`; extensão `awaitTree(timeout, predicate)` com polling de 120 ms | `A11yBridge` | `ChatOpener`, `ChatReader`, `AudioOps`, `TextOps`, `RecordingOps` |
| `dialog/DialogSettings` | `confirmBeforeSend()`, `adjustRate(Δ)`, `adjustVolume(Δ)` | `SettingsDialogSettings` | `DialogManager` |

`UiNode(viewId, className, text, desc, clickable, longClickable, editable, scrollable, bounds, children, handle)` é a árvore a11y sem Android, para testar em JVM (`accessibility/UiNode.kt`). `shortId` = id sem o pacote.

## 3. Eventos e callbacks
**EventBus** (`core/Events.kt`, `MutableSharedFlow(extraBufferCapacity=64)`, `tryEmit`):
| Evento | Publicado por | Consumido por |
|---|---|---|
| `MessageArrived(IncomingMessage)` | `MessageIngestor.onPosted` (só ids novos) | `Announcer`, `AppGraph` (refresh de `RecentSenderLexicon`) |
| `CallRinging(CallEvent)` | `MessageIngestor` (1× por chave) | `Announcer` (URGENT) |
| `CallEnded`, `NotificationRemoved` | `MessageIngestor.onRemoved` | ninguém |
| `AudioPlaybackChanged`, `A11yScreenChanged`, `KeyShortcut` | ninguém | ninguém |

**Callbacks injetados pelo `AppGraph`** (`di/AppGraph.kt`):
| Recebe | Callback | O que faz |
|---|---|---|
| `DialogManager` | `callInfo`, `isAudioPlaying`, `healthIssues`, `signal`, `takeQueued` | ligação atual; áudio tocando; avisos de a11y/listener; bipe+vibração; esvazia a fila |
| `Announcer` | `speech`, `proactive`, `demoMode`, `awaitNotificationSound`, `busy`, `deliver`, `preloadVoice` | — `deliver` = `if (dialog.deliverQueued()) dialog.runSession()` |
| `KeyEventHub` | `volumeDownIsStop`, `isRecording`, `onRecordSend/Cancel` (→ `finishRecording` + `runSession`), `onStop` (→ `audioOps.stop` + retomada), `onActivate` (→ `MainActivity chat=true`) | — |
| `A11yWhatsAppGateway` | `onRecordingAborted` | `dialog.onRecordingAborted()` + `runSession` |
| `ChatOpener` | `openByNotification`, `openByPhone`, `isLocked` | `NotificationHandles.open`, `ContactPhoneLookup.open` (wa.me), `KeyguardManager` |
| `SpeechQueue` | `rate`, `volume` | lidos de campos `@Volatile` atualizados pelo DataStore |

**StateFlows observados:** `DialogManager.state`, `DialogManager.transcript` (60 linhas, UI); `ServiceStatus.listenerConnected/a11yConnected/foregroundRunning` (UI); `PlaybackMonitor.mediaActive` (watcher de fim do áudio, `AudioOps`); `SpeechQueue.isSpeaking` (fila do `Announcer`).

## 4. Contratos de comunicação (regras observadas no código)
- O NLU nunca usa a conversa selecionada no lugar de um nome dito e desconhecido (`ContactRef` sem candidatos → "Não achei").
- Candidato abaixo de 0,9 → confirmação antes de qualquer ação. Diferença menor que 0,1 entre os dois primeiros → escolha. Recusados ficam fora do pedido atual.
- Pedido novo abandona a confirmação pendente: um "sim" depois não executa a ação antiga (`DialogManager.dispatch`).
- "Enviado" só com `SUCCESS` + `E2`. `UNCONFIRMED` nunca é repetido automaticamente (sem envio duplicado).
- Ligação sempre `URGENT`. Mensagem com operação em curso → fila → resumo único.
- O texto de mensagens e o texto reconhecido não vão para o log (`Logger` registra só tamanhos e contagens).

## 5. Persistência local
| Armazenamento | Estrutura | Uso real |
|---|---|---|
| Room `assistente.db` v1 (`data/AppDatabase.kt`) | `contact(id, displayName, normalizedName, phoneticKey, whatsappChatKey)` | lido e escrito (importação da agenda); `whatsappChatKey` nunca preenchido |
| | `alias(id, alias, normalizedAlias, contactId, source EXPLICIT/LEARNED, confidence, updatedAt)` | só EXPLICIT |
| | `phrase(normalized PK, intent, count, lastUsed)` | **sem uso** |
| | `correction(id, heard, meant, kind, createdAt)` | só escrita (ao salvar um apelido) |
| | `message_cache(id PK, chatKey, senderName, kind, textEnc BLOB, postedAt, readFlag, expiresAt)` | cache das notificações; `textEnc` = `MessageCodec` cifrado; expirados apagados a cada `ingest` |
| | `operation_log(id, type, status, evidence, reason, at)` | **sem uso** |
| DataStore `settings` (`data/Settings.kt`) | `tts_rate` 1.0, `tts_volume` 1.0, `confirm_before_send` true, `proactive_announce` false, `retention_hours` 24, `tts_voice` "tts-miro-high", `demo_mode` **true**, `asr_command_model`/`asr_dictation_model` "nemo-pt" | lido como Flow e mantido em cache `@Volatile` no `AppGraph` |
| Keystore (`data/SecureStore.kt`) | AES-256-GCM, alias `assistentezap_main_key`, blob `[iv 12][cifra+tag]` | campo `textEnc` |
| Arquivos | `files/models/*` (ASR, VAD, TTS), `files/bench/*` (corpus WAV+TXT) | modelos copiados por adb |
| Memória apenas | `NotificationHandles` (contentIntent, ação RemoteInput, última mudança por chatKey), `MessageIngestor.seen`, ids sintéticos de remetentes, `CallTracker`, `NotificationQueue`, `LogRing`, estado do diálogo | perdido quando o processo morre |

Backup desativado (`allowBackup=false`, regras de extração excluem tudo).

## 6. Contexto e sessão (`dialog/DialogManager.kt`)
| Elemento | Tipo | Regra |
|---|---|---|
| `state: StateFlow<DialogState>` | `Idle`, `Listing(groups, index)`, `AwaitingConfirmation(draft)`, `AwaitingBody(contact)`, `AwaitingRecipient(original)`, `AwaitingChoice(options, original, tries)`, `AwaitingContactConfirm(contact, original)`, `AwaitingMore(remaining, about?)`, `AwaitingRecordStart(contact)`, `Recording(contact)` | estados de espera guardam o pedido **original** para continuar com ele |
| `selected: ResolvedContact?` | contato do contexto | definido ao ler/abrir/enviar; usado quando o pedido não tem nome |
| `lastGroups` | último resumo | "a segunda", "responde a Maria" |
| `rejected: HashSet<Long>` | recusados no pedido atual | limpo fora dos estados de nome |
| `historyAudios`, `historyVoiceFromEnd`, `historyOf` | áudios do último histórico lido | "toca esse / o segundo" |
| `lastActivity` + `ttlMs=120_000` | expiração | após 2 min sem fala: `resetContext()` |
| `unknownStreak` | contagem de UNKNOWN | 3 → encerra |
| `sessionActive` (`@Volatile`) | sessão de voz | `runSession` retorna se já houver uma ativa (verificação não atômica) |
| `resumeAfterAudio` (`@Volatile`, público) | retomar após o áudio | ligado em `playAudio`, consumido pelo `AppGraph` |
| `nextListenMode` | `DICTATION` só em `AwaitingBody` | — |
| `MAX_READ=5`, `MIN_CONTACT_SCORE=0.7`, `CERTAIN_SCORE=0.9`, `EXACT_SCORE=0.99`, `AMBIGUITY_GAP=0.1`, `ANNOUNCED_MIN_SCORE=0.6` | constantes | — |

Nada do contexto da conversa é persistido.
