# FLOW_DIAGRAMS — fluxos reais

Caminhos relativos a `app/src/main/java/br/com/assistentezap/`. Nós em **vermelho tracejado** (`classe nao`) = não implementado. Nós em **amarelo** (`classe nv`) = implementado, nunca observado no aparelho. Sem cor = implementado e observado [A] ao menos uma vez.

---

## 1. Inicialização do aplicativo
```mermaid
flowchart TD
  P[Processo criado: ícone, intent, serviço religado pelo sistema] --> APP["AssistenteApp.onCreate: AppGraph + canal de notificação"]
  APP --> L{"Listener de notificações concedido?"}
  L -->|sim| LC["WhatsAppNotificationListener.onListenerConnected"]
  LC --> SNP["AppGraph.startNotificationPipeline (1× por processo): assina demoMode/proactive/retention, refresh RecentSenderLexicon, Announcer.start"]
  L -->|não| DEMO["demoMode fica true em memória; Announcer não sobe"]:::nv
  APP --> A{"Acessibilidade concedida?"}
  A -->|sim| AC["onServiceConnected: A11yBridge.attach, receiver DEBUG"]
  APP --> MA{"Foi por Activity?"}
  MA -->|ícone| ST[StatusScreen]
  MA -->|chat=true| CS["ConversationScreen autoStart → fluxo 3"]
  BOOT[BOOT_COMPLETED] --> BR["BootReceiver: só registra no log"]
  BR -.-> NOFGS["religar FGS / avisar o usuário"]:::nao
  classDef nao fill:#fdd,stroke:#c00,stroke-dasharray:4
  classDef nv fill:#ffd,stroke:#b90
```

## 2. Configuração inicial
```mermaid
flowchart TD
  S[StatusScreen: lista na ordem de StatusKey] --> K1[Acesso a notificações] --> K2[Acessibilidade] --> K3[Microfone] --> K4[Contatos] --> K5[Bateria] --> K6[Assistente padrão] --> K7[Notificações do app] --> K8[WhatsApp instalado]
  K1 & K2 & K5 -->|"Configurar"| INT["SystemStatusChecker.settingsIntents → tela do Android"]
  K3 & K4 & K7 -->|"Configurar"| RT["RequestMultiplePermissions"]
  RT -->|negada de vez| INFO["fala 'bloqueado' + abre Info do app"]
  K6 -->|"Configurar botão lateral / assistente"| AS["fala instrução + ACTION_VOICE_INPUT_SETTINGS ou MANAGE_DEFAULT_APPS"]
  AS --> SAM["Samsung: instrução falada para a Tecla lateral (sem intent)"]
  INT & AS --> BACK["LifecycleResumeEffect ao voltar: fala 'X: liberado/pendente. Próximo: Y'"]
  BACK --> MANUAL["Usuário ou ajudante liga o interruptor na tela do sistema"]:::nv
  S --> DM["botão Modo demonstração (padrão LIGADO)"]
  S --> PA["botão Anunciar mensagens (padrão DESLIGADO)"]
  S --> FG["botão Serviço em primeiro plano"]
  VOZ["Configuração conduzida só por voz"]:::nao
  classDef nao fill:#fdd,stroke:#c00,stroke-dasharray:4
  classDef nv fill:#ffd,stroke:#b90
```
UI da configuração: build ok; fluxo completo do zero nunca feito sem ajuda (critério aberto da PHASE_07).

## 3. Ativação do assistente
```mermaid
flowchart TD
  T1["Tecla lateral / segurar home (app = assistente padrão)"] --> SES["AssistantSession.onShow → startAssistantActivity"]
  T2["Ladrilho"]:::nv --> TILE["AssistantTileService.onClick"]
  T3["Volume ↑+↓ por 0,8 s"]:::nv --> KEH["KeyEventHub.onActivate → A11yBridge.startActivity"]
  T4["Botão Falar"] --> CS
  SES & TILE & KEH --> MA["MainActivity chat=true (onCreate ou onNewIntent → chatTick++)"]
  MA --> CS["ConversationScreen.start"]
  CS --> W["AppGraph.warmUpVoice: carrega nemo-pt e Piper em paralelo"]
  CS --> IMP["PersonalizationRepository.importSystemContacts"]
  IMP --> RS["DialogManager.runSession"]
  RS --> H{"healthIssues: a11y/listener desligados?"}
  H -->|sim| SAY[fala o aviso]
  H --> LOOP["loop de turnos → fluxo 4"]
  SES -.->|"observado 15:03: app saiu da frente em 3,6 s, mic não abriu"| FAIL["falha conhecida, causa NV"]:::nv
  WW["Palavra de ativação (PHASE_11)"]:::nao
  LOCK["Ativação com tela bloqueada"]:::nv
  classDef nao fill:#fdd,stroke:#c00,stroke-dasharray:4
  classDef nv fill:#ffd,stroke:#b90
```

