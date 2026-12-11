# PHASE_08 — Reconhecimento de voz e de nomes (offline, multiusuário)
Autocontida. Pré-requisito: PHASE_07 itens 4 (escuta contínua) e 6 (destinatário seguro) — a confirmação é a rede de segurança enquanto o reconhecimento melhora. Origem: `docs/prompt_integracao_partes.md` §4–5 + pedido do usuário de 2026-12-11. Substitui os itens 3, 10 e 10a da PHASE_06 e a parte de nomes do item 2. Decisões: TD-04, TD-15, TD-16, TD-21.

## Objetivo
Melhorar de forma mensurável o reconhecimento de frases naturais e de nomes de contatos para qualquer usuário: sem vocabulário fixo, sem servidor e sem apresentar dicionário como treinamento do modelo.

## Contexto (fatos verificados em 2026-12-11)
- Modelo atual `nemo-pt` = NeMo **CTC** (`OfflineNemoEncDecCtcModelConfig`), WER 22,9% em comandos (TD-04); saída única, sem N-best.
- Sherpa-ONNX aplica hotwords (viés contextual) **somente em modelos transducer** com `modified_beam_search`; CTC e demais tipos não suportam ([doc sherpa-onnx hotwords](https://k2-fsa.github.io/sherpa/onnx/hotwords/index.html)).
- As ~30 frases atuais são o **corpus do benchmark** (`CorpusRecorder`/`VoiceBench`): medem WER, não adaptam o modelo, e **não têm nomes de contatos reais** — o usuário pode regravar com contatos reais para a linha de base (item 1).
- Os contatos do aparelho já formam o léxico central (`PersonalizationRepository` → `ContactMatcher`). Erros reais: "Natan" executado para "Nonato Paraíba"; um mesmo nome transcrito como "Berlã/Bernan/Bernã"; frases longas e coloquiais nos registros de conversa.
- Várias pessoas vão usar o app, cada uma no próprio aparelho, com seus contatos e seu jeito de falar → o viés precisa ser **dinâmico e local** (gerado no aparelho), nunca uma lista fixa embutida.
- **Teste real 13:33–13:40 (contatos reais "Natan CTF", "Camila CTF Novo", "Camila CTF Brito", "Nonato Paraiba"; harness com os nomes reais):**
  - ASR: "Natan" saiu "Nataã", "Natã", "Nathã", "nota" — nunca "Natan" (que casaria direto: Natan CTF 0,90). "CTF" falado ("cê tê efe") saiu "Set", "Cet", "Seteff", "Ce T F"; "Camila" saiu "Camilo"/"Camilla".
  - Casamento: (a) **"ã" final ≡ "an/am"** em pt-BR, mas a chave fonética trata diferente → "Natã" (`nt`) casa com Nonato Paraíba 0,75 e não com Natan CTF (`ntn`); (b) **siglas** em nomes ("CTF", 25 contatos do aparelho) não têm forma falada; (c) **remetentes das notificações que não estão nos contatos** ("Camila CTF Novo") não estão no léxico: o assistente leu "três de Camila CTF Novo" e depois respondeu "Não achei"; mesmo incluído, "Camila Cet Novo" dá 0,74 e "Camilo Seteff Novo" nada; (d) nome recém-anunciado pelo assistente não tem preferência sobre o resto dos contatos.
  - Pedidos do usuário sem intenção: "quais contatos têm o nome X?" (listar contatos por nome, para desambiguar por voz).
  - Já feito na PHASE_07 inc. 2 (antecipado pelo usuário): remetentes fora da agenda no léxico e preferência pelo nome recém-anunciado (item 4g). 4e, 4f, 4h: feitos em JVM (§Progresso).
  - NLU: nome de contato com "novo/nova" (ex.: "Camila CTF Novo") fazia a regra de apelido ("X é Y") desistir — corrigido (§Progresso).
- **Revisão do código (2026-12-11, pedido do usuário):**
  - `SherpaSpeechRecognizer` devolve `Utterance(confidence = null)`, então o diálogo não sabe quando a transcrição é duvidosa; o CTC guloso não dá alternativas.
  - A confirmação de nome ("Você quis dizer X?" → "sim") não é guardada: o mesmo erro do ASR pede confirmação toda vez.
  - `alias.source = LEARNED` existe no banco e nunca é usado.
  - Itens 4c e 7.

## Escopo
1. **Linha de base (antes de mudar qualquer coisa):** corpus local, com consentimento, de frases de comando/conversa + frases com nomes dos contatos do próprio aparelho (o usuário escolhe ou confirma por voz; permissão de contatos pedida só aqui, explicando a finalidade). Métricas: WER, acerto de nome top-1, **execuções para contato errado**, latência do fim da fala à resposta, RAM de pico. Registro local (só debug) de fala de comando → intenção, sem conteúdo de mensagens e sem ditado.
2. **Benchmark de modelos** no mesmo corpus, no aparelho de teste e no pior caso (KL-21):

   | Candidato | Tipo | Por que avaliar | A verificar |
   |---|---|---|---|
   | `nemo-pt` (atual) | CTC offline | linha de base | — |
   | Ramo transducer do NeMo híbrido pt atual | transducer | mesmo modelo acústico, ganha hotwords | exportação no PC |
   | Parakeet TDT 0.6B v3 (multilíngue) e fine-tune pt-BR em sherpa-onnx int8 ([comunidade](https://huggingface.co/joaorura/parakeet-tdt-0.6b-v3-ptBR-sherpa-onnx-int8)) | transducer (TDT) | precisão maior esperada; transducer → hotwords | RAM/latência (encoder int8 ~0,6–0,8 GB); `modified_beam_search` em TDT; licença |
   | Zipformer pt streaming ([Kroko, comunidade](https://huggingface.co/ryusei-46/kroko-asr-ONNX)) | transducer streaming | leve; hotwords nativo; resultados parciais | precisão em pt-BR; licença |

   Descartado pelo usuário (2026-12-11): Qwen3-ASR-0.6B (pesado demais para o aparelho). Decisão registrada em TECHNICAL_DECISIONS (TD novo), com números. Ditado pode usar modelo diferente do de comando se medir melhor.
3. **Viés contextual dinâmico** (se o modelo escolhido for transducer): hotwords geradas no aparelho a partir dos contatos e apelidos daquele usuário + palavras de comando; peso maior quando o diálogo espera um destinatário (`AwaitingRecipient`/`AwaitingChoice`); recalculadas quando os contatos mudam.
4. **Resolução de nomes independente do modelo:** (a) correspondência fonética pt-BR melhor (grafema→fonema + distância ponderada por confusões reais, não só chave fonética); (b) segunda passada restrita ao trecho do nome (re-decodificar com viés forte ou pontuar cada candidato no áudio) quando o nome não bater; (c) aprendizado só por sinal explícito — correção ("não, o Natan") **ou confirmação** ("Você quis dizer Natan CTF?" → "sim"; absorve o item 2 da PHASE_06). A forma ouvida vira apelido `LEARNED` do contato (tabela `alias`), com contador, e continua pedindo confirmação até ≥ 2 confirmações. Só contatos da agenda; reversível e visível ao usuário (comandos de voz na PHASE_10 item 4c); (d) a confirmação da PHASE_07 segue obrigatória para correspondência não exata; (e) nasal final "ã/an/am" equivalente; (f) forma falada de siglas nos nomes (letra a letra: "CTF" → "cê tê efe"), gerada dos contatos do aparelho; (g) remetentes recentes das notificações no léxico e preferência pelos nomes que o assistente acabou de anunciar (contexto do diálogo); (h) "quais contatos têm o nome X?".
5. **Conversação:** endpointing e limite de duração para frases longas; resultados parciais se o modelo for streaming.
6. Remover variantes forçadas do NLU (`fixAsrVariants`) que deixarem de ser necessárias.
7. **Confiança da transcrição:** obter do modelo escolhido (probabilidade por palavra; alternativas se o modelo der) e preencher `Utterance.confidence` (hoje sempre `null`). Nome transcrito com baixa confiança → confirmar. Nunca inventar uma confiança que o modelo não dá. O uso no diálogo (limiares) é da PHASE_10 item 2.

## Arquivos/módulos
`voice/asr/*`, `voice/bench/*`, `personalization/*`, `nlu/ContactMatcher`, `nlu/Phonetics`, `dialog/*` (estado → viés), `data/` (migration se precisar), docs (TD novo, VALIDATION, KNOWN_LIMITATIONS).

## Critérios de implementação
- Dependência ou modelo novo só com registro em TECHNICAL_DECISIONS; modelos baixados no PC e enviados ao aparelho (sem INTERNET, TD-15).
- Voz, contatos e personalização ficam só no aparelho.
- Nenhuma lista fixa de nomes no app; nada de dados forçados no banco.
- Não chamar de "treinamento" o que é viés ou dicionário (TD-16).

## Testes
- JVM: pares reais de confusão (Natan × Nonato Paraíba deve exigir confirmação; Berlã/Bernan/Bernã → mesmo contato quando ele existir); corpus dourado.
- Aparelho: benchmark do item 2 com pelo menos 2 vozes diferentes; teste de nomes com contatos reais; RAM e latência.

## Critérios de aceitação
- [ ] Linha de base medida e registrada.
- [ ] Modelo(s) decidido(s) com números (TD novo).
- [ ] Acerto de nome top-1 acima da linha de base (meta fixada após a medição).
- [ ] 0 execuções para contato errado.
- [ ] Latência e RAM dentro de PRODUCT §7 no pior caso.

## Resultado esperado
Reconhecimento que se adapta aos contatos e à fala de cada usuário, no próprio aparelho, com ganho medido e sem risco de agir para a pessoa errada.

## Limitações conhecidas
KL-05, KL-21. Fine-tuning acústico segue fora do escopo (TD-16).

## Progresso
- **Inc. 1 (2026-12-11, só JVM; aparelho desconectado) — itens 4e, 4f, 4h e limitação "novo/nova":**
  - 4e: `Normalizer.clean` mantém o "ã" final como "an" ("Natã" → "natan"; vale para fala e contatos; "não"/"mãe" intactos); `Phonetics.key`: "m" final ≡ "n".
  - 4f: `ContactMatcher.spokenAcronyms` gera no aparelho a forma falada das siglas de cada contato ("Natan CTF" → variante "Natan cetefe"; sigla = 2–5 maiúsculas sem vogal, ou ≤ 1 vogal em nome com minúsculas). Nova pontuação por esqueleto de consoantes quase igual (≥ 0,85 × 0,85, sempre < 0,9 → confirma).
  - Palavra comum dentro do nome ("Camila CTF **Novo**"): aceita em `find` e na regra de apelido só se faz parte do nome do contato (`ContactMatcher.nameHasAll`).
  - 4h: `IntentType.LIST_CONTACTS` ("quais contatos têm o nome X?", "tem algum contato chamado X?") → "Dois contatos: A e B." (`ContactMatcher.withName`: palavras iguais ou de mesmo som; até 6 nomes). Só fala, não age.
  - Resultado com as transcrições reais do teste 13:33 (`NameMatchingTest`): "Natã" → Natan CTF 0,90 (antes Nonato Paraíba 0,75); "Nataã/Nathã" → Natan CTF 0,75 (confirma); "Camilla Set Novo" 0,74, "Camilo Seteff Novo" 0,85, "Camila Cet Novo" 0,74 → Camila CTF Novo; "Camila Set Brito" 0,76 → Camila CTF Brito; "Berlã" → Bernan 0,71. "nota" segue → Nonato Paraíba 0,75 (confirma). Não resolvido: "Ce T F" (o ASR separa as letras e "ce" vira "você").
  - JVM 120/120, golden 213/213, ASR-robustez 24/25. Testes de destinatário seguro passaram a usar "Nota" (outra transcrição real) como nome parecido.
- **Inc. 2 (2026-12-11) — item 2, parte PC:** `tools/bench_pc.py` no corpus gravado (25 cmd + 5 dit, 1 voz, sem nomes). Intenção+contato pelo NLU real: `nemo-pt` 23/25 (WER cmd 24,3%, dit 20,3%); **Parakeet TDT pt-BR int8 24/25 (19,6%, 8,5%)**, 670 MB e ~4× mais lento no PC; Kroko PT streaming 22/25 (22,4%, 8,5%), 156 MB, precisa de ~2 s de silêncio no fim. Detalhes em VALIDATION. Ramo transducer do NeMo híbrido não testado (exportação exige o NeMo no PC). **Sem decisão:** faltam RAM/latência no aparelho e o corpus com nomes reais (item 1) para medir acerto de nome e hotwords.
