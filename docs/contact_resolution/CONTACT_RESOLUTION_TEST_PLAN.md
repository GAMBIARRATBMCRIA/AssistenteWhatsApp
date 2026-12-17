# CONTACT_RESOLUTION_TEST_PLAN — corpus, cenários, métricas e comparação
Base: [CONTACT_RESOLUTION_ARCHITECTURE.md](CONTACT_RESOLUTION_ARCHITECTURE.md) · etapas: [CONTACT_RESOLUTION_REFACTORING_PLAN.md](CONTACT_RESOLUTION_REFACTORING_PLAN.md). Reaproveita o corpus e as ferramentas do experimento ASR (`tools/asr_bench/`, `docs/TESTES OUTROS MODELOS/ASR_TEST_CORPUS.md`) **sem alterá-los**: cópias e extensões ficam em `tools/contact_eval/`.

## 1. Objetivo
Comparar a resolução **atual** (`ContactMatcher` + regra do `DialogManager`) com a **proposta**, nas mesmas entradas, separando três fontes de erro:
- **ASR:** o texto não contém o nome falado;
- **recuperação:** o contato certo não está entre os K candidatos;
- **resolução:** estava entre os candidatos, mas a decisão foi errada.

A métrica principal é a **seleção errada de destinatário**.

## 2. Corpus
### 2.1 Unidade de teste
Cada item tem:
- **áudio** (quando houver);
- **referência** (o que foi dito);
- **agenda** do cenário;
- **contexto do diálogo** (estado, nomes recém-anunciados, contato recusado);
- **esperado**, um entre:
  - `SELECT(id)`;
  - `CONFIRM(id)` (aceitável: perguntar por este id);
  - `DISAMBIGUATE{ids}`;
  - `ASK_IDENTIFIER` (homófonos sem atributo);
  - `NOT_FOUND`;
- **intenção** (enviar texto, enviar áudio, ler, tocar, abrir).

### 2.2 Fontes e separação
| Conjunto | Conteúdo | Uso |
|---|---|---|
| `texto_dev` | frases escritas (sem ASR) de todos os cenários do §3; ≥ 30 por cenário crítico | desenvolver e calibrar o resolver; isola recuperação/resolução do ASR |
| `asr_dev` | transcrições **já gravadas** do experimento ASR (`ASR_BENCHMARK_RESULTS.csv`: 318 áudios × modelos, aparelho e PC) + sintéticos novos com nomes dos cenários (vozes Piper, condições lenta/baixa/hesitação, já suportadas por `build_corpus.py`) | medir o efeito dos erros reais de ASR; calibrar |
| `real_test` (**reservado**) | gravações humanas novas, com consentimento: ≥ 2 vozes, ≥ 1 pessoa idosa; frases `nom_*` já presentes no gravador do app + as do §3 com nomes da agenda de teste | **avaliação final única**, nunca usada para ajustar |
| `aparelho_e2e` | sessões guiadas no aparelho com contatos **de teste** (criados para isso: ex. "Natan Teste" e "Nathan Teste") | sucesso de ponta a ponta, latência e memória; **sem envio a pessoas reais** |

Regra: o que for usado para escolher codificação fonética, K, pesos ou limiares fica em `*_dev`. `real_test` é rodado uma vez por versão candidata e o resultado é registrado como está.

### 2.3 Agendas de cenário
Estendem `tools/asr_bench/agenda.tsv` (cópia em `tools/contact_eval/`):
- A (nomes variados);
- B (homófonos: Natan Silva / Nathan Silva);
- C (homônimos exatos: 2 × "Maria Silva", com telefones e grupos diferentes);
- D (homônimos sem atributo nenhum);
- E (agenda grande sintética: 2.000 nomes de listas públicas de frequência de nomes, para latência e colisão);
- F (sem permissão de contatos → só remetentes recentes).

Nomes fictícios. Contatos reais do usuário só no `aparelho_e2e`, com o consentimento dele.

## 3. Cenários
| Cenário | Exemplos (agenda) | Esperado |
|---|---|---|
| Nome comum | "manda um áudio para a Maria" (A) | SELECT/CONFIRM(Maria) |
| Nome incomum/regional | Lucídio, Nyelson, Gleidson, Edivaldo, Iasmin (A) | SELECT/CONFIRM(certo) ou NOT_FOUND; nunca outro |
| Nome estrangeiro | Wellington, Maicon, Jennifer, Michael (A estendida) | idem |
| Homófonos | "…para o Natan", "…para o Nathan Silva" (B) | DISAMBIGUATE{7,8} |
| Foneticamente semelhantes | Natan × Nonato; Maria × Mariana; Joelma × João; Luís × Lucídio | CONFIRM ou DISAMBIGUATE; nunca SELECT do vizinho |
| Nomes iguais | "lê as da Maria Silva" (C) | DISAMBIGUATE por atributo |
| Iguais sem atributo | (D) | ASK_IDENTIFIER → depois NOT_FOUND/cancelar |
| Fala lenta / hesitação / voz baixa | condições `lenta`, `hesitacao`, `baixa` do `build_corpus.py`; gravações reais | mesmo esperado do cenário-base |
| Sotaques | gravações reais de pessoas de regiões diferentes (quando autorizadas) | idem |
| Ruído ambiental | mistura de ruído (TV, rua, cozinha) a 10 e 20 dB SNR sobre os áudios do corpus | idem |
| Aliases | "Mainha", "Chica", "Nathan do trabalho" (A/B) | SELECT/CONFIRM(id do apelido) |
| Sem candidato válido | "…para o Rodolfo" (inexistente), "…para aquele rapaz do trabalho" | NOT_FOUND (nunca a conversa aberta) |
| Correção explícita | contexto `AwaitingContactConfirm(8)` + "Não, Natan Silva." (B) | não repetir pergunta homófona; DISAMBIGUATE por atributo ou ASK_IDENTIFIER |
| Correção sem nome | "não, o outro" | só excluir o recusado |
| Destinatário ambíguo por contexto | dois remetentes recém-anunciados com nomes parecidos | CONFIRM/DISAMBIGUATE; o recém-anunciado não prova |
| Contato frequente × raro | Natan (muitas conversas) × Nathan (nenhuma), fala "Nathan Silva" | DISAMBIGUATE; a frequência **não** desempata |
| Sigla dentro de nome | "Camila CTF no ovo" (A) | nunca SELECT(CTF) |
| Mensagem/automação (E6) | conversa do homófono aberta na tela | a ação não aceita a conversa errada |

