# IMPLEMENTATION_STATUS — matriz por funcionalidade

Escala de maturidade (coluna Evidência, nível mais alto atingido):
**L0** não implementado · **L1** código existe · **L2** execução isolada (teste JVM, ou comando adb que chama a peça direto) · **L3** integrado ao fluxo de voz (ligado no `AppGraph`/diálogo) · **L4** validado no aparelho físico (fala injetada ou usuário, ≥ 1×) · **L5** ponta a ponta com o usuário falando, sem tocar no WhatsApp.
Fontes: código (HEAD `768f70e`), `docs/testing/VALIDATION.md`, logs em `docs/testing/logs/`. A quantidade de execuções é a registrada. Os testes JVM **não foram reexecutados** nesta inspeção. Caminhos relativos a `app/src/main/java/br/com/assistentezap/`.

## Voz
| Funcionalidade | Implementação | Integração | Evidência | Problemas |
|---|---|---|---|---|
| Captura de microfone | `voice/asr/AudioCapture` | `SherpaSpeechRecognizer` | **L5** sessões de 2026-12-11 | abre um `AudioRecord` por escuta; sem coordenação entre sessões |
| Detecção de fim de fala | `voice/asr/Endpointer` + Silero | idem | **L5**; [J] `EndpointerTest`; ablação WER 38,6→23,5% (offline) | WER ao vivo não medido formalmente |
| ASR offline nemo-pt (comando e ditado) | `SherpaSpeechRecognizer`, `RecognizerPool` | `DialogManager.sessionLoop` | **L5**; WER 22,9% (30 frases, 1 voz) | nomes próprios; meta de WER 15% não cumprida; sem confiança |
| Filtro de alucinação | `HallucinationFilter` | sim | **L2** [J] | feito para o Whisper; efeito real no nemo NV |
| TTS Piper + fallback Android TTS | `SpeechQueue`, `SherpaPiperBackend`, `AndroidTtsBackend` | todos falam por ele | **L5** | recarga de ~3,7 s após 60 s ocioso |
| Pré-carga da voz | `AppGraph.warmUpVoice`, `SpeechQueue.preload`, `Announcer.preloadVoice` | sim | **L3** | efeito não medido |
| Ajuste de velocidade/volume por voz | `DialogManager.preference`, `SettingsDialogSettings` | sim | **L2** [J] | NV no aparelho |
| Benchmark de voz | `voice/bench/*`, `ui/BenchScreen`, `tools/bench_pc.py` | ferramenta | **L4** (TD-04, PHASE_08 inc. 2) | corpus sem nomes reais |

## Interpretação e diálogo
| Funcionalidade | Implementação | Integração | Evidência | Problemas |
|---|---|---|---|---|
| NLU por regras (22 intenções) | `nlu/RuleBasedInterpreter`, `UniversalCommands` | `DialogManager` | **L5**; [J] golden 220/220, robustez ASR 24/25 | corpus escrito pelo assistente (otimista); falas reais sem intenção registradas em VALIDATION |
| Comandos universais em qualquer estado | `UniversalCommands`, `DialogManager.handleText` | sim | **L5** (sim/não/próximo) | — |
| Confirmação antes de enviar | `AwaitingConfirmation` | sim | **L4** (fala injetada) | — |
| Destinatário seguro (confirmar < 0,9; "Não achei") | `DialogManager.resolve/announced/correctContact` | sim | **L5** (13:04, 13:33: nenhuma ação para contato errado) | depende do léxico carregado (I5) |
| Escolha entre 2 contatos | `AwaitingChoice` | sim | **L5** (Nelson × Nyelson) | uma resposta posterior foi engolida pela pergunta (15:37) |
| Correção "não, X" | `correctContact` | sim | **L5** | "É lucídio" (sem "não") não entendido |
| Expiração de contexto (120 s) | `handleText` | sim | **L2** [J] | — |
| Listar contatos por nome | `LIST_CONTACTS`, `ContactMatcher.withName` | sim | **L2** [J] | — |
| Apelidos explícitos | `assignAlias`, `PersonalizationRepository.saveAlias` | sim | **L2** [J] | NV no aparelho |
| Remetentes fora da agenda no léxico | `RecentSenderLexicon` | `CompositeLexicon` | **L2** [J] | ids só em memória |
| Siglas faladas, "ã" = "an" | `ContactMatcher.spokenAcronyms`, `Normalizer` | sim | **L2** [J] com transcrições reais | "Ce T F" separado não resolvido |
| Aprendizado de nomes (LEARNED) | — | — | **L0** | PHASE_08 4c |
| Contexto "e da Ana?" | — | — | **L0** | PHASE_10 |
| Interromper a fala por voz | — | — | **L0** | PHASE_09; KL-24 |

