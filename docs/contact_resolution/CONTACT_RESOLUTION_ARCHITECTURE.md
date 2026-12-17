# CONTACT_RESOLUTION_ARCHITECTURE — identificação de contatos no AssistenteZap
Análise de 2026-12-17 (pedido em `prompt.md` da raiz). **Nada foi implementado.** Plano: [CONTACT_RESOLUTION_REFACTORING_PLAN.md](CONTACT_RESOLUTION_REFACTORING_PLAN.md) · pesquisa: [CONTACT_RESOLUTION_RESEARCH_MATRIX.md](CONTACT_RESOLUTION_RESEARCH_MATRIX.md) · testes: [CONTACT_RESOLUTION_TEST_PLAN.md](CONTACT_RESOLUTION_TEST_PLAN.md).

Legenda de evidência: **[C]** lido no código (HEAD `2f1e62f`) · **[M]** medido nesta análise ou no experimento ASR de 2026-12-16/17 (`docs/TESTES OUTROS MODELOS/`) · **[API]** verificado na API Kotlin do AAR `sherpa-onnx-1.13.8` (`javap`) · **[DOC]** documentação externa · **[H]** hipótese, ainda não medida.

---

## 1. Resumo
- O casamento texto → contato (`ContactMatcher`) resolve bem o caso comum e já tem soluções úteis para pt-BR: "ã" final = "an", siglas faladas e palavras comuns dentro do nome. Ele deve ser **preservado e estendido**, não substituído.
- Os riscos de destinatário errado **não estão principalmente no ASR**. Eles estão em três decisões do código:
  1. **Identidade = nome em texto.** A importação descarta contatos com o mesmo nome normalizado. O WhatsApp é aberto por nome com casamento aproximado (≥ 0,85 ou prefixo). O id interno não chega à camada que age **[C]**.
  2. **Grafia exata = certeza.** O score 1,00 para a grafia exata faz o diálogo agir sem perguntar, mesmo quando existe um contato homófono. A confirmação falada repete só o nome, e o TTS pronuncia os dois igual **[C][M]**.
  3. **Correção = troca de grafia.** "Não, Natan Silva" exclui só o id recusado e resolve de novo pelo texto. Se a nova fala tem a mesma pronúncia, o usuário não tem como perceber a troca **[C]**.
- Proposta: **endurecimento incremental com dois componentes novos e pequenos**, ambos Kotlin puro:
  - `ContactResolver`, a política de decisão extraída do `DialogManager`;
  - grupos de homófonos e homônimos no léxico.
  Além disso, o léxico passa a guardar uma **identidade estável**, e a desambiguação passa a usar atributos que diferenciam. Recursos do ASR (hotwords, confiança) entram como evidência **opcional**, depois do benchmark de ASR.

---

## 2. Diagnóstico da arquitetura atual
### 2.1 Fluxo real, da fala ao destinatário
```mermaid
flowchart LR
  MIC[AudioCapture] --> VAD[Silero VAD + Endpointer]
  VAD --> ASR["SherpaSpeechRecognizer<br/>(nemo-pt CTC, 1 hipótese,<br/>Utterance.confidence = null)"]
  ASR -->|texto| DM[DialogManager.handleText]
  DM --> RBI[RuleBasedInterpreter]
  RBI -->|"ContactMatcher.find<br/>(trechos 1–3 tokens)"| CM[ContactMatcher]
  CM -->|"até 3 ContactCandidate(id, score)"| RBI
  RBI -->|"Interpretation.entities.contact"| DM
  DM -->|"resolve(): One / Ambiguous / Uncertain / NotFound<br/>(privado, constantes fixas)"| DEC{decisão}
  DEC -->|One| ACT["ação com ResolvedContact(id, NOME)"]
  DEC -->|Uncertain| CONF["'Você quis dizer NOME?'"]
  DEC -->|Ambiguous| CH["'NOME1 ou NOME2?'"]
  ACT --> GW["WhatsAppGateway.openChat/reply/startRecording(contactName)"]
  GW --> CO["ChatOpener: notificação → wa.me pelo telefone achado por NOME → busca por NOME<br/>sucesso = título 'parecido' (nameMatches ≥ 0,85 ou prefixo)"]
  LEX["CompositeLexicon = PersonalizationRepository (contatos + apelidos)<br/>+ RecentSenderLexicon + DemoLexicon"] --> CM
  CS[ConversationScreen] -->|"importSystemContacts()"| LEX
```