## 4. Reconhecimento e interpretação de voz
```mermaid
flowchart TD
  L["DialogManager.sessionLoop: deliverQueued, depois recognizer.listen(nextListenMode)"] --> M{"estado = AwaitingBody?"}
  M -->|sim| DIC["DICTATION: fim após 1,2 s de silêncio, máx. 60 s"]
  M -->|não| CMD["COMMAND: fim após 0,8 s, sem fala por 8 s, máx. 15 s"]
  DIC & CMD --> CAP["AudioCapture: AudioRecord VOICE_RECOGNITION 16 kHz, quadros de 512"]
  CAP --> VAD["Silero VAD: isSpeechDetected"] --> EP["Endpointer: trecho bruto −400 ms … +250 ms"]
  EP -->|sem fala| NS["Failed NO_SPEECH → 'Estou ouvindo.'; 2× encerra a sessão"]
  EP --> DEC["RecognizerPool.get(nemo-pt) → decode"]
  DEC --> HF{HallucinationFilter}
  HF -->|rejeita| FIL["Failed FILTERED → 'Não entendi'"]
  HF -->|aceita| UT["Utterance(texto, modo, confidence=null)"]
  UT --> HT["DialogManager.handleText: expira contexto após 120 s"]
  HT --> PRE{"estado AwaitingBody / Recipient / Choice / ContactConfirm?"}
  PRE -->|"sim e não é universal"| SLOT["receiveBody / receiveRecipient / receiveChoice / correctContact"]
  PRE -->|não| NLU["RuleBasedInterpreter.interpret: Normalizer → fixAsrVariants → UniversalCommands → regras"]
  NLU --> CM["ContactMatcher.find/resolve"]
  NLU --> DIS["dispatch(intent)"]
  SLOT --> DIS
  DIS --> RES{"resolve contato"}
  RES -->|"score ≥ 0,9"| ACT[executa]
  RES -->|"< 0,9"| CONF["'Você quis dizer X?' (AwaitingContactConfirm)"]
  RES -->|"2 próximos"| CH["'X ou Y?' (AwaitingChoice)"]
  RES -->|nenhum| NF["'Não achei X nos seus contatos.'"]
  DIS -->|UNKNOWN| UNK["1ª: 'Não entendi'; 2ª: exemplo; 3ª: encerra"]
  CONFU["Usar confiança/alternativas do ASR e do NLU"]:::nao
  BARGE["Ouvir enquanto o app fala (barge-in)"]:::nao
  CTX["Continuação 'e da Ana?'"]:::nao
  classDef nao fill:#fdd,stroke:#c00,stroke-dasharray:4
```

## 5. Consulta e leitura de mensagens
```mermaid
flowchart TD
  I{intenção} -->|"CHECK_NEW 'tem mensagem nova?'"| CN["messages.pending() → agrupa por remetente → resumo → Listing"]
  I -->|"READ_MESSAGES"| RA["pending() → readMessages em lotes de 5 → 'Quer ouvir as outras?' (AwaitingMore)"]
  I -->|"SELECT_ITEM 'a primeira', 'próximo'"| SEL["lê o grupo do Listing; mantém a lista"]
  I -->|"READ_FROM_CONTACT 'lê as da X'"| RF{"cache vazio ou 'de hoje'?"}
  RF -->|"não"| CACHE["fromSender(X) → readMessages"]
  RF -->|"sim e supportsHistory"| RH["gateway.readChat → ChatOpener.open → ChatReader.read"]
  RH --> CRD["espera lista → rola até o fim → 'de hoje': sobe até achar o separador (≤ 6 rolagens); 'últimas': ≥ 5 itens"]
  CRD --> HIST["ChatEntry → IncomingMessage 'chat:k'; áudios numerados a partir do fim"]
  HIST --> RD["readMessages(lista inteira); próprias = 'Você enviou…'"]
  CACHE & RA & SEL & RD --> MARK["markRead (só cache) e selected = remetente"]
  SRC1["Fonte do cache: notificações → NotificationParser → RoomMessageStore (texto AES-GCM, TTL 24 h)"]
  RECV["fromMe de mensagens recebidas"]:::nv
  MARKWA["Marcar como lida no WhatsApp"]:::nao
  classDef nao fill:#fdd,stroke:#c00,stroke-dasharray:4
  classDef nv fill:#ffd,stroke:#b90
```