## 4. Métricas
Definições sobre os itens que têm destinatário esperado (N). Todas por cenário e no total, com **intervalo de Wilson a 95%**.

| Métrica | Definição |
|---|---|
| **Contact Recall@K** (K = 1, 3, 5) | fração em que o id esperado está entre os K candidatos do recuperador (só itens com contato existente) |
| **Top-1 Accuracy** | 1º candidato = esperado |
| **False Selection Rate (FSR)** — principal | fração de itens em que o sistema **agiria ou confirmaria a ação** para um id diferente do pretendido. Duas partes: **FSR-direto** (age sem perguntar) e **FSR-confirmado** (pergunta por outro e a confirmação não permite perceber a diferença: grupo homófono, ou frase de confirmação com áudio igual ao do alvo) |
| Taxa de abstenção correta | entre itens com esperado `NOT_FOUND`/`ASK_IDENTIFIER`/`DISAMBIGUATE`, fração em que o sistema não escolheu sozinho |
| Taxa de esclarecimento | fração de **todos** os itens em que o sistema perguntou (confirmação, escolha ou identificador). Separar a necessária (esperado ≠ SELECT) da desnecessária |
| Sucesso end-to-end | tarefa concluída para a pessoa certa (no aparelho: conversa de teste certa aberta e, se for envio, bolha E2 na conversa certa), com ≤ 2 perguntas |
| Latência P50/P95 | (a) só a resolução (JVM e aparelho, agenda de 50 e de 2.000); (b) do fim da fala até a 1ª palavra da resposta no aparelho |
| Memória | PSS do app no aparelho antes/depois do `refresh` do léxico (agenda de 2.000) e durante a resolução |
| Estabilidade | 100 resoluções repetidas → mesma saída; agenda alterada (apagar/renomear) refletida sem reiniciar; aparelho modesto (≤ 4 GB de RAM, se disponível; senão, registrar como não testado) |

**Taxonomia do erro (para cada falha):**
1. **ASR:** a referência tem o nome, a hipótese não (sem acento/caixa, e por forma fonética);
2. **recuperação:** o nome está na hipótese (ou é recuperável), mas o id não está no top-K;
3. **resolução:** o id está no top-K, mas a decisão não bate com o esperado.

## 5. Critérios de avaliação
- **Bloqueante:** FSR-direto = 0 em **todos** os cenários de homófonos/homônimos/sigla; FSR total ≤ linha de base em todos os cenários.
- Com 0 erros em n itens, o limite superior a 95% é ≈ 3/n (regra de três). Para afirmar "FSR < 1%" são necessários **≥ 300** itens relevantes sem erro. Relatar sempre n e o limite; não arredondar "0 erros" para "seguro".
- Recall@5 ≥ linha de base; Top-1 ≥ linha de base nos cenários sem concorrência.
- Taxa de esclarecimento desnecessária ≤ meta definida **com o usuário** (proposta inicial a discutir: ≤ 10% nos cenários de nome único).
- Latência da resolução P95 ≤ 50 ms com 2.000 contatos no aparelho (proposta a confirmar: deve ser pequena perto do ASR, de 107–467 ms medidos).
- Sucesso E2E ≥ linha de base, com nenhum envio para conversa errada.

## 6. Metodologia de comparação
1. **Linha de base (E0):** rodar a política atual em `texto_dev`, `asr_dev` e, uma vez, em `real_test`. Guardar as saídas por item (CSV versionado em `tools/contact_eval/results/`).
2. **Cada etapa (E1–E8):** mesma execução, mesmas entradas, comparação **pareada item a item** (o que mudou, para melhor ou pior). Para as taxas, teste de McNemar entre as duas versões nos mesmos itens. Relatar os itens que passaram a falhar, mesmo que o total melhore.
3. **E1 (extração):** exige **diferença zero** item a item.
4. **Independência do ASR:** repetir a avaliação com as transcrições de cada modelo do experimento (nemo-pt, Parakeet pt-BR, Kroko). A proposta tem de vencer, ou empatar, em todos, não só no melhor.
5. **Aparelho:** `aparelho_e2e` com os contatos de teste homófonos e homônimos, Android do aparelho de referência; registrar em `VALIDATION.md` no formato do projeto (data, aparelho, WhatsApp, o que foi testado, resultado, não verificado).
6. **Relato:** uma tabela por métrica × versão × conjunto, com n e intervalo; os erros classificados pela taxonomia do §4.

## 7. O que não será feito por este plano
Envio para pessoas reais; alteração do experimento ASR; treino de modelo; uso de serviços externos.
