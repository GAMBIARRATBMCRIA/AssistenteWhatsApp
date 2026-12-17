# VALIDATION.md
Registro de verificações **efetivamente executadas**. Formato por entrada: data · fase · aparelho/Android · WhatsApp (versão) · o que foi testado · resultado · não verificado.

Spikes pendentes que alimentam decisões (resultado vai aqui + TD/KL correspondente):
- KL-01/KL-04: concessão de listener/a11y em sideload e via Android Studio (Fase 01)
- KL-05/KL-10/KL-11: benchmark ASR/TTS (Fase 02)
- KL-08/TD-08: ativação por assistente padrão com tela bloqueada (Fase 02)
- KL-06/KL-07/KL-08: microfone concorrente e gesto de segurar do WhatsApp (Fase 04)

## 2026-12-10 · Fase 01 · build (sem aparelho)
- Executado: `./gradlew :app:assembleDebug :app:assembleDebugAndroidTest` (JDK 21, Gradle 9.8.2) → sucesso. `aapt2 dump permissions` no APK debug: sem `INTERNET`. Schema Room v1 gerado.
- Achado: Compose ≥ 1.13.0 (BOM 2026.11.01+) exige compileSdk 37.1; SDK local tem 37.0 → BOM fixado em 2026.09.00.
- **Não verificado:** tudo que exige aparelho (instalação, permissões, services, reboot, TTS offline, testes instrumentados).

## 2026-12-10 · Fase 01 · aparelho
- Aparelho: Samsung SM-M556B (Galaxy M55), Android 15 (API 35), 7 GB RAM, arm64-v8a. WhatsApp: versão não registrada (`com.whatsapp` presente).
- Executado: `connectedDebugAndroidTest` → 3/3 passaram (Room contato/alias, TTL do cache, round-trip `SecureStore`). Instalação via Gradle. Permissões de runtime, listener e a11y concedidos **via adb** (`pm grant`, `cmd notification allow_listener`, `settings put secure`), não pelo caminho manual do usuário. Resultado: tela de status mostra todos os itens "Liberado"; logs `onListenerConnected` e `onServiceConnected` (a11y); notificações do WhatsApp chegam ao listener (só log de pacote); serviço em primeiro plano iniciado pelo botão (`isForeground=true`, type specialUse); `DiagnosticSpeaker` inicializou com pt-BR disponível.
- Observação: `uiautomator dump` derruba temporariamente serviços de acessibilidade (onUnbind/onServiceConnected); não é defeito do app.
- **Não verificado:** áudio realmente audível e offline (modo avião); reconexão após reboot; concessão pelo fluxo manual do usuário e KL-04; TalkBack; "Sem restrição de bateria: Liberado" apareceu sem eu ter concedido (verificar se é padrão do aparelho).

## 2026-12-11 · Fase 02 · benchmark preliminar (SM-M556B, Android 15, 7 GB, 4 threads, cpu)
- NLU: `GoldenCorpusTest` (168 frases escritas por mim) 168/168; universais 52/52. **Viés:** regras ajustadas olhando o mesmo corpus; valor real só com falas do usuário.
- ASR (1 clipe pt_br.wav, 4,6 s; sem referência formal): ver TD-04. nemo-pt-int8 decode 0,11 s/RAM +189 MB; whisper-tiny 0,45 s/+36 MB; base 0,85 s/+120 MB; small 2,8 s/+379 MB (pico +772 MB).
- TTS Piper pt_BR int8 (faber/cadu/jeff/miro): RTF 0,30–0,53, carga 2–4 s. Android TTS: ~100 ms até 1º som, pt-BR offline presente. Medidas de RAM do TTS ruidosas (GC).
- Descoberta: Sherpa 2.x quebra Piper (sem espeak) → 1.13.8. `adb push` em Android/data gera arquivos ilegíveis para o app no Android 15 → modelos em `filesDir` via `run-as` (`models/push.sh`).
- **Não verificado:** WER real, naturalidade do TTS, VAD, pipeline de captura ao vivo, ativação por assistente, bateria.

## 2026-12-11 · Fase 02 · benchmark ASR real (30 frases do usuário, SM-M556B)
- nemo-pt-int8: WER 22,9% (cmd 22,4 / dit 18,0), decode p50 109 ms, RAM pico +268 MB. whisper-small: 31,9%, p50 1,97 s, +796 MB. whisper-base 63,9%, tiny 69,3%. → TD-04 decidido (nemo-pt).
- `AsrRobustnessTest`: com as saídas reais do nemo em 25 comandos, 24/25 intenções iguais às da frase de referência (96%). Falha restante: "áudio" ouvido como "aaltaa".
- **Fase 03 (somente JVM, nada em aparelho):** `NotificationParserTest` (fixtures SINTÉTICAS de extras — formato real do WhatsApp **não verificado**, KL-14), `MessageCodecTest`, `CallTrackerTest`, `MessageIngestorTest`, `DialogManagerTest` (CALL_INFO). `RoomMessageStoreTest` (instrumentado) compila mas **não foi executado**.

