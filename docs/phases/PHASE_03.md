# PHASE_03 — Notificações e identificação de chamadas
Autocontida. Pré-requisito: Fase 02. Contratos: ARCHITECTURE §4.4, §6 (`IncomingMessage`, `CallEvent`, `MessageStore`, eventos). Troca do `FakeWhatsAppGateway` por fonte real de mensagens (somente leitura; sem responder/tocar áudio).

## Objetivo
Usuário consulta e ouve por voz as mensagens reais do WhatsApp e é avisado de ligações.

## Contexto
Notificações do WhatsApp: normalmente `MessagingStyle` por conversa + resumo agrupado; voz/imagem como texto-marcador; pode haver prévia desativada. Notificações desaparecem ao abrir a conversa → o `MessageStore` guarda o que foi visto (TD-13, cache TTL cifrado). Pacotes: `com.whatsapp`, `com.whatsapp.w4b`.

## Escopo
1. `WhatsAppNotificationListener`: filtra pacotes; em `onNotificationPosted/Removed` publica eventos; `requestRebind` em desconexão.
2. `NotificationParser`: extrai conversa (`chatKey`), remetente, grupo, mensagens (`EXTRA_MESSAGES` ou `EXTRA_TEXT`), tipo (texto/voz/imagem/outro via padrões pt-BR + en), duração de áudio quando presente; **ignora notificação-resumo**; deduplica por (chatKey, timestamp, hash do texto).
3. `MessageStore`: memória + cache cifrado com TTL; `observePending`, `byContact`, `last(n)`, `markRead`; remoção de notificação ≠ remoção da mensagem; limpeza por TTL.
4. `CallDetector`: `category=CALL` do WhatsApp → `CallRinging/CallEnded`; anúncio por TTS com prioridade URGENT; "número não identificado" quando o título é número/vazio; sem prometer o que não houver.
5. `ContactMatcher` alimentado por nomes vistos nas notificações (+ `READ_CONTACTS`).
6. Intents RF-01/02/03/04 reais no `DialogManager` (trocar fake por `MessageStoreGateway`); anúncio proativo opcional (RF padrão OFF).
7. Estado de capacidade: se listener não concedido, o assistente diz como corrigir (diagnóstico falado).
8. Notificação de modo "sem prévia": falar "Maria enviou uma mensagem, mas o WhatsApp não mostra o conteúdo" (e sugerir ativar prévia).

## Arquivos/módulos
`notifications/*`, `core/` (eventos/tipos), `data/` (`MessageCache`), `dialog/` (executor), `whatsapp/MessageStoreGateway` (parte somente leitura de `WhatsAppGateway`), `service/` (fila de fala URGENT).

## Critérios de implementação
- Parser tolerante: campo ausente → degradar, nunca crashar; log de formato desconhecido **sem conteúdo**.
- Nenhum conteúdo de mensagem em log de release.
- Anúncio de chamada deve interromper fala atual (URGENT) e não ser bloqueado pela sessão de voz.
- Não cancelar (`cancelNotification`) notificações do WhatsApp (não alterar o estado do usuário).

## Testes
- **JVM** (alto risco de regressão, formato variável): parser com fixtures de extras sintéticas (individual, grupo, múltiplas mensagens, voz, imagem, resumo, sem prévia, chamada); deduplicação; TTL; agrupamento por contato.
- **Aparelho (WhatsApp real, 2 contas/aparelho auxiliar):** mensagem individual, grupo, várias de um contato, áudio, foto, sem prévia, conversa silenciada, tela bloqueada, ligação de contato salvo e de número desconhecido, ligação perdida, reboot, app em segundo plano há horas (OEM).
- Registrar versão do WhatsApp e do Android usados em VALIDATION.md.

## Critérios de aceitação
- [ ] "Tem mensagem nova?" e "lê as da Maria" corretos com mensagens reais (individuais, grupos, múltiplas).
- [ ] Áudios/fotos anunciados como tipo, sem inventar conteúdo.
- [ ] Ligação anunciada em ≤ 2 s após aparecer; número desconhecido tratado.
- [ ] Mensagem lida permanece consultável após o usuário abrir a conversa (dentro do TTL).
- [ ] Sobrevive a reboot e a ≥ 1 h em segundo plano no aparelho de teste.
- [ ] Docs atualizados (KNOWN_LIMITATIONS com formatos reais observados).

## Resultado esperado
Usuário consulta notificações e ouve mensagens recebidas, offline.

## Limitações conhecidas
KL-02 (sem histórico; prévia desativada; resumos), KL-14 (formato varia por versão), KL-09 (OEM), KL-16 (chamadas: sem atender/rejeitar nesta versão).