## Mensagens e notificações
| Funcionalidade | Implementação | Integração | Evidência | Problemas |
|---|---|---|---|---|
| Captura de notificação de texto individual | `WhatsAppNotificationListener`, `NotificationExtractor`, `NotificationParser` | `MessageIngestor` | **L4** (Fase 03; 8 mensagens reais às 13:33) | — |
| Áudio/foto/vídeo/doc em notificação | `NotificationParser.classify` | sim | **L4 parcial**: áudio de 26 s anunciado com duração às 13:33; foto/vídeo/doc NV | marcadores são suposição (KL-14) |
| Grupos | parser (MessagingStyle, " @ ") | sim | **L2** [J] | NV no aparelho |
| Cache cifrado com TTL | `RoomMessageStore`, `SecureStore` | sim | **L4**; instrumentado `RoomMessageStoreTest` | — |
| "Tem mensagem nova?" + navegação | `checkNew`, `select`, `readAll` | sim | **L5** (13:33) | — |
| Ler mensagens de um contato (cache) | `readFrom` | sim | **L5** | — |
| Ler histórico da conversa ("de hoje", "últimas") | `whatsapp/ChatReader`, `A11yWhatsAppGateway.readChat`, `readHistory` | sim | **L5** (14:51: conversas reais, 8 e 11 itens) | `fromMe` de recebidas inferido; conversa longa com várias rolagens NV |
| Anunciar "Mensagem de X" ao chegar | `Announcer.announceMessage` | sim | **L5** (Fase 06 inc. 2) | só com `proactive` ligado e `demoMode` desligado; N falas para N mensagens |
| Fila durante operação + resumo único | `NotificationQueue`, `Announcer.route/watchQueue`, `deliverQueued` | sim | **L2** [J] `NotificationQueueTest` | depende de `busyReason` (I8/I9) |
| Marcar como lida no WhatsApp | — | — | **L0** | pedido real "marque como vista" sem intenção |

## Ações no WhatsApp
| Funcionalidade | Implementação | Integração | Evidência | Problemas |
|---|---|---|---|---|
| Abrir conversa por notificação | `NotificationHandles.open` | `ChatOpener` | **L3** | NV isoladamente |
| Abrir conversa por telefone (wa.me) | `ContactPhoneLookup` | `ChatOpener` | **L4** (`phone` em 14:51) | animação de entrada causou o gesto fora da tela |
| Abrir conversa por busca | `ChatOpener.openBySearch` | sim | **L5** | falha `whatsapp_ui` 1× (13:33), não investigada |
| "Abre a conversa da X" | `OPEN_CHAT` | sim | **L2** [J] | VALIDATION: NV |
| Tocar áudio | `AudioOps.play` | `playVoice` | **L5** (13:33, 14:59) | só 3 rolagens; `playing` pode travar (I8) |
| Tocar "esse / o segundo" após o histórico | `historyAudios` | sim | **L2** [J] | — |
| Parar áudio com volume ↓ | `KeyEventHub`, `AudioOps.stop` | sim | **L5** (2× E2) | tempo não medido |
| Parar áudio por voz | `STOP_AUDIO` | sim | **L1** prático | microfone fechado durante o áudio (KL-06) |
| Retomar escuta após o fim do áudio | `AppGraph.startAudioEndWatch` | sim | **L5** (confirmado pelo usuário) | outra mídia confunde (I15) |
| Responder por RemoteInput | `RemoteInputReplier` | 1ª tentativa em `reply` | **L3**; [J] | **nunca executado no aparelho**; E2 indireto (I18) |
| Responder digitando | `TextOps` | fallback | **L4** (E2, conversa "Você", fala injetada) | contato real NV; tela bloqueada → falha |
| Gravar e travar áudio | `RecordingOps.start`, `A11yBridge.holdAndSwipe` | `startRecording` | **L4** (E2, "Você") | com contato real falhou 1× (corrigido, NV) |
| Enviar/descartar gravação por tecla | `KeyEventHub`, `RecordingOps.finish` | sim | **L4** (volume ↓ físico) | — |
| Enviar gravação por voz | `FINISH_AUDIO` | sim | **L4** só com fala injetada | mic real durante a gravação NV (KL-08) |
| Descarte por limite de 5 min | watchdog em `A11yWhatsAppGateway` | sim | **L1** | — |
| Sinal bipe + vibração | `Haptics.startSignal` | sim | **L3** | bipe pode entrar no áudio |

