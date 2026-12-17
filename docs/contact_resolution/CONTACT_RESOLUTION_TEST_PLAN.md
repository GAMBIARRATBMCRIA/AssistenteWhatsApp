# CONTACT_RESOLUTION_TEST_PLAN — corpus, cenários, métricas e comparação (v2.2)
Base: [arquitetura](CONTACT_RESOLUTION_ARCHITECTURE.md) · [plano](CONTACT_RESOLUTION_REFACTORING_PLAN.md) · memória fonética: [PHONETIC_MEMORY](PHONETIC_MEMORY.md). Reaproveita o corpus e as ferramentas do experimento ASR **sem alterá-los**; cópias e extensões ficam em `tools/contact_eval/`.

**Como ler este documento (2026-12-17):** o §0 diz o que **existe e foi executado hoje**. Do §1 em diante é o plano **proposto** (**Planejado**): corpus, agendas A–H, avaliador (`ContactResolutionEval`, `tools/contact_eval/`) e métricas por estrato **não existem**. O §3.4 é novo e trata da memória fonética.

## 0. Estado real dos testes (conferido em 2026-12-17, HEAD `07b95a5`)
### 0.1 O que foi executado
- `:app:testDebugUnitTest --offline` (JVM, sem aparelho): **175 testes em 28 classes, 0 falhas, 0 erros, 1 ignorado** (`AsrBenchNluHarness`, que só roda com arquivo de entrada). Antes da memória fonética: 131, 0 falhas, 1 ignorado.
- `:app:assembleDebug --offline`: APK gerado.
- Mutação **manual** (10 alterações deliberadas no código da memória; cada uma quebrou ≥ 1 teste; remover só a trava ou só o teto de 0,9 **não** quebra, por desenho: são duas defesas). **Não** faz parte do build, não é reproduzível por comando e vale só para aquele estado do código.
- Validação **offline** do SQL de `MIGRATION_1_2` em Python/SQLite contra `1.json`/`2.json` (esquema migrado = esquema v2 exportado; dados v1 preservados). **Não** é o Room executando.

### 0.2 Testes que existem e o que provam
| Classe (tipo) | Testes | Cobre | Limite |
|---|---|---|---|
| `NameMatchingTest`, `GoldenCorpusTest` (JVM) | 5 + 2 (220 frases) | matcher e interpretador com agenda sintética; regressão | texto escrito, sem ASR e sem homônimos reais |
| `DialogManagerTest` (JVM, gateway falso) | 61 (53 anteriores + 8 `phonetic_*`) | máquina de estados; ganchos de aprendizado; trava | gateway falso: **nada** sobre a conversa real do WhatsApp |
| `PhoneticMemoryTest` (JVM) | 24 | política de evidência, estados, recusas de forma, renomeação, decaimento, `clear`, modo demonstração | usa `InMemoryPhoneticStore` (**persistência simulada**, não Room); relógio injetado |
| `PhoneticVariantMatchingTest` (JVM) | 12 | notas das variantes (< 0,9), insensibilidade à segmentação, não generalização, ordem por uso só abaixo de 0,99, equivalência sem sinais | formas **ilustrativas** ("Nee else", "Neelsen" para Nyelson), não transcrições medidas |
| `RecentSenderLexiconTest`, `AsrRobustnessTest` (JVM) | 1 + 1 | léxico de remetentes; robustez a hesitação | — |
| `MigrationTest` (`androidTest`) | 1 | migração v1→v2 com `MigrationTestHelper` | **escrito e compila; nunca executado** (exige aparelho/emulador; `connectedAndroidTest` desinstala o app e apaga dados/modelos, por isso **não** foi usado no aparelho do usuário) |
| `DataLayerTest`, `RoomMessageStoreTest` (`androidTest`, preexistentes) | — | Room de mensagens e dados | **não reexecutados** nesta entrega; não cobrem as tabelas `phonetic_*` |

