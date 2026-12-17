# CONTACT_RESOLUTION_RESEARCH_MATRIX — técnicas estudadas × AssistenteZap
Base: [CONTACT_RESOLUTION_ARCHITECTURE.md](CONTACT_RESOLUTION_ARCHITECTURE.md). Data: 2026-12-17.

**Como ler:**
- "Resultado publicado" é o que os autores relatam, no idioma, dataset e modelo **deles**. Não é previsão para este app (pt-BR, offline, Sherpa 1.13.8, voz de pessoas cegas e idosas).
- A leitura dos trabalhos foi feita pelo resumo e pela página de cada um; os textos completos não foram lidos. Números não confirmados no texto completo estão marcados como "segundo o resumo".
- **[API]** = verificado na API Kotlin do `sherpa-onnx-1.13.8.aar`. **[M]** = medido no experimento ASR de 2026-12-16/17.

## 1. Capacidades reais do ASR, por modelo (§7 do pedido)
Camada: R = runtime Sherpa; M = modelo; A = app.

| Recurso | NeMo CTC (`nemo-pt`, produção) | Parakeet TDT (v3 / fine-tune pt-BR) | Kroko PT (Zipformer2 streaming) | Whisper (só comparador) |
|---|---|---|---|---|
| N-best | não existe na API [API] | não existe [API] | não existe [API] | não no sherpa; whisper.cpp tem beam, mas a CLI/API mostram só a melhor hipótese |
| Lattice | não | não | não | não |
| Score acústico por token | não exposto (`OfflineRecognizerResult` sem probabilidade) [API]; exigiria mudar o JNI/runtime | não exposto [API] | **sim**: `OnlineRecognizerResult.ysProbs` [API]; utilidade como confiança não medida | não no sherpa |
| Score de LM | não há LM | não há LM no `OfflineRecognizerConfig` [API] | `OnlineLMConfig` existe (RNN-LM, shallow fusion) [API]; não há LM pt-BR disponível → pesquisa | — |
| Timestamps de tokens | campo `timestamps` existe [API]; preenchimento para NeMo CTC não verificado | `timestamps` + `durations` (TDT) [API]; não verificado no app | `timestamps` [API] | — |
| Hotwords / contextual biasing | **não**: a doc do sherpa diz só transducer + `modified_beam_search` | **sim** [M]: `hotwordsFile`/`hotwordsScore`, e **por fala** com `createStream(hotwords)` [API]; precisa do `bpe.vocab` (o do v3 serve para o fine-tune pt-BR) [M]; custo +~10% de latência no PC [M] | em tese sim (transducer); o pacote não tem o modelo/vocabulário BPE → não testado | não no sherpa; whisper.cpp tem "prompt inicial" (outro mecanismo, não testado) |
| Shallow fusion | não | não na API offline | só via `OnlineLMConfig` (sem LM pt-BR) | — |
| CTC com grafo FST (HLG) | só `OnlineCtcFstDecoderConfig` (**streaming**) na API Kotlin [API]. Para CTC offline, exigiria mudar o runtime/JNI **e** construir o grafo (léxico + LM) fora do aparelho. Grafo dinâmico por usuário no aparelho → pesquisa | n/a | n/a (é transducer) | n/a |
| 2ª passagem | possível no app (decodificar de novo o mesmo áudio), mas o CTC não tem viés: a 2ª passagem daria o mesmo texto | possível: decodificar de novo **só o trecho do nome** com hotwords fortes. Exige os timestamps do trecho (não verificados) | possível em tese | — |
| Recuperação fora do lattice (Serrino) | impossível como publicada (não há lattice nem hipóteses fonêmicas) | idem | idem | idem |
| Spotting de palavra-chave | `KeywordSpotter` existe [API], mas exige um modelo KWS (transducer streaming); compatibilidade com Kroko não verificada | — | ver ao lado | — |
| Memória / latência no aparelho [M] | +197 MB, p50 107 ms | +1 GB, p50 264–346 ms | +246 MB, p50 396 ms | small: +796 MB, p50 1,97 s (TD-04) |

