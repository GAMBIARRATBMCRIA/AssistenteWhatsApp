# PHASE_07 — Integração em um único assistente
Autocontida. Pré-requisito: Fases 02–05 funcionais no aparelho (PROJECT_STATE) e PHASE_06 inc. 1–2. Origem: `docs/prompt_integracao_partes.md` (§1–3, §5–7) + pedidos do usuário de 2026-12-11. Contratos: ARCHITECTURE §6. Decisões: TD-07, TD-08, TD-11, TD-12.

## Objetivo
Uma solicitação transita entre os módulos sem o usuário abrir telas: ativar → pedir → executar → continuar a conversa. A composição já é única (`AppGraph`: um `DialogManager`, uma fila de fala, um reconhecedor, um léxico, um gateway, um `EventBus`); esta fase fecha as lacunas e valida o fluxo completo no aparelho. Não reconstruir o que funciona.

## Contexto (evidência de 2026-12-11)
- O roteiro do prompt ("Quero saber o que chegou" → "Escuta o áudio que Maria mandou" → "Agora responde para João que estou chegando" → "Pode enviar"), mais "Manda um áudio para a Maria" e "Quem está ligando?", já vira as intenções certas no `RuleBasedInterpreter` (execução local). Falta comprovar no aparelho com mensagens reais.
- A escuta não volta sozinha após tocar um áudio nem após concluir uma tarefa com contato encontrado. Causa: o diálogo encerra a sessão ao trazer o WhatsApp para frente (`sessionActive = false`), porque o serviço é `specialUse` e o microfone não captura em segundo plano sem FGS `microphone` (KL-09). O retorno após o áudio depende de detectar o fim da mídia (`resumeAfterAudio`) e não funcionou no teste do usuário.
- Destinatário errado: "Natan" foi executado para "Nonato Paraíba". Nome não reconhecido em `PLAY_AUDIO` cai na conversa selecionada. `CompositeLexicon` inclui os contatos fictícios (Maria/João/Ana/Pedro) mesmo no modo real.
- Anúncio proativo pode interromper uma operação em andamento (áudio, gravação, envio, conversa).
- Ativação por botão lateral/assistente padrão nunca executada (KL-19); hoje só se conversa pela tela "Conversar (demonstração)".

## Escopo
1. **Auditoria:** matriz módulo × critério × evidência × situação (Cumprido/Parcial/Não cumprido/Não verificado) a partir de VALIDATION.md, logs e PROJECT_STATE, separando evidência visual, execução observada e funcionamento comprovado. Não repetir testes já comprovados. Resultado em VALIDATION.md.
2. **Configuração inicial em um só lugar:** a tela de permissões lista e abre, em ordem, acesso a notificações, acessibilidade, microfone, contatos, isenção de bateria **e a ativação** — botão "Configurar botão lateral / assistente" que abre a tela de assistente padrão do sistema e, em Samsung, a da tecla lateral (se a intent existir no aparelho; senão, instrução curta falada e escrita). Cada item mostra e fala o próprio estado.
3. **Entrada única:** ativação pelo botão lateral/assistente padrão validada (KL-19); ladrilho como alternativa. A tela "Conversar (demonstração)" fica só para depuração.
4. **Escuta contínua:** depois de concluir uma tarefa (abrir conversa, tocar áudio, enviar texto/áudio) o assistente volta a ouvir sem toque na tela. Investigar e implementar FGS `microphone` iniciado enquanto o app/sessão está visível (regras do Android 14+ e do fabricante). Retomar após o fim do áudio, nunca durante (KL-06). Encerrar com "tchau/pode parar", 2 silêncios seguidos ou inatividade (TD-07).
5. **Notificações durante operação:** com áudio tocando, gravação/envio em andamento ou o usuário falando, mensagens novas entram numa fila. Ao terminar, um resumo único: "Enquanto você ouvia o áudio, chegaram 2 mensagens: de Maria e de João. Quer ouvir ou responder?" — essa lista vira o contexto ("a primeira", "responde a Maria"). Ligações continuam imediatas (URGENT). Mantém a espera do toque de notificação antes da fala (PHASE_06 inc. 2).
6. **Destinatário seguro (§5 do prompt):** nenhuma operação de comunicação com destinatário incerto. Nome dito e não reconhecido → "Não achei X" (nunca usar a conversa selecionada no lugar). Correspondência não exata (nome resolvido diferente do dito) → confirmar antes de executar, inclusive tocar/abrir ("Nonato Paraíba, é isso?"). Contatos fictícios só no modo demonstração.
7. **Roteiro integrado no aparelho** com mensagens reais: roteiro do prompt §3 + enviar áudio + ligação + notificação chegando durante áudio.

## Arquivos/módulos
`dialog/*`, `di/AppGraph.kt`, `notifications/Announcer.kt`, `service/*` (FGS, ativação), `ui/*` (configuração inicial), `AndroidManifest.xml`, `personalization/CompositeLexicon`, `nlu/*` (contato dito e não reconhecido), docs.

## Critérios de implementação
- Preservar componentes validados; incrementos pequenos com o app sempre executável.
- Contrato novo ou alterado (ex.: contato não reconhecido em `Entities`, fila de notificações) → ARCHITECTURE §6 + PROJECT_CONTEXT no mesmo incremento.
- Ajustes mudam só pela UI/voz; nada de dados forçados no banco ou nos ajustes.
- Mudança de NLU → corpus dourado completo.

## Testes
- JVM: retomada da sessão após sucesso; fila e resumo de notificações; confirmação de contato não exato; "Não achei" sem fallback; corpus dourado.
- Aparelho: roteiro integrado (item 7) 5× seguidas sem tocar na tela após a ativação; notificação durante áudio/gravação/envio; ligação durante áudio; tela bloqueada; após reiniciar; configuração inicial feita do zero.

## Critérios de aceitação
- [ ] Matriz de auditoria registrada em VALIDATION.md.
- [ ] Configuração inicial completa (inclui botão lateral) feita do zero sem ajuda.
- [ ] Roteiro integrado concluído sem abrir telas após a ativação.
- [ ] Escuta retorna sozinha após o áudio e após tarefa concluída.
- [ ] Nenhuma notificação interrompe áudio/gravação/envio; resumo oferecido ao final.
- [ ] 0 execuções para contato diferente do pretendido nos testes.
- [ ] PROJECT_CONTEXT, PROJECT_STATE e ARCHITECTURE sincronizados.

## Resultado esperado
Um assistente contínuo: o usuário ativa uma vez e conduz ler → ouvir → responder → enviar por voz, sem telas e sem risco de agir para a pessoa errada.

## Limitações conhecidas
KL-06, KL-09, KL-19. Qualidade do reconhecimento (nomes, frases longas) é da PHASE_08.
