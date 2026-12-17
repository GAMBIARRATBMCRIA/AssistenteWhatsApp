# TECHNICAL_DECISIONS.md
Formato: Problema · Alternativas · Decisão · Justificativa · Consequências/Limitações. Status: `VIGENTE` | `PENDENTE-VALIDAÇÃO` | `SUBSTITUÍDA`. Nova decisão = novo ID; nunca reaproveitar.

## TD-01 Versões Android — VIGENTE (aprovado pelo usuário; aparelho final confirmado como Android > 9, logo compatível com minSdk 29)
Problema: definir minSdk. Alternativas: 24 (gestos a11y), 26, 29, 31. **Decisão: minSdk 29 (Android 10); targetSdk/compileSdk = última estável na Fase 01.** Justificativa: `RoleManager`/`ROLE_ASSISTANT` e regras de captura concorrente de áudio vêm no 10; `dispatchGesture` com `willContinue` (26) coberto; menos ramificações de comportamento de notificação/FGS; Sherpa-ONNX suportaria 21+, então não é o limitante. Consequência: exclui aparelhos Android 9 e anteriores (aceitável). Reavaliar se o público real tiver aparelhos antigos.

## TD-02 Organização modular — VIGENTE
Alternativas: multi-módulo Gradle por camada; módulo único com pacotes. **Decisão: módulo único `:app`, pacotes por domínio, `nlu` em Kotlin puro.** Justificativa: menor overhead de build e de contexto para IA; modularização prematura. Consequência: disciplina de dependência por revisão; gatilho para extrair módulos = build lento ou acoplamento indevido recorrente.

## TD-03 Injeção de dependência — VIGENTE
Alternativas: Hilt, Koin, manual. **Decisão: manual (`AppGraph`).** Justificativa: poucas dependências; Services Android acessam `application.graph`; evita kapt/KSP extra e erros opacos de geração. Consequência: fiação manual; migrar para Hilt só se o grafo crescer muito.

## TD-04 Reconhecimento de fala — VIGENTE (decidido por benchmark real, 2026-12-11)
**Experimento de comparação 2026-12-16/17 (sem mudança de decisão):** `docs/asr/ASR_MODEL_COMPARISON.md`. No aparelho, Parakeet TDT 0.6B v3 fine-tune pt-BR (comunidade, CC-BY-4.0) teve o melhor WER (15,7% voz real) e o melhor acerto de nomes/contatos (72%/82% × 48%/68% do nemo-pt), com latência p50 de 346 ms × 107 ms e +1 GB de PSS. Parakeet v3 oficial troca de idioma em falas curtas; Kroko PT é 2ª opção; Whisper descartado de novo. **`nemo-pt` continua o padrão** até a avaliação com gravações novas reservadas (`real_final`) e a correção de homófonos (KL-27). Modelos experimentais só em `files/models` do aparelho de teste, escolhidos por `--es asrmodel` (depuração); não fazem parte da distribuição.
**Decisão: NeMo `stt_pt_fastconformer_hybrid_large_pc` int8 (`nemo-pt`) para COMANDO e DITADO.** Corpus: 30 frases gravadas pelo usuário (25 comandos + 5 ditados), SM-M556B, 4 threads. WER global / comandos / ditado / decode p50 / RAM pico: **nemo-pt 22,9% / 22,4% / 18,0% / 0,11 s / +268 MB**; whisper-small 31,9% / 33,6% / 25,6% / 1,97 s (p95 3,2 s) / +796 MB; whisper-base 63,9%; whisper-tiny 69,3%. Nemo vence em precisão, latência (≈18×) e memória. Whisper descartado como padrão (permanece possível via Settings). Erros restantes concentram-se em frases curtas/nomes ("aMaria", "mensagemu"): tratados por tolerância do NLU (96% das intenções preservadas em saídas reais, `AsrRobustnessTest`) e, depois, por correção fonética/dicionário (Fase 06). Limites: amostra pequena (1 falante, 30 frases) — repetir com mais falantes na Fase 06; modelo sem hotwords. Histórico dos achados preliminares abaixo.
**Achados (2026-12-11, SM-M556B, 1 clipe de 4,6 s; amostra insuficiente para decidir):** existe modelo NeMo pt-BR com pontuação (`stt_pt_fastconformer_hybrid_large_pc`, int8, 98 MB) no catálogo do Sherpa. Decode: nemo 0,11 s (RTF 0,04), whisper-tiny 0,45 s, base 0,85 s, small 2,8 s (RTF ~0,6; RAM pico +770 MB). Qualidade no clipe: small ≈ perfeito; tiny razoável; base truncou; nemo errou palavras ("Nãoergunte", "se país"). Decisão depende do corpus do usuário (WER real). Integração: AAR oficial (ver ARCHITECTURE §11).
Alternativas: Sherpa-ONNX + Whisper (tiny/base/small, int8); Sherpa + transducer/NeMo pt-BR se existir; Vosk small-pt; `SpeechRecognizer` do Android (descartado: pode ir à nuvem, viola TD-15). **Decisão: Sherpa-ONNX atrás da interface `SpeechRecognizer`, modelo escolhido por benchmark.** Candidato inicial para ditado: Whisper (pontuação, pt-BR) com Silero VAD; para comandos: modelo de menor latência. Justificativa: requisito MASTER; interface permite trocar backend sem tocar `dialog`. Riscos: latência da janela de 30 s do Whisper, alucinação, ausência de hotwords. Integração: Fase 02 confirma forma de obter libs (release tar.bz2 com `.so` + sources Kotlin vs. AAR) e fixa a versão.

