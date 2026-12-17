# CONTACT_RESOLUTION_REFACTORING_PLAN — plano incremental
Base: [CONTACT_RESOLUTION_ARCHITECTURE.md](CONTACT_RESOLUTION_ARCHITECTURE.md) (problemas numerados §2.3) · testes: [CONTACT_RESOLUTION_TEST_PLAN.md](CONTACT_RESOLUTION_TEST_PLAN.md). **Nada foi implementado.**

## Princípios
- Cada etapa termina com JVM verde (`GoldenCorpusTest`, `NameMatchingTest`, `DialogManagerTest`, `RecentSenderLexiconTest`) e com a métrica de seleção errada **não pior** que a linha de base (E0).
- Mudança de comportamento só **depois** de uma etapa de pura extração.
- Uma chave de ativação por etapa que muda decisão: `Settings.contactResolverV2` (DataStore; padrão OFF até passar nos critérios), para rollback sem reinstalar.
- Não mexer no experimento de ASR (`tools/asr_bench`, `voice/bench/*`, `AsrExpActivity`).
- O fluxo de envio (gateway/automação) só muda na **E6**, que exige aprovação explícita (o pedido atual proíbe nesta etapa).
- Sem dependência nova. Migração do Room aditiva (colunas novas com padrão), nunca destrutiva.

## Dependências
```mermaid
flowchart LR
  E0[E0 Linha de base] --> E1[E1 Extrair ContactResolver]
  E1 --> E2[E2 Identidade no léxico]
  E1 --> E3[E3 Homófonos + desambiguação por atributo]
  E2 --> E3
  E3 --> E4[E4 Correção e registro tipado]
  E0 --> E5[E5 Phonetics v2 + calibração]
  E1 --> E5
  E2 --> E6["E6 Identidade na execução (APROVAÇÃO)"]
  E4 --> E8[E8 Apelidos LEARNED]
  E5 --> E7["E7 Evidência do ASR (após o benchmark)"]
  E3 --> E7
```

## Etapas
### E0 — Linha de base medida (sem mudança no app)
- **Responsabilidade:** generalizar o harness do experimento num avaliador de resolução, sem tocar no `AsrBenchNluHarness` do experimento.
- **Arquivos novos:** `app/src/test/java/.../nlu/ContactResolutionEval.kt` (lê corpus + agenda; ignorado sem arquivo, como o harness); `tools/contact_eval/` (corpus, agendas e script de métricas, ver o plano de testes).
- **Teste:** roda a política **atual** (replicada a partir do `DialogManager`, documentando a cópia como temporária) sobre: (a) o texto de referência; (b) as transcrições já gravadas de cada modelo (`docs/TESTES OUTROS MODELOS/ASR_BENCHMARK_RESULTS.csv`).
- **Aceite:** números de Recall@K, Top-1, seleção errada, abstenção correta, esclarecimento e sucesso E2E registrados em `VALIDATION.md`, separados por origem do erro.
- **Risco:** baixo. **Rollback:** n/a.

### E1 — Extrair `ContactResolver` (pura refatoração, mesmo comportamento)
- **Arquivos atuais:** `dialog/DialogManager.kt` (`resolve`, `announced`, `rejected`, `Resolution`, constantes `MIN_CONTACT_SCORE`/`AMBIGUITY_GAP`/`EXACT_SCORE`/`CERTAIN_SCORE`/`ANNOUNCED_MIN_SCORE`), `nlu/ContactMatcher.kt` (`looseScore`).
- **Arquivo novo:** `nlu/ContactResolver.kt` (Kotlin puro): `decide(ContactQuery): ContactDecision`, com os 3 resultados. No começo, o mapeamento é 1:1 com o `Resolution` atual.
- **Responsabilidade:** o `DialogManager` passa a só mapear decisão → estado/frase. O `ContactResolutionEval` (E0) e, depois, o `AsrBenchNluHarness` usam o mesmo resolver (fim da cópia).
- **Testes de regressão:** os 53 do `DialogManagerTest` + golden 220/220, **sem mudar nenhuma expectativa**; testes novos do `ContactResolver` com os casos medidos nesta análise (Natan/Nathan, "Camila CTF no ovo", "Luiz").
- **Aceite:** diferença zero na E0 entre antes e depois.
- **Risco:** médio (o `announced()` depende do estado do diálogo → passar `announced` e `rejected` na query). **Rollback:** reverter o commit (sem dados).