### 2.2 Componentes que existem, e o que fazem de fato
| Componente | Arquivo | Responsabilidade real | Avaliação |
|---|---|---|---|
| `Normalizer` | `nlu/Normalizer.kt` | caixa, acento, coloquialismos ("pra" → "para"), hesitações, **"ã" final → "an"** | Bom. Manter. |
| `Phonetics` | `nlu/Phonetics.kt` | Levenshtein; `key()` = esqueleto de consoantes (descarta **todas** as vogais não iniciais, funde surda/sonora, colapsa repetidas) | Agressivo demais: "nata" e "nonato" dão a mesma chave `nt`, que já causou um erro real (PHASE_08) **[C]**. Não tem pronúncias múltiplas nem distância ponderada. |
| `ContactMatcher` | `nlu/ContactMatcher.kt` | recuperação **e** pontuação. Score único em [0,1] por regras: exato 1,0; primeiro nome 0,9; sobrenome sozinho 0,72; chave fonética igual 0,8; similaridade × 0,85; esqueleto ≥ 0,85 × 0,85. Devolve top-3 ≥ 0,6. Siglas faladas geradas do nome. `find` testa trechos de 1–3 tokens. | O núcleo útil. Problema: o score mistura evidências diferentes (grafia, som, parcialidade) num número só, sem calibração, e o top-3 corta o recall cedo. |
| `RuleBasedInterpreter` | `nlu/RuleBasedInterpreter.kt` | extrai o trecho do nome por preposição/verbo, `unmatchedName` (nome falado e desconhecido) e `fixAsrVariants` | Bom isolamento: não decide destinatário. |
| Decisão de destinatário | `dialog/DialogManager.kt` `resolve()`, `announced()`, `correctContact()`, `receiveChoice()`, `withChosen()`, `rejected` | política (0,7 / 0,9 / 0,99 / gap 0,1), preferência por nome recém-anunciado, correção "Não, X", escolha entre 2 | Está **embutida** num arquivo de 748 linhas, é privada e não testável isoladamente. O harness do experimento ASR teve de **duplicar** a regra (`AsrBenchNluHarness`). |
| `PersonalizationRepository` | `personalization/PersonalizationRepository.kt` | importa `DISPLAY_NAME` dos contatos; apelidos EXPLICIT; snapshot em memória | Ver §2.3, problemas 1, 2, 7 e 8. |
| `CompositeLexicon` | idem | junta as fontes por `flatMap` | Aproveitável como está. |
| `RecentSenderLexicon` | `personalization/RecentSenderLexicon.kt` | remetentes das notificações fora da agenda, com ids sintéticos ≤ −1000 | Útil. A identidade dele também é só o nome. |
| `AliasEntity` / `CorrectionEntity` | `data/Entities.kt` | `alias(source EXPLICIT/LEARNED, confidence)`; `correction(heard, meant, kind)` | LEARNED nunca é escrito. A tabela `correction` só recebe `kind = "ALIAS"`, guarda **nomes, não ids**, e nunca é lida **[C]**. |
| `ContactPhoneLookup` | `personalization/ContactPhoneLookup.kt` | telefone pelo **nome** exato normalizado; devolve o **primeiro** | Com homônimos, escolhe um telefone de forma arbitrária **[C]**. |
| `ChatOpener` + `NodeFinder.nameMatches` | `whatsapp/ChatOpener.kt`, `accessibility/NodeFinder.kt` | abre e confere a conversa pelo **título** | Aceita prefixo e similaridade ≥ 0,85. "natan silva" × "nathan silva" = 0,92, então aceita a conversa do homófono **[C]**. |
| `AppGraph` | `di/AppGraph.kt` | monta `CompositeLexicon(personalization, recentSenders, demo)` e um `ContactMatcher` único | OK. |

