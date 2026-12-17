# EVIDENCE_INDEX — evidências disponíveis

Somente o que existe no repositório ou na máquina de desenvolvimento em 2026-12-16. Não há capturas de tela nem vídeos.

## 1. Inventário
| Tipo | Existe? | Onde |
|---|---|---|
| Capturas de tela | **não** | nenhuma imagem além do ícone (`res/mipmap`). VALIDATION cita "1 captura de tela" (12:50), que não está no repositório |
| Gravações de tela/vídeo | **não** | — |
| Gravações de voz | sim | corpus de benchmark: 25 comandos + 5 ditados WAV+TXT, 1 voz (`models/device_backup/models_bench.tar` → `files/bench/`; `models/bench_pc/corpus/`) |
| Logs do aparelho | sim | `docs/testing/logs/` (ignorado pelo git): 14 logcats completos (25–44 MB), 3 filtrados `app_AZ_*`, 3 linhas do tempo, 2 transcrições, 2 LEIA-ME |
| Resultados de benchmark | sim | `models/bench_pc/res_nemo.tsv`, `res_cand.tsv`, `res_kroko2.tsv`; números em `docs/TECHNICAL_DECISIONS.md` TD-04 e `VALIDATION.md` |
| Testes automatizados | sim | 13 classes JVM (`app/src/test`, ~129 `@Test` + corpora `golden_intents.tsv`, `asr_nemo_commands.tsv`), 2 instrumentadas (`app/src/androidTest`) |
| Registro de validação | sim | `docs/testing/VALIDATION.md` (entradas datadas de 2026-12-10 e 2026-12-11), matriz de auditoria das Fases 02–06 |
| Build | sim | `app/build/outputs/apk/debug/app-debug.apk` (gerado e instalado em 2026-12-16) |
| Relato de incidente | **não encontrado** | `PROJECT_STATE.md` cita `docs/testing/logs/README.md` (envio indevido de "Diz bom dia"); o arquivo não existe |

