# CONTACT_RESOLUTION_RESEARCH_MATRIX — técnicas estudadas × AssistenteZap (v2.2)
Base: [arquitetura](CONTACT_RESOLUTION_ARCHITECTURE.md) · etapas citadas: [plano](CONTACT_RESOLUTION_REFACTORING_PLAN.md) · [testes](CONTACT_RESOLUTION_TEST_PLAN.md) · memória fonética: [PHONETIC_MEMORY](PHONETIC_MEMORY.md).

**Estado (2026-12-17, HEAD `07b95a5`):** este documento é de **pesquisa**; a coluna "Prior." diz o que **pode** entrar, não o que entrou. Das técnicas abaixo, só existem no código a recuperação fonética (linha 1, já era do `ContactMatcher`) e a **memória fonética individual** (linha nova, abaixo; **Parcialmente implementada**: antecipa parte da E8; **Pendente de validação**). Todas as demais P1 (grupos, identidade pelo número, conferência sequencial, codificação pt-BR) estão **Planejadas**: as etapas E0–E7 não foram iniciadas. Nenhum resultado desta tabela vem da memória fonética: ela **não alterou o ASR**, então os resultados de ASR (§1) seguem valendo como medidos.

## Níveis de evidência (usados em todas as linhas)
| Nível | Significado | Exemplo |
|---|---|---|
| **N1** | medido **no aplicativo/aparelho** de referência | latência do nemo-pt no M55 |
| **N2** | validado experimentalmente em **corpus local**, fora do app (PC, harness) | hotwords no PC com o NLU real |
| **N3** | sustentado por publicação ou documentação técnica, **não reproduzido** aqui | ganhos relatados em inglês/chinês |
| **N4** | hipótese técnica ainda não testada | usar `ysProbs` como confiança |

Regras de leitura:
- Resultados N3 são do idioma, dataset e modelo **dos autores** e não se transferem para pt-BR, Android offline e voz de pessoas idosas.
- Os trabalhos foram lidos pelo resumo e pela página; o texto completo não foi lido. Números marcados "segundo o resumo".
- Referências não localizadas ficam marcadas como **não verificadas**.
- **Teste automatizado em JVM não é N1 nem N2.** Ele prova que a **política** se comporta como escrita (ex.: variante não vira ação direta), com formas **ilustrativas**; não mede o ganho de reconhecimento nem a taxa de erro com fala real. Quando uma linha disser "verificado em JVM", é só isso.

## 1. Capacidades do ASR por modelo
Legenda: [API] = conferido na API Kotlin do AAR 1.13.8 com `javap` (N1 quanto à **existência** do recurso; o comportamento só vale onde houver medição).

| Recurso | NeMo CTC (produção) | Parakeet TDT (v3 / pt-BR) | Kroko (Zipformer2 streaming) | Whisper (comparador) |
|---|---|---|---|---|
| N-best / lattice | não existe [API] | não existe [API] | não existe [API] | não no sherpa |
| Score por token | não exposto [API] | não exposto [API] | `ysProbs` existe [API]; **não é confiança calibrada**: nenhuma correlação com erro foi medida (N4) | — |
| LM / shallow fusion | não | não na API offline [API] | `OnlineLMConfig` existe [API]; não há LM pt-BR (N4) | — |
| Hotwords | **não** (doc do sherpa: só transducer + `modified_beam_search`; N3) | **sim**: medido no PC com o NLU real (N2): nomes 72% → 82% (pt-BR), mas **seleção incorreta direta 1 → 6**; não medido no aparelho | transducer, mas o pacote não tem vocabulário BPE; não testado (N4) | não |
| CTC com FST | só `OnlineCtcFstDecoderConfig` (streaming) [API]; para CTC offline exigiria mudar o runtime/JNI e montar o grafo (N4) | n/a | n/a | n/a |
| 2ª passagem / trecho do nome | possível no app, mas sem viés o resultado seria o mesmo (N4) | possível com hotwords no trecho; exige timestamps, não verificados (N4) | idem (N4) | — |
| Desempenho no aparelho | +197 MB, p50 106–107 ms (N1) | +~1 GB; p50 264 ms (v3), 325–346 ms (pt-BR) (N1) | +236–246 MB, p50 360–396 ms (N1) | small: p50 1,97 s (N1, TD-04) |
| Acerto de contato no `real_final` (1 voz, 36 frases) | 21/31 (N1) | 24/31 (v3), 26/31 (pt-BR) (N1) | 24/31 (N1) | — |
| Homófonos no `real_final` | perguntou 3/3, por escrever errado (N1) | agiu direto 3/3 (N1) | agiu direto 3/3 (N1) | — |