## 2026-12-11 · Fase 02 · conversa por voz ao vivo (SM-M556B, usuário falando)
- **Bug encontrado e corrigido:** voz não saía. `AudioTrack` em MODE_STREAM com buffer de 12 s só começava a consumir com o buffer cheio (start threshold padrão, API 31+) → `head=0`. Correção: `startThresholdInFrames = 100 ms` + prazo máximo de espera. Botão "Parar" não interrompia: corrigido.
- Sessão real (transcrito da tela): "Tem novas mensagens" → resumo correto; "eia mensagem Maria" (ASR) → leu as 2 de Maria; "Mostra a segunda mensagem" → João; "Responde o que estou esperando." → confirmação "Estou esperando?" → "Sim" → "Enviada para João." (DemoGateway). Falhas: "Produz armestar de Maria" (ASR) e "Reproduz ele" → UNKNOWN (corrigido: verbo de reprodução + pronome → PLAY_AUDIO).
- Latência medida: decode 68–112 ms; do fim da fala ao início da resposta ≈ 0,6 s (silêncio do VAD) + 0,1 s + ~0,5 s (1ª frase do Piper) ≈ 1,2–1,5 s. Carga a frio: nemo 2,4–2,9 s, Piper 3,9–4,6 s → pré-carga em paralelo ao abrir a conversa.
- Perguntas eram lidas como afirmação ("Você vai amanhã.") → corrigido (`Phrases.endSentence`).
- Offline: garantido estruturalmente (APK sem `INTERNET`); teste em modo avião não executado.
- **Não verificado:** ativação pelo assistente padrão / tile; RF-09/10/11 por voz (só JVM); barge-in (não existe: o microfone fica desligado enquanto o assistente fala).

## 2026-12-11 · Fase 03 · notificações reais (parcial; WhatsApp comum, mensagens da Meta AI)
- Estrutura observada (log `AZ.Shape`, sem conteúdo): conversa individual = `category=null`, MessagingStyle com 1 mensagem, sem `conversationTitle`, `isGroupConversation=false`, ação de resposta (RemoteInput) presente; resumo = `category=msg` + `FLAG_GROUP_SUMMARY` (ignorado corretamente); várias notificações vazias (sem título/texto) do WhatsApp (ignoradas). Fixtures com essa forma em `RealShapeFixturesTest`.
- 3 mensagens de texto de 1 conversa → parseadas como TEXT, gravadas no Room com texto cifrado (apenas bytes no banco), não lidas. Verificação silenciosa no aparelho (`--ez checkstore true`): demo=false, 3 pendentes, 3 decifradas, 3 com resposta disponível.
- **Não verificado (pendente do usuário):** imagem (nenhuma notificação de imagem chegou — provavelmente a conversa estava aberta), áudio, vídeo/documento, grupo, prévia desativada, conversa silenciada, ligação (recebida, número desconhecido, perdida), anúncio de ligação por voz, leitura das mensagens reais por voz, tela bloqueada, reboot, ≥1 h em segundo plano.

## 2026-12-11 · Fase 04 · início (WhatsApp 2.26.47.82, SM-M556B)
- Inspeção estrutural (uiautomator, só ids/classes/rótulos de controles): lista = `contact_row_container`/`conversations_row_contact_name`/`search_bar_inner_layout`; conversa = `conversation_contact_name`, `entry` (dica "Mensagem"), `voice_note_btn` **não clicável** pela a11y, rótulo: "Toque duas vezes e segure para gravar, deslize para a esquerda para cancelar, deslize para cima para gravar com as mãos livres. Solte para enviar." (confirma KL-07: gravar exige gesto de segurar).
- `ChatOpener` por busca no aparelho (`--es openchat "Meta AI"`): SUCCESS/E2, WhatsApp em `Conversation` com cabeçalho correto.
- Teclas de volume continuam funcionando normalmente com o filtro de teclas ativo (15→14→15).
- **Achado:** reinstalar o app com capacidades novas de a11y (filtro de teclas) **desligou o serviço de acessibilidade** (KL-23). Reinstalar sem mudar capacidades manteve ligado.
- Bug corrigido antes: com demo DESLIGADO, "responde" usava o envio fictício (anunciaria "Enviada" falso). Agora `SwitchingGateway` → real (UNAVAILABLE até a Fase 05).
- NLU: "reproduz/toca + elas/mensagens" = ler; "reproduz a 2ª mensagem da X" lê só a 2ª.
- **Não verificado:** tocar/parar áudio (seletores de áudio NÃO VERIFICADOS — falta conversa com mensagem de voz), fim do áudio, volume ↓ para parar, combo ↑+↓ para ativar, abrir por notificação/telefone em aparelho, tela bloqueada, TalkBack ligado.

## 2026-12-11 · Fase 04 · testes do usuário + validação de áudio (WhatsApp 2.26.47.82)
- **Estrutura real da mensagem de voz (verificada):** linha `conversation_row_voice_note`; bolha `main_layout` com descrição "<remetente>, mensagem de voz, <N> segundos, <hora>, <estado>"; botão `control_btn` (ImageButton clicável) "Reproduzir mensagem de voz" → durante a reprodução "Pausar mensagem de voz"; `audio_seekbar` "Mensagem de voz, N segundo reproduzidos". Cabeçalho da conversa consigo mesmo: texto "(Você)" e descrição "@usuario (Você)" — por isso o nome do usuário (ex.: "weslley_ferreira20") não é falável: criada referência "você/mim" = conversa própria (`ContactCandidate.SELF_ID`).
- **Autoteste no aparelho (`--es audiotest "Você"`):** abrir conversa SUCCESS; **tocar → SUCCESS/E2** (rótulo mudou para "Pausar…"; `PlaybackMonitor` viu mídia ativa); **parar → SUCCESS/E2**. Seletores de áudio agora VERIFICADOS.
- Sessão por voz do usuário (transcrito): ASR errou nomes ("Pcure por você", "Trocar o áudio de você" = "toca o áudio de você"); "…áudio de Elaine Ferreira" foi um acerto indevido por SOBRENOME ("Ferreira") — corrigido (match só por sobrenome vale 0,72 < 0,85; com 2 candidatos o assistente pergunta). "Procure pelo contato…" não é uma intenção existente (UNKNOWN) — decisão de produto pendente: "abre a conversa da X" como comando.
- **Não verificável por mim:** volume ↓ para parar e combo ↑+↓: `adb input keyevent` não passa pelo filtro de teclas da acessibilidade e `sendevent` exige root → teste físico do usuário (log `AZ.A11y: tecla …` e `AZ.Keys` registram o que chegar).
- Falhas encontradas: "Não consegui tocar o áudio" sem alvo quando o WhatsApp não estava aberto → mensagem agora orienta ("diga de quem é o áudio").

