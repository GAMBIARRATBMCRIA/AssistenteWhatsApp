# PROJECT_SNAPSHOT — AssistenteZap (estado em 2026-12-16)

Documento principal do dossiê. Base: código em HEAD `768f70e` (último commit, 2026-12-11), logs de teste de 2026-12-11 e instalação nova no aparelho em 2026-12-16.
Caminhos de código relativos a `app/src/main/java/br/com/assistentezap/`.

| Documento | Conteúdo |
|---|---|
| [ARCHITECTURE.md](ARCHITECTURE.md) | C4 (contexto, containers, componentes), serviços Android e ciclos de vida, dependências, acoplamentos |
| [FLOW_DIAGRAMS.md](FLOW_DIAGRAMS.md) | 11 fluxos em Mermaid, com os trechos não implementados marcados |
| [DATA_CONTRACTS.md](DATA_CONTRACTS.md) | entidades, interfaces, eventos, callbacks, persistência, sessão |
| [IMPLEMENTATION_STATUS.md](IMPLEMENTATION_STATUS.md) | matriz por funcionalidade (implementação × integração × evidência) |
| [EVIDENCE_INDEX.md](EVIDENCE_INDEX.md) | logs, testes e gravações existentes: o que provam e o que não provam |
| `../PROJECT_BLUEPRINT.md` | versão anterior e mais curta desta análise (mesma base de código) |
| `../docs/` | documentação do próprio projeto (decisões TD-xx, limitações KL-xx, fases, validação) |

Legenda usada em todo o dossiê: **[C]** visto no código · **[J]** teste JVM (resultado vem dos docs; não reexecutado) · **[A]** observado no aparelho (registro em `docs/testing/VALIDATION.md` ou logs) · **[E2E]** fluxo completo por voz com o usuário real · **NV** = não verificado.

---

## 1. O aplicativo
Assistente de voz Android **100% offline** em pt-BR que opera o WhatsApp para pessoas com deficiência visual: lê e anuncia mensagens recebidas, lê o histórico de uma conversa, toca áudios, responde por texto, grava e envia áudio e anuncia ligações. Não usa servidor nem LLM. O manifesto não declara `INTERNET`.

O usuário fala com o app e o app age no WhatsApp de três formas: pelas **notificações** (conteúdo, `contentIntent` e `RemoteInput`), por **intents** (link `wa.me` com o telefone do contato) e pela **automação de acessibilidade** (leitura da árvore, cliques, digitação e gestos no app do WhatsApp).

## 2. Arquitetura em uma figura
```mermaid
flowchart LR
  U((Usuário<br/>voz + teclas de volume)) --> ACT[Ativação<br/>assistente padrão / ladrilho / volume ↑+↓]
  ACT --> DM[DialogManager<br/>máquina de estados]
  DM <--> ASR[ASR offline<br/>Sherpa nemo-pt]
  DM <--> TTS[TTS offline<br/>Piper miro-high]
  DM <--> NLU[NLU por regras<br/>+ léxico de contatos]
  DM --> GW[WhatsAppGateway]
  GW --> NOTIF[Notificações<br/>RemoteInput / contentIntent]
  GW --> A11Y[Acessibilidade<br/>árvore, cliques, gestos]
  A11Y --> WA[[WhatsApp]]
  WA -->|notificações| NLS[NotificationListener] --> STORE[(Cache Room cifrado)]
  NLS --> ANN[Announcer] --> TTS
  STORE --> DM
```
Um processo, um módulo Gradle (`:app`), injeção de dependência manual em `di/AppGraph.kt`. Detalhes em [ARCHITECTURE.md](ARCHITECTURE.md).

## 3. Tecnologias
| Camada | Tecnologia |
|---|---|
| Linguagem/UI | Kotlin 2.4.21, Jetpack Compose (BOM 2026.09.00), Material 3 |
| Build | AGP 9.5.3, Gradle 9.8.2, KSP 2.3.15, JVM 17, só `arm64-v8a` |
| SDK | minSdk 29, targetSdk 36, compileSdk 37 |
| Concorrência | Kotlin Coroutines 1.11.0 (Flow, StateFlow, SharedFlow) |
| Persistência | Room 2.8.5 (schema v1), DataStore Preferences 1.3.0, Android Keystore (AES-256-GCM) |
| IA de voz | Sherpa-ONNX 1.13.8 (AAR local, ONNX Runtime na CPU); ver §4 |
| IA de linguagem | nenhuma. NLU determinístico por regras, léxico e fonética (`nlu/`) |
| Testes | JUnit 4 (JVM), androidx.test + room-testing (instrumentado) |

