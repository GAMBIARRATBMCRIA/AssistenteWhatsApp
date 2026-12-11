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