**CTC × transducer:** o tipo do modelo decide o que é possível em viés contextual (hotwords só em transducer). Mas nenhum dos dois resolve homofonia: a ambiguidade está na agenda, não no áudio (N1: os transducers escreveram "Natan" quando a fala era "Nathan").

## 2. Matriz das técnicas
Prioridade: **P1** = pode entrar nas etapas E0–E6 (sem depender do ASR, sem treino) · **P2** = só após o benchmark de ASR e experimento próprio (E7) · **P3** = exige pesquisa adicional · **✗** = incompatível hoje.

| Técnica | Referência (verificada?) | Problema | Arquitetura exigida | Compatível? | Custo | Treino? | Offline? | Evidência | Prior. | Limitações |
|---|---|---|---|---|---|---|---|---|---|---|
| Recuperação fonética sobre o texto + decisão com abstenção | prática já no código (`ContactMatcher`) | nome transcrito com outra grafia | recuperador + política | sim | desprezível | não | sim | N1 (comportamento atual medido) | **P1** | o recall depende da codificação (E5) |
| **Memória fonética individual pós-ASR** (variantes forma ouvida → contato, por usuário; só recuperação, nunca decisão) — **Parcialmente implementada em 2026-12-17** (antecipa a E8) | adaptação própria; **sem estudo de referência localizado** para esta forma (não verificada). Aproxima-se, em espírito, da "correção pós-ASR de entidades" (linha abaixo), mas aprende **por usuário** e **sem LLM** | o mesmo nome do usuário é transcrito de formas diferentes; hotwords/afrouxar o matcher aumentam a seleção incorreta (N2: 1 → 6) | recuperador + política de evidência + persistência local (`PersonalSignals`, `PhoneticMemory`, Room) | sim (implementada) | desprezível (consulta em memória) | **não** (o ASR não é treinado nem alterado) | sim | **N4 para o ganho** (não medido: sem E0/E5, sem fala real, sem aparelho). **Segurança:** só verificada em testes JVM determinísticos (variante nunca vira ação direta; recusa suspende; homônimos não são desempatados por popularidade), **não** é N1/N2 | **P1** (E8 parcial) | não separa homófonos (só regras de recusa); depende de respostas do usuário ("sim" por engano é prova fraca ⇒ 2 ocasiões); sem tela de ver/apagar; não é validada em aparelho; os limiares são valores iniciais sem calibração |
| Grupos de homônimos/homófonos + desambiguação por atributo | ideia análoga à de concorrentes explícitos do PARCO (arXiv 2509.04357, verificada), aqui **sem** modelo | escolha automática insegura | regra no resolver + dados da agenda | sim | desprezível | não | sim | N1 para o problema (agiu direto 3/3); **N4 para a solução** (não implementada) | **P1** | depende de atributos disponíveis e válidos |
| Identidade pelo número + verificação da conversa | prática de engenharia; sem estudo de referência | conversa errada aberta/aceita | contratos de destino + gateway | parcial: limitada pelo que o WhatsApp expõe (Q1–Q3, Q6) | baixo | não | sim | N1 para o problema (título 0,92 aceito, lido no código); **N4 para o deep link como evidência** (Q3) | **P1** | sem identificador da conversa aberta |
| Confirmação contextual sequencial (identificar a pessoa pelo conteúdo da conversa) | prática de produto; sem estudo de referência localizado | homônimos/homófonos sem atributo | `ChatReader` + `AudioOps` + abertura por identidade de destino | sim: os **mecanismos de leitura e reprodução existem e funcionam no aparelho** | uma abertura + leitura/áudio por candidato | não | sim | **N1** para leitura e áudio [VALIDATION 2026-12-11]; **N4** para o fluxo de conferência e o reconhecimento pelo usuário | **P1** (E6c) | depende da E6b (abrir cada candidato pela sua identidade); efeito de "lida" (Q9); alinhamento do ordinal do áudio (Q10) |
| Codificação fonética pt-BR | `metaphonebr` (Ipea, CRAN, verificada); Metaphone-ptBR (Launchpad, verificada); estudo UFSM 2017 (verificado, só o resumo) | grafias diferentes, mesmo som; colisões | função em Kotlin | sim (porte) | desprezível | não | sim | **N3** para pareamento de cadastros; **N4** para erros de ASR em pt-BR | **P1** (comparar na E5) | feito para pareamento, não para fala; colisão ≠ homofonia |
| TTS como indicador de indistinguibilidade | adaptação própria; Sim et al. 2019 usa TTS para **treino** (arXiv 1912.09251, verificada) | confirmação que não diferencia | síntese determinística do Piper | sim | ~0,3–1 s por nome (estimativa, N4) | não | sim | **N1**: áudio idêntico para 3 pares com a voz miro-high | **P1** (só como sinal) | mostra que **a voz** não diferencia; **não prova** homofonia nem o contrário |
| LM de classe / contatos no grafo | Aleksic et al. 2015 (ICASSP, verificada só a referência); McGraw et al. 2016 (arXiv 1603.03185, verificada) | nomes raros | decodificador com LM/WFST | ✗ hoje (sem FST offline na API) | médio | não p/ o LM | sim | N3 (inglês, sistemas 2015–16) | P3 | runtime novo |
| Shallow fusion + de-biasing na 2ª passada | Gourav et al. 2021 (arXiv 2102.07739, verificada); até 16% e +14% no conteúdo personalizado, segundo o resumo | viés sem falso positivo | beam + reescore | parcial (hotwords do Parakeet) | +1 decodificação | não | sim | N3; **N2 contrário**: hotwords sem de-biasing aumentaram a seleção incorreta | P2 | não recomendar só por existir |
| Phrase boosting (TurboBias / TurboBias 2.0) | Bataev et al. (arXiv 2508.07014 e 2608.21343, verificadas) | viés por usuário | NeMo/GPU; equivalente conceitual = hotwords por fala | só a ideia (o código é NeMo/Python) | baixo no sherpa | não | sim | N3 (inglês/médico, GPU) | P2 | sem implementação no sherpa |
| Adaptador com pronúncia (PROCTER) | Pandey et al. 2023 (arXiv 2303.17131, verificada); 7% de WER zero-shot, segundo o resumo | grafia × pronúncia | adaptador treinado no RNN-T | ✗ | baixo | **sim** | sim | N3 | P3 | treino; inglês |
| Desambiguação contrastiva (PARCO) | He et al. 2025 (arXiv 2509.04357, verificada) | homófonos/entidades parecidas | AED treinado | ✗ (modelo) | — | **sim** | sim | N3 (chinês/inglês) | P3 | só a ideia é aproveitada (linha 2) |
| Tokenização guiada por pronúncia p/ CTC | Lei et al. (arXiv 2310.09988, out/2023, verificada; o "2024" do pedido não foi confirmado) | CTC personalizado | CTC com viés + G2P | ✗ (sem viés CTC no sherpa) | baixo | não | sim | N3 | P3 | depende do runtime |
| Recuperação fora do lattice | Serrino et al., Interspeech 2019 (verificada); WER de lattice 11,5 → 4,9%, segundo o resumo | nome ausente da transcrição | lattice + fonemas | ✗ (sem lattice) | baixo/médio | não | sim | N3 | P3 | — |
| Correção pós-ASR de entidades | "Gandikota et al. 2026": **não verificada** (não localizada). Próximos: PED-NEC (arXiv 2508.20700), correção com LLM (arXiv 2603.16411), ambos verificados | nome transcrito errado | recuperador; os recentes usam LLM | sim **sem LLM** (TD-06) | baixo | não | sim | N3 (próximos) | P1 (= linha 1; a versão **por usuário** é a memória fonética, linha 2 — implementada em parte) | sem números da referência pedida |
| Módulo semântico para wayfinding | "Ceylan et al. 2026": **não verificada** (não localizada) | — | — | não avaliado | — | — | — | — | — | pedir DOI/arXiv |
| Viés latente (BaLEEN) | Taguchi et al. (arXiv 2609.36913, verificada); −8,7% de palavras-chave perdidas, segundo o resumo | viés em CTC | hiper-rede treinada + injeção no encoder | ✗ hoje | ~0 na inferência, segundo os autores | **sim** (fora do aparelho) | sim | N3 (fala sintética) | P3 | sem replicação |
| Confiança do ASR (`ysProbs`, probabilidades) | — | saber quando duvidar | probabilidades expostas | só Kroko [API] | baixo | não | sim | **N4** | P2 | precisa de correlação medida com erros reais antes de qualquer uso |
| Interface de voz offline para cegos | Oumard, Kreimeier e Götzelmann, PETRA 2022 (verificada); 7 participantes | requisitos | — | requisitos seguidos | — | — | sim | N3 (amostra pequena) | P1 (requisito) | não trata de contatos |

