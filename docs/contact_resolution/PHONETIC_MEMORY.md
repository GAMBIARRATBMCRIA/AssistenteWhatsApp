# PHONETIC_MEMORY — memória fonética individual (adaptação lexical pós-ASR)
Implementado em 2026-12-17 (pedido do usuário em `prompt.md`; TD-22; commit `07b95a5`). Este é o documento **técnico específico** da memória fonética; os demais documentos o referenciam e **não o duplicam**: [arquitetura](CONTACT_RESOLUTION_ARCHITECTURE.md) (§2.5 camadas e garantias; §10 critérios da E8) · [plano](CONTACT_RESOLUTION_REFACTORING_PLAN.md) (a memória **antecipa parte da E8**, por decisão do usuário; estado por etapa) · [pesquisa](CONTACT_RESOLUTION_RESEARCH_MATRIX.md) (técnica e nível de evidência) · [testes](CONTACT_RESOLUTION_TEST_PLAN.md) (§0 estado real dos testes; §3.4 cenários e pendências).
Legenda: **[C]** lido no código · **[M]** medido (testes JVM desta entrega; **não** é medição com ASR nem com aparelho) · **[N]** não verificado em aparelho.

## 0. Estado (2026-12-17)
| Item | Estado | Observação |
|---|---|---|
| Recuperação por variante validada (`scoreLearned`, nota < 0,9) e ordem por uso (< 0,99) | **Implementado** (JVM) | `PhoneticVariantMatchingTest` (12) |
| Política de aprendizado (OBSERVED/VALIDATED/SUSPENDED; correção, confirmação, refazer, recusa) | **Implementado** (JVM) | `PhoneticMemoryTest` (24) + 8 em `DialogManagerTest` |
| Trava: candidato aprendido nunca vira ação direta (`!top.learned` + teto 0,9) | **Implementado** (JVM) | migra para o `ContactResolver` na E1 |
| Persistência Room v2 (`phonetic_variant`, `phonetic_event`, `contact_usage`; `MIGRATION_1_2`) | **Implementado** no código; **Pendente de validação** | só o SQL foi conferido contra os esquemas exportados (Python); `MigrationTest` **não executado**; `RoomPhoneticStore` nunca executado com Room |
| Comportamento em aparelho, com fala real | **Pendente de validação** | nada foi executado no aparelho |
| Ver/apagar variantes pelo usuário (tela ou voz); apagar ao remover contato | **Planejado** (pendente da E8) | só `all()`/`clear()` na API |
| Medição de ganho sem aumentar a seleção incorreta | **Planejado** (depende de E0/E5) | ganho **não demonstrado** |
| Exclusão por grupos HOMONYM/HOMOPHONE; identidade da agenda; evidência de destino (V3) | **Planejado** (E3, E2, E6) | a memória usa regras de recusa no lugar dos grupos |
| E8 como um todo | **Parcialmente implementada** | **não** concluída (arquitetura §10; plano E8) |

## 1. Decisão e escopo
- O ASR segue intocado (nemo-pt, sem hotwords, sem viés de contatos). A memória é uma camada **depois** da transcrição: ela só ajuda `ContactMatcher` a **recuperar e ordenar** candidatos. A transcrição bruta não é alterada (o texto que o usuário disse continua sendo o do ASR).
- **Não decide identidade e não autoriza envio.** A decisão continua no `DialogManager.resolve` (ainda não extraído para `ContactResolver`, E1 não foi feita [C]). Quando o `ContactResolver` for extraído, a trava abaixo (§5, regra 6) vai junto com a política.
- Fora do escopo (não feito de propósito): fine-tuning acústico, hotwords, tela de gerenciamento das variantes, identidade estável da agenda (`LOOKUP_KEY`, E2), grupos de homônimos/homófonos (E3), evidência técnica do destino (E6).