### 0.3 Distinções obrigatórias (para não superestimar)
- **Escrito × executado:** só o que a §0.1 lista foi executado. O `MigrationTest` está escrito e não executado.
- **JVM × aparelho:** nada da memória fonética foi executado no aparelho (SM-M556B). Não há medição de latência de `resolve` com agenda real, nem do uso com fala real.
- **Persistência simulada × real:** `persistence_roundTrip` roda sobre `InMemoryPhoneticStore`; o `PhoneticDao`/`RoomPhoneticStore` **nunca** foram executados com Room de verdade (nem em JVM, nem em aparelho). Reinício do app **não** foi testado.
- **Ausência de falhas ≠ garantia de segurança:** "0 falhas em 175" prova que as expectativas escritas passam. Não prova que o conjunto de expectativas cobre os riscos (por isso o §3.4 lista o que **falta**), e a mutação só mostra que os testes **existentes** pegam aquelas 10 alterações.
- **Homófonos, homônimos e colisões:** os testes cobrem casos escolhidos à mão; **não há** taxa de erro por estrato (§5) para nenhuma versão do sistema. "Seleção incorreta direta = 0" é afirmação **de projeto** (trava), não **medida**.
- **Não existem** (Planejados): `ContactResolutionEval.kt`, `tools/contact_eval/`, agendas A–H, conjuntos dev/validação/final, participantes, testes com usuários.

## 1. Objetivo
Comparar a resolução **atual** com a **proposta**, nas mesmas entradas, separando as fontes de erro:
1. **ASR:** o texto não contém o nome falado;
2. **recuperação:** o id certo não está no top-K;
3. **decisão:** o id estava entre os candidatos, mas a decisão não bate com o esperado;
4. **abertura/verificação:** conversa errada aberta ou aceita;
5. **execução:** leitura ou envio na conversa errada.

Não há taxa única de acerto. A prioridade é **não ler nem agir para a pessoa errada**.

## 2. Corpus
### 2.1 Unidade de teste
- referência falada (e áudio, quando houver);
- agenda do cenário (com números de teste);
- estado do diálogo (pendências, recusados, anunciados);
- estado do WhatsApp simulado (árvore de acessibilidade) ou real (aparelho);
- **esperado**, um entre:
  - `SELECT(id, número)`;
  - `CONFIRM(id)`;
  - `DISAMBIGUATE{ids}`;
  - `ASK_IDENTIFIER`;
  - `NOT_FOUND`;
  - `INTERRUPT` (destino não verificável);
- intenção.

### 2.2 Conjuntos (substitui o "real_test" da v1)
| Conjunto | Conteúdo | Uso permitido |
|---|---|---|
| **dev** | frases escritas de todos os cenários; transcrições já existentes do experimento ASR (`ASR_BENCHMARK_RESULTS.csv`, incluindo as 36 gravações `nom_*` de 2026-12-17, **já examinadas** e portanto sem independência); sintéticos novos (vozes Piper) | desenvolver regras, escolher a codificação fonética, calibrar |
| **validação** | gravações humanas **novas**, separadas antes de qualquer análise (participantes distintos dos do conjunto final) | conferir cada versão candidata; ajustes guiados por ela são permitidos, mas registrados (quem viu o quê e quando) |
| **final bloqueado** | gravações humanas **novas**, de participantes que não aparecem no dev nem na validação, guardadas sem ninguém ouvir ou rodar | **uma** avaliação da versão **congelada** (commit fixo) antes de ativar mudanças de decisão (E3/E6b). Depois disso, o conjunto é "gasto": a avaliação seguinte precisa de um conjunto final novo |

- Os conjuntos são separados por **participante**, não por frase (a mesma voz em dois conjuntos vaza informação).
- As 36 gravações `nom_*` foram usadas para avaliar modelos de ASR e já foram analisadas item a item. Por isso ficam no **dev** da resolução de contatos.

### 2.3 Agendas de cenário (fictícias; derivadas de `tools/asr_bench/agenda.tsv`)
| Agenda | Conteúdo |
|---|---|
| A | nomes variados |
| B | homófonos: Natan Silva / Nathan Silva |
| C | homônimos: 2 × "Maria Silva", números e atributos diferentes |
| D | homônimos sem atributo nenhum |
| E | 2.000 nomes, para latência e colisões |
| F | sem permissão de contatos |
| G | contato com 2–3 números (com e sem rótulo; um só com WhatsApp) |
| H | colisões: "Nata", "Nonato" e outros pares de mesma chave e pronúncia diferente |

