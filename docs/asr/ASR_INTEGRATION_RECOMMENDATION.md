# ASR_INTEGRATION_RECOMMENDATION — recomendação do experimento de ASR (2026-12-17)
Base: [ASR_MODEL_COMPARISON.md](ASR_MODEL_COMPARISON.md) (números do aparelho Galaxy M55). Pedido: `prompt.md`.

## 1. Recomendação
**Continuar investigando, com o Parakeet TDT 0.6B v3 fine-tune pt-BR (`parakeet-ptbr`) como candidato principal. Manter o `nemo-pt` em produção até a avaliação final.**

Não troco agora, por três motivos medidos:
1. **Falta uma avaliação independente.** Só existe 1 voz humana, que já foi usada em avaliações anteriores. O resto é voz sintética. O pedido proíbe apresentar o conjunto de experimentação como avaliação independente, e não há nenhuma gravação de pessoa idosa.
2. **O ganho de precisão aumenta um risco de segurança que precisa ser corrigido antes.** Com homófonos na agenda (Natan/Nathan Silva), os modelos melhores escrevem uma grafia exata e o diálogo age sem perguntar: 15–16 de 16 casos, contra 2 do nemo-pt (§4 da comparação). O nemo-pt só é "seguro" aí porque erra a grafia.
3. **Custos reais no aparelho.** A latência de decodificação é ~3× maior (p50 346 × 107 ms). A carga a frio vai de 2,1 s para 5,2 s, e o `RecognizerPool` descarrega o modelo após 60 s parado, então essa carga se repete. A RAM sobe +1 GB (só relatada, conforme pedido; não é critério nesta etapa).

## 2. Por que o Parakeet pt-BR e não os outros (resultados medidos)
| | nemo-pt | **parakeet-ptbr** | parakeet-v3 | kroko-pt | Whisper (melhor: whisper.cpp small, PC) |
|---|---|---|---|---|---|
| WER voz real / sintética | 22,9 / 25,4% | **15,7 / 18,5%** | 23,5 / 20,3% | 17,5 / 22,3% | 33,1 / 32,0% |
| Nomes certos | 48% | **72%** | 67% | 68% | 54% |
| Contato identificado | 68% | **82%** | 80% | 80% | 66% |
| Execução para pessoa errada (fora homófonos) | 1 | 1 | 2 | **0** | 5 |
| Intenção | 88,2% | **91,1%** | 90,5% | 86,2% | 81,0% |
| Comando completo | 64,3% | **70,8%** | 68,9% | 69,8% | 58,7% |
| Volume baixo (WER) | 30,9% | **23,8%** | 32,5% | 31,2% | — |
| Latência p50 / p95 (aparelho) | **107 / 145 ms** | 346 / 467 ms | 264 / 356 ms | 396 / 672 ms | p50 2,5 s **no PC** |
| Carga a frio | **2,1 s** | 5,2 s | 5,1 s | 9,4 s | — |
| Estabilidade (2 sessões, 5 ciclos, com TTS) | idêntica | idêntica | idêntica | idêntica | idêntica (PC) |

- **Parakeet v3 oficial:** não recomendado. Na voz real, troca de idioma em confirmações curtas ("Pode enviar." → russo; 9/318 saídas em outro idioma).
- **Kroko:** segunda opção. Tem 0 execuções erradas, é leve e tem streaming com probabilidade por token. Contra ele: a pior intenção (86%), carga a frio de 9,4 s, p95 de 672 ms, licença CC-BY-SA sem versão e ONNX separado por terceiro (não pela Banafo).
- **Whisper (Sherpa e whisper.cpp):** descartado de novo, pior em todas as métricas de precisão e mais lento.
- **Na voz real (25 comandos)**, o nemo-pt teve mais comandos completos (22 × 21). A vantagem do Parakeet pt-BR aparece no WER, nos nomes e no volume baixo. Isso reforça a necessidade do item 3.1.

