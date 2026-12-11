# PHASE_04 — Automação e reprodução de áudios
Autocontida. Pré-requisito: Fase 03. Contratos: ARCHITECTURE §4.6, §4.7, §4.9, §6 (`WhatsAppGateway`, `OperationResult`), §7 (evidência). Decisões: TD-10, TD-11, TD-12.

## Objetivo
Tocar e parar áudios recebidos por comando de voz, com recuperação de falhas, e fornecer a base de automação reutilizada na Fase 05.

## Contexto
Primeira fase com `AccessibilityService` ativo. Seletores do WhatsApp são frágeis (muda por versão/idioma). Automação exige tela ligada e desbloqueada. O microfone pode captar o próprio áudio tocando → parada confiável por **tecla de volume**.

## Escopo
1. `AssistantAccessibilityService`: eventos de janela/conteúdo só de `com.whatsapp`/`w4b`; expõe `A11yGateway` (árvore, ações, gestos, eventos) ao restante via `AppGraph`.
2. `NodeFinder`: busca por papel semântico (className, text/contentDescription por conjuntos de sinônimos pt/en, relações com nós âncora); retorno tipado (`Found/NotFound/Ambiguous`).
3. `ScreenDetector`: classifica a tela (lista de conversas, conversa, outra) e valida pré-condições antes de agir.
4. `WhatsAppSelectors` (arquivo único): todos os sinônimos/padrões + versão do WhatsApp em que foram verificados.
5. `ChatOpener`: ordem TD-10 (contentIntent → deep link por telefone → busca a11y); verificação de que a conversa certa abriu (título do cabeçalho).
6. `AudioOps`: `playVoice(chat, selector[último|n-ésimo|do contato])`, `stopVoice()`; detecção de início/fim via eventos de nó (play↔pause) + `PlaybackMonitor` (`AudioPlaybackCallback`); rolagem limitada para achar áudios; evidência E2 (botão virou pause).
7. `KeyEventHub`: atalho de volume (padrão proposto: ↑+↓ segurados 1 s = ativar sessão; ↓ durante áudio = parar) — **validar funcionamento com tela desligada/bloqueada** e registrar.
8. Recuperação: 1 retentativa; se `NotFound`, tentar rolar; se ainda falhar, falar motivo + oferecer abrir a conversa para o usuário (sem expor detalhes técnicos). Modo `selftest` (debug): percorre telas e reporta quais seletores não casam.
9. Intents RF-05/RF-06 no `DialogManager`; feedback "Tocando áudio de Maria" e aviso de término.
10. Onboarding: passo de a11y (abrir configurações, detectar, confirmar por voz).

## Arquivos/módulos
`accessibility/*`, `whatsapp/{ChatOpener,AudioOps,A11yGateway,WhatsAppSelectors}`, `audio/PlaybackMonitor`, `service/` (atalho), `dialog/` (executor), `res/xml/accessibility_service_config.xml` (`canRetrieveWindowContent`, `canPerformGestures`, `flagRequestFilterKeyEvents`, `isAccessibilityTool`).

## Critérios de implementação
- Proibido coordenada fixa; gestos só relativos a bounds de nó encontrado.
- Toda ação retorna `OperationResult` com evidência; sem sucesso presumido.
- Nunca clicar em controles de envio/apagar/ligar nesta fase (lista de nós proibidos).
- Service ignora qualquer janela fora do WhatsApp; não registra conteúdo de tela em log.
- Tempos de espera por condição (polling de eventos com timeout), não `sleep` fixo.

## Testes
- **JVM:** lógica de seleção (último/n-ésimo) sobre árvores de nós simuladas (modelo de dados próprio, sem framework Android); fixtures de textos de sinônimos.
- **Aparelho (alto risco):** matriz mínima — versão(ões) do WhatsApp × idioma pt-BR × tema claro/escuro × tamanho de fonte padrão/grande; áudio único, vários seguidos, áudio já tocado, conversa de grupo, áudio muito acima na lista, WhatsApp fechado/em segundo plano, tela bloqueada (esperado: orientar desbloqueio), TalkBack ligado (conflito).
- Regressão: Fase 03 (leitura por voz) após ativar o service.

## Critérios de aceitação
- [ ] "Ouve o último áudio da Maria" toca o áudio correto em ≥ 9/10 tentativas na versão testada.
- [ ] "Para" interrompe em ≤ 1,5 s (por botão) e volume ↓ funciona como parada.
- [ ] Falha de seletor gera mensagem clara e não ação errada.
- [ ] Fim de reprodução detectado (ou limitação documentada com a melhor heurística).
- [ ] Registrada em VALIDATION.md a resposta a KL-06 (escuta durante áudio) e KL-07 (gesto de segurar — spike para a Fase 05).
- [ ] Docs atualizados, incluindo versão do WhatsApp de referência.

## Resultado esperado
Usuário pede e controla a reprodução de áudios por voz/tecla.

## Limitações conhecidas
KL-03 (tela bloqueada), KL-06, KL-13 (fragilidade/termos), KL-12 (Play Store), KL-17 (TalkBack simultâneo).