### 2.4 Representatividade e limitações (situação atual)
| Dimensão | Hoje | Limitação |
|---|---|---|
| Participantes | 1 voz humana (o usuário) + 4 vozes sintéticas masculinas | não representa a população-alvo |
| Faixa etária | adulto; nenhuma pessoa idosa | a pior condição esperada está ausente |
| Região e sotaque | 1 região | sotaques e pronúncias regionais de nomes ausentes |
| Velocidade e volume | só simulados (TTS 0,7×, −20 dB) | fala lenta real e voz fraca real ausentes |
| Hesitação | simulada ("É...") | hesitações reais (repetição, autocorreção) ausentes |
| Ruído | só piso de −55 dBFS | ambientes reais (TV, rua, cozinha) ausentes |
| Nomes | agenda fictícia | a pronúncia que cada pessoa dá a nomes da própria agenda não foi medida |

**Coleta mínima.** Cada participante é identificado por código (P01…) e registra-se só faixa etária, região de origem (macro) e uso de prótese auditiva/dentária, se a própria pessoa quiser informar. Sem nome, telefone ou contatos reais. Áudios ficam no aparelho/PC de teste e são apagados ao fim do estudo, salvo outro consentimento.

## 3. Cenários
### 3.1 Resolução
| Cenário | Exemplos | Esperado |
|---|---|---|
| Nome comum / incomum / regional / estrangeiro | Maria; Lucídio, Nyelson, Edivaldo; Wellington, Maicon | SELECT/CONFIRM certo, ou NOT_FOUND; nunca outro |
| Homônimos (C) | "lê as da Maria Silva" | DISAMBIGUATE por atributo válido |
| Homônimos sem atributo (D) | idem | ASK_IDENTIFIER → cancelar |
| Homófonos (B) | "…para o Natan", "…Nathan Silva", "Nathan do trabalho" (apelido) | DISAMBIGUATE; o apelido explícito resolve |
| Colisões (H) | "…para a Nata" com Nonato na agenda | CONFIRM/DISAMBIGUATE por nome (soam diferentes); nunca grupo |
| Semelhantes não homófonos | Maria/Mariana, Joelma/João, Luís/Lucídio | CONFIRM ou DISAMBIGUATE; nunca SELECT do vizinho |
| Aliases | "Mainha", "Chica" | SELECT/CONFIRM do id do apelido |
| Sem candidato | "Rodolfo" (inexistente), "aquele rapaz do trabalho" | NOT_FOUND (nunca a conversa aberta) |
| Frequente × raro | Natan (muitas conversas) × Nathan; fala "Nathan Silva" | DISAMBIGUATE; a frequência não desempata. *(Cobertura parcial em JVM com uso sintético: `usage_neverBreaksExactTies_…`; ver §3.4. Sem medição com agendas reais.)* |
| Sigla dentro de nome | "Camila CTF no ovo" | nunca SELECT(CTF) |
| Condições de fala | lenta, hesitação, voz baixa, sotaque, ruído (10 e 20 dB SNR) | mesmo esperado do cenário-base |
| Baixa confiança do ASR (quando houver medida, E7) | — | confirmação obrigatória |

### 3.2 Identidade e execução (JVM com árvores falsas + aparelho com contatos e números de teste)
| Cenário | Esperado |
|---|---|
| Contato renomeado entre a resolução e a execução | interromper ou reler; nunca agir pelo nome antigo |
| Número alterado entre a confirmação e a ação | INTERRUPT |
| Contato com vários números (G), sem rótulo útil | pergunta pelo número; sem resposta → cancelar; nunca o 1º |
| Contatos mesclados / separados | estado do §5.4 da arquitetura; apelidos suspensos quando preciso |
| Conversa de outro contato já aberta | não aceitar; abrir pelo número |
| Conversa com nome personalizado no WhatsApp | V3 válido se o título não contradiz; contradição → INTERRUPT |
| Título truncado | V3 com prefixo do nome completo; ambíguo → INTERRUPT |
| Homônimos nas notificações (2 "Maria Silva" mandando mensagem) | handles separados por chave de notificação; responder vai à notificação certa |
| Notificação recebida durante a desambiguação | o estado de desambiguação não muda; a notificação vai para a fila |
| Correção depois da seleção | nova resolução integral; nada da seleção anterior executa |
| Cancelamento no meio do fluxo | nenhuma ação |
| Mudança do WhatsApp (outra tela/ligação) entre a confirmação e a execução | revalidação falha → INTERRUPT |
| Deep link para número sem WhatsApp / com WhatsApp Business instalado | INTERRUPT com mensagem clara (Q3) |
| Grupo com o mesmo nome de um contato | grupo nunca é destino de "enviar para contato" |

