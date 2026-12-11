# ARCHITECTURE.md
Arquitetura técnica. Resumo operacional em PROJECT_CONTEXT.md. Justificativas e alternativas em TECHNICAL_DECISIONS.md (`TD-xx`). Limitações em testing/KNOWN_LIMITATIONS.md (`KL-xx`).

Classificação de viabilidade usada em todo o projeto:
`[OFICIAL]` API suportada · `[PERMISSÃO]` oficial mas exige concessão do usuário · `[AUTOMAÇÃO]` depende de a11y/UI do WhatsApp · `[EXPERIMENTAL]` plausível, exige prova em aparelho · `[NÃO GARANTIDO]` não prometer.

## 1. Visão geral

```
 Fala ─► AudioCapture ─► VAD ─► SpeechRecognizer ─► Utterance
                                                       │
                                                       ▼
                         Normalizer ─► UniversalCommands ─► IntentClassifier ─► EntityExtractor
                                                       │          (usa Lexicon/Aliases/ContactMatcher)
                                                       ▼
                                              Interpretation
                                                       │
                                                       ▼
   MessageStore ◄──── DialogManager (máquina de estados + ConversationContext) ────► SpeechSynthesizer ─► Fala
        ▲                          │
        │                          ▼
 NotificationListener        ActionExecutor ─► WhatsAppGateway ─► RemoteInputReplier | ChatOpener | A11yGateway
        (eventos)                                                          │
                                                                           ▼
                                                              AssistantAccessibilityService
```
Processo único Android. Comunicação entre módulos: chamadas de interface (suspend) + `SharedFlow<Event>` em `core`. Sem rede: o app **não declara** `INTERNET` (garantia verificável de offline/privacidade; TD-15).

## 2. Organização
Um módulo Gradle `:app`, pacotes por domínio (mapa em PROJECT_CONTEXT.md). Motivo: menos fricção de build/contexto para desenvolvimento com IA; fronteiras garantidas por interfaces e pela regra "`nlu` é Kotlin puro". Reavaliar extração (`:nlu` como módulo JVM) só se o tempo de build ou o acoplamento justificar (TD-02).

Código-fonte: `app/src/main/java/br/com/assistentezap/…`; testes JVM em `app/src/test`, instrumentados em `app/src/androidTest`; corpus de teste NLU em `app/src/test/resources/nlu/`. Modelos de voz: `app/src/main/assets/models/` na Fase 02 se couberem; senão baixados para `filesDir` via `adb push`/importação manual (sem INTERNET, TD-15). Registro final em Fase 02.

## 3. Módulos: responsabilidade, dependências

| Módulo | Responsabilidade | Depende de |
|---|---|---|
| `core` | Contratos, `Event`, `Logger`, `OperationResult` | — |
| `voice.asr` | Captura PCM 16 kHz, VAD (Silero via Sherpa), reconhecimento; modos COMMAND/DICTATION | core |
| `voice.tts` | Fila de falas, prioridade, interrupção, foco de áudio, velocidade/volume | core |
| `nlu` | Texto → `Interpretation`. Determinístico, sem Android | core, personalization(interface `LexiconProvider`) |
| `personalization` | Léxico de contatos/apelidos/expressões, log de correções, chaves fonéticas | data |
| `dialog` | Estado da conversa, contexto, confirmações, orquestra ações e falas | nlu, voice.*, whatsapp(interface), notifications(interface) |
| `notifications` | `NotificationListenerService`, parser WhatsApp, `MessageStore`, `CallDetector` | core, data |
| `whatsapp` | Fachada `WhatsAppGateway`; escolhe estratégia (RemoteInput / intent / a11y) | notifications, accessibility |
| `accessibility` | Service, localização de nós, gestos, detecção de tela, eventos de tecla | core |
| `audio` | `PlaybackMonitor` (detectar início/fim de reprodução do sistema) | core |
| `data` | Room, DataStore, cripto Keystore | — |
| `service` | Foreground service, boot, VoiceInteraction (ativação) | todos via AppGraph |
| `ui` | Compose: onboarding por voz+tela, ajustes, diagnóstico | AppGraph |

