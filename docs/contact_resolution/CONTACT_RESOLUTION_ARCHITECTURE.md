# CONTACT_RESOLUTION_ARCHITECTURE — identificação de contatos e do destinatário no AssistenteZap
Versão 2.2 (2026-12-17: v2 = revisão crítica; v2.1 = confirmação contextual sequencial reutilizando leitura e áudio existentes; v2.2 = sincronização com a implementação: memória fonética individual). Documentos irmãos: [plano](CONTACT_RESOLUTION_REFACTORING_PLAN.md) · [pesquisa](CONTACT_RESOLUTION_RESEARCH_MATRIX.md) · [testes](CONTACT_RESOLUTION_TEST_PLAN.md) · [memória fonética](PHONETIC_MEMORY.md) (documento técnico específico; este não o duplica).

**Estado em 2026-12-17 (HEAD `07b95a5`, conferido no código):** a arquitetura proposta (§4–§15: `ContactResolver`, identidade em cadeia, grupos, `CorrectionLog`, verificação de destino) **continua planejada: as etapas E0–E7 não foram iniciadas**. **Só uma parte da E8 foi antecipada**, por decisão do usuário: a **memória fonética individual** (§2.5, §10). O plano ([estado por etapa](CONTACT_RESOLUTION_REFACTORING_PLAN.md)) é a fonte única do estado de cada etapa. O diagnóstico do §2 foi escrito sobre o HEAD `2f1e62f`; o que mudou desde então está sinalizado onde muda (§1, §2.1, §2.2, §2.3 #8 e #13, §2.4, §2.5, §3, §9, §10, §11.1, §11.3, §15).

**Rótulos de estado** (os mesmos nos cinco documentos): **Implementado** (existe no código **e** tem teste automatizado executado em JVM; isso não prova comportamento em aparelho) · **Parcialmente implementado** (parte dos critérios de aceite atendida; o que falta está dito) · **Planejado** (decidido neste documento, sem código) · **Pendente de validação** (existe, mas não foi executado/medido onde importa: aparelho real, banco real, fala real, corpus).

**Legenda de evidência** (a mesma nos cinco documentos):
- **[C]** lido no código (HEAD `2f1e62f` no diagnóstico original; a memória fonética e a ausência de E1–E7 foram conferidas no HEAD `07b95a5`);
- **[M]** medido no app/aparelho (experimento ASR de 2026-12-16/17 e `real_final`, `docs/TESTES OUTROS MODELOS/`, `docs/testing/VALIDATION.md`);
- **[I]** inspeção no aparelho de referência (SM-M556B), só contagens, sem ler nomes ou números;
- **[API]** API Kotlin do AAR `sherpa-onnx-1.13.8` (`javap`) ou API pública do Android;
- **[DOC]** documentação externa;
- **[H]** hipótese ainda não testada;
- **[Q]** questão em aberto (lista no §13).

---

## 1. Resumo
- **Mantido da v1:**
  - o `ContactMatcher` é preservado como recuperador;
  - o `ContactResolver` é extraído do `DialogManager` e concentra a decisão;
  - os homônimos e homófonos são agrupados para bloquear a escolha automática;
  - a desambiguação usa atributos;
  - a correção é tratada como uma nova resolução;
  - tudo continua offline;
  - ASR contextual fica adiado (o ASR **não foi alterado**: decisão mantida, §3).
  - O aprendizado de apelidos **foi antecipado em parte** (2026-12-17), não como apelido e sim como **memória fonética individual** depois do ASR, que só ajuda a recuperar candidatos e nunca autoriza uma ação (§2.5, §10; detalhes em [PHONETIC_MEMORY](PHONETIC_MEMORY.md)). Aprendizado de **apelidos** (`alias.source = LEARNED`) continua **não implementado**.
- **Lacuna principal corrigida na v2:** a cadeia **registro da agenda → número → destino → conversa aberta → ação** agora tem uma identidade e uma evidência exigida em cada elo (§5). A v1 tratava `_ID`/`LOOKUP_KEY` e "abrir por telefone" como se bastassem. Não bastam:
  - a agenda pode mudar;
  - um contato pode ter vários números;
  - hoje o app não tem como provar, só pelo título, qual conversa está aberta.
- **Achados novos no código:**
  - o `chatKey` das notificações e os handles de resposta (`contentIntent`/`RemoteInput`) também são indexados pelo **nome**;
  - o `RecentSenderLexicon` associa remetente a contato **por nome**.
- **Regra geral:** sem evidência suficiente do destino, a ação **não é executada**. Isso vale também para **ler** mensagens, não só para enviar.
- **v2.1 — confirmação contextual sequencial (§5.5).** Quando a fala e os atributos não bastam, o assistente pede autorização para conferir as conversas possíveis, uma de cada vez, usando o que **já existe e funciona** no app:
  - leitura do histórico da conversa aberta (`ChatReader`);
  - reprodução de áudio (`AudioOps`), com retomada da escuta no fim (`PlaybackMonitor`).

  O que muda é **como a conversa de cada candidato é aberta e associada ao candidato**: pelo número ou pela notificação, nunca pelo nome.

---

## 2. Diagnóstico da arquitetura atual
### 2.1 Fluxo real, da fala à ação
```mermaid
flowchart LR
  ASR["SherpaSpeechRecognizer<br/>1 hipótese, confidence = null"] -->|texto| DM[DialogManager.handleText]
  DM --> RBI[RuleBasedInterpreter] --> CM[ContactMatcher: até 3 candidatos, score único]
  CM --> DM
  PM["PhoneticMemory (personalization)<br/>variantes VALIDADAS + uso, só recuperação [implementado 2026-12-17]"] -.->|PersonalSignals| CM
  DM -.->|"respostas do usuário: sim / não / 'não, X' / refazer"| PM
  DM -->|"resolve() privado: One / Ambiguous / Uncertain / NotFound (trava !learned)"| ACT["ResolvedContact(id, NOME, chatKey)"]
  ACT --> GW["WhatsAppGateway.openChat / reply / startRecording (contactName)"]
  GW --> RI["RemoteInputReplier: handles[chatKey]<br/>chatKey = pkg + ':' + nome normalizado"]
  GW --> CO["ChatOpener: já aberta? → contentIntent[chatKey] → wa.me (1º telefone com o mesmo NOME) → busca por NOME<br/>sucesso = título parecido (nameMatches ≥ 0,85 ou prefixo)"]
  CS[ConversationScreen] -->|importSystemContacts| LEX[CompositeLexicon]
  LEX --> CM
```

### 2.2 Componentes que existem, e o que fazem de fato
| Componente | Arquivo | O que faz [C] | Avaliação |
|---|---|---|---|
| `Normalizer` | `nlu/Normalizer.kt` | caixa, acento, coloquialismos, hesitações, "ã" final → "an" | Manter |
| `Phonetics` | `nlu/Phonetics.kt` | Levenshtein; `key()` = esqueleto de consoantes (descarta as vogais não iniciais, funde surda/sonora) | Gera **colisões**: "nata" e "nonato" → `nt`. Isso não prova homofonia (§6) |
| `ContactMatcher` | `nlu/ContactMatcher.kt` | recuperação + score único por regras; top-3 ≥ 0,6; siglas faladas; trechos de 1–3 tokens. *(2026-12-17: aceita também variantes aprendidas validadas e uso recente por `PersonalSignals`; sem eles, a saída é idêntica à antiga)* | Núcleo útil. Score opaco e top-3 limitam o recall |
| `RuleBasedInterpreter` | `nlu/RuleBasedInterpreter.kt` | extrai o trecho do nome; `unmatchedName` | Não decide destinatário. Manter |
| decisão | `dialog/DialogManager.kt` (`resolve`, `announced`, `correctContact`, `receiveChoice`, `withChosen`, `rejected`) | política com 0,7 / 0,9 / 0,99 / gap 0,1 | Embutida e privada; o harness do experimento teve de copiá-la |
| `PersonalizationRepository` | `personalization/PersonalizationRepository.kt` | importa `DISPLAY_NAME`; apelidos EXPLICIT; snapshot em memória | ver §2.3 |
| `CompositeLexicon` | idem | `flatMap` das fontes | Manter |
| `RecentSenderLexicon` | `personalization/RecentSenderLexicon.kt` | remetentes recentes fora da agenda; ids sintéticos ≤ −1000 em memória; **descarta o remetente cujo nome normalizado coincide com um contato** | Associação implícita por nome (§8) |
| `NotificationParser` | `notifications/NotificationParser.kt:77` | `chatKey = pkg + ":" + Normalizer.key(groupName ?: sender)` | Identidade de conversa derivada do **nome** |
| `NotificationHandles` / `RemoteInputReplier` | `notifications/NotificationHandles.kt`, `whatsapp/RemoteInputReplier.kt` | guardam `contentIntent`/ação de resposta **por `chatKey`** | Com homônimos, a última notificação sobrescreve: resposta no lugar errado |
| `ContactPhoneLookup` | `personalization/ContactPhoneLookup.kt` | telefone pelo nome exato; devolve o **primeiro** encontrado | Nome repetido ou vários números → escolha arbitrária |
| `ChatOpener` + `NodeFinder.nameMatches` | `whatsapp/ChatOpener.kt`, `accessibility/NodeFinder.kt:25-33` | abre e confere pelo **título** com prefixo ou similaridade ≥ 0,85; aceita a conversa "já aberta" | "natan silva" × "nathan silva" = 0,92 → aceita a conversa errada |
| `ChatReader` / `readChat` | `whatsapp/ChatReader.kt`; `A11yWhatsAppGateway.readChat` | **existe e funciona no aparelho** [M: VALIDATION 2026-12-11, leitor silencioso e teste do usuário com histórico real ✔]. Lê a conversa **aberta**: rola até o fim, junta as linhas, devolve `ChatEntry(kind, text, voiceDurationSec, fromMe)` (`fromMe` = linha com ícone de status `ROW_STATUS`) e termina no fim da lista. O gateway abre antes com `opener.open(chatKey, nome)` | A leitura em si é reutilizável como está. O que falha é a **abertura por nome** que o gateway faz antes |
| `AudioOps.play/stop` | `whatsapp/AudioOps.kt`; `A11yWhatsAppGateway.playVoice` | **existe e funciona no aparelho** [M: autoteste tocar/parar SUCCESS/E2; teste do usuário "tocar áudio + volume ↓" ✔]. Toca na conversa **aberta**: botões de voz visíveis (`control_btn` com rótulo "Reproduzir mensagem de voz"), ordinal contado de baixo para cima (−1 = último), E2 quando o rótulo vira "Pausar" ou a mídia fica ativa | Reutilizável. Não distingue áudio **recebido** de **enviado** |
| Fim do áudio → retomar | `di/AppGraph.startAudioEndWatch`, `audio/PlaybackMonitor`, `DialogManager.resumeAfterAudio`/`runSession`; volume ↓ (`KeyEventHub.onStop`) | **existe** [M]: fala "Fim do áudio." e volta a ouvir | Reutilizável. Hoje o `playAudio` põe o diálogo em `Idle` antes de tocar, então não há pergunta pendente depois do áudio |
| Mensagens recebidas por notificação | `notifications/MessageStore.fromSender`, `RoomMessageStore` | **existe**; cache cifrado com TTL | `fromSender` casa pelo nome **ou só pelo primeiro nome** (§2.3, #17) |

### 2.3 Problemas encontrados no código real
| # | Problema | Evidência | Consequência |
|---|---|---|---|
| 1 | A importação ignora contato com nome normalizado já existente | [C] | Homônimos viram um só |
| 2 | Só `DISPLAY_NAME`: sem `_ID`/`LOOKUP_KEY`, números, apelido da agenda, empresa. Apagado ou renomeado nunca sai | [C] | Sem atributos; léxico desatualizado |
| 3 | O destino passado à execução é o **nome** (`openChat(contactName)`, `reply(chatKey, …)`) | [C] | O id resolvido se perde |
| 4 | A conversa é verificada por título parecido ou prefixo; "já aberta" é aceita | [C] | Ação ou leitura na conversa errada, registrada como sucesso E2 |
| 5 | Grafia exata = 1,00 = ação direta, mesmo com homófono na agenda | [C][M] | Escolha pela grafia sorteada pelo ASR. No `real_final`, os 3 transducers agiram direto em 3 de 3 frases homófonas |
| 6 | Primeiro nome = 0,9 = "certo" | [M] "…para o Natan" → Natan Silva 0,90 × Nathan Silva 0,75 | Diferença vinda só da grafia |
| 7 | O léxico só é populado quando a `ConversationScreen` abre | [C] `ConversationScreen.kt:43,52` | Depende de tela |
| 8 | `correction` nunca é lida; LEARNED nunca é escrito; confirmações não são registradas | [C] | Sem auditoria (correto não aprender ainda). **Atualização 2026-12-17 [C, HEAD `07b95a5`]:** a tabela `correction` continua sem leitura e só `saveAlias` (apelido EXPLICIT, via `PersonalizationRepository`) escreve nela; `alias.source = LEARNED` continua **nunca escrito**; o `CorrectionLog` tipado (E4) **não existe**. O que mudou: confirmação, recusa, correção explícita e "refazer" agora são registradas em tabelas **novas e separadas** (`phonetic_event`, `phonetic_variant`, `contact_usage`; §2.5). Elas **não substituem** o `CorrectionLog`: registram só os eventos que afetam uma variante (`CONFIRMED`, `CORRECTED`, `RETRY`, `USED`, `REJECTED`, `VALIDATED`, `SUSPENDED`, com a intenção em curso), não toda oferta (sem `OFFERED`, sem `heardNormalized` de cada pergunta, sem tipo de grupo) |
| 9 | Confirmação e escolha falam **só nomes** | [C] `Phrases.kt`; [M] voz Piper miro-high com áudio idêntico para Natan/Nathan Silva, Thaís/Taís, Maicon/Maycon | A confirmação não diferencia candidatos |
| 10 | Sigla isolada casa 1,00 dentro de um nome maior ("Camila CTF no ovo" → "CTF") | [M] | Ação direta para a pessoa errada |
| 11 | Ler, tocar e abrir agem direto em `One` | [C] | Leitura de mensagens privadas de outra pessoa |
| 12 | ASR sem confiança, N-best ou alternativas | [C][API] | Evidência = um texto só |
| 13 | Nove limiares fixos à mão, sem calibração | [C] | Taxa de erro não estimável. *(2026-12-17: a memória fonética somou valores iniciais **também sem calibração**: nota 0,88 exata / 0,80 quase, 2 ocasiões, 1 h entre elas, plausibilidade 0,6, 60 dias, meia-vida de 30 dias; ver §2.5.)* |
| 14 | **Novo:** `chatKey` e handles de notificação indexados pelo nome normalizado | [C] `NotificationParser.kt:77`, `NotificationHandles.kt:23-27` | Dois remetentes homônimos compartilham `chatKey`: resposta por RemoteInput e abertura por `contentIntent` podem ir para a pessoa errada |
| 15 | **Novo:** `RecentSenderLexicon` descarta o remetente quando o nome coincide com um contato | [C] `RecentSenderLexicon.kt:29-30` | O remetente passa a ser tratado como aquele contato da agenda sem nenhuma evidência além do nome |
| 16 | **Novo:** `ContactPhoneLookup` devolve o 1º telefone de nome igual; ignora vários números | [C] | Número arbitrário quando há mais de um |
| 17 | **v2.1:** `RoomMessageStore.fromSender` aceita remetente com o mesmo **primeiro nome** ("maria" casa "Maria Silva" e "Maria Souza") | [C] `RoomMessageStore.kt:35-41` | "Lê as da Maria" junta mensagens de pessoas diferentes; o `chatKey` usado para abrir vem da última delas |
| 18 | **v2.1:** `AudioOps.play` não separa áudio recebido de enviado; "o último" pode ser um áudio **do próprio usuário** | [C] `AudioOps.kt:26-48` | Para identificar a pessoa, o áudio precisa ser **dela**. O `ChatReader` já sabe quem enviou (`fromMe`) |
| 19 | **v2.1:** abrir a conversa e tocar o áudio marcam a mensagem como lida/ouvida no WhatsApp, se a confirmação de leitura estiver ligada | comportamento do WhatsApp [H: não medido no app] | Conferir candidatos tem **efeito visível para os candidatos errados** (Q9) |

### 2.4 O que já funciona e deve ser preservado
- "ã/am" final = "an"; siglas faladas; palavras comuns dentro de nomes.
- `unmatchedName` ("Não achei X", nunca a conversa selecionada).
- Lista `rejected`.
- Confirmação final antes de enviar texto e de gravar áudio.
- Preferência por nome recém-anunciado **com confirmação**.
- `nlu` sem Android.
- Testes que existem hoje [C; JVM executada em 2026-12-17: 175 testes em 28 classes, 0 falhas, 1 ignorado (harness de ASR)]. Os ligados à resolução de contatos: `NameMatchingTest` (5), `GoldenCorpusTest` (2 testes sobre 220 casos), `DialogManagerTest` (61 = 53 anteriores + 8 de aprendizado), `RecentSenderLexiconTest` (1), `AsrRobustnessTest` (1), `PhoneticMemoryTest` (24), `PhoneticVariantMatchingTest` (12). Detalhes, limites e o que **não** foi executado: plano de testes, §0.

### 2.5 Adaptação lexical individual (implementada em 2026-12-17; antecipa parte da E8)
Estado: **Parcialmente implementado** (critérios de aceite da E8 no §10) e **Pendente de validação** (JVM apenas; sem aparelho, sem banco real). Detalhes técnicos em [PHONETIC_MEMORY](PHONETIC_MEMORY.md).

**Separação de responsabilidades** (cada camada só faz o que está na sua linha):
| # | Camada | Faz | Não faz |
|---|---|---|---|
| 1 | **ASR** (Sherpa-ONNX, `nemo-pt`, sem hotwords) | produz a **transcrição original**, que é preservada como veio | não recebe viés de contatos nem aprende; **não foi alterado** |
| 2 | **Adaptação lexical contextual** (`PhoneticMemory` → `PersonalSignals`) | compara o texto já transcrito com **variantes aprendidas** do usuário (forma ouvida → contato) e oferece candidatos extras; é uma **interpretação contextual separada**: não reescreve a transcrição | não altera o texto bruto; não decide; não usa observações provisórias (`OBSERVED` é inerte) |
| 3 | **`ContactMatcher`** | **recupera e ordena** candidatos; variante aprendida entra com nota **< 0,9** (0,88 exata / 0,80 quase) e marcada `learned`; uso/recência só ordena empates **< 0,99** | não prova identidade |
| 4 | **Decisão** (`DialogManager.resolve` hoje; `ContactResolver` quando a E1 existir) | decide `One/Ambiguous/Uncertain/NotFound`; candidato `learned` **nunca** vira ação direta (nota < 0,9 **e** trava `!top.learned`): vira "Você quis dizer X?" e, depois, a confirmação final já existente | — |
| 5 | **Validação técnica do destino** (cadeia §5.2; **Planejada**, E2/E6) | **obrigatória** antes de qualquer ação; evidência V0–V3 | **hoje não existe**: o gateway continua abrindo e conferindo por nome (§2.3 #3–#4); a memória não a substitui nem a enfraquece |

**Garantias que continuam obrigatórias** (e como a implementação atual as cumpre; as de comportamento têm teste JVM, **nenhuma foi validada em aparelho**; "sem rede" e "sem texto de mensagem" são propriedades do desenho conferidas no código — `PhoneticMemory` não acessa rede e as entidades `phonetic_*` só guardam nome cadastrado, transcrição bruta **do nome**, contadores, estado, intenção e datas — **sem teste próprio**):
- a **transcrição original é preservada**; a interpretação contextual é uma camada separada;
- **frequência e recência são auxiliares**: só ordenam empates de nota < 0,99, nunca mudam a nota e **nunca desempatam homônimos** (nome exato igual) nem decidem;
- **variante aprendida nunca autoriza envio** (teto 0,9 + trava no diálogo; a confirmação final do envio continua obrigatória);
- **homófonos verdadeiros exigem evidência adicional**: a memória **não os diferencia**. Grafia de outro contato, pedaço de nome ("natan", "silva") e forma já validada para outro contato **nunca** viram variante. A **exclusão por grupos HOMONYM/HOMOPHONE (E3) não existe**; a proteção atual é por regras de recusa, não por grupo;
- **correção explícita invalida**: "Não, Y" suspende a associação recusada, zera as provas dela e a resolução continua pelo caminho existente; recusa também suspende; a variante suspensa só volta com prova **nova**;
- **repetir o nome não é prova** e **aceitar uma proposta que veio da própria variante não reforça** a variante (anti auto-reforço);
- **sem rede**, sem texto de mensagem nas tabelas.

**Decisão sobre o ASR (mantida):** o ASR segue sem alterações. O fine-tuning acústico fica como **possibilidade futura separada** (exige corpus novo; hoje as gravações não servem: PHONETIC_MEMORY §8, TD-16) e **não** faz parte desta arquitetura. Os resultados dos benchmarks de hotwords (nomes 72% → 82%, execuções erradas 1 → 6; N2 no PC) são **preservados como medidos** e continuam sendo o motivo de não introduzir hotwords globais.

---

## 3. Capacidades reais do ASR (resumo; detalhes e nível de evidência na matriz)
- **Saída disponível:** nenhum modelo dá N-best, lattice ou score de LM pela API Kotlin [API]. Só o streaming (Kroko) dá `ysProbs` por token [API]. Não está demonstrado que isso funcione como confiança calibrada [H].
- **Hotwords:** só em transducer com `modified_beam_search` [DOC][API], configuráveis por fala (`createStream(hotwords)`) [API].
  - [M] no PC: com hotwords, os nomes certos subiram, mas a seleção errada direta também subiu (1 → 6).
- **Consequência:** a resolução funciona **só com o texto**. Qualquer evidência do ASR fica para a E7, condicionada a experimento.
- **Decisão mantida (2026-12-17): o ASR permanece sem alterações** (modelo, hotwords, `RecognizerPool`, `voice/bench`). Variação de transcrição de um mesmo nome é tratada **depois** do ASR (§2.5). Fine-tuning acústico: **possibilidade futura, separada**, que exigiria corpus novo (PHONETIC_MEMORY §8); não faz parte desta arquitetura. Os números de hotwords acima são **resultado medido no PC** (N2), não no aparelho; "hotwords reduziriam erros de nome com segurança" **continua hipótese** e não é apresentada como resultado.

---

## 4. Alternativas comparadas (mantida a escolha B da v1)
| | A. Remendar no lugar | **B. Endurecer + extrair a política + identidade em cadeia (escolhida)** | C. Pipeline de 5 classes | D. Centrar no ASR |
|---|---|---|---|---|
| Fecha a cadeia agenda → ação? | não | **sim (§5)** | sim, com mais código | não |
| Homônimos e homófonos | remendo no `DialogManager` (748 linhas) | regra testável no resolver | sim | não: ambiguidade dos dados, não acústica |
| Independente do modelo ASR | sim | sim | sim | não |
| Custo | baixo | médio | alto (contraria TD-02) | médio/alto; piorou a seleção errada [M] |

---

## 5. Identidade em cadeia: do contato à ação (correção principal da v2)
### 5.1 Quatro identidades diferentes (não confundir)
| Identidade | O que é | Fonte | Estável? | Usada para |
|---|---|---|---|---|
| **Registro da agenda** | contato agregado do Android: `Contacts._ID` + `LOOKUP_KEY` | `ContactsContract` [API] | **Não absolutamente**: `_ID` muda em mesclagem/separação; `LOOKUP_KEY` é feito para sobreviver a reagregações, mas pode mudar ou passar a apontar para outro agregado [DOC Android `ContactsContract.Contacts.CONTENT_LOOKUP_URI`] | localizar o registro de novo e reler nomes e números. **Não** é o destino |
| **Contato do app** (`contactId` interno) | linha do léxico do app que guarda o vínculo atual com um registro da agenda | Room | estável no app; o vínculo é revalidado a cada sincronização | apelidos explícitos e histórico de correções |
| **Número de destino** | número E.164 normalizado de **um** telefone do registro | `CommonDataKinds.Phone` consultado **no momento da resolução** | muda quando o usuário edita | **identidade do destinatário** de conversa individual |
| **Conversa** | a conversa do WhatsApp com aquele número (individual) ou um grupo | WhatsApp (não exposta como id pelas APIs públicas) | — | onde a ação acontece |
| **Evidência da conversa aberta** | por que se acredita que a tela atual é aquela conversa | caminho de abertura + tela | vale por uma operação | autorizar a ação |

Regras de identidade:
- O **destino** de uma ação individual é o **número**, não o registro da agenda nem o nome. Grupos não têm número: o destino é a **conversa da notificação** (ver V2 no §5.3), e grupos ficam fora de "enviar para contato" por voz nesta arquitetura.
- Um remetente sem registro na agenda (`RecentSenderLexicon`) só tem como destino a **conversa da notificação** dele (§8).

### 5.2 A cadeia e a evidência exigida em cada elo
```mermaid
flowchart TD
  A["1. Registro da agenda<br/>(ContactResolver: Selected / NeedsDisambiguation / NoReliableCandidate)"] --> B["2. Reler números do registro pelo LOOKUP_KEY, no momento da ação"]
  B --> C{"3. Quantos números?"}
  C -- 0 --> X1["sem número: só a conversa de notificação, se houver; senão 'Esse contato não tem telefone'"]
  C -- 1 --> D["4. Destino = número E.164"]
  C -- "2+" --> C2{"há regra confiável?<br/>(só um marcado como WhatsApp [Q1];<br/>ou o usuário escolheu pelo rótulo/final)"}
  C2 -- não --> ASKN["perguntar: 'Celular ou trabalho?' / 'O número que termina em…?'<br/>sem resposta → cancelar"]
  C2 -- sim --> D
  ASKN --> D
  D --> E["5. Abrir a conversa pelo NÚMERO (deep link wa.me / whatsapp://send?phone=) nesta operação"]
  E --> F{"6. Verificação (§5.3): nível ≥ exigido pela ação?"}
  F -- não --> X2["interromper: 'Não consegui confirmar a conversa certa. Não fiz nada.'"]
  F -- sim --> G["7. Revalidar a tela imediatamente antes de agir (mesma conversa, sem troca de app)"]
  G --> H[Ação]
```
- **Nunca** usar o primeiro telefone quando houver vários (problema 16).
- O número é lido **de novo** no passo 2. Não se usa número guardado de uma sincronização antiga (§9: minimização).
- Se o registro não existe mais (`lookupContact` falha) ou o número mudou entre a confirmação e a ação → interromper e informar. Não procurar outro por nome.

### 5.3 Verificação da conversa aberta: evidências e indícios
O que a plataforma oferece [C][API]: a árvore de acessibilidade do WhatsApp expõe o **título** da conversa (`ScreenDetector.chatTitle`) e a tela atual. O app **não** tem acesso documentado a um identificador da conversa (JID) nem ao número da conversa aberta. Se a tela de "dados do contato" do WhatsApp mostra o número de forma legível pela acessibilidade, isso não foi verificado [Q2].

| Nível | Evidência | O que comprova | Basta para |
|---|---|---|---|
| **V3** | o **app disparou** nesta operação o deep link do **número E.164** escolhido, e a tela mudou para CHAT **depois** do disparo (evento de janela ou transição observada), sem outra navegação no meio; o título não contradiz o esperado | que a conversa aberta é a do número, até onde a plataforma permite afirmar [H: validar se o WhatsApp sempre abre a conversa do número pedido ou mostra diálogo/escolha — Q3] | enviar texto/áudio, ler histórico, tocar áudio |
| **V2** | ação ligada a **uma notificação específica** (`RemoteInput`/`contentIntent` daquela `StatusBarNotification`, guardada pela chave da notificação, **não** pelo nome) | que a ação vai para a conversa que gerou aquela notificação [H: é o comportamento esperado das ações da própria notificação do WhatsApp, mas não foi verificado com homônimos — validar junto da Q3/Q6] | responder ou abrir a conversa **daquela mensagem**. Só quando o destino foi resolvido **a partir dessa notificação** (ex.: "responde à Ana" logo após ouvir a mensagem dela) |
| V1 (indício) | título **igual** ao nome que a agenda dá ao número, sem outro contato/remetente com o mesmo título ou homófono | nada sozinho: títulos podem ser personalizados, truncados ou iguais entre homônimos | só como **verificação de consistência** junto de V3/V2 |
| V0 (indício fraco) | título parecido ou prefixo; conversa "já aberta" antes da operação; resultado de busca por nome | nada | **nunca** autoriza ação. Busca por nome só serve para **localizar** quando não houver número nem notificação, e então a ação exige **pergunta explícita** ou é recusada (decisão em aberto Q4) |

Comportamento seguro:
- Conversa "já aberta" **não** é aceita: abrir de novo pelo número (V3) ou pela notificação (V2).
- **Título contraditório** (diferente do esperado, salvo truncamento verificável por prefixo do nome completo) **derruba** V3/V2 → interromper.
- Contato com **título personalizado** no WhatsApp: V3 continua válido. O título só não pode contradizer. Se contradiz, interromper e avisar ("o WhatsApp mostra outro nome para esse número").
- Entre a confirmação do usuário e a ação: **revalidar** que a tela ainda é a mesma conversa (o WhatsApp pode ter trocado de tela por notificação ou ligação). Se mudou, interromper.
- **Leitura** (histórico, tocar áudio) exige o mesmo nível que envio (V3/V2). Ler a conversa errada expõe mensagens privadas.
- A leitura do **cache de notificações** (`MessageStore`) é por conversa de notificação; o vínculo "mensagens da Maria" → conversa segue a mesma regra de identidade do §8 (sem juntar por nome).

### 5.4 Ciclo de vida da agenda
| Evento | Detecção | Tratamento |
|---|---|---|
| Contato novo | sincronização (no início do `AppGraph` e por `ContentObserver` em `ContactsContract.Contacts.CONTENT_URI`) | novo contato do app ligado a `LOOKUP_KEY` + `_ID` |
| Removido | `lookupContact(LOOKUP_KEY, _ID)` não acha | marcar como **inativo** (não resolve mais). Apelidos e correções ficam suspensos até o usuário apagar, nunca migram sozinhos |
| Renomeado | mesmo registro, `DISPLAY_NAME` diferente | atualizar nomes e grupos de homônimos/homófonos. Apelidos explícitos continuam |
| Número alterado | números não são persistidos (§9): relidos no passo 2 | se mudou entre a confirmação e a ação, interromper |
| Mesclados | dois contatos do app resolvem para o mesmo agregado | fundir **só** com o mesmo `_ID` resolvido pelos dois `LOOKUP_KEY`. Apelidos dos dois → mantidos; se conflitam, suspender o conflitante |
| Separados | um `LOOKUP_KEY` passa a resolver para um dos novos agregados; surge outro registro com o mesmo nome | o que veio da agenda antiga (apelido, correção) fica **suspenso** e não é transferido; os grupos de homônimos são recalculados |
| Vários números no mesmo registro | `Phone` com N linhas | §5.2, passo 3 |
| Registro duplicado com o mesmo número | dois registros com o mesmo E.164 | mesmo destino. Na ambiguidade, perguntar **um** nome, sem tratar como dois destinos |

O que é persistido, atualizado ou consultado na hora:

| Dado | Persistido? | Atualização |
|---|---|---|
| `contactId` interno, `LOOKUP_KEY`, `_ID`, nome e nome normalizado, tokens do nome, estado ativo/inativo | sim | a cada sincronização |
| apelido explícito (do usuário) | sim (já existe) | só por comando do usuário |
| apelido e empresa **da agenda** | não (consultados na resolução) | — |
| números de telefone | **não** | consultados no passo 2 |
| grupos/última interação | não (memória, a partir do cache de notificações, que já tem TTL) | §7 |

---

### 5.5 Confirmação contextual sequencial (fluxo definido pelo usuário)
**Quando entra:** o `ContactResolver` devolve `NeedsDisambiguation` (homônimos, homófonos ou concorrentes próximos) **e** não há atributo válido pelo §7, ou o usuário não soube responder à pergunta por atributo. A intenção é qualquer uma: enviar, gravar, ler ou tocar.

**Fluxo** (mantido como definido):
1. informar a dúvida;
2. pedir autorização para conferir;
3. abrir cada conversa candidata, **uma por vez**;
4. tocar um áudio **recebido**, se houver; senão, ler a **última mensagem recebida**;
5. perguntar se é a pessoa;
6. "não" → próximo candidato;
7. "sim" → parar e **validar o destino** antes da ação.

```mermaid
sequenceDiagram
  participant U as Usuário
  participant D as DialogManager
  participant G as WhatsAppGateway (ChatOpener + ChatReader + AudioOps)
  D->>U: "Tenho dois contatos com esse nome. Posso abrir as conversas, uma por vez, para você reconhecer a pessoa?"
  U->>D: "Pode."
  loop cada candidato (no máximo N)
    D->>G: abrir pelo DESTINO do candidato (número → deep link; ou notificação) e verificar (§5.3: V3/V2)
    alt não verificou
      D->>U: "Não consegui abrir essa conversa com segurança." (próximo ou cancelar)
    else verificou
      D->>G: ChatReader.read (conversa aberta) → último ChatEntry com fromMe = false
      alt é áudio
        D->>G: AudioOps.play(ordinal do áudio recebido)
        Note over D,U: "Fim do áudio." (PlaybackMonitor) → retoma com a pergunta pendente
      else é texto/outro
        D->>U: lê a última mensagem recebida (Phrases.message)
      end
      D->>U: "É essa pessoa?"
      U->>D: "Não" → rejected += candidato; próximo  |  "Sim" → para
    end
  end
  D->>G: antes da ação: revalidar que a tela é a conversa do candidato escolhido (ou reabrir pelo destino)
  D->>U: confirmação final (envio): "Enviar para a pessoa da conversa que você acabou de ouvir: …?"
```

**Componentes reutilizados, sem duplicar:**
| Passo | Componente que já existe | Como é reutilizado | Ajuste necessário (implementação futura) |
|---|---|---|---|
| perguntar, autorizar, "sim/não", "cancela" | `RuleBasedInterpreter` + `UniversalCommands` (CONFIRM/DENY/CANCEL/STOP), `DialogManager.confirm/deny`, `Phrases` | mesmo reconhecimento de respostas | estado novo no `DialogManager` com a lista de candidatos, o índice e o pedido original. Precisa **sobreviver** à reprodução (hoje `playAudio` vai para `Idle`) |
| abrir a conversa do candidato | `ChatOpener` | mesmas rotas: notificação → telefone → busca | só pelas rotas de **identidade** (número/notificação, E6a/E6b). A busca por nome fica **proibida** aqui: com homônimos, ela abriria a **mesma** conversa para os dois candidatos (abre o 1º resultado com o título igual) |
| achar o conteúdo | `ChatReader.read` (conversa aberta), `ChatEntry.fromMe`, `ChatEntry.kind` | sem mudança no leitor | o gateway precisa de uma operação que leia a conversa **já aberta e verificada**, sem abrir de novo por nome (hoje `readChat(nome)` abre por nome) |
| tocar o áudio recebido | `AudioOps.play(ordinal)` + o mesmo cálculo de posição do fim usado após ler o histórico (`historyVoiceFromEnd` no `DialogManager`) | o ordinal do áudio recebido vem do `ChatReader` (posição entre os áudios, contada do fim) | filtrar `fromMe = false` ao escolher **qual** áudio (#18). A posição continua contada sobre **todos** os áudios, como o `AudioOps` conta. Alinhamento verificado só no caso já testado (Q10) |
| ler a última recebida | `Phrases.message`, `readMessages(..., about = c)` | mesma fala | escolher o último `ChatEntry` com `fromMe = false`, **uma** mensagem só |
| fim do áudio e retomada | `startAudioEndWatch` → "Fim do áudio." → `resumeAfterAudio` → `runSession`; volume ↓ (`KeyEventHub.onStop`) | mesmo gancho | a sessão retomada encontra o estado pendente e faz a pergunta "É essa pessoa?" |
| notificações no meio | `NotificationQueue`/`QueuedNotices` (`BusyReason`) | mesma fila | novo motivo de ocupação; o resumo vem só depois |
| recusados | `rejected` no `DialogManager` → `ContactQuery.rejected` | mesmo conceito | — |

**Regras de segurança do fluxo:**
- **Associação candidato ↔ conversa só por identidade de destino** (número com V3 ou notificação com V2). Dois candidatos homônimos com números diferentes abrem conversas **diferentes**, garantidas pelo número. Por nome isso não é possível.
- **Autorização antes de abrir.** A frase explica o efeito: "vou abrir e tocar uma mensagem de cada um", e as conversas podem ficar marcadas como lidas (#19, Q9). Sem autorização → pedir outro identificador ou cancelar.
- **Conteúdo mínimo:** um áudio **ou** uma mensagem por candidato, e só **recebidos** (`fromMe = false`). Nunca ler o histórico inteiro para identificar.
- **Sem mensagem recebida** na conversa → dizer isso ("Essa conversa não tem mensagem dele") e perguntar se quer passar ao próximo. **Ausência de conteúdo não é evidência.** Não deduzir "então é o outro".
- **"Sim" fixa o destino daquele candidato.** Antes da ação: revalidar a tela (mesma conversa, sem troca de app ou tela) ou reabrir pelo mesmo destino. Para envio, a confirmação final continua obrigatória e cita **a conversa conferida**, não só o nome.
- **Fim da lista sem "sim"** → "Não encontrei a pessoa. Cancelei." Não perguntar de novo pelos mesmos.
- **"Cancela"/"para" a qualquer momento** encerra sem ação. Volume ↓ para o áudio e retoma a pergunta (gancho existente).
- **Limite de candidatos** (proposta: N = 3; Q8/Q11). Mais que isso → pedir outro identificador antes.
- **Grupos** nunca entram como candidatos de "pessoa".
- **Residual:** o usuário pode dizer "sim" para a pessoa errada (conteúdo parecido, voz parecida). O fluxo reduz o risco, mas não o elimina. A confirmação final e o registro no `CorrectionLog` (`CONFIRMED` via conferência) servem de auditoria, não de aprendizado.

## 6. Homônimos, homófonos e colisões fonéticas
| Tipo | Definição | Como se detecta | Efeito |
|---|---|---|---|
| **Homônimos** | mesmo nome exibido (normalizado) | igualdade exata, determinística | grupo **HOMONYM**: nunca `Selected` direto; desambiguar por atributo ou número |
| **Homófonos** | nomes diferentes, de pronúncia indistinguível em pt-BR | **regras de equivalência de pronúncia de alta precisão** (ex.: "th" = "t"; "y" = "i"; "h" inicial mudo; "ph" = "f"; letra dobrada = simples; "m"/"ã" final = "n"; "ç"/"ss"/"s" entre consoantes conforme regra), aplicadas ao nome **inteiro** e ao primeiro nome. Lista inicial a validar no corpus [H] | grupo **HOMOPHONE**: igual ao HOMONYM, e a confirmação **não pode** usar só o nome |
| **Colisões fonéticas** | o algoritmo dá a mesma chave, mas a pronúncia é diferente ("Nata" × "Nonato" em `Phonetics.key`) | chave igual **sem** equivalência pelas regras acima | **não** formam grupo. São **concorrentes**: margem e confirmação obrigatórias, e a pergunta pode usar o nome (soam diferentes) |

Sinais complementares, **não** provas:
- **TTS idêntico** (Piper com síntese determinística deu áudio igual para Natan/Nathan Silva [M]) mostra que **a voz do assistente não diferencia**. Então a confirmação por nome é inválida para esse par **com essa voz**. **Não prova** que as pessoas pronunciem igual, nem o contrário (TTS diferente não prova que soem diferentes).
- Pares que o usuário confundiu de fato (correções no `CorrectionLog`) mostram ambiguidade **para aquele usuário**: tratar como concorrentes que exigem pergunta.

Regra conservadora (exemplo obrigatório): candidatos Nathan e Natan, sem atributo diferenciador fornecido ou disponível → repetir o nome **não** resolve. Resultado: `NeedsDisambiguation` pedindo **outra** informação (apelido, número) **ou**, com autorização, a **conferência sequencial** das conversas (§5.5). Sem resposta útil e sem "sim" na conferência → **cancelar**.

---

## 7. Atributos de desambiguação
Um atributo só é usado se **todos** os critérios forem atendidos:
1. **disponível** para os candidatos em questão;
2. **atual** (consultado na resolução, não de cópia antiga);
3. **associado com certeza** ao registro/número certo (não por nome, quando há homônimos);
4. **diferencia** (valores diferentes entre todos os candidatos; atributo compartilhado não serve);
5. **pronunciável e distinguível** de ouvido (os valores não podem ser homófonos entre si);
6. **força suficiente** para a ação.

| Atributo | Fonte | Associação ao contato | Força | Observações |
|---|---|---|---|---|
| Apelido explícito do usuário | `alias` EXPLICIT (fala do usuário) | por `contactId` | **forte** | já existe |
| Rótulo do número (Celular, Trabalho…) | `Phone.TYPE/LABEL` | pelo registro (certo) | **forte para escolher o número** | muitos números sem rótulo útil |
| Final do telefone (4 dígitos) | `Phone.NUMBER` | pelo registro (certo) | **forte** se os finais forem únicos entre os candidatos | pode coincidir; falar dígitos expõe dado em ambiente público (§9); pedir que o **usuário** diga, em vez de o assistente ler, quando possível [Q5] |
| Apelido da agenda (`Nickname`) | `ContactsContract` | pelo registro | médio | escrito pelo dono da agenda; pode estar desatualizado. No aparelho há 199 linhas de *nickname* [I], mas não se verificou quantas têm valor preenchido |
| Empresa (`Organization`) | `ContactsContract` | pelo registro | médio | raro (7 linhas no aparelho [I]) |
| Grupo do WhatsApp em comum | notificações de grupo (remetente × título do grupo) | **por nome do remetente** | **fraco**; **inválido para homônimos** (o WhatsApp mostra o nome da agenda, e dois "Maria Silva" não se distinguem pela notificação) | só serve se a notificação expuser um identificador da pessoa ([Q6]: inspecionar `Person.key/uri`, `shortcutId`) |
| Última interação ("o que te mandou mensagem hoje") | cache de notificações | por nome do remetente | fraco; inválido para homônimos | serve para **homófonos** com grafias distintas na agenda (a notificação traz a grafia da agenda) |
| Frequência de conversa | — | — | **não é atributo** | nunca desempata (ataque de ambiguidade acidental) |

Sem atributo que satisfaça os 6 critérios → `NeedsDisambiguation` (pedir outro identificador ou oferecer a conferência sequencial do §5.5) ou `NoReliableCandidate`. Atributo ausente **nunca** é inventado nem inferido.

---

## 8. Remetentes fora da agenda (`RecentSenderLexicon`)
- Cada entrada tem `origin = NOTIFICATION_SENDER` e identidade = **conversa da notificação**: chave da notificação e, se a inspeção Q6 permitir, `shortcutId`/`Person.key`. Não é o nome.
- **Nunca** é associada a um contato da agenda só porque o nome coincide. O comportamento atual (descartar o remetente quando o nome bate, problema 15) é substituído por:
  - **associação permitida** só se houver um identificador comum verificável (Q6) **ou** se o nome exibido for **exatamente** o de **um único** registro da agenda, sem grupo HOMONYM/HOMOPHONE. O WhatsApp usa o nome da agenda para contatos salvos, mas isso continua sendo indício (V1), e a ação ainda exige V2/V3;
  - caso contrário, as identidades ficam **separadas**, e a ação usa só a conversa da notificação (V2).
- **Ids sintéticos** continuam apenas em memória e **nunca** são persistidos (não vão para `alias` nem `correction`). O identificador interno passa a ser derivado da chave de conversa da notificação (estável enquanto a notificação existir), em vez de um contador por nome. Assim, dois remetentes homônimos não compartilham id.

---

## 9. Privacidade e minimização
| Dado | Origem | Finalidade | Persistir? | Atualização / validade | Exclusão | Risco de associação errada |
|---|---|---|---|---|---|---|
| Nome do contato | agenda | recuperar candidatos | sim (já é) | sincronização | sai com o contato (inativo → apagar após aviso) | homônimos (mitigado §6) |
| Apelido explícito | fala do usuário | recuperação forte | sim | só o usuário altera | por voz/tela (PHASE_10 4c) | apelido dado ao contato errado → exige confirmação ao criar (já existe) |
| Apelido/empresa da agenda | agenda | atributo | **não** | lido na resolução | — | desatualizado |
| Telefone | agenda | destino e atributo "final" | **não** | lido no passo 2 | — | número trocado (interromper) |
| Grupos | notificações | atributo fraco | **não** (memória, TTL do cache) | expira com o cache | automática | homônimos (inválido) |
| Última interação | notificações | atributo fraco | **não** | idem | automática | idem |
| Correções | diálogo | auditoria; aprendizado futuro | sim, **sem texto de mensagem**, com ids | — | apagar tudo pelas configurações; apagar ao remover contato | correção ambígua (§10) |
| **Variantes fonéticas** (`phonetic_variant`/`phonetic_event`) — **implementado 2026-12-17** | respostas do usuário no diálogo | recuperar candidatos; auditoria | sim (Room local, sem rede, **sem texto de mensagem**; guarda a transcrição bruta de **nomes** ouvidos, com id e nome do contato) | observação sem prova nova caduca em 60 dias; variante renomeada deixa de valer | **hoje só por código** (`clear()`/`all()`); **sem tela para o usuário** (pendência da E8); **não** há apagamento ao remover contato | "sim" a uma pergunta mal ouvida (prova fraca ⇒ 2 ocasiões); mitigado por §2.5 |
| **Uso de contatos** (`contact_usage`) — implementado 2026-12-17 | identificações aceitas | ordenar empates de nota < 0,99 | sim (peso + data, decaimento 30 dias) | meia-vida de 30 dias | igual ao anterior | nenhum efeito sobre a decisão |

O funcionamento offline não elimina riscos:
- o banco local pode ser lido por backup ou por aparelho desbloqueado (o `message_cache` já é cifrado; `contact`/`alias`/`correction` não são);
- ler dígitos de telefone em voz alta expõe dados a quem estiver perto;
- os logs **nunca** podem conter números nem nomes em release (regra do projeto).

---

## 10. Correção e aprendizado
- **Correção explícita** ("Não, X"):
  - (1) invalida a seleção e o estado pendentes;
  - (2) o recusado entra em `rejected`;
  - (3) **nova resolução integral** pelo `ContactResolver`, com grupos e atributos;
  - (4) se o nome novo é do mesmo grupo HOMONYM/HOMOPHONE do recusado, a pergunta **não** pode repetir o nome: atributo ou outro identificador.
- **Correção sem nome** ("não, o outro"): só exclui.
- **`CorrectionLog`** (evolução da tabela `correction`): eventos `OFFERED`, `CONFIRMED`, `REJECTED`, `CORRECTED`, `CANCELLED`, com `heardNormalized`, ids (oferecido/final), tipo do grupo, intenção e data. Sem texto de mensagem. Serve para auditoria e medição. **Não alimenta decisões** na implementação inicial. **Estado: Planejado (E4); não existe.** O `phonetic_event` (§2.5) é outra coisa, menor, e também não é lido pela política de decisão.
- **Confirmação isolada não é verdade de referência.** O usuário pode dizer "sim" a uma pergunta mal entendida. (Na memória fonética isso virou regra: "sim" é prova **fraca** e só valida com ≥ 2 ocasiões independentes.)
- **LEARNED / aprendizado.** Texto original (2026-12-16): "LEARNED fica fora da implementação (E8, futura)". **Situação atual (2026-12-17): a E8 foi antecipada em parte, não concluída.** O usuário aprovou uma memória fonética individual; ela foi implementada **sem** gravar `alias.source = LEARNED` (usa tabelas próprias, `phonetic_*`) e **sem** tocar o ASR. Ver [PHONETIC_MEMORY](PHONETIC_MEMORY.md) e a E8 do [plano](CONTACT_RESOLUTION_REFACTORING_PLAN.md). Os critérios de aceite originais da E8, um a um (conferidos no código, HEAD `07b95a5`):

  | Critério original | Estado | Situação real |
  |---|---|---|
  | evidência experimental de ganho sem aumento da seleção errada | **Pendente** | não há medição de ganho: não existe E0 (`ContactResolutionEval`) nem calibração (E5); só testes JVM de **segurança** (a variante não vira ação direta). Ganho **não demonstrado** |
  | ≥ 2 confirmações independentes da mesma forma → mesmo contato, sem recusa no meio, fora de grupos | **Parcialmente implementado** | confirmação/"refazer" validam com ≥ 2 ocasiões separadas por ≥ 1 h e sem recusa (**implementado**). **Diferença:** a **correção explícita** ("Não, Y" com Y identificado sem a memória: nota ≥ 0,9, não aprendido, sem empate < 0,1) valida **de uma vez** (critério adotado na implementação, TD-22; a validar com dados). **"Fora de grupos": não** — os grupos (E3) não existem; a proteção são regras de recusa (nome cadastrado, pedaço de nome, forma já validada para outro, implausível) |
  | rastreabilidade (de quais eventos veio) | **Implementado** | `phonetic_event` (tipo, intenção, data) + contadores e `origin` em `phonetic_variant`; **Pendente de validação** em banco real |
  | visualização e exclusão pelo usuário | **Pendente** | só `all()`/`clear()` na API; **sem tela, sem comando de voz** |
  | nunca resultar em `Selected` sem confirmação | **Implementado** (JVM) | nota da variante < 0,9 **e** trava `!top.learned` em `DialogManager.resolve`; **Pendente de validação** em aparelho |

  Como a memória fonética **não é o `CorrectionLog`** e a E8 original previa apelidos `LEARNED` na tabela `alias`, a E8 **não** é marcada como concluída: faltam visualização/exclusão, medição de ganho e a validação em aparelho.

---

## 11. Arquitetura proposta: componentes, contratos e dependências
### 11.1 Componentes (mesmos nomes nos cinco documentos)
**Estado em 2026-12-17:** todos os componentes da tabela abaixo estão **Planejados** (não existem no código), **exceto** os da tabela seguinte ("já implementados"), que vieram da antecipação parcial da E8.

**Já implementados** (HEAD `07b95a5`; Implementado em JVM, **Pendente de validação** em aparelho):
| Componente | Pacote | Responsabilidade | Relação com os planejados |
|---|---|---|---|
| `PhoneticMemory` (+ `PhoneticLearning`, a porta que o `DialogManager` usa) | `personalization` | política de aprendizado, estados `OBSERVED`/`VALIDATED`/`SUSPENDED`, uso com decaimento | **não** é o `CorrectionLog`; **não** grava `alias`. Quando o `ContactResolver` existir, passa a ser consultado por ele |
| `PhoneticStore`/`RoomPhoneticStore`, `phonetic_variant`, `phonetic_event`, `contact_usage` (Room v2, `MIGRATION_1_2`) | `personalization` + `data` | persistência local | migração **aditiva**; só validada contra o esquema exportado em SQLite (Python), **não** em aparelho |
| `PersonalSignals`, `LearnedVariant` | `nlu` | contrato de leitura (variantes validadas e uso) para o `ContactMatcher`; `NONE` = comportamento antigo | **evolui** o `ContactMatcher` mantido; o contrato `ContactCandidate.learned` está em `core` |
| trava `top.score ≥ 0,9 && !top.learned` e ganchos de resposta | `dialog` (`DialogManager`) | variante nunca vira ação direta; informa sim/não/correção/refazer | **migra** para o `ContactResolver` na E1; hoje a decisão continua **privada** no `DialogManager` |

**Planejados** (nenhum existe: `ContactResolver`, `HomophoneGroups`, `ContactDetailsProvider`, `CandidateEvidence`, `DestinationIdentity`, `CorrectionLog` — conferido por busca no código em 2026-12-17):

| Componente | Novo? | Pacote | Responsabilidade |
|---|---|---|---|
| `ContactDirectory` (nome conceitual da evolução do `PersonalizationRepository`; a classe pode manter o nome) | evolução | `personalization` | sincronização da agenda (§5.4), registro ativo/inativo, apelidos explícitos, leitura sob demanda de números e atributos |
| `HomophoneGroups` | novo, pequeno | `personalization` | grupos HOMONYM/HOMOPHONE recalculados quando a agenda muda (§6) |
| `Phonetics` (evolução) | evolução | `nlu` | regras de equivalência de pronúncia (homófonos) separadas da chave de recuperação (colisões aceitas) |
| `ContactMatcher` | mantido | `nlu` | recuperação top-K com `CandidateEvidence` |
| `ContactResolver` | novo (extraído) | `nlu` | política única: 3 decisões, grupos, atributos (§7), `rejected`, anunciados |
| `CorrectionLog` | evolução da tabela | `personalization` + `data` | eventos tipados (§10) |
| Verificação de destino | evolução | `whatsapp` (`ChatOpener`, `RemoteInputReplier`, `NotificationHandles`) | §5.2/§5.3: abrir pelo número ou pela notificação, nível de evidência, revalidação |

Não criados de propósito:
- `PhoneticEncoder`, `ContactCandidateRetriever` e `ContactDisambiguator`, porque `Phonetics`, `ContactMatcher` e o próprio `ContactResolver` já cobrem essas responsabilidades;
- módulo Gradle novo (TD-02).

### 11.2 Onde ficam os contratos (sem dependência circular)
Dependências reais hoje [C]: `nlu → core`; `personalization → nlu, data`; `dialog → nlu, personalization, whatsapp, notifications, voice, core`; `whatsapp → accessibility, core, nlu`; `notifications → nlu, data, core, voice, di`. Já existe o ciclo de pacotes `accessibility ↔ whatsapp`. É um só módulo, então o compilador não impede ciclos, e a regra é de projeto.

Regra proposta: **`core` não depende de nada**; **`nlu` só de `core`**; `personalization` depende de `nlu` e `core`; **`whatsapp` não passa a depender de `personalization` nem de `dialog`**; não criar ciclo novo.

| Contrato | Pacote | Por quê |
|---|---|---|
| `DestinationIdentity` (número E.164 **ou** referência de conversa de notificação) + `DestinationEvidence` (V0–V3) | **`core`** | usado por `dialog` (produz) e `whatsapp` (consome). Hoje o `whatsapp` depende de `nlu` só por utilidades de texto (`Normalizer`/`Phonetics`, via `NodeFinder`); colocar a identidade em `nlu` aumentaria esse acoplamento, e em `personalization` criaria a dependência nova `whatsapp → personalization` |
| `AgendaRef` (`contactId` interno, `lookupKey`, `systemId`) | **`core`** | atravessa `personalization` → `nlu` → `dialog` → `whatsapp` (para reler números) |
| `LexiconEntry` (estendido com `AgendaRef?`, `origin`, `group`) e `LexiconProvider` | `nlu` (já estão lá) | produzidos por `personalization`, que já depende de `nlu`; consumidos por `nlu`. Mover não resolve nada |
| `ContactAttribute`, `CandidateEvidence`, `ContactQuery`, `ContactDecision` | `nlu` | usados só por `nlu` (resolver) e `dialog`, que já depende de `nlu` |
| Leitura de números e atributos sob demanda | interface em `nlu` (`ContactDetailsProvider`), implementação em `personalization` | o resolver precisa de atributos sem importar Android; segue o padrão do `LexiconProvider` |

```kotlin
// core — sem Android, sem nlu
data class AgendaRef(val contactId: Long, val lookupKey: String?, val systemId: Long?)
sealed interface DestinationIdentity {
    data class Phone(val e164: String, val agenda: AgendaRef?) : DestinationIdentity
    data class NotificationConversation(val notificationKey: String, val conversationId: String?) : DestinationIdentity // conversationId só se Q6 confirmar
}
enum class DestinationEvidence { V0_HINT, V1_TITLE_ONLY, V2_NOTIFICATION, V3_DEEP_LINK_THIS_OPERATION }

// nlu
data class LexiconEntry(val contactId: Long, val displayName: String, val aliases: List<String> = emptyList(),
                        val agenda: AgendaRef? = null, val origin: Origin = Origin.AGENDA, val group: GroupRef? = null)
data class GroupRef(val id: Int, val kind: GroupKind) // HOMONYM | HOMOPHONE
data class ContactAttribute(val kind: Kind, val spoken: String, val strength: Strength, val source: Source)
data class CandidateEvidence(val contactId: Long, val matchedForm: MatchedForm, val textSim: Float, val phoneticSim: Float, val partial: Boolean)
data class ContactQuery(val spoken: String, val intent: IntentType, val announced: Set<Long>, val rejected: Set<Long>)
sealed interface ContactDecision {
    data class Selected(val entry: LexiconEntry, val needsConfirmation: Boolean, val confirmWith: ContactAttribute?) : ContactDecision
    data class NeedsDisambiguation(val options: List<LexiconEntry>, val by: Map<Long, ContactAttribute>?, val reason: Reason) : ContactDecision
    data class NoReliableCandidate(val spoken: String, val reason: Reason) : ContactDecision
}
interface ContactDetailsProvider { fun attributes(ref: AgendaRef): List<ContactAttribute>; fun phones(ref: AgendaRef): List<PhoneInfo> }
```
`WhatsAppGateway` passa a receber `DestinationIdentity` (E6a) e devolve, no `OperationResult`, a `DestinationEvidence` obtida. O `Evidence` atual (E0–E3 de **conclusão** do envio, TD-12) é outra coisa e continua.

### 11.3 Política de decisão (resumo)
```mermaid
flowchart TD
  Q[ContactQuery] --> R[ContactMatcher top-K]
  R --> E{candidato?}
  E -- não --> NF[NoReliableCandidate NOT_FOUND]
  E -- sim --> G{top em grupo HOMONYM/HOMOPHONE com outro membro não recusado?}
  G -- sim --> AT{atributo válido pelos 6 critérios §7?}
  AT -- sim --> ND[NeedsDisambiguation por atributo]
  AT -- não --> SEQ{"há destino verificável (número/notificação) para os candidatos?"}
  SEQ -- sim --> CCS["Confirmação contextual sequencial (§5.5), com autorização"]
  SEQ -- não --> NO["NeedsDisambiguation(ASK_IDENTIFIER) → sem resposta útil: cancelar"]
  CCS -- "nenhum sim / recusou autorização" --> NO
  G -- não --> M{evidência forte e margem? limiares calibrados — até lá, os atuais}
  M -- "2+ próximos (inclui colisões)" --> ND2[NeedsDisambiguation por nome]
  M -- "1 fraco" --> UC["Selected(needsConfirmation)"]
  M -- sim --> S["Selected"] --> DEST["cadeia §5.2: número → abrir → verificar V2/V3 → revalidar → ação"]
```
Todas as ações sensíveis (enviar, gravar, ler histórico, tocar áudio) passam pela cadeia do §5.2. A confirmação final do envio continua obrigatória, com atributo quando houver grupo.

*Acréscimo de 2026-12-17:* o candidato que veio de uma **variante aprendida** (`learned`) entra no ramo "evidência forte" **sem** poder resultar em `Selected` direto: no código atual, nota < 0,9 + trava `!top.learned` (§2.5); no `ContactResolver`, será `Selected(needsConfirmation = true)`. A cadeia do §5.2 (destino) continua sendo **Planejada**.

---

## 12. Tratamento de falhas
| Falha | Comportamento |
|---|---|
| Permissão de contatos negada | só remetentes de notificação (V2); "Não achei" para o resto; avisar uma vez |
| Registro sumiu ou número mudou entre a confirmação e a ação | interromper; informar; sem busca por nome |
| Deep link abre um diálogo ("número não está no WhatsApp") ou não abre | interromper (falha segura) |
| Título contraditório ou tela mudou antes da ação | interromper |
| Vários números e nenhuma regra | perguntar; sem resposta → cancelar |
| ASR sem confiança | caminho padrão (só texto) |

---

## 13. Questões em aberto
| # | Questão | Por que é incerta | Alternativas | Experimento/inspeção para decidir |
|---|---|---|---|---|
| Q1 | O app consegue saber **qual número** de um contato tem WhatsApp? | Há 158 registros brutos com conta `com.whatsapp` no aparelho [I], mas os dados desses registros não apareceram na consulta via `adb shell` [I] | (a) ler `RawContacts`/`Data` da conta `com.whatsapp` pelo app com `READ_CONTACTS`; (b) não usar e perguntar quando houver vários números | consulta pelo app (debug), registrando só contagens e tipos, nunca valores |
| Q2 | A tela de dados do contato expõe o número pela acessibilidade? | não inspecionado | se sim, V3 ganha conferência do número; se não, fica como está | `chatdump` na tela de dados de um contato de teste |
| Q3 | O deep link `wa.me/<número>` sempre abre a conversa daquele número? E com WhatsApp e WhatsApp Business instalados? E com número sem WhatsApp? | comportamento do app de terceiros, não documentado como contrato | aceitar V3 só com transição observada para CHAT; senão, interromper | testes no aparelho com contatos de teste (número com e sem WhatsApp) |
| Q4 | Busca por nome pode autorizar alguma ação quando não há número nem notificação? | não há evidência forte disponível | (a) nunca; (b) só leitura com pergunta explícita | decisão do usuário/produto, com teste de usabilidade |
| Q5 | Falar o final do telefone em voz alta é aceitável? | privacidade × autonomia | o usuário diz os dígitos × o assistente lê | teste de usabilidade (§ plano de testes) |
| Q6 | As notificações do WhatsApp trazem identificador estável da conversa/pessoa (`shortcutId`, `LocusId`, `Person.key/uri`)? | o extrator lê só `person.name` [C] | se sim, `chatKey` e handles por id; grupo e última interação ficam associáveis com certeza | dump de depuração desses campos (sem texto), aparelho de teste |
| Q7 | Lista de regras de equivalência de pronúncia (homófonos) | depende do corpus pt-BR | regras mínimas × mais amplas | E5: medir colisões × homófonos rotulados |
| Q8 | Meta de taxa de esclarecimento aceitável | experiência de pessoas cegas e idosas | — | teste com usuários |
| Q9 | Abrir a conversa e tocar o áudio de um candidato errado marca a mensagem como lida/ouvida para ele? Isso é aceitável? | depende da configuração de confirmação de leitura do usuário; não medido | avisar na autorização; ler a última mensagem pelo **cache da notificação** quando ela estiver lá (não abre a conversa), mas só se o cache estiver ligado à **mesma identidade** de notificação (Q6), não por nome (#17) | teste no aparelho com 2 contas de teste; decisão do usuário |
| Q10 | O ordinal do áudio recebido calculado pelo `ChatReader` sempre bate com o botão que o `AudioOps` toca? | os dois contam de baixo para cima, mas o `AudioOps` só vê os botões **visíveis** depois da rolagem; com áudio antigo fora da tela, o alvo pode ser outro | conferir depois de tocar (duração/posição do item tocado) ou limitar a conferência ao áudio recebido visível no fim | teste no aparelho: conversa com áudios meus e dele intercalados e áudio fora da tela |
| Q11 | Limite de candidatos na conferência sequencial e ordem de apresentação | memória de curto prazo; tempo | 2 ou 3; ordem alfabética ou pela mais recente (a ordem não pode sugerir "o mais provável") | teste com usuários |

---

## 14. Justificativa das decisões
- **Destino = número (ou conversa de notificação), não registro da agenda:** o registro muda (mesclagem, separação, `_ID`) e pode ter vários números. Só o número identifica a conversa individual que o deep link abre.
- **Título nunca é prova:** pode ser personalizado, truncado ou igual entre homônimos. A plataforma não dá outro identificador documentado da conversa aberta (§5.3).
- **Grupos só para homônimos e homófonos; colisões são concorrentes:** uma chave fonética igual é limitação do algoritmo, não prova de mesma pronúncia. Tratar colisões como homofonia geraria perguntas sem necessidade; ignorá-las geraria escolhas erradas. Por isso elas exigem margem e confirmação.
- **Contratos de identidade em `core`:** são consumidos pelo `whatsapp`. Em `core` não aumentam o acoplamento atual (`whatsapp → nlu` só para utilidades de texto) nem criam `whatsapp → personalization`. Os de decisão ficam em `nlu`, junto do resolver.
- **Sem feature flags como requisito:** o rollback é feito por branch e git (o projeto usa GitHub). As migrações de banco são planejadas de forma aditiva e compatível, independentemente de flags (ver o plano).

## 15. Conclusão executiva (revisada)
1. **Dá para melhorar sem refatoração estrutural?** Não, para o problema principal. A identidade em cadeia exige contratos novos (`core`) e mudanças no gateway e nas notificações. A decisão exige extrair o `ContactResolver`.
2. **Principal limitação técnica:** o destino é representado por **nome** em todas as camadas (léxico, `chatKey`, handles, abertura e verificação), e a plataforma não dá um identificador da conversa aberta.
3. **Melhor relação ganho/custo** (inalterada; a v2.1 acrescenta a conferência sequencial como saída para homônimos sem atributo, reutilizando leitura e áudio já existentes): os grupos HOMONYM/HOMOPHONE + abstenção no `ContactResolver` (E3), com a identidade pelo número (E2/E6).
4. **Primeira etapa:** E0 (linha de base com as 5 classes de erro), depois E1 (extração equivalente). *(2026-12-17: continua sendo a próxima; **E0–E7 não foram iniciadas**. A memória fonética foi feita antes delas, por decisão do usuário, e por isso **não tem linha de base** nem medição de ganho: ver §10 e o plano de testes.)*
5. **O que espera o benchmark de ASR:** hotwords, `ysProbs`/confiança, 2ª passagem, calibração final dos limiares (E7).
6. **Risco residual:**
   - **Hoje:** é alto para homônimos e homófonos (resolução) e para homônimos nas notificações (`chatKey` por nome). Com qualquer contato, também há o risco de a abertura e a verificação aceitarem a conversa errada.
   - **Acréscimo (memória fonética, 2026-12-17):** o risco de **enviar à pessoa errada não diminuiu** (a memória não toca a identidade do destino); o que ela acrescenta é o risco de um "sim" por engano validar uma variante errada. Mitigação implementada: a variante só gera "Você quis dizer X?" e a confirmação final continua; mitigação **não** demonstrada em uso real.
   - **Depois de E2–E6b:**
     - o ASR escrever o nome exato de outro contato que não é homófono, e o usuário confirmar sem perceber;
     - o deep link não se comportar como esperado (Q3; mitigado por interromper);
     - homônimos sem atributo (o sistema cancela).
   - Estimativa só com o conjunto final bloqueado e com amostras por estrato (plano de testes).
