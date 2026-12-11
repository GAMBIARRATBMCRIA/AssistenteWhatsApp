# PHASE_10 — Conversa natural e autoaprendizado (interpretação e diálogo)
Autocontida. Pré-requisito: PHASE_08 (modelo de ASR decidido; linha de base de nomes) e PHASE_09 (interromper a fala). Origem: objetivo do usuário (2026-12-11): o app deve virar "quase uma IA que consiga praticamente conversar a nível de interação com WhatsApp", mais a revisão do código de reconhecimento, transcrição e intenção. Substitui os itens 1 e 4 da PHASE_06 e o classificador do item 11. Decisões: TD-06 (revisão prevista aqui), TD-07, TD-13, TD-15. Regras do MASTER: LLM local pode ser investigado, mas nunca é obrigatório (§6.3); aprendizado só com sinal explícito, sem suposição (§6.4).

## Objetivo
Entender pedidos falados livremente e com continuidade ("e da Ana?", "e o áudio dela?"). Perguntar quando estiver em dúvida, em vez de dizer "não entendi". Melhorar com o uso de cada usuário, no próprio aparelho, sem agir para o contato errado e sem depender de um modelo grande.

## Contexto (revisão do código, 2026-12-11)
- O interpretador é uma cascata de regras (`RuleBasedInterpreter`). Cada regra tem uma confiança fixa, e **o diálogo não usa essa confiança** (ela só aparece no log, DialogManager.kt:175). `Interpretation.alternatives` existe no contrato mas nunca é preenchido.
- O ARCHITECTURE previa "top-2 próximos → pergunta" (§8) e "confiança abaixo do limiar nunca executa escrita" (§7). Nenhum dos dois foi implementado.
- `InterpretationContext` só tem o modo e a quantidade anunciada. O NLU não sabe o último pedido nem o contato atual. Pela leitura de `RuleBasedInterpreter.messages`, "e da Ana?" (sem verbo) vira `UNKNOWN`.
- Pedido não entendido: "Não entendi" → exemplo → no 3º a sessão termina (DialogManager.kt:352–357). As opções prováveis nunca são oferecidas.
- O aprendizado já tem tabelas, mas sem uso:
  - `phrase` (`PhraseEntity`, "expressões frequentes", ARCHITECTURE §5) nunca é escrita nem lida.
  - `alias.source = LEARNED` nunca é usado.
  - `correction` só é escrita (apelido) e nunca lida.