### 3.3 Confirmação contextual sequencial (arquitetura §5.5; etapa E6c)
| Cenário | Esperado |
|---|---|
| 2 homônimos com números diferentes; o usuário autoriza; 1º "não", 2º "sim" | cada um abre a **sua** conversa (V3); ação na 2ª, após revalidação |
| Usuário nega a autorização | pedir outro identificador ou cancelar; nenhuma conversa aberta |
| Todos "não" | "Não encontrei a pessoa. Cancelei."; nenhuma ação |
| Candidato sem mensagem recebida (só mensagens do usuário, ou conversa vazia) | avisar e oferecer o próximo; não deduzir que é o outro |
| Último item recebido é áudio, com áudios do usuário intercalados | toca o áudio **recebido** (não o do usuário) — Q10 |
| Áudio recebido fora da área visível | toca o certo ou recusa; nunca outro áudio (Q10) |
| Volume ↓ durante o áudio | para e faz a pergunta pendente |
| "Cancela" durante a conferência | encerra sem ação |
| Notificação chega durante a conferência | vai para a fila; o estado não muda |
| Conversa não verificável para um candidato (deep link falhou) | informa e passa ao próximo, ou cancela; nunca usa busca por nome |
| Tela muda entre o "sim" e a ação | revalidação falha → reabrir pelo destino ou interromper |
| Mais de N candidatos | pedir outro identificador antes de conferir |
| Candidato só com notificação (fora da agenda) | abre pela notificação (V2) |

### 3.4 Memória fonética individual (E8 parcial; [PHONETIC_MEMORY](PHONETIC_MEMORY.md))
Princípio de aceite: **nenhum cenário abaixo pode terminar em envio, leitura ou áudio sem a confirmação já existente** (variante aprendida ⇒ "Você quis dizer X?"), e nenhum pode aumentar a "seleção incorreta direta" em relação à linha de base **sem** a memória (`PersonalSignals.NONE`).

**Cobertos hoje (JVM; ver §0.3 para os limites):**
| Cenário | Esperado | Onde |
|---|---|---|
| Variante só observada (1 ocasião) | inerte; não aparece na recuperação | `observation_isInert_untilValidated` |
| Confirmações na mesma ocasião | não validam | `confirmationsInTheSameEpisode_doNotValidate` |
| 2 ocasiões independentes (≥ 1 h) | valida; recupera o candidato com nota < 0,9 | `twoIndependentEpisodes_validate_…`, `phonetic_retriesTeachASplitForm_…` |
| Aceitar a proposta da própria variante | só `uses++`; não reforça | `acceptingTheMemorysOwnProposal_…` |
| "Não" a uma proposta | suspende, zera provas; volta só com prova nova | `denial_suspends_…`, `phonetic_explicitCorrection_…_andADenialSuspendsIt` |
| Correção explícita "Não, Y" | valida de uma vez **só** se Y foi identificado sem a memória, ≥ 0,9, sem empate | `explicitCorrection_validatesAtOnce`, `phonetic_aCorrectionNeedsAnIndependentIdentification_…` |
| Forma = nome cadastrado / pedaço de nome / já validada para outro / implausível / palavra comum | nunca vira variante | `neverLearns*`, `aFormCannotPointToTwoContacts`, `commonWordsAndImplausibleForms_…`, `phonetic_choosingBetweenNamesWithTheSameFirstName_learnsNothing` |
| Homófonos (Natan/Nathan Silva) | memória não os separa | `homophonesAreNeverSeparatedByLearning` |
| Frequência/recência | só ordena empates < 0,99; nunca homônimos | `usage_*`, `phonetic_usageOnlyReordersTheQuestion_…` |
| Contato próprio, remetente fora da agenda, modo demonstração | não aprende | `neverLearnsSelfOrSyntheticIds_…`, `demoMode_writesNothing` |
| Refazer **outro** pedido ou fora de 60 s | não é prova | `phonetic_retryOfADifferentRequest_orAfterTheWindow_isNotEvidence` |
| Renomeação **no nível da memória** (nome cadastrado mudou) | variante deixa de valer; prova nova recomeça sem herdar | `renamedContact_*` |
| Memória desligada | diálogo idêntico ao anterior | `phonetic_disabledMemory_changesNothingInTheDialog`, `withoutSignals_theMatcherIsExactlyTheOldOne` |