### E2 — Identidade estável e atributos no léxico (problemas 1, 2, 7)
- **Arquivos atuais:** `personalization/PersonalizationRepository.kt`, `data/Entities.kt` (`ContactEntity`), `data/Daos.kt`, `data/AppDatabase.kt` (versão 1 → 2 + migração), `nlu/ContactMatcher.kt` (`LexiconEntry` estendida, mantendo os campos atuais), `di/AppGraph.kt` (atualização ao iniciar + `ContentObserver`), `ui/ConversationScreen.kt` (deixa de ser quem importa), `personalization/ContactPhoneLookup.kt` (pelo id, não pelo nome).
- **Mudança:**
  - importar `_ID`, `LOOKUP_KEY`, nome, apelido da agenda (`Nickname`), empresa (`Organization`) e telefones;
  - **manter homônimos como entradas separadas**;
  - remover contatos apagados e atualizar os renomeados;
  - atributos de grupo observados nas notificações (remetente × título do grupo), marcados como fonte `NOTIFICATION` e força fraca;
  - guardar telefone só no banco local; nunca em log.
- **Testes:** instrumentados de migração (`androidTest`, `MigrationTestHelper`); JVM de importação com cursor falso (homônimos mantidos, renomeado atualizado, apagado removido).
- **Aceite:** com 2 "Maria Silva" na agenda, o léxico tem 2 entradas e a E0 mostra "Maria Silva" → `NeedsDisambiguation`.
- **Risco:** migração do Room; permissão de contatos; volume (agenda de milhares → o `ContactMatcher.resolve` é linear: medir a latência com 2.000 contatos). **Rollback:** a migração é aditiva; o código antigo ignora as colunas novas.

### E3 — Grupos de homófonos + desambiguação por atributo (problemas 5, 6, 9, 10)
- **Arquivos:** `personalization/` (novo `HomophoneGroups.kt`: cálculo no `refresh`), `nlu/ContactResolver.kt` (regra: membro de grupo com outro membro não recusado → nunca `Selected` direto), `dialog/DialogManager.kt` (estado novo `AwaitingIdentifier` para "diga o apelido ou os 4 últimos números"; `AwaitingChoice` com atributos), `dialog/Phrases.kt` (`askWhich` com atributos; `confirmContact`/`confirmSend`/`askRecord` com atributo quando há grupo).
- **Regra extra (problema 10):** sigla isolada só vale como nome completo se a fala não tiver palavras de nome vizinhas não consumidas.
- **Opcional nesta etapa:** detecção pelo TTS (síntese determinística) dos pares suspeitos. Exige verificar `noiseScale`/`noiseScaleW` na `OfflineTtsVitsModelConfig` do AAR e medir o custo no aparelho.
- **Testes:** JVM com agenda B (Natan/Nathan Silva) cobrindo as 4 frases h01–h04 + "…para o Natan"; nenhum `Selected` sem confirmação; pergunta com atributo quando existe; `AwaitingIdentifier` quando não existe; 2 tentativas → cancelar.
- **Aceite:** seleção errada = 0 nos casos homófonos/homônimos do corpus; aumento da taxa de esclarecimento só nesses casos (os demais inalterados na E0).
- **Risco:** perguntas demais para nomes comuns (ex.: vários "João") → medir a taxa de esclarecimento. Atributo de grupo errado (homônimo em grupos) → atributo fraco só ordena. **Rollback:** `contactResolverV2 = OFF`.

### E4 — Correção re-resolvida e registro tipado (§6 do pedido, problema 8)
- **Arquivos:** `dialog/DialogManager.kt` (`correctContact`, `deny`, `confirm`: passam pelo `ContactResolver` com `rejected` e grupos), `data/Entities.kt` (`CorrectionEntity`: `heardNormalized`, `offeredContactId`, `finalContactId`, `kind`, `intent`; migração aditiva), `personalization/` (`CorrectionLog`: escrever eventos `CONFIRMED`/`REJECTED`/`CORRECTED`).
- **Testes:** o cenário "Você quer enviar para Nathan Silva?" → "Não, Natan Silva." nunca termina numa pergunta que repete só o nome homófono; a correção sem nome ("não, o outro") só exclui; eventos gravados com ids, sem texto de mensagem.
- **Aceite:** testes do cenário do §6 verdes; nada lido da tabela ainda (só escrita).
- **Risco:** baixo. **Rollback:** chave V2; os eventos podem ser apagados.

### E5 — `Phonetics` v2 e calibração dos limiares (problema 13)
- **Arquivos:** `nlu/Phonetics.kt` (nova função de codificação, mantendo `key()` enquanto houver uso), `nlu/ContactMatcher.kt` (top-K maior e `CandidateEvidence`), `nlu/ContactResolver.kt` (limiares/pesos lidos de uma tabela calibrada em `nlu/`, versionada no código).
- **Método:** comparar no corpus **de desenvolvimento** `key()` atual × v2 × porte do `metaphonebr` × Levenshtein; escolher por Recall@K e colisão; calibrar a decisão para **minimizar a seleção errada com esclarecimento ≤ meta**; confirmar **uma vez** no conjunto de teste reservado.
- **Testes:** `NameMatchingTest` (os pares reais devem continuar corretos ou melhorar); golden.
- **Aceite:** Recall@5 ≥ linha de base; seleção errada ≤ linha de base; esclarecimento dentro da meta.
- **Risco:** sobreajuste ao corpus pequeno → conjunto de teste reservado e intervalos de confiança. **Rollback:** tabela anterior/`key()` antigo atrás da chave.

