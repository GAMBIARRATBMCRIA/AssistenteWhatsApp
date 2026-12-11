# PHASE_08 — Reconhecimento de voz e de nomes (offline, multiusuário)
Autocontida. Pré-requisito: PHASE_07 itens 4 (escuta contínua) e 6 (destinatário seguro) — a confirmação é a rede de segurança enquanto o reconhecimento melhora. Origem: `docs/prompt_integracao_partes.md` §4–5 + pedido do usuário de 2026-12-11. Substitui os itens 3, 10 e 10a da PHASE_06. Decisões: TD-04, TD-15, TD-16, TD-21.

## Objetivo
Melhorar de forma mensurável o reconhecimento de frases naturais e de nomes de contatos para qualquer usuário: sem vocabulário fixo, sem servidor e sem apresentar dicionário como treinamento do modelo.

## Contexto (fatos verificados em 2026-12-11)
- Modelo atual `nemo-pt` = NeMo **CTC** (`OfflineNemoEncDecCtcModelConfig`), WER 22,9% em comandos (TD-04); saída única, sem N-best.
- Sherpa-ONNX aplica hotwords (viés contextual) **somente em modelos transducer** com `modified_beam_search`; CTC e demais tipos não suportam ([doc sherpa-onnx hotwords](https://k2-fsa.github.io/sherpa/onnx/hotwords/index.html)).
- As ~30 frases atuais são o **corpus do benchmark** (`CorpusRecorder`/`VoiceBench`): medem WER, não adaptam o modelo.
- Os contatos do aparelho já formam o léxico central (`PersonalizationRepository` → `ContactMatcher`). Erros reais: "Natan" executado para "Nonato Paraíba"; um mesmo nome transcrito como "Berlã/Bernan/Bernã"; frases longas e coloquiais nos registros de conversa.
- Várias pessoas vão usar o app, cada uma no próprio aparelho, com seus contatos e seu jeito de falar → o viés precisa ser **dinâmico e local** (gerado no aparelho), nunca uma lista fixa embutida.

## Escopo
1. **Linha de base (antes de mudar qualquer coisa):** corpus local, com consentimento, de frases de comando/conversa + frases com nomes dos contatos do próprio aparelho (o usuário escolhe ou confirma por voz; permissão de contatos pedida só aqui, explicando a finalidade). Métricas: WER, acerto de nome top-1, **execuções para contato errado**, latência do fim da fala à resposta, RAM de pico. Registro local (só debug) de fala de comando → intenção, sem conteúdo de mensagens e sem ditado.
2. **Benchmark de modelos** no mesmo corpus, no aparelho de teste e no pior caso (KL-21):

   | Candidato | Tipo | Por que avaliar | A verificar |
   |---|---|---|---|
   | `nemo-pt` (atual) | CTC offline | linha de base | — |
   | Ramo transducer do NeMo híbrido pt atual | transducer | mesmo modelo acústico, ganha hotwords | exportação no PC |
   | Parakeet TDT 0.6B v3 (multilíngue) e fine-tune pt-BR em sherpa-onnx int8 ([comunidade](https://huggingface.co/joaorura/parakeet-tdt-0.6b-v3-ptBR-sherpa-onnx-int8)) | transducer (TDT) | precisão maior esperada; transducer → hotwords | RAM/latência (encoder int8 ~0,6–0,8 GB); `modified_beam_search` em TDT; licença |
   | Zipformer pt streaming ([Kroko, comunidade](https://huggingface.co/ryusei-46/kroko-asr-ONNX)) | transducer streaming | leve; hotwords nativo; resultados parciais | precisão em pt-BR; licença |
   | Qwen3-ASR-0.6B ([sherpa-onnx](https://k2-fsa.github.io/sherpa/onnx/qwen3-asr/index.html)) | ASR baseado em LLM | robusto a fala coloquial; contexto no próprio modelo | contexto via sherpa (não usa hotwords); latência/RAM; pt-BR |

   Decisão registrada em TECHNICAL_DECISIONS (TD novo), com números. Ditado pode usar modelo diferente do de comando se medir melhor.
3. **Viés contextual dinâmico** (se o modelo escolhido for transducer): hotwords geradas no aparelho a partir dos contatos e apelidos daquele usuário + palavras de comando; peso maior quando o diálogo espera um destinatário (`AwaitingRecipient`/`AwaitingChoice`); recalculadas quando os contatos mudam.
4. **Resolução de nomes independente do modelo:** (a) correspondência fonética pt-BR melhor (grafema→fonema + distância ponderada por confusões reais, não só chave fonética); (b) segunda passada restrita ao trecho do nome (re-decodificar com viés forte ou pontuar cada candidato no áudio) quando o nome não bater; (c) aprendizado só por correção explícita ("não, o Natan") → `correction` ouvido→quis dizer, reversível e visível ao usuário; (d) a confirmação da PHASE_07 segue obrigatória para correspondência não exata.
5. **Conversação:** endpointing e limite de duração para frases longas; resultados parciais se o modelo for streaming.
6. Remover variantes forçadas do NLU (`fixAsrVariants`) que deixarem de ser necessárias.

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