## 4. Viabilidade por tecnologia

### 4.1 Reconhecimento de voz — Sherpa-ONNX `[OFICIAL da biblioteca; modelo pt-BR a validar]`
- Sherpa-ONNX roda offline em Android (API 21+; ONNX Runtime embutido), com ASR streaming (transducer/zipformer, paraformer), ASR offline (Whisper, NeMo CTC/transducer, SenseVoice etc.), VAD Silero, TTS (VITS/Piper/Matcha/Kokoro) e KWS.
- **Whisper multilíngue cobre pt-BR** e produz pontuação/caixa (bom para ditado de mensagens), mas: (a) é offline, não streaming — exige VAD + reconhecimento por trecho; (b) processa janela fixa de 30 s no encoder → latência alta em CPU intermediária, mesmo para falas curtas; tiny/base são rápidos e imprecisos, small é preciso e lento; (c) pode alucinar em silêncio/ruído → VAD obrigatório e filtro de saídas suspeitas; (d) **não suporta hotwords/contextual biasing** no Sherpa.
- Modelos streaming/transducer pt-BR no catálogo oficial do Sherpa: **não presumir existência**; verificar na Fase 02. Alternativas se não houver bom modelo: NeMo FastConformer pt (se disponível em ONNX), ou Vosk `small-pt` (Kaldi, streaming, ~50 MB) como backend alternativo atrás da mesma interface.
- Estratégia de dois modos (hipótese a validar por benchmark): **COMMAND** = trecho curto, prioriza latência; **DICTATION** = conteúdo livre, prioriza acurácia/pontuação. Pode ser o mesmo modelo com parâmetros diferentes se a latência permitir.
- Critério de escolha: WER em corpus próprio pt-BR (comandos + ditados + nomes), latência p50/p95 em aparelho intermediário, RAM pico, bateria, tamanho. Procedimento em PHASE_02.md.

### 4.2 Personalização do reconhecimento `[EXPERIMENTAL em N3]`
- N1/N2 (léxico, apelidos, correções explícitas, correção fonética pós-ASR): **viável**, determinístico, offline.
- Biasing acústico/hotwords: só modelos transducer no Sherpa. Depende do modelo escolhido.
- N3 "personalização acústica" (fine-tuning no aparelho): **não viável de forma confiável** em Android; decisão: **não implementar**. Substituto: correção fonética pós-ASR + hotwords se o modelo suportar. Registrado em TD-16.

### 4.3 Síntese de voz `[OFICIAL]`
- Android `TextToSpeech`: offline só se o mecanismo instalado tiver voz pt-BR baixada; mecanismo/qualidade variam por aparelho; **não garantido** em aparelho novo sem internet.
- Sherpa-ONNX TTS com voz Piper pt-BR (VITS): determinístico, empacotável, sem depender do aparelho. Custo: 20–80 MB por voz, latência do primeiro áudio e RAM. Requer `espeak-ng-data` no pacote do modelo.
- Decisão: interface `SpeechSynthesizer`; backend padrão = Sherpa/Piper se o benchmark (Fase 02) aprovar latência/naturalidade; Android TTS como fallback e para "primeiros segundos" do onboarding. Falas curtas e frequentes podem ser pré-sintetizadas em cache.
- Interação com TalkBack: a UI do app deve ser compatível com TalkBack (labels), mas a fala do assistente usa **fluxo próprio**; evitar duas vozes simultâneas (usar `USAGE_ASSISTANT`/foco de áudio e, em ajustes, orientar o usuário).