## 2026-12-11 · Fase 05 · resposta por texto e envio de áudio (WhatsApp 2.26.47.82, SM-M556B; tudo na conversa PRÓPRIA "Você")
- **Gesto de gravar (KL-07 resolvido):** `dispatchGesture` com `willContinue` devolve `onCompleted` em ~15 ms (não espera a duração) → a continuação precisa ser disparada DEPOIS de esperar o tempo de segurar (bug meu: sem isso não havia toque longo). Funcional: segurar 700 ms no centro de `voice_note_btn` + deslizar para cima 3× a altura do botão em 600 ms **trava** a gravação. Segurar mostra `voice_note_btn_slider`; deslizar para a esquerda cancela (nada enviado). UI travada: `voice_note_cancel_btn_v2` "Descartar mensagem de voz", `voice_note_draft_stop_btn_v2` "Pausar", `draft_send_v2` "Enviar"; descartar não pede confirmação. **TD-17: botão nativo viável; plano B (MediaRecorder + compartilhar) dispensado.**
- **Texto por digitação:** `entry` + botão `send` (aparece só com texto) → SUCCESS/E2 (bolha nova com o texto) no aparelho.
- **Ponta a ponta (`--es e2e5 "Você"`):** reply por digitação SUCCESS/E2; gravar SUCCESS/E2 (travada); finalizar/enviar SUCCESS/E2 (bolha de voz de 4 s criada).
- **KL-08 (microfone concorrente):** durante a gravação do WhatsApp o app capturou áudio não-zero (pico 0,016 / rms 0,0043 vs. 0,026 / 0,0082 antes: ~metade do nível). Os dados chegam, mas **inteligibilidade de fala não medida** → decisão: teclas de volume são o caminho primário (↓ envia, ↑ cancela); comando de voz durante a gravação fica como bônus a validar com fala real.
- **Incidentes meus (dados no seu chat "Você"):** o 1º experimento enviou sem querer 1 áudio de 10 s (02:13) por causa do bug de temporização; o e2e enviou 1 texto ("teste_fase5_texto") e 1 áudio de 4 s (02:27). Podem ser apagados.
- **Não verificado:** RemoteInput em notificação real (não havia notificação viva com ação de resposta); envio a outro contato; teclas ↓/↑ durante gravação (teste físico); comando de voz durante gravação; tela bloqueada; limite de 5 min (só JVM); vibração audível/perceptível.
- Testes JVM novos: `TextOpsTest`, `RecordingOpsTest`, `RecordingKeysTest`, `GatewayReplyTest` (RemoteInput preferido, nunca duplica em UNCONFIRMED, fallback só se ausente/falho), fluxo de áudio no diálogo (confirma destinatário antes de gravar, E1 ≠ "enviado", falha não entra em Recording, watchdog).

## 2026-12-11 · Teste do usuário (fim da Fase 05) + Fase 06 incremento 1
- Logs e transcrito salvos em `docs/testing/logs/2026-12-11_fase05_teste_usuario.*` (local, fora do versionamento; análise em `logs/README.md`).
- **Validado pelo usuário (tecla física):** volume ↓ parou áudio do WhatsApp 2× (`AZ.Keys … SUCCESS E2`) → KeyEventHub/parar validado. Abrir conversa via **telefone** (wa.me) validado; via busca idem.
- **Fase 06 inc. 1 (JVM 195/195 no corpus; instalado):** variantes de ASR "envi/envie"→enviar e "pcure"→procura; ordinais do fim (penúltimo −2, antepenúltimo −3) em NLU e `AudioOps`; intenção **OPEN_CHAT** ("abre a conversa da X", "procura o contato X", "vai para a conversa de você", "procura por você"), bloqueada dentro de respostas; **aviso falado de saúde** ao abrir a sessão (acessibilidade/notificações desligadas, KL-23), 1× por sessão, só com dados reais.
- **Não verificado em aparelho:** OPEN_CHAT por voz; aviso de saúde (precisa desligar a acessibilidade para ver).

## 2026-12-11 · Fase 06 · causa dos erros de transcrição ao vivo (ablação com as 30 gravações do usuário, nemo-pt)
- Hipótese (do log real: "Pcure", "eia", "Duz", "esley" = sílaba inicial perdida): o recorte do VAD, não o modelo.
- **WER: gravação inteira 22,9% | recorte do VAD como no app 38,6% | VAD + margem 400/250 ms 27,1% | endpointing (VAD só detecta início/fim; decodifica áudio bruto contínuo, fim após 0,8 s de silêncio) 23,5%.** 29/30 segmentos do VAD começavam depois do início real; pausas de 0,6 s partiam frases ("fala ma", "Toqua o último áudi").
- **Aplicado:** `Endpointer` (lógica pura, `EndpointerTest`) + `SherpaSpeechRecognizer` decodificando o bruto [início−400 ms, fim+250 ms]; fim = 0,8 s (comando) / 1,2 s (ditado). Custo: +0,2 s de latência após o fim da fala.
- **Não verificado ao vivo** (precisa da voz do usuário). Bench: `--es bench vad`.
- Variantes "forçadas" no NLU (envi→envia, pcure→procura, trocar→toca, respon*→responde) ficam PROVISÓRIAS: reavaliar com o teste ao vivo após a correção e remover se não forem mais necessárias (pedido do usuário: corrigir a causa antes de forçar).