## TD-21 Segmentação da fala para o ASR — VIGENTE (2026-12-11)
Problema: ao vivo o ASR errava muito mais que no benchmark. Alternativas: segmentos do VAD (antes); segmentos + margem; endpointing com áudio bruto. **Decisão: endpointing** — Silero VAD só informa se há fala; o ASR recebe o áudio bruto contínuo de 400 ms antes do início até 250 ms após o último quadro de fala; fim após 0,8 s (comando) / 1,2 s (ditado) de silêncio. Justificativa: ablação com o corpus do usuário (WER 38,6% → 23,5%, ≈ arquivo inteiro 22,9%). Consequência: +0,2 s de latência; frases com pausas internas curtas não são mais partidas.

## TD-22 Memória fonética individual (adaptação lexical pós-ASR) — VIGENTE (decisão do usuário 2026-12-17; **não validada em aparelho**)
Problema: o ASR escreve o mesmo nome de formas diferentes para o mesmo usuário ("Nee else", "Neelsen" para Nyelson); ampliar a tolerância global ou usar hotwords aumenta a seleção errada (hotwords: 1 → 6 execuções erradas). Alternativas: hotwords/viés no ASR; fine-tuning acústico (TD-16, inviável); afrouxar o matcher; memória por usuário depois do ASR. **Decisão: memória por usuário depois do ASR** (`PhoneticMemory`): associa forma ouvida → contato só com evidência do diálogo (correção explícita valida; confirmação/refazer exigem 2 ocasiões independentes; aceitar proposta da própria variante não conta; recusa suspende e zera), e a usa **só para recuperar candidatos**, com nota < 0,9 e trava `!learned` no diálogo (sempre "Você quis dizer X?"). Uso de contatos com decaimento (meia-vida 30 dias) só ordena empates abaixo de 0,99. ASR, hotwords e modelo intocados. Consequências: Room v2 (aditiva); antecipa parte da E8 (arquitetura §10) com os requisitos "visualização/exclusão pelo usuário" e "medição de ganho sem nova seleção errada" ainda **pendentes**; a trava migra para o `ContactResolver` na E1. Detalhes: `docs/contact_resolution/PHONETIC_MEMORY.md`.

