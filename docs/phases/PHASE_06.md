# PHASE_06 — Personalização e refinamento
Autocontida. Pré-requisito: Fases 02–05 estáveis. Contratos: ARCHITECTURE §5 (Room), §8 (NLU), `LexiconProvider`. Decisões: TD-06, TD-16.

## Objetivo
Adaptar o assistente ao usuário e elevar confiabilidade, latência e acessibilidade com base em dados de uso e testes reais.

## Contexto
N1 (dicionário/apelidos) existe desde a Fase 02 de forma básica. Esta fase evolui para N2 (correção contextual) e mede se N3 é necessário (TD-16: não implementar fine-tuning acústico). **Correções explícitas sempre têm prioridade sobre inferências.** Nada aprendido por suposição silenciosa.

## Escopo
1. **Dicionário adaptativo:** frequência de contatos/expressões (`Phrase`) usada como prior no desempate; decaimento temporal; tela/fala "o que você aprendeu?" e "esquece isso" (controle do usuário).
2. **Apelidos e correções:** "Mainha é Ana", "não, a Ana"; histórico de ambiguidades resolvidas vira preferência (só após confirmação explícita ≥ 2 vezes ou instrução direta).
3. **Correção pós-ASR:** tabela `heard→meant` (erros recorrentes), chave fonética, hotwords se o modelo suportar (TD-04); medir ganho no corpus real antes de manter.
4. **Contexto:** referências ("responde pra ela", "e o outro?"), retomada após interrupção, expiração ajustada por dados.
5. **[PARCIAL inc. 2 — UI do anúncio proativo; não validado] Preferências:** confirmar antes de enviar (on/off), anúncio proativo, verbosidade, velocidade, voz; por voz e na UI.
6. **Latência:** perfilar do fim da fala à resposta; pré-carga de modelos, cache de falas, ajuste de VAD; metas em PRODUCT §7.
7. **Acessibilidade/UX:** revisão completa com TalkBack e com testes de usuário (MASTER §12.3); sons de feedback; mensagens de erro mais simples; modo "ajuda de terceiro" para reconfigurar.
8. **Confiabilidade:** suíte de regressão consolidada (NLU golden, dialog, parser, selftest de seletores), tratamento de atualização do WhatsApp (selftest ao iniciar após update; aviso), health check periódico dos serviços com aviso falado.
9. **[FEITO inc. 1 — falta validar por voz] Comando "abrir conversa" (decidido pelo usuário em 2026-12-11 para esta fase):** nova intenção `OPEN_CHAT` ("abre a conversa da Maria", "procura o contato X", "vai para a conversa de você") reutilizando `ChatOpener` (rotas notificação → telefone → busca; sucesso só com cabeçalho conferido) e a referência própria "você/mim" (`ContactCandidate.SELF_ID`). Origem: transcritos reais em que o usuário tentou várias vezes dizer esses comandos e recebeu "não entendi". Exige: `IntentType.OPEN_CHAT` + atualização de ARCHITECTURE §6 e PROJECT_CONTEXT, frases no corpus dourado (inclusive saídas reais do ASR como "Pcure por você"), fala curta de confirmação ("Abri a conversa com Maria"). Não implementar antes das Fases 04–05 estarem fechadas.
> Itens 3, 10 e 10a: MOVIDOS para a PHASE_08 (decisão do usuário, 2026-12-11).
> Itens 1, 4 e o classificador do item 11: MOVIDOS para a PHASE_10. Item 2 (aprender nomes por correção/confirmação): PHASE_08 4c. KWS do item 11: PHASE_11. (Decisão do usuário, 2026-12-11.)

10a. **Melhorar a TRANSCRIÇÃO (pedido do usuário, 2026-12-11) — prioridade sobre variantes forçadas no NLU.** Dados: `docs/testing/logs/` (falas reais que falharam: "pra você"→"parsee/pause ee", nomes) + corpus de 30 gravações (o usuário pode regravar). Ordem: (1) medir ao vivo com endpointing (TD-21, feito); (2) viés contextual/hotwords para nomes e comandos (exportar o ramo transducer do NeMo híbrido no PC); (3) comparar outros modelos pt com o mesmo corpus; (4) ajuste fino fora do aparelho só se (1)–(3) não bastarem. Depois, remover as variantes provisórias do NLU que deixarem de ser necessárias.
10. **Vindos do teste real de 2026-12-11 (`docs/testing/logs/README.md`):** tocar SEQUÊNCIA de áudios ("todos os áudios (de hoje) da X"), correção de nomes mal reconhecidos pelo ASR (ex.: variações de um mesmo nome) via dicionário pós-ASR.
11. **Opcionais, só com evidência e decisão registrada:** classificador neural pequeno (TFLite/ONNX) para NLU; KWS Sherpa como wake-word opcional (medir bateria; FGS microphone); preparação Play Store (declaração a11y, política de privacidade).

## Arquivos/módulos
`personalization/*`, `nlu/*`, `dialog/*`, `voice/*` (ajustes de latência), `ui/` (ajustes), `data/` (migrations Room), `testing/*` docs.

## Critérios de implementação
- Migrations Room testadas (schema exportado).
- Qualquer aprendizado é reversível e inspecionável pelo usuário.
- Nenhuma coleta externa; dados de uso para melhoria ficam locais, sem conteúdo de mensagens.
- Mudança de NLU exige rodar o corpus dourado completo (regressão).

## Testes
- JVM: golden NLU ampliado com falas reais coletadas (com consentimento) e anonimizadas; testes de prioridade (explícito > inferido), decaimento, reversão.
- Migrations Room (instrumentado).
- Aparelho/usuário: sessões com ≥ 3 pessoas com deficiência visual; roteiro de tarefas (ler, responder, tocar áudio, enviar áudio, ligação); medir tempo, erros, intervenções, percepção de autonomia; teste de 1 semana de uso real no aparelho de teste (bateria, falhas de serviço).

## Critérios de aceitação
- [ ] Metas de PRODUCT §7 atingidas ou desvios justificados e registrados.
- [ ] Correção explícita é respeitada em 100% dos casos do teste.
- [ ] Usuário consegue ver/remover o que foi aprendido.
- [ ] Sem regressão nas Fases 02–05 (suítes consolidadas passam).
- [ ] KNOWN_LIMITATIONS e VALIDATION atualizados; decisão sobre N3/neural/KWS/Play registrada.

## Resultado esperado
Assistente mais adaptado à linguagem e hábitos do usuário, validado com usuários reais.

## Limitações conhecidas
KL-09, KL-12, KL-05. N3 permanece não implementado (TD-16).