### 2.3 Problemas encontrados no código real
| # | Problema | Evidência | Consequência |
|---|---|---|---|
| 1 | `importSystemContacts` **ignora contato com nome normalizado já existente** ("Não duplica por nome normalizado") | [C] `PersonalizationRepository.kt` | Dois "Maria Silva" viram um só. O sistema nem sabe que há ambiguidade. |
| 2 | Só `DISPLAY_NAME` é importado: sem `_ID`/`LOOKUP_KEY`, telefone, apelido da agenda, empresa ou grupos. Contatos apagados ou renomeados nunca saem; renomeado vira entrada duplicada | [C] | Sem atributos para diferenciar; léxico desatualizado. |
| 3 | A identidade passada para a execução é o **nome em texto** (`ResolvedContact(id, name)` → `gateway.openChat(contactName)`) | [C] `DialogManager`, `WhatsAppGateway` | O id resolvido se perde na fronteira com o WhatsApp. |
| 4 | `nameMatches` aceita prefixo e similaridade ≥ 0,85, inclusive em "conversa já aberta" | [C] `NodeFinder.kt:25-33`, `ChatOpener.kt` | Pode agir na conversa do homófono/homônimo e ainda registrar sucesso E2. |
| 5 | Grafia exata = 1,00 ≥ `EXACT_SCORE`, mesmo havendo homófono na agenda | [C] `ContactMatcher.scoreName`; [M] "Natan Silva" → ONE(7), segundo = 8 | Ação direta escolhida pela grafia. No experimento ASR, Parakeet e Kroko agiram sem perguntar em 15–16 de 16 casos homófonos. |
| 6 | Só o primeiro nome = 0,9 = "certo" | [M] "…para o Natan" → ONE(Natan Silva) 0,90; Nathan Silva 0,75 | Com dois homófonos de primeiro nome, a diferença de 0,15 vem só da grafia (`natan` × `nathan`). |
| 7 | O léxico só é populado quando a `ConversationScreen` abre (`LaunchedEffect` → `importSystemContacts`) | [C] `ConversationScreen.kt:43,52` | O léxico depende de uma tela (o pedido proíbe isso). |
| 8 | A tabela `correction` nunca é lida; não existe LEARNED; confirmações e recusas não são registradas | [C] | Não há aprendizado nem auditoria. Correto: ainda não há a política de segurança para aprender. |
| 9 | A confirmação e a escolha falam **só nomes**: `confirmContact(name)`, `askWhich(a, b)`, `confirmSend(name, text)`, `askRecord(name)` | [C] `Phrases.kt`; [M] o Piper gera áudio idêntico para Natan/Nathan Silva, Thaís/Taís e Maicon/Maycon | A confirmação de envio existe, mas **não diferencia** homófonos. |
| 10 | Sigla isolada casa 1,00 com o contato-sigla mesmo dentro de um nome maior ("Camila CTF no ovo" → "CTF") | [M] | Ação direta para a pessoa errada. Medido também com Parakeet. |
| 11 | Ler, tocar e abrir agem direto em `Resolution.One`. Só enviar texto e gravar áudio têm confirmação final | [C] | Privacidade: ler mensagens de outra pessoa em voz alta. Menos grave que enviar, mas real. |
| 12 | Não há medida de confiança do ASR (`Utterance.confidence = null`), N-best nem alternativas | [C][API] | Toda a evidência vem de um único texto. |
| 13 | Os limiares (0,6 / 0,7 / 0,72 / 0,75 / 0,8 / 0,85 / 0,9 / 0,99 / gap 0,1) são fixos à mão, sem calibração por corpus | [C] | Comportamento nos limites imprevisível. Não dá para estimar a taxa de seleção errada. |

### 2.4 O que já funciona e deve ser preservado
"ã/am" final = "an"; siglas faladas geradas do nome; palavras comuns que fazem parte do nome; `unmatchedName` ("Não achei X", nunca a conversa selecionada); exclusão do contato recusado (`rejected`); confirmação antes de enviar e de gravar; preferência por nome recém-anunciado **sempre com confirmação**; separação `nlu` sem Android; `LexiconProvider` como fonte síncrona. Testes que protegem isso: `NameMatchingTest`, `GoldenCorpusTest` (220 frases), `DialogManagerTest` (53), `RecentSenderLexiconTest`.

---

## 3. Capacidades reais do ASR (resumo; detalhes na matriz)
Verificado na API Kotlin do AAR 1.13.8 [API] e no experimento [M]:
- **Nenhum modelo dá N-best, lattice nem score de LM pela API Kotlin.** `OfflineRecognizerResult` = `text, tokens, timestamps, lang, emotion, event, durations`. `OnlineRecognizerResult` (streaming: Kroko) tem também `ysProbs` (probabilidade por token).
- **Hotwords** = `hotwordsFile`/`hotwordsScore` na configuração e `createStream(hotwords: String)` **por fala** (sem recarregar o modelo). A documentação do sherpa-onnx diz: só transducer + `modified_beam_search` [DOC]. Na prática:
  - Parakeet TDT: funciona [M]; o fine-tune pt-BR usa o `bpe.vocab` do v3.
  - NeMo CTC: não.
  - Kroko: transducer, mas o pacote não traz o vocabulário BPE; não testado.
  - Whisper (sherpa): não.