### 4.4 NotificationListenerService `[PERMISSÃO]`
- Concessão: só pelo usuário em Configurações (`ACTION_NOTIFICATION_LISTENER_SETTINGS`); não programável. Após concedida, o sistema reconecta o serviço no boot e `requestRebind()` ajuda após quedas.
- Acesso: `StatusBarNotification` com `extras` (`EXTRA_TITLE`, `EXTRA_TEXT`, `EXTRA_MESSAGES` quando `MessagingStyle`, `EXTRA_CONVERSATION_TITLE`, `EXTRA_IS_GROUP_CONVERSATION`), `category` (`CALL`, `MESSAGE`), `actions` (resposta com `RemoteInput`; ação semântica `SEMANTIC_ACTION_REPLY`), `contentIntent`.
- WhatsApp costuma postar uma notificação por conversa + um resumo agrupado ("N mensagens de M conversas"). O parser deve ignorar o resumo e consolidar por conversa (`MessagingStyle` traz várias mensagens). Mensagens de voz/imagem chegam como texto-marcador localizado (ex.: ícone + "Mensagem de voz"); o parser reconhece por padrões pt-BR e trata o resto como `OTHER`. `[AUTOMAÇÃO-like: depende do formato do WhatsApp; testar versões]`.
- Limites: sem histórico — só o que estiver (ou esteve) na barra de notificações enquanto o serviço estava ativo; notificações somem ao abrir a conversa ou ao serem descartadas; "ocultar conteúdo" do WhatsApp (prévia desativada) deixa só "Nova mensagem"; silenciar conversa/canal pode eliminar notificação; WhatsApp limita o texto visível em lotes grandes. Por isso o `MessageStore` guarda o que viu quando viu (TD-13).
- Chamadas: notificação `category=CALL` (full-screen/heads-up) com nome no título; ao encerrar, é removida. Se o contato não for salvo, o título tende a ser o número. `[EXPERIMENTAL: padrão varia entre versões; validar]`.
- Aparelhos instalados fora da loja (sideload) sofrem "configurações restritas" no Android 13+: o usuário precisa liberar manualmente em Informações do app (KL-04). Instalação via Android Studio/adb em desenvolvimento normalmente não é afetada.

### 4.5 Responder `[OFICIAL via notificação / AUTOMAÇÃO fallback]`
- `RemoteInput`: a ação de resposta da notificação é um `PendingIntent`; preencher o resultado e enviar é o mecanismo previsto pelo Android. Funciona com tela bloqueada. Só existe enquanto a notificação existir.
- **Sem confirmação de entrega**: `PendingIntent.send` só prova que o intent foi entregue ao WhatsApp. Evidência adicional: a notificação é atualizada/ressurge com a mensagem do próprio usuário, ou a conversa é lida via a11y. Escala de evidência em §7.
- Fallback: abrir a conversa e digitar/enviar via `AccessibilityService` (`ACTION_SET_TEXT` no campo + clique em "Enviar"). Exige tela ligada e **desbloqueada** (KL-03).

### 4.6 AccessibilityService `[PERMISSÃO + AUTOMAÇÃO]`
- Concessão manual em Configurações > Acessibilidade. Em Android 13+ sideload exige liberar "configurações restritas". O usuário cego precisa de ajuda **uma vez** (ou TalkBack) para a configuração inicial; o onboarding minimiza isso (§9).
- Capacidades: ler árvore de nós da janela ativa do WhatsApp (`packageNames=com.whatsapp,com.whatsapp.w4b`, `canRetrieveWindowContent`), `performAction` (CLICK, LONG_CLICK, SET_TEXT, SCROLL), `dispatchGesture` (API 24+, gestos com `willContinue` para "segurar", API 26+), filtro de teclas (`FLAG_REQUEST_FILTER_KEY_EVENTS`) para atalhos por botões de volume.
- Fragilidade: ids de recursos e textos mudam entre versões do WhatsApp e idiomas. Estratégia: localizar por **papel semântico** (`className`, `contentDescription`/`text` com conjuntos de sinônimos pt-BR/en, posição relativa a nós âncora) em cascata, com autoteste ao entrar na tela (`ScreenDetector`) e falha explícita quando nada casa. **Sem coordenadas fixas**; gestos só relativos aos bounds de um nó encontrado (TD-11).
- Play Store: política de uso da API de Acessibilidade permite apps cuja finalidade principal é ajudar pessoas com deficiência, mediante declaração; manifestar `isAccessibilityTool` (API 34). Aprovação não garantida (KL-12). Fora do escopo até a Fase 06.
- WhatsApp pode detectar/limitar automação? Não há API pública; Termos proíbem automação em massa/cliente não oficial. Uso assistivo pessoal é cinzento: risco baixo, registrado (KL-13).