## 6. Reprodução de áudios do WhatsApp
```mermaid
sequenceDiagram
  participant DM as DialogManager.playAudio
  participant GW as A11yWhatsAppGateway.playVoice
  participant CO as ChatOpener
  participant AO as AudioOps
  participant PBM as PlaybackMonitor
  participant G as AppGraph.startAudioEndWatch
  DM->>DM: resolve contato (ou selected, ou áudios do último histórico lido)
  DM->>DM: fala "Vou tocar o áudio…" ANTES de tocar
  DM->>GW: playVoice(nome?, ordinal?)
  GW->>CO: open(chatKey do cache, nome)
  CO-->>GW: SUCCESS E2 (cabeçalho confere) / FAILED locked…
  GW->>AO: play(ordinal): control_btn "Reproduzir…", rola até 3×
  AO-->>DM: SUCCESS E2 (rótulo virou Pausar) ou UNCONFIRMED E1
  DM->>DM: sessionActive=false, resumeAfterAudio=true (microfone fechado durante o áudio)
  PBM-->>G: mediaActive true … false
  G->>G: inativa por 1,5 s e ops.playing
  G->>DM: fala "Fim do áudio." → runSession
  Note over AO: Parar: volume ↓ (KeyEventHub → AudioOps.stop) [A] ou reativar e dizer "para"
  Note over DM: "Para" por voz DURANTE o áudio: não implementado (mic fechado, KL-06)
```

## 7. Gravação e envio de áudios
```mermaid
flowchart TD
  A["SEND_AUDIO 'manda um áudio pra X'"] --> R[resolve contato]
  R --> Q["'Gravar um áudio para X? Diga sim.' (AwaitingRecordStart)"]
  Q -->|"sim / grava / SEND_AUDIO para o mesmo contato"| HOW["fala 'Fale depois do bipe. Volume baixo envia, volume alto cancela.'"]
  Q -->|não| CAN[Cancelado]
  HOW --> OPEN["gateway.startRecording → ChatOpener.open"]
  OPEN --> SET["RecordingOps.settled: voice_note_btn parado e dentro da tela (≤ 2 s)"]
  SET -->|não| F1["FAILED mic_not_settled"]
  SET --> GES["A11yBridge.holdAndSwipe: segura 700 ms + desliza 3× a altura"]
  GES --> LK{"travou? (discard + send visíveis)"}
  LK -->|não| F2["FAILED not_locked ou sent_unintentionally"]
  LK -->|sim| REC["DialogState.Recording; sessionActive=false; bipe + vibração; watchdog de 5 min"]
  REC -->|"volume ↓"| SEND["finishRecording(true): draft_send_v2 → nova bolha de voz = E2"]
  REC -->|"volume ↑"| DISC["finishRecording(false): cancel_btn_v2 → sem bolha = E2"]
  REC -->|"5 min"| ABT["descarta + 'gravação descartada'"]:::nv
  REC -->|"'enviar' por voz"| VOZ["FINISH_AUDIO: só por fala injetada; mic real durante a gravação NV (KL-08)"]:::nv
  SEND & DISC --> RS["fala resultado → runSession (escuta volta)"]
  classDef nv fill:#ffd,stroke:#b90
```
Validado [A] só na conversa própria ("Você"), com fala injetada por adb e volume ↓ físico. Com contato real, a abertura por `wa.me` causou o gesto fora da tela (corrigido, sem reprodução da correção).

## 8. Identificação de ligações
```mermaid
flowchart TD
  N["notificação WhatsApp"] --> P["NotificationParser.isCall: category=call ou palavras de chamada sem mensagens"]
  P --> M{"perdida / em andamento?"}
  M -->|sim| IG["Ignored"]
  M -->|não| CE["CallEvent(callerName ou número, RINGING)"]
  CE --> CT["CallTracker.ringing(key): true só na 1ª vez"]
  CT --> EV["EventBus CallRinging"] --> ANN{"demoMode?"}
  ANN -->|não| SP["Announcer: 'Ligação do WhatsApp de X.' URGENT (interrompe qualquer fala)"]:::nv
  ANN -->|sim| MUTE["silêncio"]
  REM["notificação removida"] --> END["CallTracker.ended → CallEnded (sem consumidor)"]
  Q["'quem está ligando?'"] --> CI["DialogManager.callInfoPhrase ← CallTracker.current (≤ 2 min)"]:::nv
  ANS["Atender / rejeitar"]:::nao
  classDef nao fill:#fdd,stroke:#c00,stroke-dasharray:4
  classDef nv fill:#ffd,stroke:#b90
```
[A] só o log "chamada tocando/encerrada". A fala e a latência nunca foram medidas. Os marcadores de texto do parser são suposição (KL-14).