## TD-05 Síntese de voz — VIGENTE (decisão do usuário 2026-12-11; validação de latência/RAM em uso real pendente)
**Decisão:** voz padrão = Piper pt-BR **miro-high** (escolhida pelo usuário por ser a mais natural), com normalização de pico por frase (`AudioGain`, alvo 0,9, ganho máx. 8×) porque sai mais baixa que as outras; Android TTS é fallback automático se o modelo faltar. Interface `SpeechSynthesizer` + `SpeechQueue` (prioridade URGENT, interrupção, foco de áudio, descarga após 60 s). Resumo dos achados anteriores:
**Achados (2026-12-11):** Sherpa-ONNX **2.x ignora `dataDir` (espeak) em modelos Piper** e exige fonemização externa; **fixada a versão 1.13.8**, onde Piper pt-BR funciona. Piper int8 (20 MB cada): geração de frase ~2,7 s de áudio em 0,6–1,3 s (RTF 0,30–0,53; faber/miro mais rápidos), carga 2–4 s. Android TTS (Google) neste aparelho: pt-BR offline disponível, início da fala ~100 ms. Naturalidade: **pendente de escuta do usuário**. Trade-off: Android TTS é mais rápido e leve mas não garantido em outros aparelhos (KL-15); Piper é previsível. Proposta provisória: Android TTS para respostas curtas frequentes/urgentes (chamadas) e Piper como voz padrão se aprovado na escuta; decidir após feedback.
Alternativas: só Android TTS; só Sherpa/Piper; ambos. **Decisão: interface única, dois backends; padrão = Sherpa/Piper pt-BR se aprovado no benchmark, Android TTS como fallback/onboarding.** Justificativa: Android TTS offline pt-BR não é garantido em aparelho novo sem internet; Piper dá comportamento previsível. Consequência: +20–80 MB e RAM; cache de falas frequentes.

## TD-06 Interpretação de intenção — VIGENTE
Alternativas: LLM local; classificador neural; regras + léxico; match literal (proibido pelo MASTER). **Decisão: regras/léxico ponderado + padrões estruturais + entidades + estado, em Kotlin puro; validação por corpus dourado; classificador neural pequeno opcional na Fase 06.** Justificativa: determinístico, depurável, leve, offline, testável em JVM; LLM não é requisito. Limitação: cobertura depende de curadoria do léxico; erros de ASR em nomes mitigados por correspondência fonética e confirmação.

## TD-07 Gerenciamento de contexto — VIGENTE
**Decisão: máquina de estados explícita + `ConversationContext` com expiração (2 min).** Alternativa descartada: histórico conversacional livre. Comandos universais têm precedência em todos os estados.

## TD-08 Ativação do assistente — PENDENTE-VALIDAÇÃO (Fase 02/04)
Alternativas: wake-word contínuo (KWS) em FGS; assistente padrão do sistema; atalho de teclas via a11y; tile/widget. **Decisão: sem wake-word no MVP; usar assistente padrão (`VoiceInteractionService`) como principal, atalho de volume como secundário (Fase 04, quando a11y existir), tile/widget como apoio.** Justificativa: mic contínuo em background é restrito, caro e frágil; assistente padrão é caminho oficial para microfone sob demanda e acionável sem olhar a tela. Consequência: usuário troca o assistente padrão do sistema; KWS fica como extensão (Fase 06+) após medir bateria. Validar: sessão de voz acionada com tela bloqueada; se `VoiceInteractionService` se mostrar inviável/pesado, usar `Activity` com intent `ACTION_ASSIST`/atalho.
**Avaliação 2026-12-11 (pedido do usuário: ativação por voz como complemento).** A detecção de baixo consumo do sistema (DSP) é restrita a apps de sistema (KL-25). A palavra de ativação só é possível com o próprio app ouvindo: opcional, cascata VAD → detector pequeno → sessão, FGS `microphone` iniciado pela exceção oficial do `VoiceInteractionService`. Fica na PHASE_11. Assistente padrão, tecla lateral e teclas continuam sendo os meios principais.