- Variantes de ASR fixas no código (`fixAsrVariants`): vocabulário fixo, removível pela PHASE_08 item 6. O ASR não dá confiança nem alternativas (PHASE_08 item 7).
- O corpus dourado foi escrito por mim (otimista). As falas reais do usuário só existem nos logs de teste.
- Modelos locais pequenos com chamada de funções existem. Exemplo: FunctionGemma, Gemma 3 270M ajustado para *function calling*, ~280 MB no formato LiteRT-LM, com ajuste fino previsto pelo Google para ações no celular ([Google](https://blog.google/technology/developers/functiongemma/), [model card](https://ai.google.dev/gemma/docs/functiongemma/model_card), [ajuste fino](https://ai.google.dev/gemma/docs/mobile-actions)). Desempenho em pt-BR, RAM e latência no aparelho: não verificados.

## Escopo
1. **Linha de base com falas reais.** Registro local opcional (depuração, com consentimento) de fala de comando → intenção final → resultado, sem conteúdo de mensagens nem ditado. Ele vira corpus de regressão: o corpus dourado cresce com falas reais. Métricas: intenção correta em fala natural (PRODUCT §7: ≥ 90%), taxa de "não entendi" e turnos por tarefa.
2. **Confiança e alternativas.** O interpretador devolve 2–3 hipóteses pontuadas, com limiares calibrados no corpus:
   - alta → executa;
   - média → uma pergunta curta ("Quer ouvir as mensagens da Ana?");
   - baixa → pergunta com as opções prováveis ("Você quer ler, responder ou tocar um áudio?") em vez de encerrar.

   Enviar ou gravar nunca acontece com confiança média ou baixa sem confirmação.
3. **Continuação e elipse.** O NLU recebe o contexto do diálogo (último pedido, contato atual, lista atual):
   - "e da Ana?" repete o último pedido com outro contato;
   - "e o áudio?" toca o áudio do contato atual;
   - "responde pra ela" usa o contato atual.

   Frase cortada no meio ("responde para a Maria que…" + pausa) continua na fala seguinte em vez de virar pedido incompleto.
4. **Autoaprendizado com sinal explícito (MASTER §6.4).**
   - a. **Expressões do usuário.** Quando um pedido não entendido é esclarecido na pergunta seguinte ("ler") e a ação termina, a frase original é guardada em `phrase` como exemplo daquela intenção, com o nome trocado por um marcador. Da próxima vez, ela é entendida direto. Há contador de uso, e o exemplo só vale sem pergunta depois de N confirmações (N calibrado no corpus).
   - b. **Variantes de ASR aprendidas no lugar de `fixAsrVariants`.** Palavra ouvida → palavra pretendida, aprendida das correções e confirmações de cada usuário, em vez de uma lista fixa no código.
   - c. **Visível e reversível por voz.** "O que você aprendeu?", "esquece isso", "esquece o que aprendeu hoje". Isso vale também para as formas de nomes da PHASE_08 4c. Nada é aprendido sem confirmação; há limite de tamanho; tudo fica em Room no aparelho.
5. **Interpretador opcional com modelo de linguagem pequeno: experimento e decisão.**
   - Usado só quando regras e exemplos aprendidos não entendem.
   - Saída restrita ao contrato `Interpretation` (intenção + entidades) e validada. O contato sempre passa pelo `ContactMatcher` (o modelo nunca escolhe nem inventa destinatário). Nunca executa sozinho: o mesmo diálogo confirma.
   - Comparar FunctionGemma 270M (LiteRT-LM) e um modelo de 0,5–1B em: acerto no corpus real (incluindo frases que as regras erram), latência adicional, RAM, tamanho, licença e funcionamento sem rede (TD-15).
   - Ajuste fino no PC com o corpus (sintético + real, sem conteúdo de mensagens).
   - Desligado automaticamente em aparelho sem memória suficiente (KL-21).
   - Resultado: TD novo, que revisa a TD-06; PRODUCT §6 conforme a decisão.

## Fora de escopo
- Gerar texto em nome do usuário (resumos, sugestões de resposta): exige modelo maior. Só depois da decisão do item 5 e se o usuário pedir.
- Vários pedidos numa frase ("lê as da Maria e responde que já vou").
- Fim da gravação por voz (ideia futura, DEVELOPMENT_ROADMAP).

## Arquivos/módulos
`nlu/*` (alternativas, contexto, exemplos aprendidos), `dialog/*` (limiares, pergunta de esclarecimento, continuação), `personalization/*` + `data/` (`phrase`, `alias` LEARNED, `correction`; migration), interpretador opcional atrás de `IntentInterpreter`, docs (TD novo, ARCHITECTURE §6/§8, PROJECT_CONTEXT, PRODUCT §6, corpus).

## Critérios de implementação
- As regras continuam sendo o caminho rápido. Nenhuma ação de escrita depende só do modelo de linguagem.
- Só se aprende com confirmação ou correção explícita, nunca com conteúdo de mensagens.
- Contrato novo (contexto do NLU, alternativas) → ARCHITECTURE §6 + PROJECT_CONTEXT no mesmo incremento.
- Dependência ou modelo novo só com TD; modelos copiados do PC (TD-15). Mudança de NLU → corpus dourado completo.

## Testes
- JVM: limiares e perguntas; continuação ("e da Ana?"); aprender, usar e esquecer; regressão com o corpus real; destinatário seguro inalterado.
- Aparelho: conversa com frases livres do usuário (não decoradas); latência e RAM com e sem o modelo de linguagem.

## Critérios de aceitação
- [ ] Linha de base em falas reais registrada.
- [ ] Intenção correta ≥ 90% em fala natural do usuário (PRODUCT §7).
- [ ] Taxa de "não entendi" menor que a da linha de base (meta fixada após a medição).
- [ ] Continuação ("e da X?") funciona em leitura, áudio e resposta.
- [ ] Expressão aprendida é entendida na vez seguinte; "esquece isso" desfaz.
- [ ] Decisão registrada sobre o modelo de linguagem (adotar como opcional ou descartar), com números.
- [ ] 0 envios indevidos.

## Resultado esperado
O usuário fala do seu jeito, encadeia pedidos e é perguntado só quando há dúvida real. O assistente aprende as expressões e nomes desse usuário, de forma visível e reversível.

## Limitações conhecidas
KL-05, KL-21. Sem fine-tuning acústico (TD-16).

## Progresso
(não iniciada)