## 3. O que está pronto × o que exige pesquisa
**Já implementado em parte:** a memória fonética individual (E8 antecipada; ver linha 2 da matriz e [PHONETIC_MEMORY](PHONETIC_MEMORY.md)). Ela **não** depende de hotwords nem de mudar o ASR; o ganho continua **não medido** e depende da E0/E5 para ser medido.

**Pronto para implementar** (P1; a evidência do **problema** é N1; a da **solução** será medida nas etapas; **nenhum destes itens existe ainda no código**):
1. `ContactResolver` com abstenção;
2. grupos HOMONYM/HOMOPHONE, com colisões tratadas à parte, e conferência sequencial quando não há atributo (E6c);
3. atributos pelos 6 critérios;
4. identidade pelo número, com verificação V2/V3;
5. comparação de codificações pt-BR no corpus local (E5).

**Depois do benchmark e de experimento próprio** (P2): hotwords com regra de confirmação e de-biasing; `ysProbs` só se correlacionar com erros.

**Pesquisa** (P3): LM de classe/FST para CTC, BaLEEN, PROCTER/PARCO como modelos, 2ª passagem acústica, LM pt-BR.

**Fine-tuning acústico do ASR** (não é linha da matriz porque **não foi decidido**): fica como **possibilidade futura, separada**. Hoje as gravações do corpus não são aptas (uma voz, poucas gravações, `real_final` reservado para avaliação, rótulos sem verificação palavra a palavra; PHONETIC_MEMORY §8) e o fine-tuning no aparelho foi descartado (TD-16). Qualquer ganho atribuído a ele é **hipótese**, não resultado.

