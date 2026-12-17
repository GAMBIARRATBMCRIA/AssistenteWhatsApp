# ASR_MODEL_COMPARISON — comparação de modelos de ASR (experimento 2026-12-16/17)
Pedido: `prompt.md` (raiz). Corpus: [ASR_TEST_CORPUS.md](ASR_TEST_CORPUS.md). Dados por gravação: [ASR_BENCHMARK_RESULTS.csv](ASR_BENCHMARK_RESULTS.csv). Recomendação: [ASR_INTEGRATION_RECOMMENDATION.md](ASR_INTEGRATION_RECOMMENDATION.md).

**Antes de ler os números:** o corpus tem **1 voz humana** (30 frases, já usadas antes) e **288 frases sintéticas** (4 vozes Piper masculinas). Não há voz idosa, feminina nem gravação nova reservada (`real_final` = 0). Os números servem para **comparar modelos entre si**. Eles não dizem a precisão real com o público-alvo.

## 1. Candidatos e viabilidade
| Id | Modelo | Runtime | Arquivos | Licença | Situação |
|---|---|---|---|---|---|
| `nemo-pt` | NeMo FastConformer híbrido pt, ramo CTC, int8 (produção, md5 `bee008d4…` = aparelho) | Sherpa-ONNX 1.13.8 `OfflineRecognizer` | 131 MB | (TD-04) | referência |
| `parakeet-v3` | NVIDIA Parakeet TDT 0.6B **v3** multilíngue (25 línguas europeias), int8 oficial do sherpa-onnx (`asr-models/sherpa-onnx-nemo-parakeet-tdt-0.6b-v3-int8`) | Sherpa 1.13.8, `nemo_transducer` | 672 MB | CC-BY-4.0 | testado PC + aparelho |
| `parakeet-ptbr` | fine-tune **pt-BR** do Parakeet TDT 0.6B v3 (comunidade, `joaorura/parakeet-tdt-0.6b-v3-ptBR-sherpa-onnx-int8`) | idem | 670 MB | CC-BY-4.0 | testado PC + aparelho. Incluído para medir a diferença pt-PT × pt-BR (§1.B do pedido) |
| `kroko-pt` | Kroko PT Community, Zipformer2 **streaming** int8 (`ryusei-46/kroko-asr-ONNX`, separação do `.data` original da Banafo feita por terceiro) | Sherpa 1.13.8 `OnlineRecognizer`. Também é ONNX puro: dá para rodar com ONNX Runtime, mas o decodificador transducer teria de ser reescrito | 156 MB | CC-BY-SA (versão não declarada); a Banafo vende modelos "commercial/OEM" à parte | testado PC + aparelho |
| `whisper-{base,small}-sherpa` | Whisper multilíngue int8, `language=pt` (configuração da avaliação anterior, TD-04) | Sherpa 1.13.8 | 160 / 375 MB | MIT | só PC (já medido no aparelho em 2026-12-11) |
| `whispercpp-{base,small}` | Whisper multilíngue GGML q8_0, whisper.cpp b5907 (`whisper-cli -l pt`, beam padrão) | whisper.cpp (nativo, C/C++) | 82 / 264 MB | MIT | só PC (ver §6) |

Compatibilidade verificada no AAR 1.13.8 do app: `OfflineTransducerModelConfig` + `modelType = "nemo_transducer"` (Parakeet) e `OnlineRecognizer`/`OnlineTransducerModelConfig` (Kroko) existem e carregam no aparelho. A API Kotlin **não dá N-best** para nenhum modelo. Só o `OnlineRecognizerResult` (Kroko) traz `ysProbs`, a probabilidade por token, que pode servir de confiança. O offline (nemo, Parakeet) traz só `tokens`, `timestamps` e `durations`.

## 2. Método
- Mesmos 318 WAVs de 16 kHz para todos os modelos, sem VAD (o arquivo inteiro), 4 threads, aquecimento de 1 arquivo antes de medir. O Kroko recebe 2 s de silêncio no fim para esvaziar o streaming.
- **PC:** i7-10700K, Python 3.13, `sherpa-onnx==1.13.8` (mesma versão do app) e whisper.cpp b5907. Um processo por modelo. Pico de RAM = *peak working set*.
- **Aparelho de referência:** Samsung Galaxy M55 (SM-M556B), Snapdragon 7 Gen 1 (SM7450), 7 GB de RAM, Android 15. Classe de experimento `voice/bench/AsrExpActivity` num processo isolado (`:asrexp`), um modelo por processo. RAM = PSS do processo.
- NLU **real** (`RuleBasedInterpreter` + `ContactMatcher`) e a **mesma regra de decisão de destinatário do `DialogManager`** (`AsrBenchNluHarness`, JVM): ONE = age direto (≥ 0,9); UNCERTAIN = "Você quis dizer X?"; AMBIG = "Qual deles?"; NOTFOUND = "Não achei". Não inclui a preferência por nome recém-anunciado.
- Erro de transcrição e erro de resolução de contato são contados **separadamente**. "Nomes" = grafia esperada presente no texto (sem acento; a coluna de grafia exata está no CSV). "Contato" = destinatário certo após a resolução (direto ou com confirmação), mesmo com outra grafia.
- `ERRADO_DIRETO` = o diálogo agiria **sem perguntar** para a pessoa errada (o erro grave).
- Comando completo = intenção + contato + ordinal + corpo corretos.

