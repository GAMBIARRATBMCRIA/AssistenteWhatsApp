# PHASE_11 — Ativação por voz (palavra de ativação, complemento)
Autocontida. Pré-requisito: PHASE_09 (configuração de captura decidida, escuta enquanto o app fala). **Complemento**: tecla lateral, assistente padrão, ladrilho e teclas de volume continuam como estão (TD-08). Origem: pedido do usuário (2026-12-11) + `FLUXO_ASSISTENTE_COMUNICACAO_ACESSIVEL (1).md` §3 e §7.1. Substitui o KWS do item 11 da PHASE_06. Decisões: TD-08, TD-15, TD-16, TD-18.

## Objetivo
Opcional, ligado pelo usuário: dizer uma palavra de ativação abre a sessão de voz sem tocar no aparelho, com o menor consumo possível e sem manter o reconhecedor completo carregado.

## Contexto (avaliação de 2026-12-11: documentação oficial e código do Android)
- **A detecção de baixo consumo do sistema (DSP) não está disponível para este app.** `AlwaysOnHotwordDetector` e `HotwordDetectionService` exigem permissões que só apps de sistema ou pré-instalados recebem:
  - `MANAGE_HOTWORD_DETECTION` (internal|preinstalled);
  - `MANAGE_VOICE_KEYPHRASES` e `KEYPHRASE_ENROLLMENT_APPLICATION` (signature|privileged);
  - `CAPTURE_AUDIO_HOTWORD`.

  O modelo acústico fica no DSP do fabricante. Ser o assistente padrão não basta (KL-25). Fontes: AOSP [permissões de modelos de voz](https://android.googlesource.com/platform/frameworks/base/+/00d8f1f%5E%21/), [CTS do app de cadastro](https://android.googlesource.com/platform/cts/+/60ced8efc64%5E%21), [CTS do HotwordDetectionService](https://android.googlesource.com/platform/cts/+/2758cc212a2%5E%21).
- **Palavra de ativação de outro assistente.** "Ok Google" deixa de valer quando este app é o assistente padrão (TD-08). "Oi Bixby, abrir Assistente Zap" talvez funcione no Samsung, pois independe do assistente padrão. Porém é online e do fabricante: a frase de ativação vai para a Samsung, o conteúdo das mensagens não. A verificar no aparelho e a decidir pelo usuário.
- **O único caminho 100% offline é o próprio app ouvir.** Para gastar pouco, usar uma cascata: VAD (Silero, já no app) → detector pequeno de palavra-chave → sessão completa, com o ASR carregado só depois (TD-18). O microfone fica aberto enquanto a escuta estiver ligada, com indicador de microfone do Android e notificação persistente.
- **Execução em segundo plano** ([restrições de FGS](https://developer.android.com/develop/background-work/services/fgs/restrictions-bg-start)):
  - O serviço precisa ser FGS do tipo `microphone`. O Android deixa iniciá-lo sem tela visível quando "o serviço é iniciado por um app que fornece o `VoiceInteractionService`", e o app já é o assistente padrão.
  - Não há exceção para serviço de acessibilidade.
  - Android 14+ restringe iniciar FGS de microfone a partir de `BOOT_COMPLETED`: verificar como retomar após reiniciar.
  - Android 17: reprodução e foco de áudio em segundo plano exigem atividade visível ou FGS (KL-26).
- **Detectores candidatos:**
  - **Sherpa-ONNX KWS** (já é dependência). Os modelos publicados são em inglês, chinês e zh-en, zipformer de ~3M parâmetros; não achei um em português ([modelos](https://k2-fsa.github.io/sherpa/onnx/pretrained_models), [zh-en](https://huggingface.co/openEuler/sherpa-kws)). Testar uma frase de pronúncia parecida nas duas línguas (ex.: "Ei Zap").
  - **Modelo próprio** treinado no PC com vozes sintéticas pt-BR do Piper (openWakeWord/microWakeWord). O openWakeWord é oficialmente só em inglês ([Home Assistant](https://home-assistant.io/voice_control/about_wake_word)), e a comunidade relata treino em outras línguas com Piper. Exigiria runtime ONNX próprio → TD.
  - **Reserva:** VAD + `nemo-pt` em trechos curtos. Mais pesado: modelo residente (+268 MB).
- PRODUCT §6 listava wake-word como fora de escopo da v1. Decisão do usuário (2026-12-11): complemento opcional.

## Escopo
1. **Experimento** no aparelho de teste (e no final, se possível). Para cada detector candidato, medir:
   - acerto com a voz do usuário (≥ 50 ativações em distâncias e ambientes variados);
   - falsas ativações por hora (TV, conversa, rua; ≥ 8 h);
   - CPU, RAM e bateria (mAh/h e % em 8 h com tela desligada).

   A frase de ativação é escolhida com o usuário. TD novo.
2. **Escuta de ativação opcional, desligada por padrão.** Ligar e desligar por voz ("ativar escuta", "desligar escuta") e na tela de status. Pausa sozinha durante sessão, áudio do WhatsApp, gravação, ligação e economia de bateria/bateria baixa; retoma depois.
3. **Ao detectar:** bipe/vibração e abre a mesma sessão da tecla lateral. Com a tela bloqueada, segue KL-03: lê e responde por RemoteInput; a automação pede desbloqueio.
4. **Calibração por usuário, sem treinar rede (TD-16).** O usuário diz a frase 3–5 vezes, e isso ajusta só o limiar de detecção.
5. **Saúde.** Se o serviço cair (fabricante, bateria), avisar na próxima sessão. Nunca prometer funcionamento ininterrupto (KL-09).
6. **(Opcional, decisão do usuário) Atalho para o assistente do fabricante:** atividade "Conversar" que abre direto a sessão, para "Oi Bixby, abrir …".

## Arquivos/módulos
`service/*` (FGS `microphone`, início pelo contexto do assistente padrão), `voice/asr` (detector, cascata), `ui/` (ligar/desligar, estado), `dialog/` (comandos de voz para ligar/desligar), `AndroidManifest.xml`, docs (TD novo, KL-25/26, PRODUCT §6).

## Critérios de implementação
- Opcional e desligada por padrão; os meios atuais de ativação continuam os principais.
- Áudio processado só em memória, nada gravado em disco; sem rede (TD-15).
- Modelo ou dependência nova só com TD. Medir bateria antes de recomendar o uso.

## Testes
- JVM: cascata (detecção → sessão), pausas por estado, comandos de ligar/desligar.
- Aparelho: experimento do item 1; tela bloqueada; após reiniciar; com áudio do WhatsApp, gravação e ligação (não pode ativar).

## Critérios de aceitação
- [ ] Experimento com números e TD novo.
- [ ] Ativação ≥ 90% com a voz do usuário a ~1 m em ambiente silencioso.
- [ ] ≤ 1 falsa ativação a cada 8 h com TV/conversa (meta a confirmar no experimento).
- [ ] Consumo de bateria medido e aceito pelo usuário.
- [ ] Nunca ativa durante áudio, gravação ou ligação.

## Resultado esperado
Quem quiser liga a escuta e ativa o assistente só com a voz, sabendo o custo de bateria. Quem não quiser segue com a tecla lateral, sem custo.

## Limitações conhecidas
KL-03, KL-09, KL-25, KL-26.

## Progresso
(não iniciada)
