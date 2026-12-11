# PHASE_09 — Interromper a fala do assistente ("parar")
Autocontida. Pré-requisito: PHASE_07 item 4 (escuta contínua). Origem: decisão do usuário (2026-12-11) na comparação com `FLUXO_ASSISTENTE_COMUNICACAO_ACESSIVEL (1).md` §3.2 ("parar" reconhecido em qualquer estado); resolve KL-24. Decisões: TD-05, TD-07, TD-21. Contratos: ARCHITECTURE §6–7.

## Objetivo
O usuário diz "parar" (ou "chega", "pare") enquanto o assistente fala — leitura longa, lista, ajuda, resumo da fila — e a fala para em até ~1 s. A sessão continua ouvindo o próximo pedido.

## Contexto (fatos do código, 2026-12-11)
- A fala é sequencial: `DialogManager.say` → `SpeechQueue.speakAndWait` bloqueia, e o microfone só abre no próximo `recognizer.listen` (DialogManager.kt:121). Enquanto o app fala, nada é ouvido. Por isso a leitura de "mensagens de hoje" não pode ser interrompida (KL-24, teste do usuário 14:51–15:08).
- ARCHITECTURE §7 já define "PARAR interrompe fala/áudio". `IntentType.STOP` faz isso (`speech.stop()`), mas **também encerra a sessão** (DialogManager.kt:214–217). Além disso, `UniversalCommands` junta "parar/chega" e "tchau/até logo/pode parar" na mesma lista.
- Captura: `AudioCapture` usa a fonte `VOICE_RECOGNITION`, sem cancelamento de eco, e a voz do app sai como `USAGE_ASSISTANT` (`SpeechQueue`). Com o microfone aberto durante a fala, o app ouve a própria voz. As falas do app têm "para" com frequência ("Mensagem para…", "Diga sim para…").
- Android: o cancelamento de eco (`AcousticEchoCanceler`) é exigido na fonte `VOICE_COMMUNICATION` desde o Android 10 ([AOSP, pré-processamento](https://source.android.com/devices/audio/implement-pre-processing)). Para áudio tocado como mídia ou assistente, a referência de eco depende do aparelho → medir.
- Volume ↓ hoje só para o áudio do WhatsApp (`KeyEventHub`). Usá-lo também para cortar a fala do app é a alternativa de KL-24, **sem decisão do usuário**.

## Escopo
1. **Experimento no aparelho, antes do caminho final.** Com uma leitura longa tocando, gravar o microfone em 3 configurações e medir: quanto da própria voz sobra (dB), se o ASR atual entende "parar" dito por cima da fala, e efeitos colaterais.
   - A: `VOICE_RECOGNITION`, como hoje.
   - B: `VOICE_COMMUNICATION` + `AcousticEchoCanceler` (se `isAvailable`), com a fala do app como hoje.
   - C: B + fala do app como `USAGE_VOICE_COMMUNICATION` no alto-falante. Conferir volume (passa a ser o de chamada), qualidade e roteamento.

   Resultado em VALIDATION e TD novo com a configuração escolhida.
2. **Escuta durante a fala (só dentro da sessão).** Um ouvinte paralelo procura apenas comandos de interrupção. Se o VAD detectar fala com energia acima do eco esperado, a fala do app abaixa ou pausa e o ASR decodifica o trecho. "Parar/chega/pare/silêncio/cancela" → `speech.stop()`. Qualquer outra coisa → a fala retoma a frase atual.
3. **Proteção contra a própria voz.** Descartar o que foi reconhecido quando as palavras estão na frase que o app fala naquele momento (o texto é conhecido) e exigir que a fala inteira seja o comando (como `UniversalCommands`). Meta: 0 auto-interrupções.
4. **Parar × encerrar.** "Parar/chega/pare" durante a fala = cortar a fala e continuar ouvindo, com só um sinal curto (bipe/vibração, como já usados). "Tchau/até logo/pode parar" = encerrar a sessão. Separar as listas em `UniversalCommands`: contrato novo (intenção ou entidade, a decidir) → ARCHITECTURE §6 + PROJECT_CONTEXT + corpus dourado. "Parar" com áudio do WhatsApp tocando segue como hoje.
5. **Alcance.** Só falas dentro da sessão (leituras, listas, ajuda, resumo da fila). O anúncio proativo fora da sessão fica de fora (microfone em segundo plano; ver PHASE_11).
6. **Volume ↓ também corta a fala do app.** Só com decisão do usuário (KL-24). Se aprovado, vira o caminho garantido quando o barulho impedir o reconhecimento.

## Arquivos/módulos
`voice/asr` (fonte e AEC configuráveis; ouvinte de interrupção), `voice/tts/SpeechQueue` (pausar/retomar, frase atual), `dialog/DialogManager` (`say` interrompível; parar × encerrar), `nlu/UniversalCommands` + corpus, `accessibility/KeyEventHub` (só se item 6), docs.

## Critérios de implementação
- Sem dependência nova (o AEC é da plataforma). Se só um AEC em software resolver, registrar TD antes de adicionar.
- O ouvinte de interrupção nunca roda durante a gravação nem com áudio do WhatsApp tocando (KL-06, KL-08).
- Interromper nunca confirma nem envia nada; uma confirmação pendente continua pendente.

## Testes
- JVM: proteção contra a própria voz (texto falado × reconhecido); parar × encerrar; corpus dourado.
- Aparelho: 10× "parar" no meio de uma leitura de ≥ 30 s (aparelho na mão e na mesa); 20 leituras longas sem falar nada (contar auto-interrupções); TV ligada ao fundo; tempo do fim do "parar" até o silêncio.

## Critérios de aceitação
- [ ] Experimento registrado (VALIDATION) e configuração decidida (TD novo).
- [ ] "Parar" no meio de uma leitura longa corta a fala em ≤ 1 s em ≥ 9/10 (meta a revisar após o experimento).
- [ ] 0 auto-interrupções em 20 leituras longas.
- [ ] Depois de "parar" a sessão continua ouvindo; "tchau" encerra.
- [ ] KL-24 atualizado.

## Resultado esperado
O usuário corta a fala do assistente por voz a qualquer momento, como numa conversa.

## Limitações conhecidas
KL-06, KL-24. Fim da gravação por voz (KL-08) continua fora: ideia futura (DEVELOPMENT_ROADMAP).

## Progresso
(não iniciada)