**Consequência:** a resolução precisa funcionar só com o texto. Hotwords e `ysProbs` são complementos que dependem do modelo escolhido no benchmark.

## 2. Matriz das técnicas
Prioridade: **P1** = experimentar já, sem depender do ASR · **P2** = depois do benchmark de ASR · **P3** = exige pesquisa adicional · **✗** = incompatível hoje.

| Técnica | Estudo de referência | Problema resolvido | Arquitetura exigida | Compatibilidade com o AssistenteZap | Custo computacional | Treino? | Offline? | Prior. | Limitações / evidência ausente |
|---|---|---|---|---|---|---|---|---|---|
| LM de classe com contatos inseridos no grafo do decodificador | Aleksic et al., ICASSP 2015 (só a referência bibliográfica confirmada); McGraw et al., ICASSP 2016 (arXiv 1603.03185): contatos do usuário injetados no grafo em tempo de execução, no aparelho | nomes raros fora do vocabulário | decodificador com LM/WFST e classes (sistema híbrido ou CTC+FST) | **✗ hoje**: NeMo CTC offline sem FST na API Kotlin; Parakeet sem LM. Exigiria runtime novo (ex.: decodificador com HLG offline) e grafos montados no aparelho | médio (compor grafo por usuário) | não para o LM de classe; o modelo acústico teria de se adequar | sim | P3 | Sistemas de 2015–16 (híbridos/LSTM, inglês, Google). Sem evidência para pt-BR/CTC NeMo |
| Shallow fusion de 1ª passada + **de-biasing na 2ª passada** | Gourav et al., ICASSP 2021 (arXiv 2102.07739): segundo o resumo, até 16% no conteúdo personalizado na 1ª passada e ~14% a mais com o de-biasing | viés sem estragar o resto; controle de falso positivo | E2E com beam search + reescore | parcial: o equivalente prático de 1ª passada são as hotwords do Parakeet. O "de-biasing" pode ser imitado no app: decodificar com e sem viés e exigir confirmação quando o nome só aparece com viés | +1 decodificação (~+100–350 ms no aparelho [M]) | não | sim | P2 | Alexa, inglês, dados internos. O nosso teste mostrou o risco: com hotwords, o envio errado subiu de 1 para 6 [M] |
| Árvore de reforço de frases (phrase boosting) em transducer/CTC | Bataev et al., "TurboBias 2.0" (arXiv 2608.21343, NVIDIA): grafo de reforço sem caixa, listas por fluxo, streaming; segundo o resumo, F-score contextual 62,2 → 81,7 no Earnings22. Antecessor TurboBias (arXiv 2508.07014) cobre CTC, transducer e AED, no NeMo | nomes do usuário reconhecidos sem treino | NeMo (GPU, batches); a ideia equivalente no sherpa = hotwords por fala | conceitualmente = `createStream(hotwords)` do sherpa (transducer). A implementação do TurboBias para CTC está no NeMo (Python/GPU), **não** no sherpa → não utilizável no Android sem portar | baixo no sherpa (transducer) | não | sim | P2 | Inglês/médico, GPU. Não há evidência de que a variante CTC do TurboBias exista no sherpa-onnx |
| Adaptador contextual com pronúncia (fonemas + texto) | Pandey et al., "PROCTER", ICASSP 2023 (arXiv 2303.17131): RNN-T com embedding fonêmico do contexto; segundo o resumo, 7% de WER em nomes de dispositivos (zero-shot) | nomes com grafia rara ou pronúncia diferente da grafia | módulo neural treinado acoplado ao RNN-T, com dicionário de pronúncias | **✗**: exige treinar o adaptador e mudar a arquitetura do modelo; o sherpa não tem esse módulo | baixo na inferência | **sim** (adaptador) | sim | P3 | Inglês; fora do alcance sem pipeline de treino. **Aproveitável a ideia:** guardar pronúncia/forma falada junto do nome, como já faz a sigla falada |
| Desambiguação contrastiva de entidades com fonemas | He et al., "PARCO" (arXiv 2509.04357): encoder fonêmico, perda contrastiva (InfoNCE) entre entidades parecidas, filtragem hierárquica; Conformer AED; AISHELL-1 e inglês | homófonos e entidades com vários tokens | AED treinado com codificador de contexto | **✗** para o modelo (treino). **Aproveitável a ideia:** tratar entidades foneticamente próximas como **concorrentes explícitas** → os grupos de homófonos do resolver | — | sim | sim | P3 (modelo) / **P1 (ideia no resolver)** | Chinês/inglês; o ganho do modelo não se transfere |
| Tokenização de subpalavras guiada pela pronúncia, para CTC | Lei et al. (Apple; arXiv 2310.09988, out/2023): tokenizações extras das entidades a partir da pronúncia + viés contextual + normalização do prior | personalizar **CTC** para nomes | CTC com mecanismo de viés (grafo) + G2P | **✗ hoje**: o NeMo CTC no sherpa não tem viés. Se um dia houver grafo/viés para CTC, a ideia de gerar várias formas de cada nome serve | baixo | não para o modelo; precisa de G2P | sim | P3 | Inglês; depende de algo que o runtime não tem |
| Recuperação de entidades fora do lattice | Serrino et al., Interspeech 2019 (Google): subgrafos do lattice → hipóteses fonêmicas → inserir entidades próximas; segundo o resumo, WER de lattice 11,5 → 4,9% em entidades; "compacto para rodar no aparelho" | nome que **não aparece** na transcrição | lattice + hipóteses fonêmicas por intervalo de tempo | **✗** como publicada (sem lattice). **Aproveitável:** recuperação fonética **sobre o texto** (o que o `ContactMatcher` já faz) e, se houver timestamps, decodificar de novo o trecho | baixo/médio | não | sim | P1 (versão sobre texto) / P3 (com áudio) | Precisa de lattice; inglês |
| Correção de entidades pós-ASR por similaridade fonética + textual | "Gandikota et al. (2026)" **não localizado**. Próximos encontrados: PED-NEC (arXiv 2508.20700, recuperação de entidades pela semelhança do **áudio** + correção de texto); arXiv 2603.16411 (correção pós-ASR com LLM, 8–46% de E-WER segundo o resumo) | nome transcrito errado | recuperador fonético + corretor; os recentes usam LLM | sim, a versão **sem LLM** (TD-06): é o `ContactMatcher` + `Phonetics` v2. Com LLM: ✗ (sem LLM no MVP, memória) | baixo sem LLM | não | sim | **P1** | A referência pedida não foi encontrada; não usar números dela |
| Módulo semântico multilíngue com voz (wayfinding) | "Ceylan et al. (2026)" **não localizado** (nenhum resultado com esse título/autor) | — | — | não avaliado | — | — | — | — | Pedir a referência exata (DOI/arXiv) antes de usar |
| Personalização no aparelho com fala sintetizada (TTS) | Sim et al. (Google; arXiv 1912.09251, 2019): fine-tuning no aparelho para nomes, com TTS gerando áudio dos nomes; segundo o resumo, recall de nomes 64,4% (corrigindo só nomes) e 73,5% | nomes do usuário | E2E com treino no aparelho | **✗** para treino (o pedido proíbe). **Aproveitável sem treino [H]:** usar o TTS da produção (Piper) para **detectar homófonos** (áudio idêntico com síntese determinística; já medido para Natan/Nathan) e para gerar áudio de teste dos nomes de cada usuário no corpus | geração ~0,3–1 s por nome no aparelho (fora da fala; em segundo plano) | treino ✗ / detecção não | sim | **P1** (detecção) | Áudio idêntico no TTS ≠ pronúncia idêntica da pessoa: serve como **suficiente** para declarar homofonia, não como necessário |
| Viés com entidades em vetores latentes (hiper-rede) | Taguchi et al., "BaLEEN" (arXiv 2609.36913, set/2026): LM e ASR congelados, Perceiver comprime as palavras-chave, injeção no encoder; CTC; fala sintética; segundo o resumo, −8,7% de palavras-chave perdidas | viés em **CTC** sem mexer no modelo base | hiper-rede treinada + acesso às camadas internas do encoder | **✗ hoje**: exige treinar a hiper-rede, exportar um ONNX com ponto de injeção e mudar o runtime. Interessante para o NeMo CTC, mas é pesquisa | zero na inferência com vieses pré-calculados (segundo os autores) | sim (hiper-rede, uma vez, fora do aparelho) | sim | P3 | Recente, sem replicação encontrada; dados sintéticos |
| Normalização fonética pt-BR para nomes | `metaphonebr` (Ipea, pacote R; regras públicas; preserva a vogal final); Metaphone-ptBR (Launchpad); estudo UFSM 2017 (Soundex/Metaphone adaptados × Levenshtein) | grafias diferentes, mesmo som | função de codificação em Kotlin puro | **sim**: porte sem dependência; comparar com o `Phonetics.key` atual no corpus | desprezível | não | sim | **P1** | Feitos para **pareamento de cadastros**, não para erros de ASR; a adequação tem de ser medida |
| Interface de voz offline para cegos | Oumard, Kreimeier e Götzelmann, PETRA 2022: assistente offline avaliado com 7 participantes cegos/baixa visão; os participantes não perceberam limitação por ser offline | requisitos de acessibilidade | — | requisitos já seguidos (offline, privacidade). Reforça: perguntas curtas, atributos falados com clareza, não sobrecarregar a memória auditiva (oferecer no máximo 2–3 opções por vez) | — | — | sim | P1 (requisito) | Amostra pequena; não trata de contatos homófonos |

