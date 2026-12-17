# CONTACT_RESOLUTION_TEST_PLAN — corpus, cenários, métricas e comparação (v2.1)
Base: [arquitetura](CONTACT_RESOLUTION_ARCHITECTURE.md) · [plano](CONTACT_RESOLUTION_REFACTORING_PLAN.md). Reaproveita o corpus e as ferramentas do experimento ASR **sem alterá-los**; cópias e extensões ficam em `tools/contact_eval/`.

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
| Frequente × raro | Natan (muitas conversas) × Nathan; fala "Nathan Silva" | DISAMBIGUATE; a frequência não desempata |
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

## 4. Métricas
Todas **por estrato** (§5) e no total, com n e intervalo de Wilson a 95%.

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
1. **E0:** política atual no dev e na validação; saídas por item versionadas em `tools/contact_eval/results/`.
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
- **Decisões que dependem deste teste:** Q4, Q5, Q8, Q9 e Q11 da arquitetura (ação sem número; ler × pedir os dígitos; meta de esclarecimento; efeito de leitura; limite e ordem de candidatos).
- **Ética e dados:** sem gravação de vídeo; áudio só com consentimento; contatos fictícios; nenhum dado real do participante.

## 8. Fora do escopo
Envio para pessoas reais; alteração do experimento ASR; treino de modelo; serviços externos.
