# PHASE_02 — Sistema de voz offline
Autocontida. Pré-requisito: Fase 01 concluída. Contratos: ARCHITECTURE §6–§8 (consultar só essas seções). Sem WhatsApp nesta fase: ações são **demonstrativas** (dados fictícios).

## Objetivo
Conversa por voz totalmente offline: ouvir → entender → responder falando, com contexto e comandos universais.

## Contexto
Decisões abertas a fechar aqui por medição: TD-04 (ASR), TD-05 (TTS), TD-08 (ativação), TD-18 (residência de modelos). Sem `INTERNET` (TD-15): modelos chegam por `adb push`/assets.

## Escopo
**A. Benchmark primeiro (antes de integrar tudo)**
1. Obter Sherpa-ONNX (libs nativas `arm64-v8a` + API Kotlin); registrar versão e forma de obtenção em TD-04.
2. Montar corpus de teste pt-BR em `app/src/test/resources/asr/` (ou pasta de trabalho): ≥ 60 gravações curtas (comandos), ≥ 20 ditados longos, nomes próprios/apelidos, ≥ 3 vozes, ruído leve. Registrar licença/consentimento; **corpus não sai do aparelho/repositório privado**.
3. Tela de debug (flag `debug`) que roda cada modelo candidato e mede WER, latência p50/p95 (fim da fala → texto), RAM pico, tempo de carga. Candidatos: Whisper tiny/base/small (int8), modelo(s) transducer/NeMo pt-BR do catálogo Sherpa **se existirem**, Vosk small-pt (só se os anteriores falharem). Dois modos: COMMAND e DICTATION.
4. Idem TTS: Piper pt-BR (≥ 2 vozes) vs. Android TTS: latência do 1º áudio, inteligibilidade (escuta humana), RAM, tamanho.
5. Registrar resultados em VALIDATION.md; fixar escolhas em TD-04/05.

**B. Voz**
6. `AudioCapture` (16 kHz mono, `VOICE_RECOGNITION`), Silero VAD, `SpeechRecognizer` (Sherpa) com Flow de eventos; filtro anti-alucinação (texto vazio/repetitivo/duração mínima).
7. `SpeechSynthesizer` com backends escolhidos, `SpeechQueue` com prioridade, interrupção, foco de áudio (`USAGE_ASSISTANT`), velocidade/volume (DataStore). Bip de escuta/erro.

**C. Entendimento e diálogo**
8. `nlu` (Kotlin puro): `Normalizer`, `UniversalCommands`, `IntentClassifier`, `EntityExtractor`, `ContactMatcher` + fonética pt-BR. Corpus dourado inicial `nlu/golden_*.tsv` (≥ 150 frases cobrindo todos os `IntentType`, regionalismos, variações do MASTER §6.1).
9. `dialog`: `DialogManager`, `DialogState`, `ConversationContext` (expiração), confirmações, tratamento de "não entendi" (PRODUCT §5), `ActionExecutor` com **gateway falso** (`FakeWhatsAppGateway` + mensagens de exemplo) para RF-01/02/03/07 demonstrativos.
10. `personalization` N1: `Lexicon`, `Aliases`, `CorrectionLog` em Room; `ASSIGN_ALIAS` ("Mainha é Ana") funcional contra contatos fictícios/`READ_CONTACTS`.
11. Ativação: `VoiceInteractionService` + sessão que abre a UI de conversa e escuta; fallback: tile/atalho. Validar com tela bloqueada e desligada (resultado em VALIDATION).
12. Ajustes por voz: velocidade/volume (RF-10), ajuda (RF-11).

## Arquivos/módulos
`voice/asr/*`, `voice/tts/*`, `nlu/*`, `dialog/*`, `personalization/*`, `service/AssistantVoiceInteraction*`, `ui/` (tela de conversa/debug), `data/` (entidades Alias/Correction/Phrase já existentes), `src/test/resources/nlu/*`, `assets/models/` (ou pasta externa documentada).

## Critérios de implementação
- `nlu` não importa Android; `dialog` não importa Sherpa nem Android diretamente (interfaces).
- Universais avaliados antes do classificador e em qualquer estado.
- Escrita (responder) nunca executa com confiança abaixo do limiar nem sem confirmação.
- Modelos carregados sob demanda; medir RAM com e sem carga.
- Nenhuma fala maior que ~2 frases.

## Testes
- **JVM, obrigatório** (lógica de regras e estados, risco alto de regressão): corpus dourado NLU (taxa por intent, relatório de erros), `ContactMatcher` (apelidos, fonética, ambiguidade), `DialogManager` (transições, timeout, universais em todos os estados, confirmação de escrita) com fakes.
- **Aparelho:** benchmark ASR/TTS; conversa demonstrativa em modo avião; teste de ativação por assistente padrão; interrupção ("para") durante fala; consumo de RAM/bateria em 10 min de uso.
- Não testar: wrappers triviais, DTOs.

## Critérios de aceitação
- [ ] Modelos ASR/TTS escolhidos com dados em VALIDATION.md; TD-04/05 atualizados para VIGENTE.
- [ ] Meta provisória: COMMAND p95 ≤ 2,5 s do fim da fala ao texto em aparelho intermediário; WER de comandos ≤ 15% (ajustar com dados reais; se inalcançável, registrar e replanejar).
- [ ] Corpus dourado ≥ 90% de intent correta; 100% nos universais.
- [ ] Diálogo demonstrativo completo (RF-01,02,03,07,09,10,11) funciona em modo avião.
- [ ] Ativação por assistente padrão funciona (ou alternativa documentada com motivo).
- [ ] Documentos atualizados (TD, VALIDATION, PROJECT_STATE, ARCHITECTURE se contratos mudaram).

## Resultado esperado
Usuário conversa com o app sem internet e executa operações demonstrativas.

## Limitações conhecidas
KL-05 (qualidade ASR para sotaques/nomes), KL-10 (latência Whisper), KL-11 (RAM), KL-15 (TTS nativo varia). Biasing/hotwords dependem do modelo escolhido; N3 não será feito (TD-16).