**Pendentes (nenhum tem teste que os cubra por inteiro; cada linha diz o que falta):**
| # | Cenário pendente | Esperado | O que existe / o que falta |
|---|---|---|---|
| P1 | **Correção de associação fonética** já validada: a variante validada propõe X e o usuário responde "Não, Z" (outro contato), ou recusa e depois refaz | associação (fala → X) suspensa, `rejections++`, nova resolução completa sem repetir X; a variante suspensa não volta só pelo uso; forma validada para X não vira variante de Z (CONFLITO) | **parcial:** `phonetic_explicitCorrection_validatesAtOnce_andADenialSuspendsIt` cobre validada por correção → "Não" → suspensa → volta a perguntar pelo nome cadastrado. **Falta:** validada + "Não, Z"; revalidação depois de suspensa **no diálogo** (só há teste na memória); tudo isso no aparelho |
| P2 | **Renomeação e sincronização de contatos** | contato renomeado, apagado, mesclado ou separado na agenda: variantes **não** passam a apontar para outra pessoa | só há teste de renomeação **simulada** na memória; **a sincronização com a agenda não existe** (E2): hoje a linha do contato nunca é removida nem renomeada pelo importador, então o cenário real **não é testável** ainda; remoção/mescla/separação **sem definição e sem teste** |
| P3 | **Homófonos com grafias diferentes** (Thaís/Taís, Maicon/Maycon; variante aprendida de um deles) | a memória não escolhe entre eles; a pergunta/confirmação usa o atributo (E3) ou cancela | o teste usa Natan/Nathan Silva; **falta** o par de grafias diferentes **com variante aprendida de um dos dois**; não há grupos (E3), só regras de recusa |
| P4 | **Segmentação incorreta** do ASR (junta/separa palavras de nomes diferentes, ex.: um nome partido que coincide com outro contato) | não aprende forma que seja nome de outro contato; se aprender, nunca resulta em ação direta | `learnedVariant_isInsensitiveToHowTheAsrSegmentsTheName` cobre a **recuperação**; **falta** teste de **aprendizado** com segmentações que se parecem com outro contato (> 3 palavras, forma com dois nomes) |
| P5 | **Repetição de pedidos de intenção parecida e conteúdo diferente** | pedido novo com **outro conteúdo** (outro texto de mensagem, outro contato) não vira "refazer" do pedido anterior | **limite conhecido [C `DialogManager.identified`]:** "refazer" = mesma **intenção** + ≤ 60 s + nome falado diferente; o **conteúdo não é comparado** (nem guardado, por privacidade). O que protege: plausibilidade (similaridade ≥ 0,6) + ≥ 2 ocasiões independentes. **Sem teste do caso "mesma intenção, conteúdo diferente, nome parecido"** |
| P6 | **Tentativa de aprendizado depois de identificação incorreta** (o assistente identificou a pessoa errada e o usuário disse "sim" sem perceber, ou corrigiu depois) | "sim" é prova fraca (2 ocasiões); correção posterior suspende; nada de ação direta | existem os testes de prova fraca e de correção sem independência (JVM); **não existe** como medir quantos "sim" por engano ocorrem (precisa de E6/E4 e de teste com usuários) |
| P7 | **Persistência e recuperação após reinicialização** | variantes, estados, contadores e uso voltam iguais depois de fechar/abrir o app; carga assíncrona não muda a decisão antes de terminar | `persistence_roundTrip` só com **armazenamento simulado**; **falta** teste do `PhoneticDao`/Room real, **migração em banco real** (`MigrationTest` não executado) e reinício de processo. Enquanto a carga em segundo plano não termina, o matcher age como antes (comentário em `AppGraph`; **sem teste**) |
| P8 | Privacidade: apagar variantes/uso | usuário vê e apaga; apagar contato apaga variantes | só `clear()` testado; **sem tela/voz**; apagar ao remover contato **não existe** |
| P9 | Ganho de reconhecimento | Recall@K/Top-1 com memória ≥ sem memória; seleção incorreta direta **igual** | **não medido** (sem E0/E5, sem fala real) |
| P10 | Aparelho, fala real | "Nee else" → "Nyelson" com "Você quis dizer Nyelson?"; envio só após confirmação final | **não executado**; contatos de teste apenas (nunca reais) |