### 4.7 Reprodução de áudios recebidos `[AUTOMAÇÃO]`
- Abrir conversa (§4.9) → localizar a mensagem de voz na lista (nós com semântica de "mensagem de voz"/botão play/duração) → clique no play. Sem acesso a arquivos do WhatsApp (decisão do MASTER).
- Seleção "o último / o segundo / da Maria": ordenar nós visíveis por posição vertical (mais novo embaixo) e rolar (`ACTION_SCROLL_BACKWARD`) se necessário. Limitar a N mensagens recentes visíveis.
- Fim da reprodução: `[EXPERIMENTAL]` combinar (a) mudanças do botão play/pause via `AccessibilityEvent`, (b) `AudioManager.registerAudioPlaybackCallback` (sinaliza se existe reprodução ativa, sem identificar o app), (c) barra de progresso/duração do nó. O WhatsApp pode encadear áudios consecutivos automaticamente.
- Parar: clique no botão pause (confiável) ou, como fallback, `AudioManager` pausar via tecla de mídia (`dispatchMediaKeyEvent`) `[EXPERIMENTAL]`.
- **Escuta durante reprodução**: o microfone captaria o próprio áudio do WhatsApp; usar fonte `VOICE_RECOGNITION`/AEC do sistema, limiar do VAD maior, e atalho de tecla (volume) como caminho confiável de parada (KL-06).

### 4.8 Gravação e envio de áudio `[AUTOMAÇÃO + EXPERIMENTAL]`
Decisão do MASTER: usar o botão nativo do WhatsApp. Pontos críticos:
1. **Iniciar**: o botão de microfone exige segurar. `performAction(CLICK)` normalmente não grava (mostra dica). Hipótese: `dispatchGesture` com toque contínuo (`willContinue`) sobre os bounds do nó do microfone, depois deslizar para cima até o cadeado (relativo aos bounds) para travar a gravação; liberar. **Validar em aparelho** (KL-07).
2. **Concorrência de microfone**: enquanto o WhatsApp grava, nosso app em geral **não recebe áudio** (Android 10+ privilegia o app em foreground; exceções para serviços de acessibilidade/assistente existem, mas não garantidas). Logo, "comando de voz para parar" pode não funcionar. Caminho confiável: **tecla de volume** (via a11y `KeyEventHub`) para "terminar e enviar" e outra para "cancelar"; voz como bônus se o teste (KL-08) provar viabilidade. O PRODUCT.md já descreve o fluxo com tecla como primário.
3. **Fala do assistente não pode vazar para a gravação**: anunciar "pode falar" **antes** de iniciar e tocar um bip curto (tom) ao começar; nada falado durante a gravação.
4. **Finalizar/enviar**: com gravação travada, clique em "Enviar"; cancelar = clique em lixeira/"Cancelar" (nós semânticos) ou deslizar. Confirmar: nova bolha de áudio enviada (a11y) = E2.
5. Alternativas descartadas como principal: gravar nós mesmos (`MediaRecorder`) e compartilhar arquivo via `ACTION_SEND` (oficial e mais confiável, mas contraria o MASTER e abre seletor de contatos) — mantida como **plano B documentado** se o item 1 falhar (TD-17).

### 4.9 Abrir conversa
Ordem (TD-10): (1) `contentIntent` da notificação ativa — abre exatamente a conversa, inclui grupos `[OFICIAL]`; (2) `https://wa.me/<número>`/`whatsapp://send?phone=` com número resolvido via `READ_CONTACTS` `[OFICIAL]`, só chats individuais; (3) abrir WhatsApp e buscar por nome via a11y `[AUTOMAÇÃO]`.

