# PHASE_05 — Respostas e envio de áudios
Autocontida. Pré-requisito: Fases 03 e 04. Contratos: ARCHITECTURE §4.5, §4.8, §6, §7. Decisões: TD-09, TD-12, TD-17.

## Objetivo
Responder mensagens de texto e enviar áudios sem navegação visual, com confirmação verificada.

## Contexto
- Texto: `RemoteInput` da notificação (oficial, funciona bloqueado) → fallback a11y (tela desbloqueada).
- Áudio: botão nativo do WhatsApp (MASTER). Riscos centrais: exige "segurar" (KL-07); o app pode não receber microfone enquanto o WhatsApp grava (KL-08) → encerramento primário por **tecla de volume**; fala do assistente nunca durante a gravação.
- Resultados dos spikes KL-06/07/08 da Fase 04 (VALIDATION.md) determinam o desenho; se KL-07 falhar, acionar plano B de TD-17 (gravar via `MediaRecorder` + `ACTION_SEND`) após aprovação do usuário.

## Escopo
**A. Texto**
1. `RemoteInputReplier`: localiza a ação de resposta (semantic action REPLY ou ação com `RemoteInput`), preenche e envia `PendingIntent`; mapeia falhas (`CanceledException`, ação ausente).
2. Evidência: E1 no envio; E2/E3 quando a notificação reaparece/atualiza com a mensagem do usuário **ou** a conversa mostra a nova bolha (a11y). Timeout 5 s → `UNCONFIRMED`.
3. Fallback a11y: abrir conversa (`ChatOpener`), `ACTION_SET_TEXT` no campo, clique em Enviar, confirmar bolha nova com o texto.
4. Fluxo `REPLY_TEXT` no `DialogManager`: resolver destinatário (contexto > contato citado > pergunta), ler de volta, confirmar (padrão), enviar, anunciar conforme evidência; "cancela" aborta.

**B. Áudio**
5. `startRecording(chat)`: abrir conversa → localizar botão de microfone → gesto de segurar relativo aos bounds → deslizar ao cadeado (se existir) → bip; E2 = UI de gravação detectada (timer/botões cancelar/enviar).
6. `finishRecording(send=true)`: clicar Enviar; E2 = nova bolha de áudio. `cancelRecording()`: lixeira/cancelar; E2 = UI de gravação some e nenhuma bolha nova.
7. Tecla de volume ↓ = finalizar e enviar; ↑ = cancelar; voz como bônus **somente** se KL-08 provar que o microfone chega ao app.
8. Segurança: confirmar destinatário antes de gravar; limite máximo de duração (ex.: 5 min) com aviso por bip; se o app perder a UI de gravação, abortar e avisar; nunca enviar sem comando explícito de término.
9. Fluxo `SEND_AUDIO`/`FINISH_AUDIO` no `DialogManager` com estados `Recording` (sem TTS durante o estado).
10. Plano B (só se acionado): `AudioRecorder` (`MediaRecorder`), arquivo cifrado/temporário em `noBackupFilesDir`, `ACTION_SEND` ao WhatsApp, apagar após envio/cancelamento, varredura de órfãs na inicialização.

## Arquivos/módulos
`whatsapp/{RemoteInputReplier,AudioOps(recording),WhatsAppGateway impl}`, `accessibility/{GestureDispatcher,NodeFinder}`, `dialog/*`, `service/` (teclas), `data/` (`OperationLog`), seletores em `WhatsAppSelectors`.

## Critérios de implementação
- Escrita nunca executa sem confirmação explícita (texto) / comando explícito (áudio).
- `OperationResult` honesto: `UNCONFIRMED` ≠ sucesso.
- Sem `sleep` fixo; esperar por eventos com timeout.
- Gravações temporárias (plano B) apagadas sempre; logs sem conteúdo.

## Testes
- **JVM:** fluxo de confirmação e estados do `DialogManager` (confirma/nega/cancela/timeout/ambiguidade), mapeamento de evidência→fala.
- **Aparelho (críticos, repetidos):** RemoteInput em chat individual, grupo, notificação já removida, tela bloqueada; fallback a11y; gravação: iniciar, travar, terminar/enviar, cancelar, tela bloqueando durante gravação, chamada entrando durante gravação, WhatsApp fechado; verificar com segunda conta que a mensagem/áudio chegou **e** que o app só anunciou sucesso nesses casos; 20 execuções por fluxo registrando taxa de sucesso e falsos positivos (meta: **0 falsos positivos de "enviado"**).
- Regressão: Fases 03 e 04.

## Critérios de aceitação
- [ ] Resposta de texto entregue e verificada em ≥ 19/20 (RemoteInput) e ≥ 9/10 (fallback).
- [ ] Envio de áudio completo (gravar→enviar) ≥ 9/10; cancelamento sempre sem envio.
- [ ] Nenhum "Enviada" falso; incerteza → "não consegui confirmar".
- [ ] Gravação não contém fala do assistente.
- [ ] Decisões KL-07/08 e TD-17 registradas com dados.

## Resultado esperado
Usuário responde mensagens e envia áudios sem navegar visualmente.

## Limitações conhecidas
KL-03, KL-07, KL-08, KL-13. Sem recibo oficial de entrega (usa evidência indireta).
