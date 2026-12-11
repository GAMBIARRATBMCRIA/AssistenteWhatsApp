# PHASE_01 — Fundação Android
Autocontida. Contexto geral: PROJECT_CONTEXT.md. Não implementar nada de ASR/NLU/WhatsApp aqui.

## Objetivo
App Kotlin executando em aparelho físico, com estrutura de pacotes, persistência, logs, services declarados e onboarding de permissões mínimo.

## Contexto
Projeto Android novo (Windows, Android Studio). `applicationId = br.com.assistentezap`. Um módulo `:app`. Decisões: TD-01 (minSdk 29), TD-02, TD-03 (DI manual), TD-15 (sem `INTERNET`), TD-19.

## Escopo
1. Projeto Gradle (Kotlin DSL, version catalog), Compose, KSP/Room, DataStore, Coroutines. Versões estáveis atuais (registrar no PROJECT_STATE).
2. Esqueleto de pacotes (mapa em PROJECT_CONTEXT.md), `AssistenteApp` + `AppGraph`.
3. `core`: `Logger` (+ `LogRing` em memória, exportável), `Dispatchers` injetáveis, `Event`/`EventBus` (`SharedFlow`), `OperationResult`, tipos de contrato **declarados mas sem lógica** (`Utterance`, `Interpretation`, `IncomingMessage`…), conforme ARCHITECTURE §6.
4. `data`: `AppDatabase` com entidades de ARCHITECTURE §5 (v1), DAOs, `Settings` (DataStore), `SecureStore` (Keystore AES-GCM).
5. Services declarados no manifesto, **sem comportamento além de log**: `WhatsAppNotificationListener`, `AssistantAccessibilityService` (config XML restrita aos pacotes do WhatsApp), `AssistantService` (foreground, tipo adequado, notificação mínima), `BootReceiver`.
6. Permissões no manifesto: `RECORD_AUDIO`, `READ_CONTACTS`, `POST_NOTIFICATIONS`, `FOREGROUND_SERVICE` (+ tipos), `RECEIVE_BOOT_COMPLETED`, `REQUEST_IGNORE_BATTERY_OPTIMIZATIONS`. **Sem `INTERNET`.** `allowBackup=false`.
7. UI Compose mínima: tela de **Status/Onboarding** listando cada permissão/serviço (estado real) e botão que abre a tela de configurações correspondente; tela de **Diagnóstico** (últimos logs). Acessível ao TalkBack (labels, ordem de foco, tamanhos).
8. Fala de diagnóstico mínima com Android `TextToSpeech` ("Falta liberar o acesso às notificações") — somente para validar o caminho de áudio; não é o `SpeechSynthesizer` definitivo.

## Arquivos/módulos
`build.gradle.kts` (raiz e `app`), `gradle/libs.versions.toml`, `app/src/main/AndroidManifest.xml`, `res/xml/accessibility_service_config.xml`, pacotes `core/`, `data/`, `service/`, `notifications/`(só service stub), `accessibility/`(só service stub), `ui/`, `diagnostics/`, `di/`.

## Critérios de implementação
- Sem dependências além das aprovadas (PROJECT_CONTEXT).
- Nenhuma lógica de negócio nos services (apenas delegar a `AppGraph` e logar).
- Migrations Room: exportar schema para `app/schemas/`.
- `Logger` não registra conteúdo de mensagens.

## Testes (proporcional ao risco)
- Sem testes unitários para configuração/DTOs triviais.
- JVM: `SecureStore` round-trip só se a lógica de cripto for escrita à mão (instrumentado, pois usa Keystore).
- Room: um teste instrumentado de criação/migração do banco (risco de schema).
- Manual em aparelho: instalar pelo Android Studio, abrir; conceder listener, a11y e microfone pelas telas; confirmar que o status muda; reiniciar o aparelho e verificar que os services reconectam (log); verificar que o manifesto final não tem `INTERNET` (`aapt dump permissions`).

## Critérios de aceitação
- [ ] App instala e abre em aparelho físico (anotar modelo/Android).
- [ ] Tela de status reflete corretamente cada permissão/serviço.
- [ ] Listener e a11y conectam (log `onListenerConnected` / `onServiceConnected`) após concessão e após reboot.
- [ ] Banco criado; DataStore grava/lê; `SecureStore` cifra/decifra.
- [ ] Fala de diagnóstico audível offline (modo avião).
- [ ] Manifesto sem `INTERNET`.
- [ ] PROJECT_STATE/VALIDATION atualizados com o que foi realmente verificado.

## Resultado esperado
Base executável e verificada para as fases seguintes; registros de KL-04 (config. restrita) e comportamento de reconexão pós-boot em VALIDATION.md.

## Limitações conhecidas
KL-01, KL-04, KL-09. Compatibilidade com TalkBack do onboarding é só básica nesta fase.
