# TEST_STRATEGY.md
Validação proporcional ao risco. Sem metas de cobertura. Nunca declarar sucesso de teste não executado; registrar o que foi feito em VALIDATION.md.

## 1. Matriz de risco → validação
| Tipo de mudança | Validação |
|---|---|
| Docs, cosmético, DTO/config trivial | Nenhuma execução de teste; revisão |
| Lógica pura (`nlu`, `dialog`, parser, seleção, evidência) | Testes JVM direcionados ao módulo alterado |
| Persistência (Room/migrations, cripto) | Teste instrumentado do ponto alterado |
| Serviços Android, permissões, FGS, ativação | Verificação manual em aparelho com roteiro curto |
| Automação do WhatsApp (a11y/gestos/RemoteInput) | Aparelho real, repetições (n≥10–20), segunda conta como verificação independente |
| Mudança que toca contrato/módulo compartilhado | Regressão pertinente (fases anteriores afetadas) |
| Bug reportado/incerto | Reproduzir e investigar (log/evidência) antes de alterar |
Rodar apenas os testes do módulo afetado a cada alteração; suíte completa só ao fechar incremento ou ao mexer em contrato.

## 2. Camadas
1. **JVM (`src/test`)**: corpus dourado NLU (`resources/nlu/*.tsv`), `ContactMatcher`, `DialogManager` com fakes (`FakeWhatsAppGateway`, `FakeSynthesizer`, `FakeClock`), `NotificationParser` com fixtures de extras, seleção de nós sobre árvores simuladas, mapeamento evidência→fala.
2. **Instrumentados (`src/androidTest`)**: Room/migrations, `SecureStore` (Keystore), serviços básicos.
3. **Benchmark de voz (debug, aparelho)**: WER, latência p50/p95, RAM, bateria; corpus pt-BR privado (não versionado se tiver voz de pessoas sem consentimento de publicação).
4. **Roteiros manuais em aparelho** (`VALIDATION.md` guarda resultados): onboarding, ativação, tela bloqueada, boot, segundo plano, modo avião (offline), OEM.
5. **Automação do WhatsApp**: matriz versão do WhatsApp × Android × idioma × fonte/tema; sempre com 2ª conta/aparelho para confirmar entrega real; contar **falsos positivos de sucesso** (meta zero).
6. **Usuários (Fase 06)**: ver PHASE_06.

## 3. Ambiente
Android Studio, aparelho físico (USB/Wireless Debugging), WhatsApp instalado com conta de teste + aparelho/conta auxiliar. Emulador só para lógica de UI/Room; **não** serve para ASR de desempenho, microfone, a11y do WhatsApp ou notificações reais. Modo avião para validar offline; verificar manifesto sem `INTERNET`.

## 4. Seletores frágeis
`selftest` (debug) valida seletores do WhatsApp; rodar após atualizar o WhatsApp e antes de cada fase de automação. Registrar versão do WhatsApp em VALIDATION.md.

## 5. Registro
Cada incremento acrescenta em VALIDATION.md: data, aparelho/Android/WhatsApp, o que foi executado, resultado, o que **não** foi verificado.