- **LM / shallow fusion:** `OnlineLMConfig` só para streaming. Não há LM no `OfflineRecognizerConfig` da API Kotlin.
- **CTC com grafo FST:** só `OnlineCtcFstDecoderConfig` (streaming). Para NeMo CTC offline, não há na API Kotlin.
- **Outros recursos:** `KeywordSpotter` (detecção de palavra-chave por transducer streaming; modelo próprio, compatibilidade com Kroko não verificada); `HomophoneReplacerConfig` (dicionário/regras de substituição; pensado para chinês, utilidade em pt-BR não verificada).
- **Consequência de projeto:** a resolução de contatos tem de funcionar **só com o texto**. Hotwords e confiança são evidências opcionais, conforme o modelo escolhido.

---

## 4. Alternativas arquiteturais comparadas
| | A. Endurecer no lugar | **B. Endurecer + extrair a política (escolhida)** | C. Pipeline completo de 5 componentes | D. Centrar no ASR (biasing / 2ª passagem) |
|---|---|---|---|---|
| Ideia | Corrigir regras dentro de `ContactMatcher`/`DialogManager` | Preservar o `ContactMatcher` como recuperador; criar `ContactResolver` (decisão) e grupos de homófonos no léxico; identidade estável | Lexicon, PhoneticEncoder, Retriever, Resolver e Disambiguator separados | Hotwords dos contatos, confiança e reconhecimento de nomes na 2ª passagem |
| Resolve a identidade (problemas 1–4)? | não | sim (léxico + contrato de execução) | sim | **não**: o ASR não sabe qual "Natan" é qual |
| Resolve homófonos (5, 6, 9)? | só com remendos no `DialogManager` (que já tem 748 linhas) | sim, num lugar testável | sim | **não**: homofonia é ambiguidade real, não erro acústico |
| Independente do modelo ASR | sim | sim | sim | não (só transducers) |
| Custo | baixo | médio | alto: 5 interfaces e muitos arquivos para um app de 1 módulo (contraria TD-02) | médio a alto: depende da troca de modelo; hotwords aumentaram o envio errado de 1 para 6 [M] |
| Risco de regressão | médio (lógica espalhada) | baixo (extração com testes idênticos antes de mudar) | alto | médio |

**Por que B:**
- O `ContactMatcher` já é o recuperador e o pontuador textual/fonético. Separar "Retriever" e "PhoneticEncoder" em classes novas só moveria código.
- O que falta de fato é:
  1. um **lugar único e testável para a decisão**, que hoje está privada no `DialogManager` e duplicada no harness;
  2. **identidade e atributos** no léxico;
  3. a regra de **homofonia**.
- O "Disambiguator" não justifica uma classe própria: é a parte do `ContactResolver` que escolhe atributos, mais as frases em `Phrases`.
- D entra depois, como evidência adicional, e só se o benchmark escolher um transducer.

---

## 5. Arquitetura proposta
```mermaid
flowchart TB
  subgraph personalization
    DIR["ContactDirectory (evolução do PersonalizationRepository)<br/>identidade estável, nomes, apelidos, sobrenome,<br/>atributos autorizados, origem/confiança"]
    HG["HomophoneGroups<br/>(calculado no léxico: mesmo som / mesmo nome)"]
    LOG["CorrectionLog (tabela correction estendida: eventos tipados, com ids)"]
  end
  subgraph nlu["nlu (Kotlin puro)"]
    ENC["Phonetics v2 (codificação pt-BR, variantes)"]
    CM["ContactMatcher (recuperador: top-K com evidências)"]
    RES["ContactResolver (política: Selected / NeedsDisambiguation / NoReliableCandidate)"]
  end
  ASR["SpeechRecognizer → Utterance (+ AsrEvidence opcional)"]
  DM["DialogManager (estados, frases, fluxo)"]
  GW["WhatsAppGateway (recebe ContactIdentity, não só nome)"]
  DIR --> CM
  ENC --> CM
  HG --> RES
  LOG --> RES
  ASR --> DM
  DM -->|"ContactQuery(trecho, intenção, contexto)"| RES
  RES --> CM
  RES -->|ContactDecision| DM
  DM -->|"ContactIdentity após confirmação"| GW
  DM -->|"ContactEvent (confirmou/recusou/corrigiu)"| LOG
```