## 4. Modelos de IA e execução
| Modelo | Uso | Execução | Onde |
|---|---|---|---|
| `nemo-pt`: NeMo FastConformer híbrido pt, **ramo CTC**, int8 | ASR de comando e de ditado | `OfflineRecognizer` do Sherpa, 4 threads, CPU, carregado sob demanda e liberado após 60 s ocioso (`voice/asr/RecognizerPool.kt`) | `files/models/nemo-pt/` |
| Silero VAD | só para detectar se há fala; o ASR recebe o áudio bruto contínuo (`voice/asr/Endpointer.kt`) | `Vad` do Sherpa, criado a cada escuta | `files/models/vad/silero_vad.onnx` |
| Piper pt-BR `miro-high` int8 | TTS padrão | `SherpaPiperBackend` + espeak-ng-data; Android TTS como reserva | `files/models/tts-miro-high/` |
| Whisper tiny/base/small, Piper cadu/faber/jeff | alternativas selecionáveis por ajuste, sem uso no padrão | mesmo mecanismo | `files/models/…` |
| Parakeet TDT pt-BR, Kroko PT | só benchmark no PC (`tools/bench_pc.py`); não estão no app | sherpa-onnx Python | `models/bench_pc/` (PC) |

Os modelos não estão no APK. Eles são copiados para `files/models` por `adb` + `run-as`. Em 2026-12-16 foram restaurados de `models/device_backup/models_bench.tar` (443 arquivos, md5 conferido nos três modelos principais).

## 5. Mapa dos módulos
| Pacote | Responsabilidade | Classes-chave |
|---|---|---|
| `di` | composição e **também orquestração** (retomada da sessão, ocupado/livre, aviso de saúde) | `AppGraph` |
| `core` | contratos e barramento de eventos | `Contracts.kt`, `Events.kt` |
| `voice.asr` | microfone → texto | `AudioCapture`, `Endpointer`, `SherpaSpeechRecognizer`, `RecognizerPool`, `HallucinationFilter` |
| `voice.tts` | texto → fala, fila, foco de áudio | `SpeechQueue`, `SherpaPiperBackend`, `AndroidTtsBackend`, `AudioGain` |
| `voice.bench` | benchmark de WER/latência (ferramenta) | `VoiceBench`, `CorpusRecorder` |
| `nlu` | texto → intenção + entidades | `RuleBasedInterpreter`, `UniversalCommands`, `ContactMatcher`, `Normalizer`, `Phonetics` |
| `dialog` | conversa, confirmações, orquestração das ações | `DialogManager`, `Phrases`, `DemoData` |
| `personalization` | léxico de contatos, apelidos, remetentes recentes | `PersonalizationRepository`, `RecentSenderLexicon`, `ContactPhoneLookup` |
| `notifications` | notificação → mensagens/ligações, anúncio, fila | `WhatsAppNotificationListener`, `NotificationParser`, `MessageIngestor`, `RoomMessageStore`, `NotificationHandles`, `Announcer`, `NotificationQueue`, `CallTracker` |
| `whatsapp` | ações no WhatsApp com evidência | `A11yWhatsAppGateway`, `ChatOpener`, `ChatReader`, `AudioOps`, `TextOps`, `RecordingOps`, `RemoteInputReplier`, `WhatsAppSelectors` |
| `accessibility` | ponte com a UI do WhatsApp e teclas | `AssistantAccessibilityService`, `A11yBridge`, `NodeFinder`, `ScreenDetector`, `KeyEventHub` |
| `audio` | saber se há mídia tocando | `PlaybackMonitor` |
| `data` | Room, DataStore, Keystore | `AppDatabase`, `Settings`, `SecureStore` |
| `service` | componentes de sistema | `AssistantService`, `AssistantVoiceInteractionService`, `AssistantTileService`, `BootReceiver`, `Haptics` |
| `ui` | configuração, depuração, comandos adb | `MainActivity`, `StatusScreen`, `ConversationScreen` |

Não há ViewModels: as telas Compose leem diretamente os `StateFlow` do `AppGraph`/`DialogManager`.