## 2026-12-11 · Fase 06 inc. 2 · anúncio proativo (SM-M556B, WhatsApp 2.26.47.82)
- Causa do anúncio mudo: `demo_mode=true` no DataStore e `proactive_announce` (padrão desligado) sem controle na UI → botão "Anunciar mensagens ao chegar" na tela de status.
- **Validado pelo usuário:** com o anúncio ligado, fala "Mensagem de X." ao chegar. Toque de notificação antes da fala: log `toque de notificação=sim esperou=2547/2702/2546ms`; o usuário confirmou que o toque não é mais cortado.
- Medido: fala sai ~7 s após a notificação (≈2,6 s de toque + 3,5–3,9 s recarregando o Piper) → pré-carga na PHASE_07 item 5.

## 2026-12-11 · Fase 07 · auditoria (item 1) — matriz das Fases 02–06
Legenda de evidência: **V** = visual/estrutura (uiautomator, tela); **X** = execução observada (log `AZ.*`, E2 em autoteste/adb); **U** = comprovado pelo usuário em uso real; **J** = só JVM. Situação: Cumprido / Parcial / Não cumprido / Não verificado. Fonte: entradas acima + PROJECT_STATE. Nada foi re-testado para esta matriz.

| Fase · critério | Evidência | Situação |
|---|---|---|
| 02 · modelos ASR/TTS escolhidos com dados | X: benchmark 30 frases (WER nemo 22,9%), TD-04 | Cumprido |
| 02 · p95 ≤ 2,5 s fim da fala→texto | X: decode 68–112 ms + 0,8 s endpoint (sem p95 formal) | Parcial |
| 02 · WER de comandos ≤ 15% | X: 22,4% (cmd) — desvio registrado, melhoria na PHASE_08 | Não cumprido |
| 02 · corpus dourado ≥ 90%, universais 100% | J: 205/205, universais 57/57 | Cumprido (viés: corpus escrito por mim) |
| 02 · diálogo demonstrativo por voz | U: sessão ao vivo transcrita (resumo, ler, responder) | Cumprido |
| 02 · diálogo em modo avião | APK sem `INTERNET` (estrutural); teste não executado | Não verificado |
| 02 · ativação por assistente padrão / tecla lateral | nunca executada (KL-19) | Não verificado → PHASE_07 itens 2–3 |
| 03 · "tem mensagem nova?" / "lê as da X" com mensagens reais | X: 3 mensagens reais parseadas e cifradas; leitura por voz das reais não observada | Parcial |
| 03 · áudio/foto/grupo anunciados como tipo | V/X: formas em `AZ.Shape` só de texto; áudio/foto/grupo não chegaram | Não verificado |
| 03 · ligação anunciada ≤ 2 s | X: log "chamada tocando/encerrada"; tempo e fala não medidos | Parcial |
| 03 · anúncio de mensagem ao chegar | U: Fase 06 inc. 2 | Cumprido |
| 03 · reboot e ≥ 1 h em segundo plano | — | Não verificado |
| 04 · tocar o áudio certo ≥ 9/10 | X: autoteste tocar/parar SUCCESS/E2 (1×, conversa própria); usuário: nomes errados pelo ASR | Parcial |
| 04 · parar ≤ 1,5 s / volume ↓ para | U: volume ↓ parou 2× (`AZ.Keys … E2`) | Cumprido (tempo não medido) |
| 04 · falha de seletor → mensagem clara | X: "diga de quem é o áudio" | Cumprido |
| 04 · fim da reprodução → retomar escuta | U: **não retoma** (relato do usuário) | Não cumprido → PHASE_07 item 4 |
| 04 · abrir conversa (busca/telefone) | U: validado | Cumprido |
| 05 · texto RemoteInput ≥ 19/20 | J: `GatewayReplyTest`; sem notificação viva com ação no aparelho | Não verificado |
| 05 · texto por digitação ≥ 9/10 | X: SUCCESS/E2 1× (conversa própria) | Parcial |
| 05 · áudio gravar→enviar ≥ 9/10; cancelar nunca envia | X: E2 1× (conversa própria); cancelar observado no spike | Parcial |
| 05 · nenhum "Enviada" falso | J: E1 ≠ enviado; X: E2 nos envios reais | Cumprido (JVM + 1 execução) |
| 05 · gravação sem fala do assistente | — | Não verificado |
| 05 · KL-07/08, TD-17 registrados | X: gesto e microfone concorrente medidos | Cumprido |
| 05 · envio a outro contato real | — | Não verificado |
| 06 · endpointing (WER 23,5% vs 38,6%) | X: ablação offline; ao vivo não medido | Parcial |
| 06 · OPEN_CHAT por voz | J; aparelho não | Não verificado |
| 06 · aviso de saúde (a11y desligada) | J; aparelho não | Não verificado |
| 07 · destinatário seguro (item 6) | J: 6 testes de diálogo + golden; aparelho não | Não verificado em aparelho |

Lacunas que esta fase cobre: ativação (itens 2–3), retomada da escuta (item 4), interrupção por notificações (item 5), destinatário errado (item 6), roteiro com mensagens reais e envio a outro contato (item 7). Fora desta fase: WER/nomes (PHASE_08); reboot/≥1 h e tipos de mídia ficam no roteiro do item 7 como verificação, sem código novo.

