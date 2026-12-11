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