### 4.10 Ativação do assistente `[PERMISSÃO]`
Sem wake-word no MVP: escuta contínua com microfone em segundo plano é restrita (Android 12+ indicador/privacidade, FGS microphone só iniciável com app visível ou exceções, OEM kill) e custa bateria. Opções (TD-08):
1. **Assistente digital padrão** (`VoiceInteractionService` + `ROLE_ASSISTANT`): acionado por segurar botão power/home; sessão pode usar microfone `[PERMISSÃO]`. Substitui o Google Assistant nesse gesto.
2. Atalhos de tecla via a11y (volume ↑+↓ por 1 s etc.) `[AUTOMAÇÃO; funcionamento com tela desligada a validar]`.
3. Quick Settings Tile e widget (para quem tem ajuda de terceiros).
4. Palavra de ativação no próprio app — **PHASE_11, opcional**. O DSP do sistema não está disponível para apps de terceiros (KL-25). Cascata VAD → detector pequeno (KWS do Sherpa só tem modelos en/zh; ou modelo próprio pt-BR) → sessão. FGS `microphone` iniciado pela exceção do `VoiceInteractionService`, com notificação persistente `[EXPERIMENTAL]`.
Anúncio proativo de mensagens chegando (sem ativação) é feito por TTS a partir do processo do listener (não exige microfone) — opcional nos ajustes.

### 4.11 Execução em segundo plano
- Processo permanece vivo enquanto os services (`NotificationListenerService`, `AccessibilityService`) estão conectados; ambos são religados pelo sistema no boot.
- Foreground service (`AssistantService`, tipo `microphone` só durante sessão de voz; `specialUse`/nenhum fora dela) mantém modelos quentes durante uso. Modelos grandes não ficam residentes o tempo todo: carregar sob demanda ao ativar e descarregar após inatividade (RAM; TD-18).
- OEMs agressivos (Xiaomi, Samsung, Huawei, Oppo): orientar isenção de otimização de bateria (`REQUEST_IGNORE_BATTERY_OPTIMIZATIONS` — permitido em sideload; restrito no Play) e travar app em recentes. Não prometer 100% de disponibilidade (KL-09).
- Tela bloqueada: TTS, RemoteInput, leitura de notificações funcionam; automação a11y **não**. O app pode acender a tela, mas não desbloqueia; fluxo orienta o usuário a desbloquear (biometria) quando necessário.

## 5. Dados e persistência
- **Room** (`AppDatabase`): `Contact(id, displayName, normalizedName, phoneticKey, whatsappChatKey?)`, `Alias(alias, normalizedAlias, contactId, source: EXPLICIT|LEARNED, confidence, updatedAt)`, `Phrase(normalized, intent, count, lastUsed)` (expressões frequentes), `Correction(id, heard, meant, kind, createdAt)`, `MessageCache(id, chatKey, senderName, kind, textEnc, postedAt, readFlag)` com TTL (24 h; configurável), `OperationLog(id, type, status, evidence, reason, at)` sem conteúdo.
- **DataStore**: velocidade/volume de TTS, confirmação antes de enviar (padrão ON), anúncio proativo (padrão OFF), modelo ASR/TTS ativos, retenção.
- **Keystore** (`SecureStore`): chave AES-GCM que cifra `textEnc` e quaisquer gravações temporárias. Gravações do app (se plano B), apagadas após envio ou ao cancelar; varredura de órfãs ao iniciar.
- Nada sai do aparelho; sem `INTERNET`; backup do Android desativado (`allowBackup=false`) para dados sensíveis.