## 3. Próximos passos para decidir (critérios fixados ANTES de ver o conjunto final)
1. **Gravar o `real_final`** (frases `nom_*` já no app, tela "Benchmark de voz"): no mínimo 2 vozes, sendo pelo menos 1 idosa, com consentimento. Rodar `nemo-pt`, `parakeet-ptbr` e `kroko-pt` no aparelho, uma única vez, sem ajustar nada.
2. **Corrigir a desambiguação de homófonos** (§4) **antes** de trocar o modelo. Isso é mudança de NLU/`DialogManager`, fora desta etapa: precisa de fase/aprovação.
3. **Teste ao vivo** no aparelho, com microfone, VAD e TTS. O mecanismo temporário já está instalado: `adb shell am start -n br.com.assistentezap/.ui.MainActivity --es asrmodel parakeet-ptbr` (voltar com `--es asrmodel nemo-pt`). Medir o tempo do fim da fala até a resposta, a carga após 60 s ociosos e a liberação de memória.
4. **Hotwords no aparelho, só com a proteção.** O fine-tune pt-BR usa o mesmo vocabulário do v3, então o `bpe.vocab` do v3 serve (verificado). No PC elas subiram os nomes certos de 72% para 82%, mas também as execuções para pessoa errada (1 → 6: "Gleidson" virou "Cleiton"). Testar com os contatos do próprio aparelho **somente junto** com a regra de confirmar nomes vindos do viés.
5. **Critérios para substituir pelo Parakeet pt-BR**, no `real_final`, no aparelho:
   - (a) contato identificado ≥ nemo-pt + 10 pontos;
   - (b) intenção ≥ 90%;
   - (c) execução para pessoa errada ≤ a do nemo-pt e, com a proteção do §4, **0**;
   - (d) fim da fala → resposta ≤ 2 s (PRODUCT §7);
   - (e) nenhuma saída em outro idioma.
   Se falhar, Kroko pelos mesmos critérios. Se falhar também, manter o nemo-pt e investigar o ramo transducer do NeMo híbrido atual (que permitiria hotwords com o modelo de hoje).
6. Decisão registrada como TD nova, com os números do `real_final`.

## 4. Proposta: desambiguação de homófonos (§5 do pedido)
Problema medido: o ASR não distingue "Natan" de "Nathan", o TTS fala os dois igual, e o NLU decide pela grafia. Proposta para uma fase futura (nada disso foi implementado):
1. **Grupos homófonos na agenda**, calculados no aparelho quando os contatos mudam: contatos cujos nomes têm a mesma chave fonética (`Phonetics.key`) ou o mesmo áudio no TTS. O mesmo vale para Thaís/Taís, Maicon/Maycon e casos parecidos.
2. **Regra de segurança:** um candidato que pertence a um grupo homófono **nunca** resulta em ação direta, mesmo com a grafia exata (score 1,00). O diálogo vai para a escolha.
3. **Perguntar pelo que diferencia, não pelo nome:** "Tenho dois Natan Silva: um do grupo Trabalho e um do grupo Futebol. Qual?" Diferenciadores, em ordem:
   - apelido explícito ou aprendido;
   - grupo do WhatsApp em comum (os nomes de grupo já chegam nas notificações);
   - última interação ("o que te mandou mensagem hoje");
   - empresa ou rótulo da agenda;
   - final do telefone ("terminado em 4521").
4. **Apelido acima do primeiro nome:** "o Nathan do trabalho" deve casar com o apelido inteiro. Hoje "Natan" casa 0,9 com Natan Silva e manda para ele (medido: 6–7 de 8).
5. **Sem diferenciador:** "Tenho dois contatos com esse nome e não consigo diferenciar. Diga o apelido ou os quatro últimos números do telefone." Sem resposta útil, cancelar. **Nunca** escolher por aproximação fonética.
6. **Confirmação audível:** não repetir só o nome quando ele é homófono de outro contato. Confirmar pelo diferenciador ("…o Natan do grupo Futebol?").
7. **Nome exato não basta como certeza:** com hotwords, o ASR escreve corretamente o nome de **outro** contato. Um nome que coincide com uma hotword deve passar pela confirmação, a não ser que o modelo dê confiança alta, e o Parakeet não dá via Kotlin.
8. Relacionado, medido: sigla isolada ("CTF") não deve dar ação direta quando a fala tem outras palavras de nome junto ("Camila CTF no ovo").

## 5. Se o Parakeet pt-BR passar: integração
- Já existem um adaptador e uma configuração (`SherpaConfigs.nemoTransducer`, ids `parakeet-v3`/`parakeet-ptbr` no `RecognizerPool`). Mesma interface `SpeechRecognizer`, sem mudança no diálogo.
- Política de carga: pré-carregar ao abrir a sessão e não descarregar a cada 60 s. Medir o efeito na RAM do aparelho final (KL-21).
- Modelos de 670 MB: baixados no PC e enviados ao aparelho (TD-15). A licença CC-BY-4.0 exige atribuição.
- `Utterance.confidence` continua `null`: a API Kotlin não dá probabilidade para transducer offline (PHASE_08 item 7).
- Remover `fixAsrVariants` só com nova medição (PHASE_08 item 6).

## 6. O que ficou fora desta etapa (restrições do pedido)
Nada mudou no reconhecedor de produção (padrão continua `nemo-pt`), no NLU, no `DialogManager` ou no WhatsApp. Não houve fine-tuning nem rede. O `nemo-pt` não foi removido nem retrabalhado.