## 2026-12-11 · Fase 07 inc. 1 · destinatário seguro (somente JVM; aparelho desconectado)
- `./gradlew :app:testDebugUnitTest` → 96/96 (antes 89/89); golden 205/205 (antes 195/195), universais 0/57 falhas, ASR-robustez 24/25 (igual). `:app:assembleDebug` ok.
- Novos testes: `DialogManagerTest.safeRecipient_*` (6: nome parecido pede confirmação antes de tocar; "não" pede o nome de novo e mantém o pedido; resposta a nome parecido exige as 2 confirmações; pedido novo abandona a pergunta; nome desconhecido → "Não achei", nunca a conversa selecionada; primeiro nome único passa direto), `GoldenCorpusTest.spokenButUnknownNameIsKeptRaw`, +10 linhas no corpus (falas reais do ASR do log + "é ele/não é ele").
- **Não verificado:** no aparelho ("Natã" → "Você quis dizer Nonato Paraíba?"; nome inexistente; resposta "É ele").

## 2026-12-11 12:50–13:10 · Fase 07 inc. 1 · teste do usuário no aparelho (SM-M556B, WhatsApp 2.26.47.82)
- Logcat em `docs/testing/logs/logcat_teste_fase07_20261211_131014.txt` (local). O app não loga o texto falado; o transcrito só foi visto em parte (1 captura de tela antes de o cabo desconectar). Trechos marcados "inferido" vêm do estado do diálogo + tamanho da fala do assistente no log.
- `adb install -r` manteve acessibilidade e listener ligados ✔. Anúncio: toque esperado 2,5–2,7 s ✔; Piper recarregado em 3,6 s.
- Pergunta de contato incerto: estado `AwaitingContactConfirm` observado 4×; "sim" executou o pedido 1× (13:04:17) ✔. **5 respostas à pergunta viraram UNKNOWN** (13:02:41–13:03:26; conteúdo desconhecido, falas de 2,9–5,6 s — provavelmente o nome correto ou "não, o …").
- "Não achei X" (inferido, 13:04:50: contato bruto conf 0,60 + resposta de 34 caracteres = "Não achei Natan nos seus contatos.").
- Ambiguidade Nelson Pinheiro × Nyelson (visto na tela): o ASR escreveu o mesmo nome como "Nielson", "Mielson", "Neelson", "Ne Elson"; "Mielson" não casou e a pergunta foi repetida (seguro). → PHASE_08.
- **Leitura:** "abra a conversa de Nelson e me mostra as últimas mensagens" → "Nenhuma mensagem de Nyelson.": `READ_FROM_CONTACT` lê só o que chegou por notificação, não o histórico da conversa. Lacuna de produto (não está em fase nenhuma).
- **Enviar áudio não gravou (relato do usuário):** "Gravar um áudio para Nyelson?" foi repetida em laço — a resposta virou `SEND_AUDIO` (pedido novo) em vez de confirmação; nenhuma gravação começou. Reproduzido em JVM: "grava", "pode gravar", "começa" → UNKNOWN; "quero"/"sim, quero" → CHECK_NEW; "sim, manda o áudio" → SEND_AUDIO sem contato. **Corrigido** (JVM): essas respostas confirmam; `SEND_AUDIO` sem contato ou para o mesmo contato confirma a gravação pendente.
- Pedido do usuário: sinal de início da gravação = bipe + vibração juntos (antes só vibração). Implementado (`Haptics.startSignal`, USAGE_ASSISTANT); frase "Fale após o bipe.". **Risco:** o bipe toca com a gravação já travada → pode ficar audível no início do áudio enviado.
- Retomada após áudio: "Fim do áudio." 13:02:23 e nova fala reconhecida 13:02:27 — não se sabe se o usuário tocou em "Falar".
- JVM após as correções: 97/97, golden 205/205, universais 0/57 falhas, ASR-robustez 24/25. **Não instalado** (aparelho desconectado).
- Respostas do usuário: as falas não entendidas eram "Não, Natan" → corrigido no inc. 1c (JVM 98/98: "não, Natanael" refaz o pedido; "não, é o Natã" não volta ao contato recusado). **A escuta voltou sozinha após o fim do áudio** (13:02:23 → 13:02:27) — confirmado pelo usuário. Inc. 1b instalado 13:25, inc. 1c 13:27 (`install -r`; acessibilidade e listener seguiram ligados).

## 2026-12-11 13:33–13:40 · Fase 07 inc. 1c · teste do usuário (SM-M556B, WhatsApp 2.26.47.82; mensagens e contatos reais)
- Logcat `docs/testing/logs/logcat_teste_inc1c_20261211_133927.txt`; transcrito lido da tela "Conversar" (o histórico guarda só as 60 últimas linhas). Banco do app consultado só para os nomes envolvidos (cópia apagada).
- ✔ Resumo real ("oito mensagens: três de Natan CTF, uma de Mercado Pago, uma de Você e três de Camila CTF Novo"); "Eu quero ouvir a primeira", "Próximo", "E o próximo" leram os grupos certos; áudio anunciado com duração ("um áudio de 26 segundos"); **"Reproduz o áudio" tocou o áudio de Camila CTF Novo** (conversa aberta por busca), "Fim do áudio." e a escuta voltou sozinha.
- ✔ Correção "não, X" funcionou como projetado ("Não, Natã" → "Não achei Natã nos seus contatos."; "Não, nota" → "Não achei nota…"); "Não" → "Diga o nome de novo" ✔. Nenhuma ação para contato errado.
- ✗ **Nomes (transcrição + casamento):** "Natan" transcrito como "Nataã/Natã/Nathã/nota" → pergunta por Nonato Paraíba; "Camila CTF Novo" transcrito como "Camilla Set Novo/Camilo Seteff Novo/Camila Cet Novo" → pergunta por Camila CTF Brito ou "Não achei". Causas e dados → PHASE_08 §Contexto. Por isso **enviar áudio não foi testado** (nunca chegou à pergunta "Gravar…?").
- ✗ Bug: "Abra as conversas de Camila" → busca falhou (`whatsapp_ui`: o WhatsApp não mostrou lista nem conversa a tempo) e o assistente disse "Não consegui tocar o áudio." → **corrigido** (inc. 1d): falha ao abrir conversa diz "Não consegui abrir a conversa." Causa do `whatsapp_ui` não investigada.
- Sem intenção (falas reais): "Marque todas essas mensagens como vista", "Olha esse contato que está na tela" / "Tenho o contato aberto na tela, lê as mensagens para mim" (→ item 8), "Quais os contatos com o nome …?" (→ PHASE_08).
- Inc. 1d: JVM 99/99, golden 205/205; instalado 13:43.