## 3. Resultados no aparelho (números que valem)
### 3.1 Precisão
| Modelo | WER real (1 voz) | WER sintético | Nomes certos¹ | Contato identificado¹ | ERRADO_DIRETO¹ | Não achou¹ | Intenção | Comando completo |
|---|---|---|---|---|---|---|---|---|
| nemo-pt | 22,9% | 25,4% | 142/296 (48%) | 169/248 (68%) | 1 | 76 | 269/305 (88,2%) | 196/305 (64,3%) |
| parakeet-v3 | 23,5% | 20,3% | 197/296 (67%) | 199/248 (80%) | 2 | 46 | 276/305 (90,5%) | 210/305 (68,9%) |
| **parakeet-ptbr** | **15,7%** | **18,5%** | **212/296 (72%)** | **203/248 (82%)** | 1 | 44 | **278/305 (91,1%)** | **216/305 (70,8%)** |
| kroko-pt | 17,5% | 22,3% | 202/296 (68%) | 199/248 (80%) | **0** | 48 | 263/305 (86,2%) | 213/305 (69,8%) |

¹ Frases sintéticas sem os homófonos (h01–h04 estão no §4). Só na voz real (25 comandos): intenção nemo 24, v3 22, pt-BR 24, Kroko 23; comando completo nemo **22**, v3 19, pt-BR 21, Kroko 19. Nesse conjunto pequeno o nemo-pt não perde.

WER por condição (sintético, aparelho):
| Modelo | normal | lenta | volume baixo (−20 dB) | hesitação |
|---|---|---|---|---|
| nemo-pt | 20,9% | 17,0% | 30,9% | 41,5% |
| parakeet-v3 | 14,5% | 10,6% | 32,5% | 34,8% |
| parakeet-ptbr | 13,5% | 10,3% | **23,8%** | 36,1% |
| kroko-pt | 17,3% | 11,5% | 31,2% | 38,9% |

### 3.2 Desempenho e memória (processo isolado; RAM só relatada, não é critério nesta etapa)
| Modelo | Tamanho | Carga a frio | Aquecimento | Latência p50 / p95 / média | RTF | PSS carregado (Δ) | Pico (Δ) | Δ após liberar |
|---|---|---|---|---|---|---|---|---|
| nemo-pt | 131 MB | 2,1 s | 0,18 s | **107 / 145** / 110 ms | 0,04 | +197 MB | +263 MB | +119 MB |
| parakeet-v3 | 672 MB | 5,1 s | 0,52 s | 264 / 356 / 269 ms | 0,09 | +1021 MB | +1021 MB | +272 MB |
| parakeet-ptbr | 670 MB | 5,2 s | 0,55 s | 346 / 467 / 355 ms | 0,12 | +1015 MB | +1015 MB | +298 MB |
| kroko-pt | 156 MB | **9,4 s** | 0,59 s | 396 / 672 / 445 ms | 0,15 | +246 MB | +270 MB | +144 MB |

Latência = só a decodificação de uma fala já gravada (2–5 s), sem VAD nem TTS. A meta do PRODUCT §7 é resposta ≤ 2 s após o fim da fala. Todos cabem, mas o ASR do Parakeet/Kroko consome 0,25–0,7 s desse orçamento, contra 0,1–0,15 s do nemo-pt.