## 2. O que já existia e o que faltava [C]
| Existia | Faltava |
|---|---|
| `Phonetics.key` (esqueleto de consoantes), similaridade de Levenshtein, siglas faladas, trechos de 1–3 tokens (`find`), "ã" final = "an", preferência por nome recém-anunciado | memória por usuário; qualquer escrita de aprendizado (`alias.source = LEARNED`, tabelas `phrase`/`correction` nunca eram lidas); uso de contatos; origem/prova de cada resposta do usuário |
| `AwaitingContactConfirm` ("Você quis dizer X?"), `correctContact` ("Não, X"), `rejected`, `AwaitingChoice` | ligar essas respostas a uma associação (forma ouvida → contato) |
| id interno `contact.id` (Room), estável enquanto a linha existe | id da agenda (`LOOKUP_KEY`): a linha nunca é removida nem atualizada na renomeação (#2 da arquitetura) |

Medições do matcher atual [M] (`PhoneticVariantMatchingTest`, caracterização): "Neelsen", "Nelson", "Nilson", "Nelsom", "Nel son", "Ni elson" já chegam a "Nyelson" (esqueleto `nlsn`, 0,8 → pergunta). **"Nee else" não chega por nenhuma regra segura** (compacto 0,43; esqueleto `nls` × `nlsn` 0,75, abaixo do mínimo de 5 letras da rota por esqueleto). Esse é o caso que só a memória individual resolve. O esqueleto também faz Nelson/Nilson/Neelsen/Nyelson colidirem: o que os distingue é um nome exato cadastrado, não a fonética.
**Nenhuma tolerância global foi ampliada.** A combinação de tokens já existia (`key` ignora espaços); a comparação por sequência de tokens entrou **só** para variantes aprendidas (`scoreLearned`, insensível à segmentação).

## 3. Arquitetura
Separação das cinco camadas (tabela completa na [arquitetura §2.5](CONTACT_RESOLUTION_ARCHITECTURE.md)): (1) ASR → transcrição original, preservada; (2) adaptação lexical contextual (esta memória) compara com variantes aprendidas e **não** reescreve a transcrição; (3) `ContactMatcher` recupera/ordena; (4) `DialogManager.resolve` (futuro `ContactResolver`) decide; (5) validação técnica do destino, **obrigatória e ainda inexistente** (E2/E6). Frequência/recência são auxiliares; variante aprendida não autoriza envio; homófonos verdadeiros exigem evidência adicional; correção explícita invalida a associação.
```
ASR (texto bruto) → RuleBasedInterpreter → ContactMatcher ──(nome cadastrado | variante validada)──► candidatos
                                              ▲ PersonalSignals (nlu)          │ ContactCandidate(score, learned)
                                              │                                ▼
                                       PhoneticMemory (personalization) ◄── DialogManager.resolve (decide) ── gateway
                                              ▲   PhoneticLearning (porta)         ▲ respostas do usuário: sim / não / "não, X" / refazer
                                              └────────────────────────────────────┘
```
| Peça | Pacote | Papel |
|---|---|---|
| `ContactCandidate.learned` | `core` | marca que o score veio de variante aprendida (contrato aditivo, valor padrão `false`) |
| `PersonalSignals`, `LearnedVariant` | `nlu` | leitura: variantes **validadas** e uso do contato. `PersonalSignals.NONE` = comportamento antigo |
| `ContactMatcher` | `nlu` | `scoreLearned` (0,88 exato / 0,80 quase), ordem por uso só abaixo de 0,99 |
| `PhoneticMemory`, `PhoneticLearning`, `PhoneticStore`/`RoomPhoneticStore` | `personalization` | política, estado, persistência |
| `phonetic_variant`, `phonetic_event`, `contact_usage` | `data` (Room v1 → v2, migração aditiva) | dados; sem texto de mensagem; local; sem rede |
| ganchos | `DialogManager` | só **informa** respostas do usuário; trava `!top.learned` em `resolve` |

Campos de `phonetic_variant` (cada um do §2 do pedido): `contactId` + `registeredName/Key` (id e nome cadastrado), `rawHeard` (transcrição bruta), `heardKey`/`compactKey` (forma/segmentação), `origin` (primeira evidência) e eventos com `intent` (contexto), `status` + contadores `confirmations/corrections/retries/episodes` (confiabilidade e observações), `lastUsedAt`/`uses`, `rejections` + `phonetic_event` (histórico de correções e invalidações).

## 4. Quando aprende (política) [M: PhoneticMemoryTest, PhoneticLearningDialog em DialogManagerTest]
Nunca é evidência: ASR ter escrito algo, contato selecionado, mensagem enviada, ausência de reclamação, **aceitar uma proposta que veio da própria variante** (anti auto-reforço: vira só `uses++`).

| Resposta do usuário | Vira | Efeito |
|---|---|---|
| "Não, Y" a "Você quis dizer X?", com Y identificado **sem a memória** (nota ≥ 0,9, não aprendido, sem empate < 0,1) | `CORRECTED_TO` (correção explícita) | **VALIDADA** de uma vez; e a associação (fala → X) é suspensa |
| "Sim" a uma proposta **do matcher base**; escolha entre duas opções | `CONFIRMED` | prova fraca |
| Refez o **mesmo pedido** ≤ 60 s depois de "Não achei X" e resolveu Y *(no código: mesma **intenção** + nome falado diferente; o **conteúdo** da mensagem não é comparado nem guardado: limite no §9, item 8)* | `RETRY_RESOLVED` | prova fraca |
| "Não" a X | `DENIED` | suspende (fala → X), zera provas, `rejections++` |

- Prova fraca (confirmação/refazer) só valida com **≥ 2 ocasiões independentes** (≥ 1 h entre elas) e sem recusa no meio. Antes disso a linha é `OBSERVED`: **inerte** (não aparece em `PersonalSignals.variants()`). Observação sem prova nova por 60 dias caduca.
- `SUSPENDED` sai da recuperação (mesmo muito usada) e só volta com prova **nova** (contadores zerados; a recusa fica no histórico).
- Recusas de forma (nunca vira variante): contato ≤ 0 (conversa própria, remetente fora da agenda, demonstração); forma > 3 palavras, < 4 letras ou com dígito; palavra comum fora do nome do contato; **forma que já é nome/apelido/sigla de qualquer contato**; **forma que é só pedaço de nome** ("natan", "silva": senão "o que o usuário mais escolhe" desempataria homônimos); forma implausível para o contato (similaridade < 0,6 por grafia ou esqueleto: "mudei de ideia" ≠ pronúncia); forma já validada para **outro** contato.
- Renomeação: a variante só vale com o `registeredKey` igual ao nome atual; nova prova depois de renomear recomeça a linha sem herdar provas.
- Os limiares (2 ocasiões, 1 h, 0,6, 60 dias) são **valores iniciais**, sem calibração com dados (E5); estão em constantes de `PhoneticMemory`.

## 5. Regras de segurança do §7, como são garantidas
| # | Regra | Garantia | Teste |
|---|---|---|---|
| 1 | Homófonos não se diferenciam pela pronúncia | grafia de outro contato nunca vira variante; nada de memória escolhe entre Natan/Nathan Silva | `homophonesAreNeverSeparatedByLearning` |
| 2 | Frequência/recência/memória não provam identidade | uso só ordena **abaixo de 0,99**; variante só entra com nota < 0,9 | `usage_*`, `phonetic_usageOnlyReordersTheQuestion_neverTheDecision` |
| 3 | Indistinguíveis → pedir identificador ou cancelar | regra inalterada (`AwaitingChoice`, 2 tentativas): candidato aprendido a < 0,1 de outro continua virando pergunta de escolha. **[N]** sem teste próprio do cruzamento "aprendido × candidato próximo" | testes antigos de ambiguidade, sem mudança |
| 4 | Repetir o nome não é prova | repetir **não** valida (mesma ocasião não soma; só refazer após "Não achei" ou correção contam) | `confirmationsInTheSameEpisode_doNotValidate` |
| 5 | Correção explícita invalida e exige nova resolução | `correctContact` suspende a associação recusada e continua a resolução existente | `phonetic_explicitCorrection_*` |
| 6 | Variante nunca autoriza envio | nota < 0,9 **e** `!top.learned` em `resolve`: sempre "Você quis dizer X?" e depois a confirmação final | `phonetic_retriesTeachASplitForm_*`, `safetyConstants_*` |
| 7 | Validações técnicas de destino | nada alterado no gateway/`ChatOpener` | — |
| 8 | Não anunciar sucesso sem evidência | nada alterado | — |

Mutação (apliquei e vi pelo menos um teste quebrar): remover trava **e** teto, `OBSERVED` visível, aceitar proposta própria como prova, aprender pedaço de nome, aprender nome cadastrado, uso desempatando exatos, refazer outra intenção, renomeado ainda valendo, correção sem independência, correção sem critério de empate. Remover só a trava ou só o teto **não** quebra (de propósito: são duas defesas para a regra 6). Uma mutação (correção sem independência) sobreviveu na primeira rodada e ganhou teste.

## 6. Frequência
`contact_usage` guarda `weight` e `updatedAt`; o valor atual é `weight × 0,5^(Δt / 30 dias)` e cada identificação **aceita** soma 1 (`DialogManager.identified`). Só ordena candidatos com **score igual e < 0,99** (ex.: 4 "Natan …" a 0,9: decide quais 3 entram e a ordem da pergunta). Nunca muda a nota, nunca decide `One/Ambiguous/Uncertain`, nunca desempata grafia exata (homônimos ficam na ordem da agenda, como antes).

## 7. Impacto
- **Resolução**: `ContactMatcher.resolve` (variantes, ordem), `DialogManager.resolve` (trava). Sem variantes e sem uso, a saída é idêntica à antiga (`withoutSignals_theMatcherIsExactlyTheOldOne`; golden 220/220, `NameMatchingTest` e 53 testes antigos sem alteração).
- **Diálogo**: seis ganchos (`confirm`, `deny`, `correctContact`, `receiveChoice`, `identified`, `missed`); nenhuma frase, estado ou fluxo novo.
- **Envio**: nenhum.
- **Banco**: v2 aditiva (`MIGRATION_1_2`); `fallbackToDestructiveMigration` não é usado. **[N]** a migração não foi executada em aparelho.

## 8. ASR e corpus de benchmark (§8 do pedido)
- Nada do ASR foi alterado (modelo, hotwords, `RecognizerPool`, `voice/bench`).
- Reaproveitar as gravações para fine-tuning futuro: **não estão aptas hoje** (investigado só pelos documentos; os WAV não estão neste checkout, `models/` é ignorado e a cópia local está vazia):
  - 66 gravações reais ao todo (30 `real_dev` + 36 `real_final`, estas de 2,0–3,6 s), **uma voz**, da ordem de poucos minutos de áudio — muito pouco para ajustar um FastConformer e sem diversidade de voz;
  - `real_final` está **reservado** para a avaliação final e não pode treinar sem perder esse papel; `real_dev` já foi usado para escolher modelo (TD-04), não é independente;
  - as "transcrições de referência" são o **texto-alvo da frase** (`manifest.tsv`), não transcrição verificada do que foi dito; o próprio `ASR_TEST_CORPUS.md` registra rótulos com lacunas em `real_dev`;
  - 288 sintéticas (Piper) servem para tendências, não como fala humana;
  - foram gravadas pelo próprio usuário para benchmark; não há registro de consentimento para treino.
  Para treino futuro seria preciso um conjunto novo: várias vozes com consentimento específico, transcrição verificada palavra a palavra, divisão treino/dev/teste fixa e ferramenta de treino no PC (NeMo), com a mesma restrição offline do app.
- Hotwords: o resultado do Parakeet pt-BR (nomes 72% → 82%, seleção incorreta direta 1 → 6; **N2, medido no PC**, não no aparelho) justifica manter a memória **depois** do ASR e a trava de confirmação; esta entrega não depende de hotwords. Que a memória **reduza** erros de reconhecimento é **hipótese** (não medida); o que está verificado é só que ela não cria ação direta (JVM).
- **Decisão mantida:** o ASR continua sem alterações. Fine-tuning acústico é **possibilidade futura, separada**, que não faz parte desta entrega nem da arquitetura; depende do corpus novo descrito acima.

## 9. Limites e pendências
1. **Não validado no aparelho** (nem migração do Room, nem fala real). Antes de confiar: o usuário usa algumas semanas e se observa se há "Você quis dizer X?" indevidos; `phonetic_event` guarda o histórico.
2. A evidência vem só do **diálogo** (respostas do usuário). "Identificação independente e tecnicamente validada" (E6b/V3: abrir pelo número) ainda não existe; quando existir entra como nova fonte em `PhoneticEvidence`.
3. Um "sim" dado a uma pergunta mal ouvida (X × X' falados igual pelo TTS) é prova fraca, por isso exige 2 ocasiões; homônimos/homófonos já estão excluídos (§4), mas a **exclusão por grupos** (E3) ainda não existe para contatos de nome diferente porém falados igual.
4. Variante é por **referência inteira** ouvida (até 3 palavras), não por parte do nome: "nee else" e "nee else silva" são linhas diferentes.
5. Nome exato de outro contato ainda vence (nota 1,0 = ação direta): falha pré-existente #5 (E3/E6), que a memória não resolve nem agrava.
6. Sem tela para ver/apagar variantes. `PhoneticMemory.clear()` e `all()` existem; a UI fica para depois.
7. Remetentes fora da agenda (`RecentSenderLexicon`), conversa própria e modo demonstração não aprendem (ids ≤ 0).
8. **"Refazer o pedido" compara só a intenção** (+ janela de 60 s + nome falado diferente), não o conteúdo: um pedido novo de mesma intenção e conteúdo diferente, com um nome parecido, pode ser lido como "refazer" [C `DialogManager.identified`]. Mitigam: plausibilidade (similaridade ≥ 0,6), ≥ 2 ocasiões independentes e a confirmação sempre exigida. **Sem teste desse caso** (plano de testes, §3.4 P5).
9. **Contato removido, mesclado ou separado:** destino das variantes **não definido** e sem teste; apagar ao remover contato não existe (não há FK/cascata nas tabelas `phonetic_*`). Hoje o importador nunca remove nem renomeia a linha do contato (arquitetura §2.3 #2), então o caso real nem chega a ocorrer; vira requisito da E2 (plano, E2).
10. **Carga em segundo plano:** `AppGraph` chama `PhoneticMemory.load()` em `appScope.launch`, sem esperar; até terminar, o matcher age como antes (comentário em `AppGraph`; `variants()` não tem variantes carregadas). Sem teste de corrida e sem medição do tempo de carga.
11. **Ausência de falhas ≠ garantia:** 0 falhas nos testes e as 10 mutações pegas mostram que as expectativas escritas passam e que elas detectam aquelas alterações; não demonstram segurança em uso real. Cenários pendentes: [plano de testes §3.4](CONTACT_RESOLUTION_TEST_PLAN.md) (P1–P10).