## 9. Personalização do reconhecimento de voz
```mermaid
flowchart TD
  subgraph Fontes[Léxico = CompositeLexicon]
    C1["Agenda: importSystemContacts → Room contact (só na ConversationScreen)"]
    C2["Apelidos EXPLICIT: 'X é a Maria' → AliasEntity + CorrectionEntity"]
    C3["RecentSenderLexicon: remetentes do cache fora da agenda, ids ≤ −1000"]
    C4["DemoLexicon só com demoMode"]
  end
  Fontes --> CM["ContactMatcher: exato 1,0 · primeiro nome 0,9 · chave fonética 0,8 · Levenshtein×0,85 · esqueleto de consoantes · siglas faladas ('CTF' → 'cetefe') · 'ã' = 'an'"]
  CM --> DLG["DialogManager.announced: preferência por nomes recém-anunciados (sempre confirma < 0,99)"]
  DLG --> REJ["recusados ('não é ele') saem do pedido atual"]
  ASR["ASR nemo-pt CTC: sem hotwords, sem N-best"] --> CM
  L1["Confirmação 'sim' vira apelido LEARNED"]:::nao
  L2["Hotwords dinâmicas dos contatos (exige modelo transducer)"]:::nao
  L3["Segunda passada no trecho do nome"]:::nao
  L4["Utterance.confidence"]:::nao
  L5["Tabela phrase: expressões aprendidas"]:::nao
  classDef nao fill:#fdd,stroke:#c00,stroke-dasharray:4
```
Melhoria só no casamento de texto ([J] `NameMatchingTest` com transcrições reais). O modelo acústico não é adaptado (TD-16).

## 10. Recuperação de falhas
```mermaid
flowchart TD
  F1["ASR NO_MODEL / ERROR"] --> R1["'Não consegui ouvir. Verifique o microfone…' + encerra a sessão"]
  F2["2× silêncio / 3× UNKNOWN"] --> R2["encerra a sessão em silêncio"]
  F3["a11y desligada"] --> R3["UNAVAILABLE a11y_off → 'Preciso que o serviço de acessibilidade…'; aviso de saúde no início da sessão"]
  F4["tela bloqueada"] --> R4["FAILED locked → 'Desbloqueie o celular…'"]
  F5["abrir conversa falhou"] --> R5["tenta notificação → wa.me → busca; senão 'Não consegui abrir a conversa.'"]
  F6["envio UNCONFIRMED E1"] --> R6["'não consegui confirmar' — nunca reenvia (sem duplicar)"]
  F7["envio FAILED"] --> R7["volta a AwaitingConfirmation: 'sim' tenta de novo"]
  F8["RemoteInput falhou/indisponível"] --> R8["fallback digitação"]
  F9["gravação não travou"] --> R9["'Não consegui começar a gravar'; se enviou sem querer, avisa"]
  F10["gravação > 5 min"] --> R10["descarta e avisa"]:::nv
  F11["backend TTS falha"] --> R11["próximo backend (Android TTS)"]
  F12["listener desconecta"] --> R12["requestRebind"]
  F13["processo morto / reboot"] --> R13["nada: caches em memória perdidos; FGS não volta"]:::nao
  F14["WhatsApp mudou de versão"] --> R14["selftest de seletores"]:::nao
  F15["pop-up do WhatsApp na frente"] --> R15["tratamento"]:::nao
  F16["contexto expirado (120 s)"] --> R16["volta a Idle; pergunta antiga não vale"]
  classDef nao fill:#fdd,stroke:#c00,stroke-dasharray:4
  classDef nv fill:#ffd,stroke:#b90
```

## 11. Integração geral dos módulos
```mermaid
sequenceDiagram
  autonumber
  participant WA as WhatsApp
  participant NLS as Listener+Ingestor
  participant ANN as Announcer/Queue
  participant U as Usuário
  participant UI as Ativação/ConversationScreen
  participant DM as DialogManager
  participant V as ASR/TTS
  participant GW as Gateway/a11y
  WA->>NLS: notificação "Maria: oi"
  NLS->>ANN: MessageArrived (Room cifrado)
  alt nada em curso e anúncio ligado
    ANN->>V: espera o toque + "Mensagem de Maria."
  else áudio / gravação / sessão em curso
    ANN->>ANN: fila; após 1,5 s livre → DM.deliverQueued → runSession
  end
  U->>UI: tecla lateral
  UI->>DM: runSession
  loop turnos
    DM->>V: listen → texto
    DM->>DM: NLU + estado
    DM->>GW: ação (ler histórico, tocar, responder, gravar)
    GW->>WA: notificação / wa.me / a11y
    GW-->>DM: OperationResult E0–E3
    DM->>V: fala resultado
  end
  Note over DM,GW: tocar áudio e gravar encerram a sessão; reabertura por PlaybackMonitor ou teclas de volume
```