## 6. Fluxos principais (detalhe em [FLOW_DIAGRAMS.md](FLOW_DIAGRAMS.md))
1. **Ativação** → `MainActivity(chat=true)` → `ConversationScreen.start()` → importa contatos → `DialogManager.runSession()`.
2. **Turno**: `AudioCapture` → VAD/Endpointer → `nemo-pt` → filtro → `RuleBasedInterpreter` → `DialogManager.dispatch` → fala.
3. **Ler mensagens**: cache Room (vindo das notificações) ou histórico da conversa (`ChatReader` via a11y).
4. **Ação no WhatsApp**: `ChatOpener` (notificação → `wa.me` → busca) → `TextOps`/`AudioOps`/`RecordingOps`; resultado com evidência E0–E3. O app só diz "enviado" com E2+.
5. **Notificação chegando**: listener → parser → Room + `EventBus` → `Announcer` (fala agora ou põe na fila se houver operação em curso).

## 7. Estado de implementação (resumo; matriz completa em [IMPLEMENTATION_STATUS.md](IMPLEMENTATION_STATUS.md))
| Nível | Funcionalidades |
|---|---|
| Validado de ponta a ponta com o usuário [E2E] | ler resumo e mensagens recebidas; tocar áudio de remetente real; parar com volume ↓; retomar a escuta após o áudio; ler o histórico de conversas reais; anúncio "Mensagem de X" |
| Validado no aparelho, sem o usuário falando (falas injetadas por adb, contato "Você") [A] | enviar texto por digitação (E2); gravar e enviar áudio (E2) por voz e por volume ↓ |
| Implementado, só JVM [J] | fila de notificações + resumo, destinatário seguro completo, listar contatos, apelidos, preferências por voz, "quem está ligando?" |
| Implementado, nunca executado | responder por RemoteInput, ladrilho, atalho volume ↑+↓, descarte da gravação por limite de 5 min |
| Com falha conhecida | ativação pela tecla lateral (abre, mas não ouviu); nomes próprios no ASR; interromper a fala |
| Não implementado | recuperação após reboot (o `BootReceiver` só registra no log), interromper a fala por voz (PHASE_09), contexto "e da Ana?" (PHASE_10), palavra de ativação (PHASE_11), aprendizado de nomes (`alias LEARNED`) |

**Estado do aparelho em 2026-12-16:** app instalado do zero e modelos restaurados. A configuração inicial ainda **não foi feita**: acesso a notificações, acessibilidade, microfone, contatos, assistente padrão. O modo demonstração está ligado (padrão). Nenhum teste funcional foi feito nesta instalação.

## 8. Requisito central: zero interação com a interface do WhatsApp
Veredito: **atendido no caminho feliz, com tela desbloqueada, depois da configuração inicial**. Pelas evidências, ler, tocar, enviar texto e enviar áudio aconteceram sem o usuário tocar no WhatsApp. Ainda há dependência de interação visual ou manual nestes casos:

| # | Situação | Onde | Tipo de dependência |
|---|---|---|---|
| Z1 | Configuração inicial: acesso a notificações, acessibilidade, bateria e assistente padrão só pelas telas do Android. O app abre a tela e fala o estado, mas o usuário precisa achar o interruptor | `ui/StatusScreen.kt` `configure`, `ui/SystemStatusChecker.settingsIntents` | toque em telas do sistema (KL-01, TD-19) |
| Z2 | Tecla lateral da Samsung: sem intent pública; só uma instrução falada/escrita | `SystemStatusChecker.isSamsung`, strings `assistant_side_key_*` | navegação manual nas Configurações |
| Z3 | **Tela bloqueada**: abrir conversa, ler histórico, tocar áudio, gravar e digitar falham com `locked` → "Desbloqueie o celular para eu continuar." | `whatsapp/ChatOpener.open` (`isLocked`), `dialog/Phrases.audioFailure` | desbloqueio manual (KL-03) |
| Z4 | Sessão de voz depende da Activity `ConversationScreen` (botões "Falar"/"Parar") quando a ativação falha; a tela é chamada de "demonstração" | `ui/ConversationScreen.kt` | toque na tela do app |
| Z5 | Modo demonstração e anúncio proativo só mudam por botão | `ui/StatusScreen.kt` (botões `demoMode`, `proactiveAnnounce`) | toque na tela do app |
| Z6 | Serviço em primeiro plano só por botão | `ui/StatusScreen.kt` → `AssistantService.start` | toque na tela do app |
| Z7 | Diálogos inesperados do WhatsApp (atualização, permissão, pop-up, "conversa arquivada", rascunho de áudio) não são tratados; a automação falha com `not_chat_list`/`whatsapp_ui`/`not_in_chat` | `ChatOpener.openBySearch`, `ScreenDetector` | usuário precisa limpar a tela |
| Z8 | Serviço de acessibilidade desligado pelo sistema (atualização do app, force-stop): o app avisa por voz, mas religar exige as Configurações | `di/AppGraph.healthIssues`, KL-23 | toque em telas do sistema |
| Z9 | Notificação sem prévia ou conversa silenciada não traz conteúdo; o histórico supre só com a tela desbloqueada | `notifications/NotificationParser`, KL-02 | indireta |
| Z10 | Gravação: enviar/cancelar pelas teclas físicas de volume (não visual, mas manual); por voz só foi testado com fala injetada | `accessibility/KeyEventHub`, KL-08 | tecla física (aceitável) |
| Z11 | Interromper uma leitura longa: não há como (sem barge-in; volume ↓ só para áudio do WhatsApp) | `dialog/DialogManager.readMessages`, KL-24 | nenhuma saída, nem visual |
| Z12 | Áudio fora da área visível: rola no máximo 3 vezes; áudios antigos não são alcançados | `whatsapp/AudioOps.play` | sem alternativa por voz |