### 5.1 Responsabilidades
| Componente | Novo? | Responsabilidade | Justificativa |
|---|---|---|---|
| `ContactDirectory` | **evolução** do `PersonalizationRepository` (mesmo arquivo e classe; nome conceitual) | fonte única: identidade estável (`ContactsContract` `_ID` + `LOOKUP_KEY`), nome oficial, nome normalizado, tokens (primeiro nome / sobrenomes), apelidos (EXPLICIT/LEARNED/agenda), pronúncias pessoais, atributos autorizados (rótulo/empresa da agenda, grupos do WhatsApp observados nas notificações, final do telefone), origem e confiança; atualização sem depender de tela (`ContentObserver` iniciado no `AppGraph`) | Problemas 1, 2, 7. O `LexiconProvider` continua a interface vista pelo `nlu`. |
| `HomophoneGroups` | **novo**, pequeno, dentro de `personalization` | agrupa contatos indistinguíveis **pelo ouvido**: (a) mesmo nome normalizado (homônimos); (b) mesmo código fonético v2 do nome inteiro ou do primeiro nome; (c) opcional: mesmo áudio no TTS da produção (síntese determinística, como medido) | Problemas 5, 6, 9. É um dado do léxico, recalculado quando os contatos mudam, não algo por fala. |
| `Phonetics` v2 | **evolução** | codificação pt-BR **que preserva vogais** (a tônica e a final carregam informação: "Adriano"/"Adriana", "Nata"/"Nonato"), dígrafos, nasais, "h" mudo, "th" = "t", "y" = "i", "w" = "u/v"; **várias formas** por nome (o português falado: "Luiz/Luís", sigla falada); distância ponderada (custo menor para trocas comuns do ASR, com custos estimados no corpus) | Problema 13 e o caso "nata" × "Nonato". A escolha do algoritmo exige medição (§5.3). |
| `ContactMatcher` | **preservado**, interface estendida | recuperação **com recall**: top-K maior (proposto K = 5, a medir) e **vetor de evidências** por candidato, em vez de um score opaco | Já faz o trabalho; o que muda é a saída. |
| `ContactResolver` | **novo** (extraído do `DialogManager`) | política de decisão única: aplica `rejected`, contexto anunciado, grupos de homófonos, intenção (enviar × ler) e histórico; devolve 3 resultados; escolhe **atributos diferenciadores** para a pergunta | Problema da duplicação/teste. É o único componente que decide. |
| `CorrectionLog` | **evolução** da tabela `correction` | registra eventos tipados com **ids** (forma ouvida, contato oferecido, decisão do usuário) | Problema 8. Base do aprendizado controlado. |
| `WhatsAppGateway` (contrato) | **evolução** (fase separada, mexe no fluxo de envio) | recebe `ContactIdentity` (id + telefone/chave da conversa); abre por telefone/chave; confere o título **exato** e, havendo homônimo, não aceita só o título | Problemas 3 e 4. |

### 5.2 Contratos sugeridos (Kotlin, ilustrativos)
```kotlin
// personalization → nlu (estende LexiconEntry sem quebrar quem só usa nome/apelidos)
data class LexiconEntry(
    val contactId: Long,                 // id interno estável
    val displayName: String,
    val aliases: List<String> = emptyList(),
    val identity: ContactIdentity? = null,
    val nameParts: NameParts? = null,    // primeiro nome, sobrenomes (derivado)
    val attributes: List<ContactAttribute> = emptyList(),
    val origin: Origin = Origin.SYSTEM_CONTACTS,   // SYSTEM_CONTACTS | NOTIFICATION_SENDER | DEMO
    val homophoneGroup: Int? = null,
)
data class ContactIdentity(val systemContactId: Long?, val lookupKey: String?, val phoneE164: String?, val chatKey: String?)
data class ContactAttribute(val kind: Kind, val spoken: String, val source: Source) // Kind: NICKNAME, GROUP, ORGANIZATION, PHONE_SUFFIX, LAST_INTERACTION

// evidência por candidato (o ContactMatcher continua dono do cálculo)
data class CandidateEvidence(
    val contactId: Long,
    val matchedForm: MatchedForm,        // FULL_NAME, ALIAS, FIRST_NAME, SURNAME_ONLY, ACRONYM, PHONETIC, EDIT
    val textSim: Float, val phoneticSim: Float,
    val partial: Boolean,                // fala cobre só parte do nome
    val fromBias: Boolean = false,       // nome que apareceu porque estava nas hotwords
)

// opcional, vindo do ASR quando o modelo der (nunca inventado)
data class AsrEvidence(val tokenProbs: List<Float>? = null, val alternatives: List<String> = emptyList(), val biased: Boolean = false)

data class ContactQuery(val spoken: String, val intent: IntentType, val asr: AsrEvidence?, val announced: Set<Long>, val rejected: Set<Long>)

sealed interface ContactDecision {
    data class Selected(val contact: LexiconEntry, val needsConfirmation: Boolean, val why: List<String>) : ContactDecision
    data class NeedsDisambiguation(val options: List<LexiconEntry>, val distinguishers: Map<Long, ContactAttribute?>, val reason: Reason) : ContactDecision
    data class NoReliableCandidate(val spoken: String, val reason: Reason) : ContactDecision   // NOT_FOUND | TOO_WEAK | HOMOPHONES_NO_DISTINGUISHER
}
```
O `DialogManager` deixa de ter `resolve()`/`announced()` próprios e passa a mapear `ContactDecision` → estados existentes (`AwaitingContactConfirm`, `AwaitingChoice`, "Não achei") e a um estado novo de "pedir outro identificador".

