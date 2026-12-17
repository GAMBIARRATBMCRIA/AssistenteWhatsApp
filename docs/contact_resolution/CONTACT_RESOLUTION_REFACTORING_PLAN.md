# CONTACT_RESOLUTION_REFACTORING_PLAN — plano incremental (v2.1)
Base: [arquitetura](CONTACT_RESOLUTION_ARCHITECTURE.md). Os números de problema (#1–#16), seções (§) e questões (Q1–Q8) referem-se a ela. Testes: [plano de testes](CONTACT_RESOLUTION_TEST_PLAN.md). **Nada foi implementado.**

## Princípios
- **Uma etapa só começa quando as etapas de que depende estiverem concluídas pelos critérios de aceite delas.** Concluir não é "código escrito": é aceite medido.
- **Mudança de comportamento só depois de uma etapa de extração equivalente** (E1).
- **Rollback = git.** Cada etapa em branch própria, com merge só após o aceite. Não há mecanismo de reversão em tempo de execução como requisito arquitetural.
- **Feature flag só com necessidade real em execução.** O único caso previsto é a E6a, que pode precisar de um modo de **observação** (calcular e registrar o nível de evidência sem mudar a decisão) para comparar no aparelho. Se isso couber em log de depuração, não criar flag.
- **Migrações do Room** (v1 → v2…) são aditivas e compatíveis com os dados existentes, independentemente de flags. Testadas com `MigrationTestHelper` (`androidTest`).
- Não mexer no experimento de ASR (`tools/asr_bench`, `voice/bench/*`, `AsrExpActivity`).
- **Sem dependência nova.** Sem classe/módulo além dos listados na arquitetura §11.1.

## Dependências entre etapas
```mermaid
flowchart LR
  E0[E0 Linha de base] --> E1[E1 Extrair ContactResolver]
  E1 --> E2[E2 Identidade da agenda + ciclo de vida]
  E2 --> E3[E3 Homônimos/homófonos/colisões + atributos + abstenção]
  E3 --> E4[E4 Correção = nova resolução + CorrectionLog]
  E1 --> E5[E5 Fonética pt-BR + calibração]
  E5 -. alimenta regras de homófonos .-> E3
  E2 --> E6a["E6a Contratos de destino (core) + gateway recebe identidade, sem mudar decisões"]
  E3 --> E6b
  E4 --> E6b
  E6a --> E6b["E6b Ativar: ação só com destino verificado (V2/V3)"]
  E6b --> E6c["E6c Confirmação contextual sequencial (reutiliza ChatReader/AudioOps)"]
  E6b --> E7["E7 Evidência do ASR — FUTURA, condicionada"]
  E5 --> E7
  E4 --> E8["E8 Apelidos LEARNED — FUTURA, condicionada"]
```
- A E3 pode usar as regras de homofonia iniciais e, depois, as refinadas na E5 (seta pontilhada). A E3 não espera a E5 inteira.
- **E6b exige E3, E4 e E6a concluídas.** A v1 permitia iniciar a integração com o WhatsApp antes da desambiguação; isso foi corrigido.
- **E6c exige a E6b.** Conferir candidatos abrindo as conversas por nome reproduziria o problema #4. Com homônimos, os dois "candidatos" seriam a mesma conversa.

## Etapas
### E0 — Linha de base (sem mudar o app)
- **Entrega:** avaliador JVM (`app/src/test/.../nlu/ContactResolutionEval.kt`, ignorado sem arquivo de entrada, como o harness do ASR) + dados em `tools/contact_eval/`. Ele replica a política **atual**: a cópia é marcada como temporária e é removida na E1.
- **Mede, separadamente** (definições no plano de testes §4):
  1. ASR: o nome falado não está no texto;
  2. recuperação: Recall@K;
  3. decisão: classes de seleção, abstenção e esclarecimento;
  4. abertura/verificação da conversa, no aparelho, com contatos de teste: conversa aberta incorretamente; conversa "já aberta" aceita;
  5. execução: leitura/envio na conversa errada (só contatos e conversas de teste).

  Não há taxa única.
- **Arquivos atuais lidos (não alterados):** `nlu/*`, `dialog/DialogManager.kt` (regra copiada), `whatsapp/ChatOpener.kt`, `accessibility/NodeFinder.kt`.
- **Aceite:** tabela por classe e por estrato, com n e intervalo, registrada em `docs/testing/VALIDATION.md`. Inclui os casos-sentinela do código: homônimos colapsados (#1), "Natan Silva" aceitando "Nathan Silva" no título (#4), `chatKey` de homônimos (#14).

### E1 — Extrair `ContactResolver` (comportamento equivalente)
- **Arquivos atuais:** `dialog/DialogManager.kt` (`resolve`, `announced`, `Resolution`, constantes, `rejected`), `nlu/ContactMatcher.kt` (`looseScore`).
- **Arquivo novo:** `nlu/ContactResolver.kt` (Kotlin puro), com `decide(ContactQuery): ContactDecision`, mapeando 1:1 para o `Resolution` atual. `ContactQuery`, `ContactDecision` e `CandidateEvidence` ficam em `nlu` (arquitetura §11.2).
- **O `DialogManager`** passa a só mapear decisão → estado e frase. O avaliador da E0 passa a usar o resolver real (fim da cópia).
- **Critérios de aceite (todos):**
  - **testes unitários próprios** do `ContactResolver`: cada ramo (One, Ambiguous, Uncertain, NotFound, anunciado, recusado) e os casos medidos ("Natan"/"Natan Silva" com agenda B, "Camila CTF no ovo", "Luiz");
  - os 53 do `DialogManagerTest`, o golden 220/220 e o `NameMatchingTest` **sem mudar nenhuma expectativa**;
  - comparação **item a item** com a E0: diferença zero (o arquivo de saída é idêntico);
  - revisão do diff confirmando que nenhuma constante ou condição mudou. Só mover o código não prova equivalência; quem prova é a comparação item a item.
- **Risco:** o `announced()` depende do estado do diálogo → `announced`/`rejected` passam explicitamente na `ContactQuery`.

### E2 — Identidade da agenda, ciclo de vida e atributos
- **Arquivos atuais:**
  - `personalization/PersonalizationRepository.kt` (vira o `ContactDirectory` conceitual);
  - `data/Entities.kt` (`ContactEntity` ganha `lookupKey`, `systemId`, `active`);
  - `data/Daos.kt`;
  - `data/AppDatabase.kt` (v1 → v2, migração aditiva);
  - `nlu/ContactMatcher.kt` (`LexiconEntry` com `agenda`, `origin`);
  - `core/Contracts.kt` (`AgendaRef`, mais `ARCHITECTURE.md` §6 e `PROJECT_CONTEXT.md` no mesmo commit);
  - `di/AppGraph.kt` (sincronização no início + `ContentObserver`);
  - `ui/ConversationScreen.kt` (deixa de importar);
  - `personalization/ContactPhoneLookup.kt` (números por `LOOKUP_KEY`, **todos**, com tipo/rótulo; nunca "o primeiro").
- **Arquivo novo:** interface `nlu/ContactDetailsProvider` + implementação em `personalization`.
- **Requisitos:**
  - homônimos mantidos como entradas separadas;
  - ciclo de vida da arquitetura §5.4 (novo, removido → inativo, renomeado, mesclado, separado);
  - números e atributos da agenda **não persistidos**, lidos na resolução (§9);
  - `RecentSenderLexicon` (§8): identidade pela notificação, sem associação por nome.
- **Diferença explícita:** `AgendaRef` localiza o registro; o **destino** (`DestinationIdentity`) só aparece na E6a.
- **Testes:** JVM com cursores falsos para cada evento do §5.4 e para vários números; `androidTest` de migração; latência do `refresh` com 2.000 contatos sintéticos.
- **Aceite:**
  - com 2 "Maria Silva" na agenda, o léxico tem 2 entradas;
  - remover, renomear, mesclar ou separar produz o estado esperado;
  - nenhum número no banco;
  - E0 sem piora nas outras classes.

### E3 — Homônimos, homófonos, colisões, atributos e abstenção
- **Arquivos:**
  - `personalization/HomophoneGroups.kt` (novo);
  - `nlu/Phonetics.kt` (regras de equivalência de pronúncia, separadas da chave de recuperação);
  - `nlu/ContactResolver.kt` (regras do §6/§7 e decisão do §11.3);
  - `dialog/DialogManager.kt` (estado para "pedir outro identificador"; escolha com atributo; 2 tentativas → cancelar);
  - `dialog/Phrases.kt` (perguntas e confirmações com atributo; nunca só o nome quando há grupo).
- **Regras obrigatórias:**
  - HOMONYM e HOMOPHONE nunca dão `Selected` direto;
  - **colisões** são concorrentes, não grupos;
  - atributo só com os 6 critérios do §7 (grupo/última interação **inválidos** para homônimos);
  - **sem atributo → abstenção** (`NeedsDisambiguation(ASK_IDENTIFIER)` → cancelar), nunca escolha arbitrária;
  - sigla isolada não vale como nome completo com palavras de nome vizinhas (#10).
- **Testes:**
  - agenda B: Natan/Nathan Silva, nas frases h01–h04 e "…para o Natan";
  - agenda C: homônimos;
  - agenda D: sem atributo nenhum;
  - pares de colisão ("Nata"/"Nonato");
  - verificação de que nenhuma frase de confirmação fica idêntica, no texto falado, para dois membros do mesmo grupo.
- **Aceite:**
  - seleção incorreta direta = 0 nos estratos HOMONYM/HOMOPHONE/sigla, com n mínimo por estrato definido no plano de testes;
  - abstenção desnecessária medida nos outros estratos e dentro da meta (Q8; enquanto não houver meta, relatar).

### E4 — Correção = nova resolução; `CorrectionLog`
- **Arquivos:** `dialog/DialogManager.kt` (`correctContact`, `deny`, `confirm`, `receiveChoice`: invalidar o estado pendente e chamar o resolver de novo, com `rejected` e grupos), `data/Entities.kt` (`CorrectionEntity`: `heardNormalized`, `offeredContactId`, `finalContactId`, `groupKind`, `intent`, `kind ∈ {OFFERED, CONFIRMED, REJECTED, CORRECTED, CANCELLED}`; migração aditiva), `personalization/` (escrita do log).
- **Requisitos:**
  - toda correção explícita produz **nova resolução integral**;
  - a decisão anterior não sobrevive;
  - correção dentro do mesmo grupo não repete o nome;
  - correção sem nome só exclui;
  - o log **não** alimenta decisão;
  - nenhum texto de mensagem no log.
- **Testes:**
  - o cenário do §6 do pedido ("Você quer enviar para Nathan Silva?" → "Não, Natan Silva.");
  - correção depois da seleção;
  - cancelamento no meio;
  - notificação chegando durante a desambiguação (o estado não é trocado).
- **Aceite:** testes verdes; o log grava ids corretos; E0 sem piora.

### E5 — Fonética pt-BR e calibração
- **Arquivos:** `nlu/Phonetics.kt`, `nlu/ContactMatcher.kt` (top-K e `CandidateEvidence`), `nlu/ContactResolver.kt` (tabela de limiares versionada no código).
- **Método:**
  - comparar `key()` atual × codificação com vogais × porte do `metaphonebr` × Levenshtein, em **dados pt-BR do próprio contexto**: transcrições reais do app e do experimento ASR, mais as falas dos participantes (plano de testes §2);
  - **não** escolher pelo resultado em corpus externo ou de outro idioma;
  - métricas: Recall@K, taxa de **colisão** entre contatos distintos, precisão das regras de homofonia contra pares rotulados por pessoas;
  - calibrar só no conjunto **de desenvolvimento**; conferir no de **validação**.
- **Aceite:**
  - Recall@5 ≥ linha de base;
  - seleção incorreta ≤ linha de base em **cada** estrato;
  - colisões e homófonos relatados separadamente.

### E6a — Contratos de destino e integração da identidade (sem mudar decisões)
- **Arquivos:**
  - `core/Contracts.kt` (`DestinationIdentity`, `DestinationEvidence`; `ARCHITECTURE.md` §6 e `PROJECT_CONTEXT.md` junto);
  - `whatsapp/WhatsAppGateway.kt`, `A11yWhatsAppGateway.kt`, `SwitchingGateway.kt` e demonstração (assinaturas aceitam `DestinationIdentity`);
  - `notifications/NotificationParser.kt`, `NotificationHandles.kt` e `whatsapp/RemoteInputReplier.kt` (handles indexados pela **chave da notificação**, e não pelo nome; o `chatKey` por nome continua só para agrupar leitura até a Q6);
  - `whatsapp/ChatOpener.kt` (abre pelo número; **calcula e registra** o nível V0–V3 obtido);
  - `dialog/DialogManager.kt` (monta a identidade a partir da decisão + números da E2).
- **Antes de começar:** responder as inspeções Q1, Q3 e Q6 no aparelho de teste.
- **Sem ativar:** a decisão de executar ou não continua como hoje. Só se **registra** (log de depuração, sem nomes nem números) qual evidência teria sido obtida.
- **Testes:** JVM com árvores de acessibilidade falsas ("Natan Silva"/"Nathan Silva", título truncado, título personalizado, conversa já aberta de outro contato); no aparelho, com contatos e números **de teste**: deep link com número com e sem WhatsApp.
- **Aceite:** os níveis registrados batem com o esperado em todos os cenários de teste; o comportamento visível é idêntico ao anterior (golden/`DialogManagerTest`).

### E6b — Ativar a execução por destino verificado
- **Pré-requisitos:** E3, E4 e E6a aceitas.
- **Arquivos:** `whatsapp/ChatOpener.kt` (não aceitar "já aberta"; título contraditório derruba; revalidação antes da ação), `accessibility/NodeFinder.kt` (`nameMatches` aproximado só para **localizar**, nunca para autorizar), `whatsapp/A11yWhatsAppGateway.kt`/`ChatReader.kt` (leitura exige V2/V3), `dialog/DialogManager.kt` (mensagens de interrupção).
- **Regras:** enviar, gravar, ler histórico e tocar áudio só com V3 (número aberto nesta operação) ou V2 (notificação específica); V0/V1 → interromper e informar; Q4 decide o caso sem número e sem notificação.
- **Testes:** os cenários de identidade e execução do plano de testes §3.2, no JVM e no aparelho.
- **Aceite:** conversa aberta incorretamente, leitura incorreta e envio incorreto = 0 nos estratos críticos (n mínimo por estrato); taxa de interrupção relatada (deve ser explicável: Q3).

### E6c — Confirmação contextual sequencial (arquitetura §5.5)
- **Pré-requisitos:** E6b aceita. A conferência só é segura se cada candidato for aberto pela **sua** identidade de destino; antes da E6b, homônimos abririam a mesma conversa.
- **Reutiliza, sem duplicar:**
  - `ChatOpener` (só as rotas por número/notificação);
  - `ChatReader.read` (conversa aberta: `ChatEntry.kind`/`fromMe`);
  - `AudioOps.play/stop`;
  - o cálculo de posição do áudio a partir do histórico (`historyVoiceFromEnd`);
  - `Phrases.message`;
  - o gancho de fim de áudio (`AppGraph.startAudioEndWatch` → `resumeAfterAudio` → `runSession`) e o volume ↓ (`KeyEventHub.onStop`);
  - `NotificationQueue`/`QueuedNotices`;
  - `UniversalCommands` (sim/não/cancela);
  - `rejected`.
- **Alterações previstas (não feitas):**
  - `dialog/DialogManager.kt`: estado de conferência com candidatos, índice e pedido original, **preservado durante a reprodução**; hoje `playAudio` vai para `Idle`;
  - `dialog/Phrases.kt`: pedido de autorização com o efeito explicado, "É essa pessoa?", "sem mensagem recebida", cancelamento;
  - `whatsapp/WhatsAppGateway.kt` e `A11yWhatsAppGateway.kt`: leitura e reprodução **na conversa já aberta e verificada**, sem a reabertura por nome que `readChat(nome)`/`playVoice(nome)` fazem hoje. Pode ser uma sobrecarga com `DestinationIdentity` (E6a), sem duplicar `ChatReader`/`AudioOps`;
  - seleção do último `ChatEntry` com `fromMe = false` (áudio ou texto);
  - novo `BusyReason` para a fila de notificações.
- **Testes:**
  - JVM: o `DialogManagerTest` com gateway falso cobrindo autorização negada; 1º "não" → 2º "sim"; todos "não" → cancelar; conversa sem mensagem recebida; só mensagens minhas; "cancela" no meio; volume ↓ durante o áudio; notificação durante a conferência; tela mudada entre o "sim" e o envio.
  - Aparelho: contas e contatos **de teste** homônimos com números diferentes (Q9, Q10).
- **Aceite:**
  - cada candidato abre a **sua** conversa (V3/V2) em 100% dos casos de teste;
  - nenhuma ação sem "sim" + revalidação;
  - conteúdo lido = 1 item **recebido**;
  - os cenários do plano de testes §3.3 passam;
  - a taxa de identificação correta e o tempo são relatados.

### E7 — Evidência do ASR (FUTURA, condicionada)
Só depois do benchmark de ASR decidir o modelo **e** de um experimento mostrar ganho de Recall/Top-1 **sem** aumento da seleção incorreta (o PC mostrou o contrário com hotwords: 1 → 6).
- `Utterance` ganha `AsrEvidence?` opcional.
- Nome vindo de hotword ou com probabilidade baixa → confirmação obrigatória.
- `ysProbs` só depois de medir a correlação com erros reais.

### E8 — Apelidos LEARNED (FUTURA, condicionada)
Requisitos da arquitetura §10. Exige evidência experimental de ganho sem nova seleção incorreta. ~~Não antecipar.~~ **Antecipada em parte por decisão do usuário (2026-12-17): memória fonética individual, TD-22, [PHONETIC_MEMORY.md](PHONETIC_MEMORY.md)** — tabelas próprias (`phonetic_*`), não a tabela `alias`. Diferenças em relação ao §10: correção explícita valida de uma vez (confirmação/refazer exigem 2 ocasiões). **Ainda pendentes dos requisitos do §10:** visualização e exclusão pelo usuário (só existem `all()`/`clear()`, sem tela) e a medição de ganho sem aumento da seleção incorreta (E0/E5).

## Arquivos novos (justificativa)
| Arquivo | Etapa | Problema que resolve | Por que o existente não basta |
|---|---|---|---|
| `nlu/ContactResolver.kt` | E1 | decisão privada no `DialogManager` e duplicada no harness | o `DialogManager` mistura estados, frases e política; não é testável isoladamente |
| `nlu/ContactDetailsProvider` (interface) | E2 | o resolver precisa de atributos e números sem Android | `LexiconProvider` é síncrono e só de nomes; misturar os dois o tornaria pesado |
| `personalization/HomophoneGroups.kt` | E3 | grupos dependem do conjunto da agenda | calcular por fala seria caro e repetido |
| estado de conferência no `DialogManager` (não é arquivo novo) | E6c | identificar a pessoa pelo conteúdo quando nome e atributos não bastam | o `AwaitingChoice` atual só aceita resposta por nome ou ordinal e não sobrevive à reprodução de áudio |
| tipos em `core/Contracts.kt` | E2/E6a | `whatsapp` precisa da identidade sem depender de `nlu` | não existe tipo de destino hoje |
| `test/.../ContactResolutionEval.kt`, `tools/contact_eval/` | E0 | medir antes e depois | o harness do ASR pertence ao experimento e não pode ser alterado |

## Riscos técnicos
| Risco | Mitigação |
|---|---|
| Mais perguntas e interrupções cansam o usuário | metas definidas em teste com usuários (Q8); perguntar só quando houver concorrência real |
| Deep link não confiável em algum aparelho/versão (Q3) | interromper (falha segura); registrar; nunca cair na busca por nome para agir |
| Notificações sem identificador estável (Q6) | grupos e última interação ficam inválidos para homônimos; resposta por notificação só ligada à chave da notificação |
| Migração do Room | aditiva, testada; sem perda de apelidos |
| Agenda grande | índice por código fonético no `refresh`; medir |
| Corpus pequeno | conjuntos dev/validação/final bloqueado; estratos com n mínimo |