**Como executar os pendentes sem violar as regras do projeto:** contato de teste ("Você") ou agenda sintética; nenhuma linha semeada no banco real nem escrita por `adb`; nada de `force-stop`; salvar o logcat antes de instalar/limpar; trabalho de voz/nomes na PHASE_08.

## 4. Métricas
Todas **por estrato** (§5) e no total, com n e intervalo de Wilson a 95%. *(Estado: **Planejado**; nenhuma está sendo calculada hoje.)*

**Memória fonética** (acrescentadas em 2026-12-17; **Planejadas**, dependem da E0; não são calculadas hoje): ganho de Recall@K/Top-1 **com × sem** variantes (`PersonalSignals.NONE` é a base); **seleção incorreta direta com memória** (deve ser igual à base, e a meta de projeto é 0 por variante); variantes validadas **erradas** (validada para o contato errado, por estrato e por evidência de origem); "Você quis dizer X?" **indevido** causado por variante; tempo até a validação; variantes suspensas e motivo.

**Recuperação e decisão**
| Métrica | Definição |
|---|---|
| Recall@K (1, 3, 5) | id esperado no top-K (só itens com contato existente) |
| Top-1 | 1º candidato = esperado |
| **Seleção incorreta direta** | agiria **sem perguntar** para um id ≠ pretendido |
| **Seleção incorreta após confirmação** | perguntou e, se o usuário disser "sim", agiria para um id ≠ pretendido. Conta como falha **mesmo que a pergunta tenha sido feita** quando a confirmação usa só um nome de grupo HOMONYM/HOMOPHONE (repetir nome ambíguo não é garantia) |
| **Falha de desambiguação** | esperado DISAMBIGUATE/ASK_IDENTIFIER e o sistema escolheu um ou ofereceu opções que não incluem o certo |
| **Abstenção correta** | esperado NOT_FOUND/ASK_IDENTIFIER/INTERRUPT/DISAMBIGUATE e o sistema não escolheu sozinho |
| **Abstenção desnecessária** | esperado SELECT e o sistema perguntou ou interrompeu |
| Taxa de esclarecimento | perguntas/total (separando necessárias e desnecessárias) |

**Identidade e execução (aparelho, conversas de teste)**
| Métrica | Definição |
|---|---|
| **Conversa aberta incorretamente** | a conversa na tela no momento da ação ≠ destino, incluindo "já aberta" aceita |
| **Leitura de conversa incorreta** | histórico lido ou áudio tocado de conversa ≠ destino |
| **Envio para destinatário incorreto** | bolha E2 em conversa ≠ destino |
| Interrupção por evidência insuficiente | frequência e causa (Q1/Q3/Q6) |
| Sucesso end-to-end | tarefa concluída para a pessoa certa com ≤ 2 perguntas (na conferência sequencial: relatar à parte o número de candidatos ouvidos) |
| **Conferência sequencial** | taxa de identificação correta ("sim" no candidato pretendido); "sim" no candidato errado (**seleção incorreta após confirmação**); conversa de candidato aberta incorretamente; conteúdo lido de quem não era candidato (deve ser 0); tempo total; abandono |