## 2026-12-11 ~13:50–14:20 · Fase 07 inc. 2–4 · só JVM/build (aparelho desconectado; nada instalado)
- Inc. 2 (remetentes no léxico + preferência pelo nome anunciado): JVM 105. Inc. 3 (fila de notificações, resumo, pré-carga da voz; escuta contínua): JVM 109/109.
- Inc. 4 (itens 2, 3 e parte do 8): JVM **113/113**, golden **210/210** (+5 frases: "abrir as últimas mensagens de X", "mensagens de hj de X", "de hoje do X", "toca o segundo", "toca a última"), universais 0/57 falhas, ASR-robustez 24/25. `assembleDebug` ok.
- Não verificado: tela de configuração (UI), abertura da tela de assistente padrão e texto da tecla lateral no aparelho; leitor do histórico (não implementado: falta a inspeção estrutural).

## 2026-12-11 ~14:20–14:45 · Fase 08 inc. 1 · só JVM (nomes)
- `NameMatchingTest` com as transcrições reais do teste 13:33 (nomes reais): "Natã" → Natan CTF 0,90 (antes Nonato Paraíba 0,75); "Nataã/Nathã" → Natan CTF 0,75; "Camilla Set Novo" 0,74 / "Camilo Seteff Novo" 0,85 / "Camila Cet Novo" 0,74 → Camila CTF Novo; "Camila Set Brito" 0,76 → Camila CTF Brito; "Berlã" → Bernan 0,71; não exatos sempre < 0,9 (confirmação). "nota" segue → Nonato Paraíba 0,75 (confirma). "Ce T F" (letras separadas) não resolvido.
- JVM **120/120**, golden **213/213** (+3: "quais os contatos com o nome X", "tem algum contato chamado X", "toca o áudio do Pedrã"), universais 0/57 falhas, ASR-robustez 24/25. `assembleDebug` ok. Não instalado.

## 2026-12-11 ~14:30–14:55 · Fase 08 item 2 (parte PC) · benchmark de ASR no corpus gravado
- Corpus: 25 comandos + 5 ditados, 1 voz, **sem nomes de contatos reais** (`models/device_backup/models_bench.tar`). Script `tools/bench_pc.py` (sherpa-onnx 2.0.4 no PC, venv em `models/bench_pc/`, ignorado pelo git); preservação pelo NLU real (harness Kotlin, contatos do corpus dourado). Tempo = PC (4 threads), só comparativo.
- `nemo-pt` (atual, CTC int8, 131 MB): WER cmd 24,3% · dit 20,3% · intenção 24/25 · intenção+contato 23/25 · decodificação total cmd 2,5 s.
- Parakeet TDT 0.6B v3 pt-BR int8 (comunidade, CC-BY-4.0, 670 MB): WER cmd 19,6% · dit **8,5%** · intenção **25/25** · +contato **24/25** · 9,7 s (~4×).
- Kroko PT streaming Zipformer2 (comunidade, CC BY-SA, 156 MB; com 2 s de silêncio no fim — com 0,66 s cortava o fim das frases): WER cmd 22,4% · dit 8,5% · intenção 23/25 · +contato 22/25 · 14,7 s (~6×).
- Comum aos 3: "Mainha" → "manhã" (alias; candidato a hotwords, só nos transducers). Parte dos "erros" do Parakeet/Kroko parece ser fala real fora do roteiro ("aí", "tô").
- Não medido: RAM/latência no aparelho (KL-21), acerto de nomes (precisa do corpus do item 1), hotwords (precisa do vocabulário BPE e de nomes no corpus). Sem decisão de modelo ainda (TD só com números do aparelho).

## 2026-12-11 ~14:38–14:50 · Fase 07 inc. 5 (item 8) · aparelho conectado (SM-M556B, WhatsApp 2.26.47.82)
- Logcat salvo antes de instalar: `docs/testing/logs/logcat_antes_fase08_20261211_143842.txt`. Instalado (`install -r`) 3× (APK com inc. 2–4 da 07 e inc. 1–2 da 08; depois `chatdump --el wait`; depois `ChatReader`); acessibilidade e leitor de notificações seguiram ligados. Assistente padrão do sistema: Google (a escolher pelo usuário — item 2).
- Inspeção estrutural (`chatdump`, conversa própria "Você", sem conteúdo): ver PHASE_07 Progresso inc. 5 e `WhatsAppSelectors`. Abertura pela busca ✔ (`openchat → SUCCESS E2 search`).
- Leitor silencioso (`readchat`, só contagens): últimas → 7 itens {TEXT 2, DOC 2, VOICE 3}, meus 7, durações [2, 10, 4]; de hoje → 4 itens {VOICE 3, TEXT 1} ✔ (começa no separador "Hoje"). JVM 124/124.
- Não verificado: mensagens recebidas (conversa com outra pessoa), conversa que exige rolagem, fluxo por voz completo.