## 6. Contratos (nível de especificação, sem código)
**Tipos em `core`:**
- `Utterance { text, mode(COMMAND|DICTATION), confidence?: Float, durationMs, startedAt }`
- `IntentType` (+ `OPEN_CHAT`, Fase 06): `CHECK_NEW`, `READ_MESSAGES`, `READ_FROM_CONTACT`, `SELECT_ITEM`, `REPLY_TEXT`, `PLAY_AUDIO`, `STOP_AUDIO`, `SEND_AUDIO`, `FINISH_AUDIO`, `CALL_INFO`, `ASSIGN_ALIAS`, `SET_PREFERENCE`, universais (`CONFIRM`, `DENY`, `CANCEL`, `REPEAT`, `BACK`, `STOP`, `HELP`), `UNKNOWN`.
- `Entities { contact?: ContactRef(raw, candidates[ (contactId, score) ]), ordinal?: Int (1..n; 0 = próximo; negativos contam do fim: -1 último, -2 penúltimo), messageBody?: String, scope?: RECENT|ALL_UNREAD|LAST, aliasTarget?, preference?(key,value) }` — `ContactRef` com `candidates` vazio = nome **falado mas desconhecido** (Fase 07: em `OPEN_CHAT`, `PLAY_AUDIO`, `READ_FROM_CONTACT`, `REPLY_TEXT`, `SEND_AUDIO`); o diálogo responde "Não achei X" e nunca cai na conversa selecionada.
- `Interpretation { intent, entities, confidence: Float 0..1, alternatives: List<(intent, confidence)>, source: UNIVERSAL|RULES|CONTEXT }`
- `IncomingMessage { id, chatKey, senderName, isGroup, groupName?, kind(TEXT|VOICE|IMAGE|VIDEO|DOC|OTHER), text?, voiceDurationSec?, postedAt, notifKey?, replyAvailable }`
- `CallEvent { callerName?, isNumberOnly, app(com.whatsapp|w4b), state(RINGING|ENDED), postedAt }`
- `OperationResult { status(SUCCESS|UNCONFIRMED|FAILED|UNAVAILABLE), evidence(E0..E3), reason?(enum) }`