## TD-09 Enviar texto — VIGENTE
Alternativas: RemoteInput; a11y digitando; deep link `wa.me?text=` + clique "Enviar". **Decisão: RemoteInput primeiro; a11y como fallback.** Deep link com texto pré-preenchido ainda exige clique em Enviar (a11y) e só serve para contatos com número — usado dentro do fallback. Limitação: sem recibo de entrega (ver TD-12).

## TD-10 Abrir conversa — VIGENTE
Ordem: `contentIntent` da notificação → deep link por telefone (via `READ_CONTACTS`) → busca por a11y. Grupos só pelas rotas 1 e 3.

## TD-11 Automação de UI — VIGENTE
Alternativas: coordenadas fixas (proibido como principal); ids de recurso do WhatsApp (frágil, não estável); nós por papel semântico com sinônimos. **Decisão: nós semânticos em cascata + `ScreenDetector` + autoteste; gestos apenas relativos aos bounds de nó localizado; seletores centralizados em um único arquivo (`WhatsAppSelectors`) versionado por versão do WhatsApp testada.** Consequência: manutenção a cada mudança do WhatsApp; falha explícita ao usuário em vez de ação cega.

## TD-12 Escala de evidência de conclusão — VIGENTE
E0–E3 (ARCHITECTURE §7). Anúncio de sucesso exige E2+. Aplica-se a envio de texto, áudio, reprodução e gravação.

## TD-13 Dados e privacidade — VIGENTE
Alternativas: não persistir nada; persistir tudo em Room; híbrido. **Decisão: híbrido** — vocabulário/apelidos/correções em Room (baixa sensibilidade); mensagens: memória + cache TTL cifrado com chave Keystore (necessário para sobreviver a morte do processo e à remoção da notificação). SQLCipher descartado (dependência extra; só o campo sensível é cifrado).

## TD-14 Distribuição — VIGENTE
Desenvolvimento/uso pessoal por instalação direta; Play Store só após Fase 06, com declaração de uso de a11y e justificativa de `NotificationListener`. Evitar permissões problemáticas para a loja só se isso virar objetivo.

## TD-15 Sem permissão INTERNET — VIGENTE
**Decisão: o manifesto não declara `android.permission.INTERNET`.** Prova estrutural de offline/privacidade. Consequência: modelos entram por assets ou cópia via adb/seletor de arquivo; nenhum SDK com rede (ex.: analytics) pode ser adicionado. Em builds `debug`, `adb` independe dessa permissão.

## TD-16 Personalização acústica (N3) — VIGENTE (não implementar)
Fine-tuning no aparelho: inviável com confiabilidade. Substituto: correção fonética pós-ASR + hotwords se o modelo (transducer) suportar. Reabrir só com evidência de necessidade (erro de ASR persistente após N1/N2). Memória fonética individual pós-ASR: TD-22.

## TD-17 Envio de áudio: botão nativo vs. arquivo compartilhado — VIGENTE: botão nativo (validado no aparelho em 2026-12-11; plano B dispensado)
MASTER decide botão nativo. Plano B: gravar com `MediaRecorder` (Opus/AAC) e compartilhar via `ACTION_SEND` ao WhatsApp (envia como arquivo de áudio, não como "mensagem de voz" — comportamento a confirmar). Aciona-se o plano B apenas se a automação do botão nativo falhar nos critérios da Fase 05. Registrar resultado aqui.

## TD-18 Residência de modelos em memória — VIGENTE
Carregar ASR/TTS na ativação, descarregar após inatividade configurável (padrão 60 s); TTS pode ficar residente se leve. Medir RAM na Fase 02.

## TD-19 Onboarding — VIGENTE
Configuração inicial de permissões assume ajuda de terceiro ou TalkBack; o app guia por voz e verifica cada etapa. Não prometer configuração 100% autônoma (limitação do Android). Ver KL-01.

## TD-20 Testes — VIGENTE
Estratégia baseada em risco (TEST_STRATEGY.md): JVM para `nlu`/`dialog`; instrumentado e manual em aparelho para serviços/automação; sem metas de cobertura.