## 3. Prontas para experimentar × exigem pesquisa
**Prontas (P1, sem depender do ASR, sem treino):**
1. Grupos de homófonos/homônimos no léxico + desambiguação por atributo (ideia do PARCO aplicada a regras).
2. Codificação fonética pt-BR com vogais e várias formas (comparar com `metaphonebr` e com a atual).
3. Detecção de homofonia pelo TTS (síntese determinística, áudio idêntico) para os pares já suspeitos.
4. Recuperação fonética sobre o texto, com top-K maior e evidências separadas.
5. Calibração dos limiares com corpus rotulado.

**Depois do benchmark (P2):** hotwords por fala (Parakeet), com a regra "nome vindo do viés confirma"; de-biasing imitando a 2ª passada; uso de `ysProbs` (Kroko) como confiança.

**Exigem pesquisa (P3):** LM de classe/FST para CTC, BaLEEN, PROCTER/PARCO como modelo, 2ª passagem acústica restrita ao trecho do nome, KWS para nomes, LM pt-BR para shallow fusion.

## 4. Fontes
- Sherpa-ONNX, hotwords: https://k2-fsa.github.io/sherpa/onnx/hotwords/index.html
- Aleksic et al. 2015 (ICASSP, pp. 5172–5175): https://dblp.org/rec/conf/icassp/AleksicAEKCM15.html
- McGraw et al. 2016: https://arxiv.org/abs/1603.03185
- Gourav et al. 2021: https://arxiv.org/abs/2102.07739
- Bataev et al. TurboBias 2.0: https://arxiv.org/pdf/2608.21343 · TurboBias: https://arxiv.org/abs/2508.07014
- Pandey et al. PROCTER: https://arxiv.org/abs/2303.17131
- He et al. PARCO: https://arxiv.org/abs/2509.04357
- Lei et al.: https://arxiv.org/abs/2310.09988
- Serrino et al. 2019: https://www.isca-archive.org/interspeech_2019/serrino19_interspeech.html
- PED-NEC: https://arxiv.org/abs/2508.20700 · correção pós-ASR com LLM: https://arxiv.org/abs/2603.16411
- Sim et al. 2019: https://arxiv.org/abs/1912.09251
- Taguchi et al. BaLEEN: https://arxiv.org/pdf/2609.36913
- metaphonebr: https://cran.r-project.org/web/packages/metaphonebr/readme/README.html · estudo UFSM: https://sol.sbc.org.br/index.php/erbd/article/download/3035/2997
- Oumard et al. 2022: https://dblp.uni-trier.de/rec/conf/petra/OumardKG22.html