**Interfaces:**
- `SpeechRecognizer.listen(mode): Flow<RecognizerEvent{Listening, SpeechStarted, Final(Utterance), Failed(NO_SPEECH|FILTERED|NO_MODEL|ERROR)}>` — uma fala por chamada; cancelar o Flow para o microfone.
- `SpeechSynthesizer`: `speak(text, priority): Long`, `speakAndWait(text, priority): SpeechEventType`, `stop()`, `repeatLast()`, `events: SharedFlow<SpeechEvent(id, STARTED|DONE|INTERRUPTED|ERROR)>`, `isSpeaking`. Velocidade/volume vêm do DataStore (via `SpeechQueue`); `SpeechBackend` (Piper, Android TTS) fica atrás.
- `DialogManager(handleText, runSession, endSession)`; estados: Idle, Listing, AwaitingConfirmation, AwaitingBody, AwaitingRecipient, AwaitingChoice, AwaitingMore. Depende de `MessageStore` (notifications), `WhatsAppGateway` (whatsapp), `AliasWriter` (personalization), `DialogSettings`.
- `IntentInterpreter.interpret(text, DialogContextSnapshot): Interpretation` (síncrono, puro).
- `MessageStore`: `observePending(): Flow<List<IncomingMessage>>`, `byContact(ref)`, `markRead(id)`, `last(n)`.
- Diálogo/Fase 07: `DialogState` += `AwaitingContactConfirm(contact, original)`; resolução de contato `One | Uncertain | Ambiguous | NotFound` — candidato único com score < `CERTAIN_SCORE` (0.9: só exato/apelido/primeiro nome passam direto) pergunta "Você quis dizer X?" antes de qualquer ação; "não" pede o nome de novo mantendo o pedido; "não, Y" (ou só "Y") refaz o pedido com Y, excluindo o contato recusado.
- Fila de notificações (Fase 07 item 5): `BusyReason {AUDIO, RECORDING, CONVERSATION}`, `QueuedNotices(reason, messages)` em `core`. Com proativo ligado e operação em curso, `Announcer.route` põe a mensagem na `NotificationQueue` (ligações seguem imediatas); `DialogManager.deliverQueued()` fala um resumo único ("Enquanto você ouvia o áudio, chegaram …. Quer ouvir ou responder?") que vira a lista atual (estado `AwaitingMore`). Entrega: na sessão, entre turnos sem pergunta pendente; fora dela, pelo `Announcer` após 1,5 s sem operação nem fala (e a sessão abre para ouvir a resposta). Pré-carga da voz durante a espera do toque.
- Nomes (Fase 08): `IntentType.LIST_CONTACTS` (só fala os contatos com o nome dito); `ContactMatcher.withName(spoken)`, `nameHasAll(id, words)`, `spokenAcronyms(displayName)` (variante falada das siglas, gerada do próprio contato); `Normalizer.clean`: "ã" final → "an".
- Histórico da conversa (Fase 07 item 8): `MessageScope.TODAY` ("de hoje"/"hj"); `WhatsAppGateway.supportsHistory` + `readChat(contactName, todayOnly): ChatHistory(result, entries)` com `ChatEntry(kind, text?, voiceDurationSec?, fromMe?)` em ordem cronológica. `READ_FROM_CONTACT` usa o histórico quando o cache não tem nada do contato ou o pedido é "de hoje" (só se `supportsHistory`); "últimas" = 5 mais recentes, "de hoje" = todas em lotes de 5 (`AwaitingMore(remaining, about)`). Depois da leitura, "toca esse / o segundo" = áudios do lote lido, passados ao `playVoice` como ordinal negativo (contado do fim da conversa). Implementação: `whatsapp/ChatReader` (linhas `conversation_row_*` da `list`, separador de dia, `status` = enviada por mim; termina com a lista no fim) chamado por `A11yWhatsAppGateway.readChat`; `A11yGateway.scrollForward` (padrão `false`). Gestos por coordenada só com o nó parado e dentro de `A11yGateway.screenBounds()` (padrão `null` = só estabilidade): `RecordingOps` espera até 2 s (conversa recém-aberta ainda desliza — teste real 2026-12-11).
- Diálogo/Fase 05: `DialogState` += `AwaitingRecordStart`, `Recording`; `WhatsAppGateway.supportsRecording`; `A11yGateway.holdAndSwipe(node, holdMs, dy, swipeMs, dx)` (gesto relativo aos bounds; a continuação só após esperar o `holdMs`).
- `A11yGateway` (accessibility): `isConnected`, `snapshot(): UiNode?` (só janela do WhatsApp), `click`, `setText`, `scrollBackward`, `back`, `launchWhatsApp`; `awaitTree(timeout, predicate)` (polling 120 ms). `UiNode` é cópia sem Android (testes JVM).
- `WhatsAppGateway` (único ponto que o `dialog` usa; `supportsAudio`; implementação real `A11yWhatsAppGateway` atrás de `SwitchingGateway` — demo só com demoMode): `openChat(chat)`, `reply(chat, text)`, `playVoice(chat, selector)`, `stopVoice()`, `startRecording(chat)`, `finishRecording(send: Boolean)`, `cancelRecording()`, `status(): GatewayCapabilities{notificationAccess, a11yEnabled, screenUnlocked, whatsappInstalled}`.
- `LexiconProvider` (em `nlu`): `entries(): List<LexiconEntry(contactId, displayName, aliases)>` — snapshot síncrono. Fontes (`CompositeLexicon`): agenda (`PersonalizationRepository`, ids > 0), conversa própria (`SELF_ID` = -100), **remetentes do cache que não estão na agenda** (`RecentSenderLexicon`, ids ≤ -1000, Fase 07) e demonstração (só com demoMode). Apelido só para ids > 0. No diálogo, nomes recém-anunciados (resumo/conversa atual) têm preferência quando a resolução não é certa (`ContactMatcher.looseScore` ≥ 0,6, sempre com confirmação abaixo de 0,99); contatos recusados no pedido em curso não são oferecidos de novo. A resolução (`ContactMatcher.resolve/find`) fica no `nlu`; gravação de correções é responsabilidade de `personalization`. `IntentInterpreter.interpret(text, InterpretationContext(mode, announcedCount))` com `DialogMode {IDLE, AWAITING_CONFIRMATION, LISTING, PLAYING_AUDIO, RECORDING}`.

**Eventos (`SharedFlow<Event>`)**: `MessageArrived(msg)`, `NotificationRemoved(key)`, `CallRinging(CallEvent)`, `CallEnded`, `AudioPlaybackChanged(active)`, `A11yScreenChanged(screen)`, `KeyShortcut(kind)`.

Alterar qualquer contrato exige atualizar esta seção e PROJECT_CONTEXT.md.