## 2. Evidências e o que provam
| # | Evidência | Comprova | Não permite concluir |
|---|---|---|---|
| E1 | `logcat_antes_fase07_20261211_125011.txt` … `logcat_antes_inc7c_*` (8 arquivos "antes_") | estado do aparelho antes de cada reinstalação; histórico do sistema | nada sobre a versão instalada depois |
| E2 | `logcat_teste_fase07_20261211_131014.txt` (12:50–13:10) | estado `AwaitingContactConfirm` 4×, "sim" executou 1×; 5 respostas viraram UNKNOWN; laço da pergunta "Gravar…?" | o que o usuário falou (o texto não é logado; parte inferida pelo tamanho das falas) |
| E3 | `logcat_inc1b_*`, `logcat_teste_inc1c_20261211_133927.txt` (13:33–13:40) | resumo real de 8 mensagens; leitura e navegação; áudio de remetente real tocado e "Fim do áudio."; correção "não, X"; nenhuma ação para contato errado; falha `whatsapp_ui` | que a busca funcione sempre; envio de áudio (não chegou a ser testado) |
| E4 | `logcat_teste_final_fase07_08_20261211_150900.txt` + `app_AZ_teste_final_*` + `linha_do_tempo_teste_final_*` + `transcricao_teste_final_*` + `LEIA-ME_teste_final_*` (14:48–15:09) | histórico de conversas reais (8/11 itens); tocar áudio e parar com volume ↓ (SUCCESS E2); tecla lateral abriu o app; bug 1 ("de hoje" parava no 5º item); bug 2 (gesto fora da tela, coordenadas no InputDispatcher) | por que a sessão da tecla lateral não ouviu; conteúdo das falas anteriores às 16 últimas; que as correções do inc. 6 funcionam (instaladas depois) |
| E5 | `logcat_teste_inc6_20261211_154224.txt` + `app_AZ_teste_inc6_*` + `linha_do_tempo_teste_inc6_*` + `transcricao_teste_usuario_inc6_*` (15:37–15:42) | NLU classificava "envie uma mensagem para X" como leitura; "Gravar…?" sem resposta 2× | causa do silêncio do usuário (hipótese: esperava o bipe) |
| E6 | `logcat_teste_inc7_20261211_160122.txt` + `app_AZ_teste_inc7_*` + `linha_do_tempo_teste_inc7_*` + `LEIA-ME_teste_inc6_inc7_*` (15:47–16:01) | texto por digitação SUCCESS E2 e áudio gravado/travado/enviado SUCCESS E2 na conversa "Você", com fala injetada por broadcast e volume ↓ físico | fluxo com a voz real do usuário; envio a outra pessoa; abertura por wa.me depois da correção; microfone durante a gravação |
| E7 | VALIDATION 2026-12-11 "benchmark ASR real" + TD-04 | WER nemo-pt 22,9% (cmd 22,4%, dit 18,0%), decode p50 0,11 s, +268 MB; Whisper pior | desempenho com outras vozes, com ruído ou em outro aparelho (1 falante, 30 frases) |
| E8 | VALIDATION "Fase 06: ablação" | endpointing com áudio bruto reduz WER de 38,6% para 23,5% no corpus | WER ao vivo depois da mudança |
| E9 | `models/bench_pc/res_*.tsv`, VALIDATION "Fase 08 item 2" | no PC: Parakeet 24/25 intenção+contato, nemo 23/25, Kroko 22/25 | RAM/latência no aparelho; acerto de nomes reais (corpus sem nomes) |
| E10 | Testes JVM (contagens em PROJECT_STATE/VALIDATION: 130/130, golden 220/220, robustez ASR 24/25) | lógica de NLU, diálogo, parser, fila, automação com árvore falsa e endpointer, na data registrada | comportamento no Android real; **não reexecutados nesta inspeção** (contagem atual de `@Test` ≈ 129) |
| E11 | Testes instrumentados `DataLayerTest`, `RoomMessageStoreTest` | Room/DataStore/Keystore no aparelho (Fase 01/03) | — |
| E12 | VALIDATION "Fase 05" (spike de gravação) | gesto de 700 ms + 3× a altura trava a gravação na 2.26.47.82; microfone do app recebe ≈ metade do nível durante a gravação | inteligibilidade da fala nesse microfone (KL-08) |
| E13 | VALIDATION "Fase 06 inc. 2" | anúncio "Mensagem de X" validado pelo usuário; espera do toque 2,5–2,7 s; fala ~7 s após a notificação | latência depois da pré-carga |
| E14 | VALIDATION "Fase 03 em aparelho" | texto individual parseado, cifrado e decifrado; resumo e vazias ignorados | áudio/foto/grupo/ligação em notificação |
| E15 | Instalação de 2026-12-16 (`gradlew :app:installDebug` → "Installed on 1 device"; restauração de 443 arquivos de modelos, md5 de nemo-pt, Silero e miro-high iguais ao backup) | o HEAD compila e instala no SM-M556B (Android 15); os modelos estão no lugar | qualquer comportamento funcional (a configuração inicial não foi feita; nada foi testado) |

## 3. Erros identificados com evidência
| Erro | Evidência | Situação |
|---|---|---|
| Pedido de áudio sem destinatário virou resposta de texto e enviou "Diz bom dia" a um contato real | PROJECT_STATE "INCIDENTE 2026-12-11" (relato; README de logs ausente) | corrigido + testes de regressão [J] |
| "Natan" executado para "Nonato Paraíba" | relato do usuário; logs perdidos (logcat limpo às 11:41) | mitigado: confirmação obrigatória |
| Nomes mal transcritos | E3, E4 | aberto (PHASE_08) |
| Laço na pergunta "Gravar…?" | E2 | corrigido (inc. 1b) |
| "De hoje" parava no 5º item; "lê as outras" ia ao cache | E4 | corrigido (inc. 6), NV depois da correção |
| Gesto de gravação fora da tela (wa.me deslizando) | E4 (InputDispatcher "No new touched window at (2066, 2182)") | corrigido (inc. 6), sem reprodução com contato real |
| "Envie uma mensagem para X" lia o histórico | E5 | corrigido (inc. 7), testado com fala injetada (E6) |
| Busca da conversa `whatsapp_ui` | E3 | não investigado |
| Tecla lateral abriu, mas não ouviu | E4 | não investigado |
| `force-stop` desliga a acessibilidade; `uiautomator`/`input swipe` desconectam o serviço | E6 LEIA-ME | comportamento do Android (armadilha de teste) |

## 4. Lacunas de evidência
Sem nenhuma evidência: RemoteInput; envio de texto ou áudio a contato que não seja "Você" depois das correções; ligação anunciada por voz; fila + resumo; tela bloqueada; reboot; ≥ 1 h em segundo plano; modo avião; TalkBack ligado; outro aparelho; outra versão do WhatsApp; latência de ponta a ponta; RAM durante uso real; configuração inicial feita do zero; ladrilho; atalho volume ↑+↓.