### 5.3 Recuperação e pontuação
1. **Recuperação (recall primeiro).** Formas de cada contato: nome, apelidos, sigla falada, primeiro nome, sobrenome(s) e variantes v2. Comparações: igualdade normalizada, código fonético v2, distância de edição ponderada e trecho parcial. Mantém top-K com K escolhido pelo **Recall@K ≥ meta no corpus de desenvolvimento**.
2. **Fusão de evidências.** Trocar o score único por uma regra **ordinal e explicável**, na ordem de força da evidência:
   - apelido/nome completo exatos;
   - nome completo fonético;
   - primeiro nome exato;
   - parcial ou edição.

   Os pesos e limiares deixam de ser constantes à mão e passam a ser **calibrados**: regressão logística simples, ou tabela de decisão, ajustada no corpus de desenvolvimento, sobre as evidências e a margem 1º–2º.
   - Critério de escolha: **minimizar a seleção errada sob a restrição de taxa de esclarecimento ≤ meta**. A meta de esclarecimento é decidida pelo usuário: quanto mais perguntas, mais cansativo.
   - Sem corpus suficiente, manter as regras atuais (que já pedem confirmação abaixo de 0,9). Não inventar números.
3. **Escolha do código fonético.** Comparar no corpus (Recall@K e taxa de colisão entre contatos distintos):
   - (a) `Phonetics.key` atual;
   - (b) v2 com vogais;
   - (c) `metaphonebr` (Ipea, regras públicas, preserva a vogal final; precisa ser portado para Kotlin, sem dependência);
   - (d) só Levenshtein normalizado.

   Soundex/Metaphone originais são do inglês e ficam descartados de saída [DOC: trabalho UFSM 2017 sobre a adaptação ao pt-BR]. Escolher pelo número, não pelo nome do algoritmo.
4. **Evidência do ASR** (se existir):
   - `ysProbs` baixo no trecho do nome, ou o nome ter vindo de uma hotword (`fromBias`) → **nunca** `Selected` sem confirmação;
   - alternativas (se algum dia houver N-best) → ampliam a recuperação, não aumentam a certeza.
5. **Frequência de uso não é evidência de identidade.** Contato frequente **não** desempata homófonos nem candidatos próximos (ataque de ambiguidade acidental do §6 do pedido). No máximo, ordena as opções lidas ao usuário.

### 5.4 Política de desambiguação
```mermaid
flowchart TD
  Q[ContactQuery] --> R[ContactMatcher: top-K + evidências]
  R --> E{algum candidato?}
  E -- não --> NF["NoReliableCandidate(NOT_FOUND)<br/>'Não achei X'"]
  E -- sim --> H{top pertence a grupo de homófonos/homônimos<br/>com outro membro não recusado?}
  H -- sim --> D{há atributo que diferencia<br/>(apelido, grupo, empresa, final do telefone, última conversa)?}
  D -- sim --> ND["NeedsDisambiguation<br/>'Tenho dois Natan Silva: um do grupo Futebol e um do grupo Trabalho. Qual?'"]
  D -- não --> NO["NoReliableCandidate(HOMOPHONES_NO_DISTINGUISHER)<br/>'Tenho dois contatos com esse nome e não consigo diferenciar.<br/>Diga o apelido ou os quatro últimos números.'"]
  H -- não --> M{evidência forte e margem suficiente<br/>(limiares calibrados)?}
  M -- não, 2+ próximos --> ND2["NeedsDisambiguation (nomes diferentes de ouvido)"]
  M -- não, 1 fraco --> UC["Selected(needsConfirmation=true)<br/>'Você quis dizer X?'"]
  M -- sim --> S{intenção envia algo?}
  S -- sim --> SC["Selected(needsConfirmation=true no fim:<br/>confirmação final do envio já existente)"]
  S -- não --> SD["Selected(needsConfirmation=false) — ler/tocar/abrir"]
```
Regras (atendem ao §6 do pedido):
1. **Recusa invalida a seleção.** "Não…" coloca o contato em `rejected` e descarta o pedido de confirmação anterior. Já existe em `deny()`/`correctContact`; a regra é mantida.
2. **Correção é resolvida de novo pelo `ContactResolver` inteiro**, com a regra de homofonia. Se o nome novo é do mesmo grupo do recusado, a resposta **não pode** ser "Você quis dizer Natan Silva?" (soa igual): vai para atributos ou pede outro identificador.
3. **Atributos diferenciadores** = só os que existem para **todos** os candidatos e têm valores **diferentes e pronunciáveis de forma distinta** (checar com o mesmo critério de homofonia). Ordem proposta, a validar com usuários:
   - apelido próprio;
   - grupo do WhatsApp em comum;
   - empresa ou rótulo da agenda;
   - final do telefone (4 dígitos, lidos dígito a dígito);
   - "o que te mandou mensagem hoje".