## 7. Máquina de estados e evidência
**Estados do `DialogManager`:** `Idle` → `Listening` → `Processing` → (`Speaking` | `AwaitingConfirmation` | `Executing`) → … ; estados de longa duração: `ReadingQueue`, `PlayingAudio`, `Recording`. Todo estado tem timeout e rota de retorno a `Idle`. Comandos universais são avaliados **antes** do classificador e em todo estado (PARAR interrompe fala/áudio; CANCELAR aborta operação pendente; REPETIR reemite a última fala; VOLTAR sai da seleção atual; AJUDA diz o que é possível no estado atual).
`ConversationContext` guarda: contato/conversa atual, lista anunciada (para "a segunda"), mensagem selecionada, operação pendente + dados, última fala, estado de áudio/gravação. Expira por inatividade (padrão 2 min) — sem memória ilimitada.

**Escala de evidência** (TD-12): E0 nenhuma · E1 ação despachada (intent/clique aceito) · E2 mudança observável de UI/estado esperada (nova bolha, play→pause, tela de gravação) · E3 confirmação independente (notificação/echo). Falas: E2+ → "Enviada." · E1 → "Enviei, mas não consegui confirmar." · falha → motivo simples + oferta de tentar de novo.

**Segurança de envio**: texto sempre lido de volta e confirmado por padrão; áudio confirma destinatário antes de gravar; contato ambíguo sempre pergunta; confiança do NLU abaixo do limiar nunca executa ação de escrita (só leitura/pergunta).

## 8. NLU local (sem LLM; TD-06)
Pipeline `Normalizer` (minúsculas, sem acentos, expansão de contrações "pra/pro/tá", remoção de fillers "ai/né/então") → `UniversalCommands` (conjuntos curtos + distância de edição) → `IntentClassifier` (pontuação por lemas/sinônimos ponderados + padrões regex para estrutura "responde (pra|para) X que Y", filtrado pelo estado atual) → `EntityExtractor` (contato via `ContactMatcher`: igualdade normalizada > apelido > chave fonética pt-BR (Soundex/metaphone adaptado) > Levenshtein; ordinais; corpo da mensagem = trecho após "que/dizendo/falando"). Ambiguidade (top-2 próximos) → pergunta. Correção explícita ("Mainha é Ana") → `ASSIGN_ALIAS` com prioridade absoluta sobre inferência. Evolução opcional (Fase 06): classificador TFLite/ONNX pequeno treinado em dados sintéticos, **somente** se o corpus mostrar ganho; precisa de decisão registrada.
Validação por **corpus dourado** (`nlu/*.tsv`: frase → intent+entidades) executado em JVM.

## 9. Onboarding e configuração por voz
Usuário cego não consegue conceder permissões sozinho de forma garantida; abordagem realista (TD-19): (1) primeira configuração assistida por terceiro **ou** TalkBack; (2) o app fala cada passo, abre direto cada tela de Configurações (listener, acessibilidade, assistente padrão, bateria), detecta a concessão e confirma por voz; (3) tela de diagnóstico falada ("o que falta?") reutilizável a qualquer momento. Permissões: `RECORD_AUDIO`, `READ_CONTACTS`, `POST_NOTIFICATIONS` (13+), listener, a11y, bateria, (opcional) `ROLE_ASSISTANT`.

## 10. Segurança e privacidade
Sem `INTERNET`; `allowBackup=false`; texto de mensagens não persistido em claro nem logado; logs de release sem conteúdo; cache TTL; gravações temporárias em `noBackupFilesDir`, apagadas após envio/cancelamento e varridas na inicialização; serviços exportados apenas os exigidos pelo sistema (permissão `BIND_*`); proteção contra envio acidental (§7). Gravações do usuário para melhorar ASR: **não coletar** (sem necessidade demonstrada).

## 11. Build e ambiente
Gradle Kotlin DSL + version catalog; AGP/Kotlin/Compose na última estável da Fase 01; KSP para Room; ABIs: `arm64-v8a` (e `armeabi-v7a` só se houver aparelho de teste que exija; reduz APK). `adb`/Android Studio no Windows. Sherpa-ONNX via **AAR oficial das releases do GitHub** (não está no Maven Central), em `app/libs/` (gitignored; `models/fetch.sh` baixa). Versão fixa **1.13.8** (TD-05: a 2.x removeu o phonemizer espeak do Piper). `abiFilters = arm64-v8a`.