## 2026-12-11 14:51–15:08 · teste final do usuário (Fases 07 + 08) · aparelho (SM-M556B, WhatsApp 2.26.47.82)
- Logs em `docs/testing/logs/` (índice `LEIA-ME_teste_final_20261211_150900.txt`): logcat completo desde 14:48, só o app (`AZ.*`), linha do tempo legível (intenção, estado, tamanho das falas; texto reconhecido não é logado) e as 16 últimas linhas da tela "Conversar".
- ✔ Histórico de conversas com outras pessoas (item 8): abertura `already_open`/`search`/`phone`; "de hoje" = 8 itens {TEXT 7, VOICE 1}; "últimas" = 11 linhas; 1 rolagem (23 linhas) quando não achou separador de hoje → "Nenhuma mensagem de hoje…" (resultado não conferido: conteúdo não registrado).
- ✔ Tocar áudio por voz + volume ↓ parou (`SUCCESS E2`, 14:59:40).
- ✔ Tecla lateral abriu a sessão do app (15:03:35, sistema: "Side button … br.com.assistentezap") → assistente padrão configurado. ✗ Nessa sessão o microfone não chegou a abrir: a tela do app saiu da frente 3,6 s depois (antes de ouvir) e o usuário abriu o app pelo ícone. Causa não determinada.
- ✗ **Bug 1 (relatado):** "de hoje" leu 5 de 8 itens (o 5º era o áudio) e perguntou "Quer ouvir as outras?"; 2 respostas não entendidas (texto desconhecido); depois uma resposta tratada como `READ_MESSAGES` foi ao cache → "Nada novo." → corrigido (PHASE_07 inc. 6).
- ✗ **Bug 2 (relatado):** "Gravar…?" → "Ok" → a conversa abriu pelo link wa.me (ContactPicker → Conversation, nova tarefa) e o gesto foi injetado 40 ms depois em (2066, 2182), fora da tela de 1080 px (sistema: "No new touched window"): a conversa ainda deslizava para a tela → nada gravou, sem bipe → "Não consegui começar a gravar." → corrigido (PHASE_07 inc. 6). Motivo da falha não ia para o log → agora vai (`AZ.Gateway: gravação →`).
- ✗ Nomes (PHASE_08): "Lucídio" transcrito como "sídio", "Lu sídio", "Lucidia" (este → "Você quis dizer Lucidio?" ✔). Não entendidas: "É lucídio" (correção sem "não"), "Qual foi o erro que deu" (pergunta sobre a falha).
- Correções: JVM **127/127**, golden 213/213, universais 0/57 falhas, ASR-robustez 24/25; `assembleDebug` ok. **Não instalado** (aparelho aguardando o usuário).

## 2026-12-11 15:37–16:01 · teste do usuário (APK inc. 6) + testes no aparelho feitos pelo assistente (contato "Você")
- Logs e diagnóstico completos: `docs/testing/logs/LEIA-ME_teste_inc6_inc7_20261211.txt` (+ logcat, só app, linha do tempo e transcrição real).
- ✗ Usuário: "ainda não enviou áudio e não envia mensagens". Texto: "Envie uma mensagem para X", "Eu quero enviar uma mensagem de texto para X", "Envio mensagem para X dizendo bom dia" liam o histórico (NLU) → corrigido. Áudio: a pergunta "Gravar um áudio para X? Fale após o bipe…" ficou 2× sem resposta (nenhum "sim" captado em 8 s) → pergunta curta "…Diga sim." e instruções depois do "sim" (hipótese de causa: usuário esperando o bipe; não verificada).
- ✔ No aparelho (falas injetadas por broadcast `DEBUG cmd=say`, contato "Você"): texto `REPLY_TEXT 0,90` → "sim" → `reply por digitação → SUCCESS E2 bubble`; áudio → `gravação → SUCCESS E2 locked` (o gesto agora cai dentro da tela) → "enviar" por voz → `FINISH_AUDIO` → `finalizar gravação → SUCCESS E2 sent`; também com volume ↓ físico. Leitura silenciosa: hoje VOICE 7 + TEXT 3 (antes 3 + 1).
- ✗ Meu erro de teste (não do app): `am force-stop` zerou `enabled_accessibility_services` → o envio respondeu "Ainda não sei fazer isso". Restaurado com `settings put secure`. Agora, com acessibilidade desligada, o envio diz "Preciso que o serviço de acessibilidade… esteja ligado".
- JVM **130/130**, golden **220/220** (+7: "envie/escreva/mande uma mensagem para X", "envio mensagem … dizendo", "para mim/você"), ASR-robustez 24/25. Instalado 15:58 (inc. 7).
- Não verificado: abertura por `wa.me` (conversa deslizando) com contato real — só a conversa "Você" foi testada, que abre por busca/já aberta; o caso do bug 2 do teste anterior segue sem reprodução; resposta de áudio por voz do usuário ("sim") ao vivo.