**Riscos de hotwords (resultado preservado, N2 no PC, não no aparelho):** nomes certos 72% → 82%, mas seleção incorreta direta 1 → 6. É por isso que hotwords não entram sem regra de confirmação (E7) e que a memória fonética foi feita **depois** do ASR.

## 4. Fontes
- Sherpa-ONNX, hotwords: https://k2-fsa.github.io/sherpa/onnx/hotwords/index.html
- Aleksic et al. 2015: https://dblp.org/rec/conf/icassp/AleksicAEKCM15.html · McGraw et al. 2016: https://arxiv.org/abs/1603.03185
- Gourav et al. 2021: https://arxiv.org/abs/2102.07739
- TurboBias: https://arxiv.org/abs/2508.07014 · TurboBias 2.0: https://arxiv.org/pdf/2608.21343
- PROCTER: https://arxiv.org/abs/2303.17131 · PARCO: https://arxiv.org/abs/2509.04357 · Lei et al.: https://arxiv.org/abs/2310.09988
- Serrino et al. 2019: https://www.isca-archive.org/interspeech_2019/serrino19_interspeech.html
- PED-NEC: https://arxiv.org/abs/2508.20700 · correção pós-ASR com LLM: https://arxiv.org/abs/2603.16411
- Sim et al. 2019: https://arxiv.org/abs/1912.09251 · BaLEEN: https://arxiv.org/pdf/2609.36913
- metaphonebr: https://cran.r-project.org/web/packages/metaphonebr/readme/README.html · UFSM 2017: https://sol.sbc.org.br/index.php/erbd/article/download/3035/2997 · Metaphone-ptBR: https://launchpad.net/metaphoneptbr
- Oumard et al. 2022: https://dblp.uni-trier.de/rec/conf/petra/OumardKG22.html