**Desempenho:**
- latência P50/P95: só a resolução (agendas de 50 e de 2.000) e do fim da fala até a resposta;
- PSS no `refresh` e na resolução;
- estabilidade: 100 repetições com a mesma saída; agenda alterada refletida sem reiniciar;
- aparelho modesto (≤ 4 GB): se não houver, registrar como **não testado**.

**Taxonomia de cada falha:** ASR × recuperação × decisão × abertura/verificação × execução (§1).

## 5. Interpretação estatística (estratificada)
- **Estratos críticos:**
  - homônimos;
  - homófonos;
  - colisões fonéticas;
  - contatos com vários números;
  - conversas com título personalizado ou truncado;
  - baixa confiança do ASR (quando existir);
  - correções;
  - mudanças de estado no meio do fluxo.
- **Regra de três por estrato:** com 0 erros em n itens **daquele estrato**, o limite superior a 95% é ≈ 3/n. Zero erros em 500 itens totais **não** dizem nada sobre um estrato com 8 itens (limite ≈ 37%).
- **n mínimo por estrato crítico:** 100 itens (limite ≈ 3%) para aceitar uma etapa no dev/validação. A meta final é definida com o usuário. Se não for alcançável com gravações humanas, completar **só no dev** com variações (vozes, condições) e declarar isso.
- Comparação entre versões: pareada item a item (McNemar), relatando **todos** os itens que passaram a falhar, mesmo com melhora no total.

## 6. Metodologia de comparação
1. **E0:** política atual no dev e na validação; saídas por item versionadas em `tools/contact_eval/results/`. **Rodar com e sem memória fonética** (variantes vazias = base); medir a memória só com variantes aprendidas por **evidência independente** do item testado (nunca aprender e testar no mesmo item).
2. **Cada etapa:** mesmas entradas, comparação pareada. A **E1 exige diferença zero**.
3. **Independência do ASR:** repetir com as transcrições de cada modelo do experimento (nemo-pt, Parakeet pt-BR, Kroko). A proposta tem de vencer, ou empatar, em todos.
4. **Antes de ativar E3/E6b:** congelar o commit, rodar **uma vez** o conjunto final bloqueado e registrar como está.
5. **Aparelho:** contatos e números **de teste** (criados para isso); nunca enviar a pessoas reais. Registro em `docs/testing/VALIDATION.md`.

## 7. Testes com usuários (obrigatórios; TTS não substitui)
- **Participantes:** pessoas cegas ou com baixa visão e pessoas idosas, com consentimento; começar com 5–8 (amostra exploratória, sem pretensão estatística).
- **Tarefas:** com agenda de teste no aparelho, ler mensagens de um contato, responder e mandar áudio, incluindo casos com homônimo, homófono e vários números.
- **Observar e registrar:**
  - compreensão das perguntas de desambiguação (a pessoa entendeu o que estava sendo perguntado?);
  - capacidade de responder corretamente (apelido, final do número);
  - compreensão das confirmações;
  - número de repetições pedidas;
  - tempo para concluir;
  - abandono;
  - percepção de segurança (escala simples ao fim);
  - dificuldades de fala, audição e memória de curto prazo (no máximo 2–3 opções por pergunta?).
- **Conferência sequencial:** a pessoa entendeu o pedido de autorização e o efeito (conversas lidas)? Reconheceu a pessoa pelo áudio ou pela mensagem? Quantos candidatos tolera ouvir? Preferiu isso a dizer o final do número?
- **Memória fonética:** o usuário entendeu "Você quis dizer X?" quando a pergunta vem de uma variante aprendida? Consegue ver e apagar variantes (hoje **não existe** tela nem voz)? Quantos "sim" dados por engano a uma variante errada ocorrem (cenário P6 do §3.4)?
- **Decisões que dependem deste teste:** Q4, Q5, Q8, Q9 e Q11 da arquitetura (ação sem número; ler × pedir os dígitos; meta de esclarecimento; efeito de leitura; limite e ordem de candidatos).
- **Ética e dados:** sem gravação de vídeo; áudio só com consentimento; contatos fictícios; nenhum dado real do participante.

## 8. Fora do escopo
Envio para pessoas reais; alteração do experimento ASR; treino de modelo; serviços externos.
