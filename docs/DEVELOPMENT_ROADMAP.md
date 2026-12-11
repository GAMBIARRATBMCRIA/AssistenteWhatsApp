# DEVELOPMENT_ROADMAP.md
Fases incrementais no mesmo app. Detalhe de cada fase: `phases/PHASE_0X.md`. Estado real: PROJECT_STATE.md.

| Fase | Entrega | Depende de | Principais riscos (KL) | Gate de saída |
|---|---|---|---|---|
| 01 Fundação | Projeto Kotlin/Compose, Room, DataStore, logs, services declarados (inativos), onboarding de permissões básico, diagnóstico falado mínimo (Android TTS), rodando em aparelho | — | KL-04 (config. restrita) | Build + execução em aparelho físico; listener/a11y aparecem nas configurações |
| 02 Voz offline | ASR + TTS Sherpa, benchmark de modelos, NLU com corpus dourado, DialogManager, universais, ativação por assistente padrão, léxico N1, demonstração sem WhatsApp | 01 | KL-05, KL-10, KL-11 | Conversa demonstrativa offline em aparelho; modelos escolhidos e registrados (TD-04/05) |
| 03 Notificações e chamadas | Listener, parser, `MessageStore`, leitura por voz, anúncio de chamadas | 02 | KL-02, KL-14 | Ler mensagens reais por voz; ligação anunciada |
| 04 Áudios | Serviço de a11y, abrir conversa, tocar/parar áudio, atalho de volume, recuperação de falhas | 03 | KL-06, KL-07, KL-13 | Tocar e parar áudio por voz em versão(ões) do WhatsApp testada(s) |
| 05 Responder e enviar áudio | RemoteInput, fallback a11y, gravação nativa (ou plano B), cancelar, evidência | 03, 04 | KL-03, KL-07, KL-08 | Responder texto e enviar áudio com confirmação verificada |
| 06 Personalização e refinamento | Léxico adaptativo, apelidos, correções, latência, confiabilidade, testes com usuários | 02–05 | KL-09, KL-12 | Metas de PRODUCT §7 em teste real |
| 07 Integração em um único assistente | Auditoria, configuração inicial (inclui botão lateral), entrada única, escuta contínua, fila de notificações durante operação, destinatário seguro, roteiro integrado | 02–05, 06 inc. 1–2 | KL-06, KL-09, KL-19 | Roteiro integrado sem abrir telas; 0 execuções para contato errado |
| 08 Reconhecimento de voz e de nomes | Linha de base, benchmark de modelos, viés contextual dinâmico, resolução de nomes (com aprendizado por correção/confirmação), confiança da transcrição, conversação | 07 (itens 4 e 6) | KL-05, KL-21 | Ganho medido no acerto de nomes; modelo decidido (TD) |
| 09 Interromper a fala ("parar") | Experimento de eco no aparelho; escuta só de comandos de interrupção enquanto o app fala; proteção contra a própria voz; parar × encerrar | 07 (item 4) | KL-06, KL-24 | "Parar" corta a fala em ≤ 1 s em ≥ 9/10; 0 auto-interrupções |
| 10 Conversa natural e autoaprendizado | Falas reais como linha de base; confiança e alternativas → perguntas; continuação ("e da Ana?"); aprendizado explícito de expressões, visível e reversível; modelo de linguagem local opcional (experimento) | 08, 09 | KL-05, KL-21 | ≥ 90% de intenção correta em fala natural; decisão sobre o modelo de linguagem (TD) |
| 11 Ativação por voz (complemento) | Palavra de ativação opcional (VAD → detector pequeno → sessão), FGS `microphone`, calibração do limiar, pausas automáticas | 09 | KL-09, KL-25, KL-26 | Acerto, falsas ativações e bateria medidos e aceitos pelo usuário |

Regras: não iniciar fase sem gate da anterior (ou decisão registrada); descobertas que invalidem premissas → atualizar TECHNICAL_DECISIONS.md e KNOWN_LIMITATIONS.md antes de seguir.

**Ideias futuras (não implementar sem decisão do usuário):**
- Fim da gravação por voz ("enviar", "cancelar" durante a gravação; FLUXO §4.4 passo 7). Decisão do usuário (2026-12-11): fica para depois; hoje volume ↓ envia e ↑ cancela. Exige medir se a fala é inteligível no microfone enquanto o WhatsApp grava (KL-08).
- Texto gerado em nome do usuário (resumos, sugestão de resposta): depende da decisão da PHASE_10 item 5.

Ordem alternativa permitida: **spike antecipado** de KL-07/KL-08 (gravar áudio no WhatsApp por gesto; microfone concorrente) pode ser executado como experimento isolado dentro da Fase 04, pois define o desenho da Fase 05; resultado vai para VALIDATION.md.