## Ligações
| Funcionalidade | Implementação | Integração | Evidência | Problemas |
|---|---|---|---|---|
| Detectar ligação na notificação | `NotificationParser.isCall/parseCall`, `CallTracker` | `MessageIngestor` | **L4 parcial** (log "chamada tocando/encerrada") | marcadores NV (KL-14) |
| Anunciar ligação | `Announcer` URGENT | sim | **L3** | fala e latência ≤ 2 s nunca medidas; mudo com `demoMode` |
| "Quem está ligando?" | `callInfoPhrase` | sim | **L2** [J] | — |
| Atender/rejeitar | — | — | **L0** | fora do escopo (KL-16) |

## Ativação, configuração e sistema
| Funcionalidade | Implementação | Integração | Evidência | Problemas |
|---|---|---|---|---|
| Assistente padrão (tecla lateral) | `AssistantVoiceInteractionService`, `AssistantSession`, `AssistantRecognitionService` | → `MainActivity chat=true` | **L4 parcial**: abriu às 15:03, mas não ouviu | causa NV (I1) |
| Ladrilho | `AssistantTileService` | idem | **L1** | nunca executado |
| Volume ↑+↓ para ativar | `KeyEventHub.onActivate` | idem | **L2** [J] | NV no aparelho |
| Botão "Falar" | `ConversationScreen` | `runSession` | **L5** | tela de "demonstração" |
| Escuta contínua após tarefas | `runSession` reaberto por callbacks | sim | **L5** neste aparelho | segundo plano por hipótese (KL-09); tela bloqueada/reboot NV |
| Aviso de saúde (a11y/listener) | `AppGraph.healthIssues` | início da sessão | **L2** [J] | aviso do listener nunca dispara se ele não conectou (I4) |
| Configuração inicial guiada | `StatusScreen`, `SystemStatusChecker` | — | **L3** (build) | nunca feita do zero sem ajuda |
| Modo demonstração | `DemoData`, `Switching*` | sim | **L4** | vaza para o modo real (I3/I4) |
| Serviço em primeiro plano | `AssistantService` | só botão | **L4** (Fase 01) | não usado pelo fluxo de voz |
| Comportamento após reboot | `BootReceiver` (só log) | — | **L1** | NV |
| Tela bloqueada | `ChatOpener.isLocked` → `locked` | sim | **L1** | só RemoteInput/leitura do cache funcionariam; NV |
| Comandos de depuração adb | `MainActivity.handleDebugExtras`, broadcast DEBUG | — | **L4** | receiver exportado em debug (I22) |

## Resumo
| Nível | Funcionalidades (64 linhas acima) |
|---|---|
| L5 ponta a ponta | 19 |
| L4 aparelho (inclui parcial e fala injetada) | 15 |
| L3 integrado, sem prova no aparelho | 6 |
| L2 só JVM | 14 |
| L1 só código | 5 |
| L0 não implementado | 5 |

Nenhuma funcionalidade foi validada em mais de um aparelho, em outra versão do WhatsApp, com tela bloqueada ou após reinicialização. A instalação de 2026-12-16 começou do zero e **ainda não foi testada**.