### 3.3 Estabilidade, liberação de memória e convivência com o TTS (aparelho)
- **Sessões repetidas:** 2 processos separados × 318 arquivos → transcrições **idênticas (318/318)** nos 4 modelos. A 2ª passada no mesmo processo também foi idêntica (30/30). Nenhuma falha ou queda.
- **5 ciclos carregar → 5 falas → liberar:** saídas idênticas em todos. O tempo de carga é constante (nemo 2,3–2,5 s; v3 4,3–4,4 s; pt-BR 4,6 s; Kroko 10,2–10,5 s). O PSS após liberar **não cresce** de um ciclo para o outro: nemo 224–227 MB, Kroko 266–268 MB, Parakeet oscila 241–366 MB sem tendência. Não há vazamento em 5 ciclos.
- Liberar o reconhecedor **não devolve toda a memória** ao sistema (o alocador nativo retém 120–300 MB). Só encerrar o processo devolve tudo.
- **Com o Piper (miro-high) carregado e gerando fala em paralelo:** saídas idênticas (10/10) em todos. A latência média sobe de 110 → 132 ms (nemo), 269 → 353 (v3), 355 → 435 (pt-BR) e 446 → 522 (Kroko). PSS de TTS + ASR: 358 / 1056 / 1065 / 421 MB; pico 444 / 1141 / 1081 / 482 MB. Isso foi com 7 GB de RAM e ~2,7–3,0 GB disponíveis. O processo do experimento não foi encerrado pelo sistema. O *lowmemorykiller* registrou eventos durante o teste, mas não identifiquei quais processos encerrou: o efeito sobre outros apps não foi medido.
- 100% offline: nenhuma chamada de rede (o app não tem permissão INTERNET, TD-15).

## 4. Nomes homófonos (§5 do pedido)
Agenda B: "Natan Silva" (id 7) **e** "Nathan Silva" (id 8, apelido "Nathan do trabalho").

**ASR — grafia produzida (aparelho, 8 áudios por frase):**
| Frase falada | nemo-pt | parakeet-v3 | parakeet-ptbr | kroko-pt |
|---|---|---|---|---|
| "…para o Natan." (agenda A) | Natahã/Nataã/Nathã/Natam (nunca "Natan") | Natan 7/8 | Natan 7/8 | Natan 8/8 |
| "…para o Nathan Silva." (h03) | Natahã/Nataã… | **Natan** 6, Nathan 1 | **Natan** 6, Nathan 2 | Natan 4, Nathan 3 |

**Decisão do diálogo** (h02 + h03 = 16 áudios por modelo; o correto é perguntar). Execuções diretas para um dos dois, decididas só pela grafia: nemo-pt 2 · Parakeet v3 15 · Parakeet pt-BR 16 · Kroko 15. Em h04 ("…para o **Nathan do trabalho**", apelido do id 8), os transducers mandaram para **Natan Silva** sem perguntar em 6–7 de 8.

**Hipóteses alternativas:** nenhuma via API Kotlin. O CTC guloso e os transducers devolvem só uma hipótese. O Kroko dá probabilidade por token.

**Contexto e agenda:** o `ContactMatcher` dá 1,00 à grafia exata, mesmo havendo um homófono na agenda. Por isso o diálogo age sem perguntar. O nemo-pt "acerta" por acidente: escreve tão mal que cai em ambiguidade. **Um ASR melhor aumenta esse risco.**

**TTS:** com a síntese determinística (ruído zerado), o Piper miro-high gera **áudio idêntico** para "Você quer enviar para Natan Silva?" e "…Nathan Silva?". Também para Thaís/Taís e Maicon/Maycon. A confirmação falada **não permite** perceber a diferença. Pela regra do pedido, ela **não vale** como confirmação.

Proposta de desambiguação: [ASR_INTEGRATION_RECOMMENDATION.md §4](ASR_INTEGRATION_RECOMMENDATION.md).