4. **A confirmação usa o atributo**, não só o nome: "Enviar mensagem escrita para Natan, do grupo Futebol: …?".
5. **Sem atributo** → pedir outro identificador; depois de 2 tentativas, cancelar. Nunca escolher o "mais provável".
6. **Não inventar.** Só atributos com `source` real: agenda, notificações observadas ou fala do usuário. "Grupo" = grupo em que **as notificações mostraram** aquele remetente. Ainda assim, nomes iguais de remetente em grupos podem ser pessoas diferentes; isso vira atributo **fraco**, nunca prova.
7. **Contexto (recém-anunciado, conversa aberta) ordena, não prova.** Continua exigindo confirmação, como hoje.
8. **Envio sempre com confirmação final do destinatário.** Isso já existe e é mantido. Muda apenas o conteúdo da frase (atributo).

### 5.5 Correção, sequência crítica do §6
```mermaid
sequenceDiagram
  participant U as Usuário
  participant D as DialogManager
  participant R as ContactResolver
  D->>U: "Você quer enviar para Natan Silva, do grupo Futebol?"
  U->>D: "Não, Natan Silva."
  D->>R: query("Natan Silva", rejected={7})
  R->>R: top = 8 (Nathan Silva); 7 e 8 no mesmo grupo de homófonos; 7 recusado
  alt 8 tem atributo diferenciador
    R-->>D: Selected(8, needsConfirmation=true, via=GROUP "Trabalho")
    D->>U: "Então é o Natan do grupo Trabalho?"
  else sem atributo
    R-->>D: NoReliableCandidate(HOMOPHONES_NO_DISTINGUISHER)
    D->>U: "Tenho dois contatos com esse nome. Diga o apelido ou os quatro últimos números do telefone."
  end
```
Hoje, no mesmo cenário, `correctContact` excluiria o 7 e resolveria "Natan Silva" pelo texto. Daria 8 por similaridade fonética (UNCERTAIN), e a pergunta "Você quis dizer Nathan Silva?" soaria igual à anterior **[C]**.

---

## 6. Personalização e aprendizado por correção
Princípios: o que se aprende é **dado do usuário** (apelido ou pronúncia ligados a um id), nunca peso do modelo (TD-16). É reversível, visível por voz (PHASE_10 item 4c) e local.

| Situação | Como reconhecer | O que registrar | Vira apelido LEARNED? |
|---|---|---|---|
| Correção explícita de nome ("Não, o Natan", depois confirmado) | recusa + nova resolução + "sim" final | `REJECTED(heard, id_oferecido)`, `CONFIRMED(heard2, id_final)` | Só se a mesma forma ouvida levar ao mesmo id em **≥ 2 confirmações independentes**, sem nenhuma recusa no meio, e o id **não** pertencer a um grupo de homófonos |
| Variação de pronúncia/ASR estável ("Natahã" → Natan Silva, confirmado várias vezes) | forma ouvida ≠ nome, confirmações repetidas | `CONFIRMED(heard, id)` | Sim, com o mesmo critério. Mesmo assim, LEARNED **nunca** dá `Selected` sem confirmação (só aumenta o recall), até haver calibração |
| Erro pontual do ASR | uma única ocorrência | `CONFIRMED`/`REJECTED` | Não |
| Homofonia verdadeira (Natan/Nathan) | grupo de homófonos | evento + atributo usado | **Nunca**: a forma ouvida não identifica ninguém |
| Correção ambígua ("não, o outro") | sem nome novo | `REJECTED` | Não. Só exclui o id |
| Apelido explícito ("Mainha é a Ana") | `ASSIGN_ALIAS` com confirmação | EXPLICIT (já existe) | É EXPLICIT, não LEARNED |

Requisitos de dados: `correction` passa a ter `heardNormalized`, `offeredContactId`, `finalContactId`, `kind` (`CONFIRMED`/`REJECTED`/`CORRECTED`/`ALIAS`), `dialogIntent` e `createdAt`. Sem texto de mensagem. A migração do Room é aditiva.

---

