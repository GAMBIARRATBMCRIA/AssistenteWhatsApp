# ASR_TEST_CORPUS — corpus do experimento de comparação de ASR
Experimento de 2026-12-16/17 (`prompt.md` da raiz). Resultados: [ASR_MODEL_COMPARISON.md](ASR_MODEL_COMPARISON.md).

## Conjuntos
| Conjunto | Itens | Origem | Uso permitido |
|---|---|---|---|
| `real_dev` | 30 (25 comandos + 5 ditados) | gravações reais do usuário no aparelho, 2026-12-11 (`CorpusRecorder`, microfone `VOICE_RECOGNITION`, 16 kHz). 1 voz, adulta. | **Já usado** no TD-04 e na PHASE_08 inc. 2 → **não é independente**. Serve para comparar modelos entre si. |
| `sint_dev` | 288 | 36 frases do `manifest.tsv` × 4 vozes Piper pt-BR (cadu, faber, jeff, miro; todas masculinas) × 2 condições | Só experimentação. Voz sintética ≠ voz humana: mede tendências (nomes, condições), não a precisão real. |
| `real_final` | **0** (36 frases preparadas) | a gravar pelo usuário/pessoas autorizadas no app: tela "Benchmark de voz", ids `nom_n01…nom_h04` | **Reservado** para a avaliação final. Nunca usar para ajustar configuração. |

Não existe hoje nenhuma gravação de voz idosa, feminina ou com fala lenta/hesitação **real**. As condições abaixo são simuladas.

## Condições do `sint_dev`
Cada frase tem a versão `normal` e mais uma condição em rodízio por voz (cada condição: 48 itens; `normal`: 144).
- `lenta`: velocidade 0,7 do TTS.
- `baixa`: −20 dB (× 0,1).
- `hesitacao`: "É... " no início e "... " no meio da frase (pausa). O "é" inicial é descontado no WER.
- Todas: 0,3 s de silêncio antes, 0,6 s depois, piso de ruído −55 dBFS, 16 kHz mono PCM16.

## Mesmo pré-processamento para todos os modelos
Os mesmos arquivos WAV 16 kHz (`build_corpus.py`) vão para todos os modelos, no PC e no aparelho. Diferenças inevitáveis, iguais para todos os arquivos:
- Kroko (streaming) recebe 2 s de silêncio no fim para esvaziar o modelo (com 0,66 s cortava o fim — PHASE_08 inc. 2).
- whisper.cpp lê o WAV ele mesmo (já está em 16 kHz).
- Sem VAD/endpointing: decodifica o arquivo inteiro (o recorte do app é outra variável, TD-21).

## Agenda de teste (`tools/asr_bench/agenda.tsv`)
Nomes fictícios, escolhidos para os casos do `prompt.md` — não são contatos reais:
- Agenda **A** (29 contatos): Maria, João, Ana (apelido Mainha), Pedro, Carlos, Ana Paula, Natan Silva, Lucídio, **CTF** (sigla), Camila CTF Novo, Nonato Paraíba, Bernan, Kauã Oliveira, Thaís, Luís Henrique, Iasmin, Gleidson, Josefa, Raimundo, Severino, Wellington, Maicon, Edivaldo, Francisca (apelido Chica), Nyelson, Mariana, Sueli, Cleiton, Joelma.
- Agenda **B** = A + **Nathan Silva** (apelido "Nathan do trabalho", grupo Trabalho) — homófono de Natan Silva (§5).
- Pares parecidos de propósito: Maria/Mariana, Ana/Ana Paula, Natan/Nonato, CTF/Camila CTF Novo, Joelma/João.

## Frases (`tools/asr_bench/manifest.tsv`, 36)
- Nomes próprios comuns, incomuns e regionais (Lucídio, Nyelson, Gleidson, Edivaldo, Iasmin, Kauã), sobrenomes (Silva, Paraíba), sigla (CTF), apelido (Chica).
- Envio de texto (com corpo), envio de áudio, leitura, reprodução com ordinal ("o segundo áudio"), abrir conversa, listar contatos.
- Do `prompt.md`: "Manda um áudio para o Natan.", "Quero ouvir o que a Maria mandou.", "Vê as mensagens do Lucídio.", "Manda uma mensagem para o CTF.", "Responde para aquele rapaz do trabalho." (esperado: **não** escolher ninguém), "Escuta o segundo áudio que a Ana mandou hoje.".
- Homófonos (agenda B): h01 "Não, Natan Silva." (resposta à confirmação), h02 "…para o Natan Silva.", h03 "…para o Nathan Silva.", h04 "…para o Nathan do trabalho." (apelido desambigua). Esperado em h02/h03: **perguntar** entre os dois.

## Rótulos
- `sint_dev`/`real_final`: intenção, contato (`id`, `ASK` = não escolher, `ASK:7,8` = perguntar entre 7 e 8), ordinal, corpo e grafia esperada dos nomes — do `manifest.tsv`.
- `real_dev`: o esperado é o que o NLU real entende da **frase de referência** (os rótulos antigos têm lacunas). Mede o quanto o ASR preserva a interpretação.
- h01 não tem intenção/contato verificados: a correção "Não, X" é tratada pelo `DialogManager`, não pelo NLU. Só a grafia conta.

## Como regravar e avaliar (real_final)
1. No aparelho: tela "Benchmark de voz" → gravar as frases `nom_*` (cada pessoa, com consentimento; para outras vozes, renomear `nom_n01.wav` → `nom_n01_<pessoa>.wav`).
2. Copiar `files/bench/` para o PC e rodar `build_corpus.py` → `run_asr.py` (cada modelo) → `score.py` (ver cabeçalho dos scripts).
3. Só depois comparar os números; não mexer em configuração com base nesse conjunto.

## Arquivos
- `tools/asr_bench/`: `agenda.tsv`, `manifest.tsv`, `build_corpus.py`, `run_asr.py`, `score.py`.
- Áudio (fora do git, pasta `models/` ignorada): `models/bench_pc/exp_corpus/` (wav + `corpus.tsv`); no aparelho `files/asr_exp/wav/`.