## 5. Outros achados
- **Parakeet v3 multilíngue troca de idioma em falas curtas reais.** Na voz do usuário, "Pode enviar." saiu "Понивья." e "Repete por favor." saiu "Опять фагу." (russo); em volume baixo saiu inglês. Foram 9/318 saídas em outro idioma no aparelho, contra 1–4 dos outros. "Pode enviar" é a confirmação de envio. O fine-tune pt-BR acertou as duas. Essa é a diferença pt-PT/multilíngue × pt-BR que dá para medir aqui.
- Execuções erradas **fora** dos homófonos (raras, mas existem com qualquer modelo): "Camila CTF **no ovo**" → contato "CTF" (Parakeet v3 2×, pt-BR 1×). A sigla isolada casa 1,00 com outro contato. "Joelma" → "João" (nemo-pt). Com o Kroko: 0.
- Falha do NLU no texto correto (não é ASR): "Não, cancela isso." → UNKNOWN.
- **Hotwords (só PC, conjunto sintético sem homófonos, 256 áudios).** Testadas com `modified_beam_search` e os nomes + apelidos da agenda, peso 1,5. O fine-tune pt-BR usa o mesmo `tokens.txt` do v3 (byte a byte), então o `bpe.vocab` do v3 serve para ele.

  | Variante | Nomes | Contato | Não achou | ERRADO_DIRETO | WER | p50 PC |
  |---|---|---|---|---|---|---|
  | v3 guloso → beam → **beam + hotwords** | 196 → 197 → **228**/296 | 199 → 200 → 214/248 | 46 → 45 → 31 | 2 → 2 → 2 | 20,3 → 20,0 → 18,8% | 139 → 151 → 152 ms |
  | pt-BR guloso → beam → **beam + hotwords** | 213 → 207 → **243**/296 | 206 → 205 → 219/248 | 41 → 43 → 23 | **1 → 0 → 6** | 17,5 → 18,3 → 15,8% | 181 → 209 → 205 ms |

  **Risco medido:** no pt-BR, as hotwords transformaram falas pouco claras no nome **exato de outro contato**, e o diálogo agiria sem perguntar: "Gleidson" → "Cleiton" (2×) e "Luís" (2×); "Joelma" → "João"; "Vê as mensagens do Lucídio" → "**Pedro** mensagem do Lucídio". Hotwords só são seguras com uma regra extra: um nome que veio do viés (ou de baixa confiança) exige confirmação. Outras ressalvas: lista = a própria agenda do teste, peso não ajustado, vozes sintéticas, **não medido no aparelho**. O Kroko não traz `bpe.vocab`: hotwords não testadas nele.
- Aparelho × PC: 8–24% das transcrições diferem (kernels int8 de ARM × x86), mas os agregados ficam a ±1 ponto. Os números do PC não substituem os do aparelho, sobretudo na latência (aparelho 2–3× mais lento).

## 6. Whisper (descartado nesta etapa, com medição)
Resultados no PC, no mesmo corpus. Para comparar: nemo-pt WER real 24,1%, Parakeet pt-BR 16,3%.
| Configuração | WER real | WER sint. | Nomes | Contato | ERRADO_DIRETO | Intenção | Completo | p50 PC | Pico RAM PC |
|---|---|---|---|---|---|---|---|---|---|
| whisper-base (sherpa) | 61,4% | 53,7% | 89/296 | 101/248 | 3 | 179/305 | 102/305 | 274 ms | 459 MB |
| whisper-small (sherpa) | 31,9% | 35,1% | 149/296 | 155/248 | 5 | 229/305 | 163/305 | 902 ms | 902 MB |
| whisper.cpp base q8 | 48,8% | 48,3% | 124/296 | 119/248 | 3 | 193/305 | 120/305 | 746 ms | 236 MB |
| whisper.cpp small q8 | 33,1% | 32,0% | 161/296 | 164/248 | 5 | 247/305 | 179/305 | 2482 ms | 553 MB |

O whisper.cpp melhora o base em relação ao Sherpa (WER 54 → 48%) e empata no small, ao custo de 2,7× a latência (beam 5). Ainda assim fica atrás do nemo-pt em todas as métricas e tem mais execuções erradas. No aparelho, o whisper-small via Sherpa já tinha medido p50 de 1,97 s (2026-12-11). **Não é finalista**, então não foi integrado no Android: isso exigiria compilar o whisper.cpp com o NDK, que não está instalado. A decisão anterior de descartar o Whisper se mantém.

## 7. Limitações (o que NÃO foi medido)
- Nenhuma voz idosa, feminina, com sotaque regional ou com fala lenta/hesitação **real**. Só 1 voz humana, já usada antes. O conjunto `real_final` não existe ainda.
- Teste **ao vivo** com microfone, VAD/endpointing e diálogo completo com Parakeet/Kroko: não feito. O mecanismo de troca está pronto (`--es asrmodel`, ver recomendação).
- Hotwords no aparelho e ramo transducer do NeMo híbrido atual: não testados (exige exportação com o NeMo no PC).
- Pior caso de aparelho (KL-21): só o M55 (7 GB). Em aparelho de 3–4 GB, os +1 GB do Parakeet não foram testados.
- O pico de RAM no PC para o whisper.cpp é do processo filho (amostrado a cada 20 ms).

## 8. Reprodução
`tools/asr_bench/`: `build_corpus.py` → `run_asr.py <modelo>` (PC) ou `AsrExpActivity` (aparelho: `adb shell am start -W -f 0x10008000 -n br.com.assistentezap/.voice.bench.AsrExpActivity --es model <id>`; saída em `files/asr_exp/out/`) → `score.py prep` → `./gradlew :app:testDebugUnitTest --tests '*AsrBenchNluHarness*' --rerun` (o `--rerun` é obrigatório: sem ele o Gradle reaproveita a saída antiga) → `score.py final`.