## 9. Problemas conhecidos (principais; lista completa em [ARCHITECTURE.md §7](ARCHITECTURE.md#7-problemas-de-integração))
| ID | Problema | Tipo |
|---|---|---|
| P1 | Nomes próprios mal transcritos ("Natan"→"Natã/nota", "CTF"→"Set") | reproduzido [A] |
| P2 | Tecla lateral abriu a sessão, mas o microfone não abriu | reproduzido 1× [A], causa desconhecida |
| P3 | `demoMode` fica `true` até o leitor de notificações conectar; nesse intervalo o `DemoGateway` "envia" de mentira e o aviso de leitor desligado nunca aparece | código [C], NV no aparelho |
| P4 | Léxico de contatos só carrega pela `ConversationScreen` | código [C] |
| P5 | `DialogManager` sem proteção de concorrência; `runSession` com verificação não atômica | código [C] |
| P6 | `AudioOps.playing` pode ficar preso em `true` | código [C] |
| P7 | Escuta e fala em segundo plano dependem de comportamento observado num só aparelho (KL-09/KL-26) | risco |
| P8 | Seletores válidos só para WhatsApp 2.26.47.82 pt-BR | risco (KL-13) |
| P9 | Sem plano para reboot/morte do processo (`BootReceiver` só registra no log) | código [C] |

## 10. Pontos críticos de integração
1. **Ativação → sessão**: `service/AssistantVoiceInteraction.kt` `AssistantSession.onShow` → `ui/MainActivity` → `ui/ConversationScreen.start`. O único caminho de produção passa por uma tela de depuração (P2, Z4).
2. **Dono do microfone**: `DialogManager.runSession` é chamado de 6 lugares (`ConversationScreen`, `Announcer.deliver`, watcher de fim do áudio, `KeyEventHub` ×3, `onRecordingAborted`), sem coordenação (P5).
3. **Modo real × demonstração**: `AppGraph.demoMode` controla três trocas (`SwitchingGateway`, `SwitchingMessageStore`, léxico) e só é sincronizado em `startNotificationPipeline` (P3).
4. **Estado "ocupado"**: `AppGraph.busyReason` combina `RecordingOps.recording`, `DialogState.Recording`, `AudioOps.playing` e `sessionActive`, quatro fontes de verdade (P6).
5. **Automação do WhatsApp**: `whatsapp/WhatsAppSelectors.kt` + polling de `A11yBridge.snapshot` (P8).
6. **Ciclo de vida**: handles de notificação, `seen`, remetentes recentes e `demoMode` vivem só na memória (P9).

## 11. O que falta para ser um único assistente
1. Caminho de ativação que abra o microfone sem depender da tela de depuração, comprovado com tela bloqueada e após reboot.
2. Um coordenador de sessão/microfone (um só `runSession` ativo) e uma fonte única do estado "ocupado".
3. Modo real independente do leitor de notificações; léxico carregado na inicialização do grafo.
4. Validação com contatos reais: RemoteInput, texto e áudio para outra pessoa, ligação, fila com resumo.
5. Reconhecimento de nomes (PHASE_08): modelo com viés contextual e aprendizado por confirmação.
6. Interromper a fala (PHASE_09) e tratar os pop-ups do WhatsApp.
7. FGS compatível com Android 14–17 para falar e ouvir em segundo plano.