### E6 — Identidade na execução (problemas 3, 4, 11) — **exige aprovação; mexe no fluxo de envio**
- **Arquivos:** `whatsapp/WhatsAppGateway.kt` (assinaturas recebem `ContactIdentity`), `whatsapp/A11yWhatsAppGateway.kt`, `whatsapp/ChatOpener.kt` (abrir por telefone/`chatKey` primeiro; a busca por nome **só** sem homônimo/homófono), `accessibility/NodeFinder.kt` (verificação do título **exata** para a ação; a tolerância fica só para localizar), `whatsapp/SwitchingGateway.kt`, demonstração.
- **Testes:** `AutomationTest`/`MessagingOpsTest` com árvores falsas contendo "Natan Silva" e "Nathan Silva": abrir um nunca aceita o outro; "já aberta" exige título exato.
- **Aceite:** 0 aberturas da conversa errada nos testes; validação no aparelho com 2 contatos de teste homófonos.
- **Risco:** alto (automação real; o título pode vir truncado). **Rollback:** chave própria `strictChatIdentity`.

### E7 — Evidência do ASR (só depois do benchmark de ASR)
- **Arquivos:** `core/Contracts.kt` (`Utterance` ganha `AsrEvidence?` opcional; atualizar `ARCHITECTURE.md` §6 e `PROJECT_CONTEXT.md`), `voice/asr/SherpaSpeechRecognizer.kt` (preencher só o que o modelo dá: `ysProbs` no streaming; `biased` quando houver hotwords), `voice/asr/` (provedor de hotwords por estado do diálogo, com `createStream(hotwords)`, se o modelo for transducer).
- **Regra:** nome vindo de hotword ou com probabilidade baixa → `needsConfirmation = true`. De-biasing opcional (decodificar sem viés e comparar).
- **Aceite:** ganho de Top-1/Recall **sem** aumento da seleção errada (o PC mostrou o contrário sem a regra: 1 → 6).
- **Risco:** latência (+~10% PC) e RAM. **Rollback:** desligar as hotwords.

### E8 — Apelidos LEARNED controlados
- **Arquivos:** `personalization/PersonalizationRepository.kt` (promover forma ouvida → `alias(source = LEARNED)` com ≥ 2 confirmações independentes, sem recusa, fora de grupos de homófonos), `nlu/ContactResolver.kt` (LEARNED aumenta o recall, nunca dá `Selected` sem confirmação até a calibração permitir), comandos de voz para listar e apagar (PHASE_10 4c; só se essa fase for aprovada).
- **Aceite:** sem nenhuma seleção errada nova na E0; reversível.
- **Risco:** aprender um erro → limites acima + apagamento. **Rollback:** apagar os LEARNED.

## Arquivos novos (justificativa)
| Arquivo | Por quê |
|---|---|
| `nlu/ContactResolver.kt` | a decisão hoje está privada no `DialogManager` e duplicada no harness; regra de segurança precisa ser testável sozinha |
| `personalization/HomophoneGroups.kt` | homofonia é propriedade do conjunto de contatos, calculada quando eles mudam |
| `personalization/CorrectionLog.kt` (ou métodos no repositório) | escrita e leitura tipadas da tabela `correction` |
| `test/.../ContactResolutionEval.kt` + `tools/contact_eval/` | medir antes e depois de cada etapa |

**Não criados, de propósito:** `PhoneticEncoder` (evolui `Phonetics`), `ContactCandidateRetriever` (é o `ContactMatcher`), `ContactDisambiguator` (parte do resolver + `Phrases`), módulo Gradle novo (TD-02).

## Riscos técnicos gerais
| Risco | Mitigação |
|---|---|
| Mais perguntas → cansaço do usuário cego/idoso | meta de taxa de esclarecimento fixada com o usuário; perguntar só quando há concorrência real |
| Corpus pequeno → limiares instáveis | conjunto reservado; intervalo de confiança; manter regras conservadoras até haver dados |
| Atributos ausentes na agenda real | pedir outro identificador (final do telefone sempre existe para contatos com telefone) |
| Desempenho com agenda grande | pré-indexar por código fonético (mapa código → ids) no `refresh`; medir com 2.000 contatos |
| Regressão silenciosa no diálogo | a E1 é extração pura com os testes inalterados; chaves V2 |