## 7. Tratamento de falhas
| Falha | Comportamento |
|---|---|
| Léxico vazio (permissão de contatos negada) | "Não achei"; `RecentSenderLexicon` continua; aviso falado uma vez com instrução |
| Contato apagado entre a resolução e a ação | a ação usa `ContactIdentity`; o gateway não encontra → "Não encontrei esse contato no WhatsApp", sem cair na busca por nome aproximado |
| Dois contatos com o mesmo nome e mesmo telefone (duplicata da agenda) | tratar como **um** (mesma identidade de telefone), não como ambiguidade |
| ASR sem confiança ou alternativas | o resolver funciona só com o texto (caminho padrão) |
| Hotword "puxa" outro nome | `fromBias = true` → confirmação obrigatória |
| Usuário não responde ou responde fora do esperado | 2 tentativas → "Cancelei" (já é assim em `receiveChoice`) |

---

## 8. Justificativa das decisões
- **Por que não um pipeline de 5 classes:** o código existente já faz recuperação e pontuação no `ContactMatcher`. O que falta é decisão centralizada, identidade e homofonia. Componentes a mais custariam manutenção num app de módulo único (TD-02) sem resolver nenhum dos problemas 1–4.
- **Por que a política sai do `DialogManager`:** é a regra de segurança mais crítica do app e hoje não pode ser testada isoladamente. O experimento ASR precisou copiá-la.
- **Por que homofonia é dado do léxico e não do ASR:** nenhum modelo pode distinguir duas grafias com a mesma pronúncia. A ambiguidade está nos dados do usuário [M: Parakeet escreveu "Natan" para "Nathan" 6 de 8 vezes].
- **Por que não depender de hotwords:** só existem em transducers [DOC][API] e aumentaram a seleção errada sem uma regra de confirmação (1 → 6) [M].
- **Por que calibrar em vez de escolher limiares:** os 9 limiares atuais não têm base estatística. A métrica que importa (seleção errada) só pode ser estimada com corpus rotulado (ver o plano de testes).
- **Por que a identidade estável é pré-requisito:** sem ela, mesmo uma resolução perfeita do id pode abrir a conversa errada (problemas 3 e 4).

---

## 9. Conclusão executiva
1. **Dá para melhorar sem refatoração estrutural?** Em parte. Correções locais no `ContactMatcher` resolvem a sigla dentro do nome e a codificação fonética. A regra de homófonos poderia ser remendada no `DialogManager`. Mas dois problemas exigem mudar a estrutura:
   - a **identidade** dos contatos (homônimos descartados na importação; execução por nome aproximado);
   - a **decisão** que hoje está privada no `DialogManager`.

   A mudança necessária é pequena: 2 componentes novos, sem módulo novo.
2. **Principal limitação técnica atual:** o destinatário é representado por **texto**, do ASR até o WhatsApp. A grafia exata vale como certeza, homônimos somem na importação, e a conversa é aberta e conferida por nome aproximado (≥ 0,85). O ASR agrava isso por dar só uma hipótese, sem confiança.
3. **Melhor relação ganho/custo:** grupos de homófonos e homônimos no léxico + desambiguação por atributo no `ContactResolver`. É determinística, independe do modelo ASR, não usa dependência nova e ataca os casos que o experimento mediu: 15–16 de 16 ações diretas em homófonos com modelos melhores.
4. **Primeira etapa:** E0 (linha de base medida da política atual, sem mexer no app), seguida de E1 (extrair o `ContactResolver` com comportamento idêntico, provado pelos testes atuais sem nenhuma alteração).
5. **O que deve esperar o benchmark de ASR:**
   - hotwords por fala e de-biasing (só transducer);
   - uso de `ysProbs`/confiança;
   - 2ª passagem no trecho do nome;
   - a calibração **final** dos limiares, que depende da distribuição de erros do modelo escolhido.
6. **Risco residual de seleção errada:**
   - **Hoje:** é alto para homófonos e homônimos, porque age direto ou confirma com frase indistinguível. Fora deles, o experimento mediu 1–2 ações diretas erradas em 248 casos sintéticos (0,4–0,8%, todas em leitura/reprodução; envio e gravação têm confirmação final).
   - **Com E2–E4:** o erro direto em homófonos e homônimos cai para 0 por construção. Restam três riscos:
     - (a) o ASR escrever o nome **exato de outro contato** de som diferente ("Gleidson" → "Cleiton") e o usuário confirmar por engano;
     - (b) atributos errados (ex.: grupo);
     - (c) até a E6, abrir a conversa errada quando a busca por nome aproximado encontra outro.
   - O valor só pode ser estimado com o `real_test`. Com 0 erros em n itens, o limite superior é ≈ 3/n.