## 2026-12-16/17 · experimento de comparação de ASR (`prompt.md`) · PC (i7-10700K) + aparelho SM-M556B (Snapdragon 7 Gen 1, 7 GB, Android 15)
- Corpus: 30 gravações reais (1 voz, já usadas antes) + 288 sintéticas (36 frases com nomes × 4 vozes Piper × normal/lenta/baixa/hesitação); agenda de teste fictícia. Sem `real_final` (gravações novas reservadas = 0). Detalhes: `docs/asr/`.
- Aparelho (processo isolado `:asrexp`, mesmo WAV para todos), WER real/sint, nomes, contato, p50/p95, carga, ΔPSS: nemo-pt 22,9/25,4%, 48%, 68%, 107/145 ms, 2,1 s, +197 MB · Parakeet v3 23,5/20,3%, 67%, 80%, 264/356 ms, 5,1 s, +1021 MB · **Parakeet pt-BR 15,7/18,5%, 72%, 82%, 346/467 ms, 5,2 s, +1015 MB** · Kroko 17,5/22,3%, 68%, 80%, 396/672 ms, 9,4 s, +246 MB.
- ✔ Estabilidade: 318/318 transcrições idênticas entre 2 processos; 5 ciclos carga/liberação sem crescimento de PSS; com Piper gerando fala em paralelo, 10/10 iguais (latência +20–30%).
- ✗ Homófonos (KL-27): Parakeet/Kroko agiriam sem perguntar em 15–16/16; TTS Piper gera áudio idêntico para Natan/Nathan Silva. ✗ Parakeet v3 oficial: "Pode enviar." → "Понивья." na voz real.
- PC: Whisper (Sherpa e whisper.cpp base/small) pior em todas as métricas (melhor: whisper.cpp small WER 33%, p50 2,5 s no PC) → não testado no aparelho. Hotwords (só PC): pt-BR nomes 72% → 82%, mas execução para pessoa errada 1 → 6.
- Instalado (`install -r`, mesma chave; acessibilidade seguiu ligada) com `AsrExpActivity`, `--es asrmodel` e frases `nom_*` no gravador. Configuração de ASR do app **não alterada** (nemo-pt). Logcat antes: `docs/testing/logs/logcat_antes_asrexp_20261217_001027.txt`. JVM 130/130, golden 220/220, ASR-robustez 24/25.
- Não verificado: vozes idosas/femininas reais, teste ao vivo com microfone usando Parakeet/Kroko, hotwords no aparelho, aparelho de pior caso (KL-21).

## 2026-12-17 · ASR `real_final` (36 gravações novas do usuário, frases `nom_*`) · aparelho SM-M556B, processo isolado
- Gravação: 1 voz (usuário), 2,0–3,6 s, RMS médio −39 dBFS. Rodado **uma vez** nos 4 modelos, sem nenhum ajuste; NLU real com a agenda de teste. Detalhes por item: `docs/TESTES OUTROS MODELOS/ASR_BENCHMARK_RESULTS.csv` (origem `aparelho-real_final`).
- WER / nomes / contato (32 sem homófonos) / intenção / comando completo / p50–p95: **nemo-pt (padrão) 22,4% / 17 de 37 / 21 de 31 / 31 de 32 / 22 de 32 / 106–128 ms** · Parakeet pt-BR 13,5% / 26 / 26 / 31 / 27 / 325–379 ms · Kroko 21,5% / 24 / 24 / 28 / 22 / 360–481 ms · Parakeet v3 15,6% / 26 / 24 / 30 / 24 / 246–314 ms.
- Homófonos h02–h04 (esperado: perguntar): os 3 transducers agiram direto para Natan Silva em 3 de 3, inclusive em "Nathan Silva" e "Nathan do trabalho"; o nemo-pt perguntou em 3 de 3 (por escrever o nome errado). Confirma o KL-27 com voz real.
- n29: os 4 modelos ouviram "Ana" (sem "Paula") → mensagem para Ana; provável fala/gravação, não ASR. É envio de texto (tem confirmação final).
- Latência: a 1ª execução saiu 2–3× mais lenta no nemo-pt e no Parakeet pt-BR (bateria a ~45 °C); repetida: transcrições idênticas, latência normal (valores acima). Transcrições estáveis entre 2 passadas em todos (36/36).


## 2026-12-17 · memória fonética individual (TD-22; `docs/contact_resolution/PHONETIC_MEMORY.md`) · só PC, JVM; **sem aparelho**
- Executado: `:app:testDebugUnitTest` (JDK 21, `--offline`) **175 testes, 0 falhas, 1 ignorado** (antes: 131/0/1). Novos: `PhoneticMemoryTest` 24, `PhoneticVariantMatchingTest` 12, `DialogManagerTest` +8 (53 → 61). Golden 220/220, `NameMatchingTest` e os 53 testes antigos do diálogo **sem nenhuma expectativa alterada**. `:app:assembleDebug` OK (APK gerado, **não instalado**).
- Mutação: apliquei 10 mutações nas regras de segurança (trava+teto de nota, `OBSERVED` visível, proposta própria contando como prova, pedaço de nome aprendido, nome cadastrado aprendido, uso desempatando exatos, refazer outra intenção, renomeado ainda valendo, correção sem independência, correção sem critério de empate); cada uma quebrou ao menos um teste. A de "correção sem independência" sobreviveu na 1ª rodada (lacuna real) e ganhou `phonetic_aCorrectionNeedsAnIndependentIdentification_notAWeakOrTiedOne`.
- Compilado, **não executado**: `androidTest/MigrationTest` (migração Room v1 → v2 com dados existentes; exige aparelho/emulador; `connectedAndroidTest` desinstala o app e apaga modelos e dados, por isso não foi usado no aparelho do usuário). **Aparelho (atualização do mesmo dia):** o SM-M556B foi conectado depois; o logcat foi salvo antes e o banco real foi lido só para conferir o estado (user_version 1, `integrity_check` ok) com backup local; `adb install -r` falhou com `INSTALL_FAILED_UPDATE_INCOMPATIBLE` (o app instalado foi assinado com outra chave de debug), então **nada foi instalado nem alterado** e o serviço de acessibilidade seguiu ligado. A migração em banco real e qualquer teste em aparelho continuam **não executados**. Para compilá-lo foi preciso baixar as dependências de teste instrumentado (não estavam no cache offline).
- **Não verificado:** migração em aparelho; fala real (as formas "Nee else"/"Neelsen" dos testes são ilustrativas; nada foi semeado no app nem no banco); latência de `resolve` com a agenda real (agora lê as variantes a cada chamada; o custo extra é O(variantes) e só O(contatos) quando há variante validada); qualquer ganho de acerto de nome (precisa de uso real e do experimento E0/E5).
