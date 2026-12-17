# EXPERIMENTO TÉCNICO — COMPARAÇÃO DE MODELOS ASR PARA O ASSISTENTEZAP

## Objetivo

Antes de investir em novas correções no modelo ASR atual (`nemo-pt`), quero comparar alternativas que possam oferecer melhor reconhecimento de fala em português brasileiro, especialmente nomes próprios e comandos falados naturalmente.

O público-alvo inclui pessoas cegas e idosos. Portanto, a qualidade do reconhecimento precisa ser avaliada considerando fala lenta, baixa intensidade, hesitações, pausas, variações de pronúncia e diferentes características vocais.

O funcionamento deve permanecer completamente offline.

**Nesta etapa, o objetivo é experimentar modelos e obter evidências para escolher o melhor. Não substituir definitivamente o reconhecedor de produção.**

## 1. Modelos candidatos

Investigue e prepare testes com:

### A. Modelo atual — referência
- NeMo `nemo-pt`, FastConformer híbrido, ramo CTC, INT8.
- Utilizar exatamente a configuração atual do projeto.
- Registrar WER, acerto de nomes, latência e consumo de memória.

### B. NVIDIA Parakeet TDT 0.6B v3
- Investigar o modelo multilíngue com suporte a português.
- Verificar a integração com a versão efetivamente utilizada do Sherpa-ONNX.
- Priorizar a variante INT8.
- Verificar memória, latência e viabilidade no Android.
- Avaliar especialmente a diferença entre português europeu e brasileiro.

### C. Kroko ASR
- Investigar o modelo comunitário português disponível para execução local.
- Verificar licença, tamanho, suporte a Android e dependências.
- Verificar se pode ser executado diretamente com ONNX Runtime.
- Não presumir compatibilidade com Sherpa-ONNX.
- Avaliar desempenho real em português brasileiro.

### D. Whisper multilingual via whisper.cpp
- Testar `base` e `small`.
- Utilizar implementação nativa compatível com Android.
- Manter o idioma configurado como português.
- Considerar o resultado da avaliação anterior do projeto, que descartou Whisper, mas verificar se a configuração atual apresenta alguma vantagem.

Não adicionar modelos indiscriminadamente. Se algum candidato for incompatível, inviável ou tiver licença inadequada, documentar o motivo e não gastar tempo tentando forçar sua integração.

## 2. Arquitetura dos experimentos

Criar um mecanismo temporário de seleção de reconhecedor.

Todos os modelos devem receber exatamente os mesmos arquivos de áudio, com o mesmo pré-processamento, taxa de amostragem e condições de teste.

Preservar a interface existente do `SpeechRecognizer` sempre que possível.

Se um modelo exigir outro runtime, criar um adaptador isolado, sem alterar os módulos de diálogo, NLU, personalização ou WhatsApp.

Não modificar o fluxo de produção para acomodar experimentalmente um modelo.

## 3. Corpus de avaliação

Utilizar as gravações existentes do projeto e ampliar o corpus com frases naturais.

Priorizar:

- Nomes próprios reais, com consentimento.
- Nomes foneticamente semelhantes.
- Nomes com grafias diferentes e pronúncia igual.
- Nomes incomuns e regionais.
- Sobrenomes.
- Siglas.
- Frases completas de envio, leitura e reprodução de áudio.
- Fala lenta, pausas, hesitações e variações de volume.
- Vozes de pessoas idosas, quando houver gravações autorizadas.

Incluir frases como:

- "Manda um áudio para o Natan."
- "Quero ouvir o que a Maria mandou."
- "Vê as mensagens do Lucídio."
- "Manda uma mensagem para o CTF."
- "Responde para aquele rapaz do trabalho."
- "Escuta o segundo áudio que a Ana mandou hoje."

Separar gravações usadas para experimentação das gravações reservadas para avaliação final. Não ajustar configurações repetidamente sobre o mesmo conjunto e depois apresentar os resultados como uma avaliação independente.

## 4. Métricas obrigatórias

Para cada modelo, registrar:

1. WER.
2. Taxa de acerto de nomes próprios.
3. Taxa de identificação correta do contato após a resolução contextual.
4. Acurácia das intenções.
5. Taxa de comandos completos reconhecidos corretamente.
6. Latência média e percentis P50/P95.
7. Pico de RAM.
8. Tamanho dos arquivos do modelo.
9. Tempo de inicialização.
10. Estabilidade em sessões repetidas.

Separar os erros de transcrição dos erros de resolução de contato.

Um modelo pode transcrever um nome com grafia diferente e ainda permitir a identificação correta do contato. Isso precisa ser contabilizado separadamente.

## 5. Teste específico de nomes homófonos

Investigar o caso:

Assistente: "Você quer enviar para Nathan Silva?"

Usuário: "Não, Natan Silva."

Verificar:
- Se o ASR produz a grafia correta.
- Se existem hipóteses alternativas disponíveis.
- Se o contexto e a agenda ajudam a resolver o contato.
- Se a resposta falada permite ao usuário perceber a diferença.

Não considerar uma confirmação auditiva válida quando o TTS pronuncia duas grafias de maneira indistinguível.

Propor um mecanismo de desambiguação que utilize informações adicionais do contato, como apelidos e grupos compartilhados, quando disponíveis.

Se não houver informação suficiente, o sistema deve pedir outro identificador. Não deve escolher um destinatário por aproximação fonética.

## 6. Teste no aparelho

Os modelos finalistas devem ser testados no dispositivo Android de referência.

Avaliar:
- Funcionamento completamente offline.
- Consumo real de memória.
- Tempo de reconhecimento.
- Aquecimento.
- Estabilidade.
- Interferência com TTS e demais componentes.
- Capacidade de liberar memória após o reconhecimento.

Não assumir que resultados obtidos no computador representam o desempenho no celular.

## 7. Entregáveis

Produzir:

- `ASR_MODEL_COMPARISON.md`: comparação técnica e resultados.
- `ASR_BENCHMARK_RESULTS.csv`: resultados por gravação e modelo.
- `ASR_TEST_CORPUS.md`: corpus utilizado e organização dos testes.
- `ASR_INTEGRATION_RECOMMENDATION.md`: recomendação final e justificativa.

Ao final, apresentar uma recomendação objetiva:

- Manter o `nemo-pt`.
- Substituir pelo Parakeet.
- Substituir pelo Kroko.
- Substituir pelo Whisper.
- Ou continuar investigando outra alternativa.

Justificar a escolha pelos resultados medidos, não por popularidade ou tamanho do modelo.

## Restrições

- Não modificar definitivamente o reconhecedor de produção.
- Não alterar o NLU ou o DialogManager nesta etapa.
- Não implementar funcionalidades novas do WhatsApp.
- Não realizar fine-tuning.
- Não depender de APIs externas durante o uso.
- Não remover o modelo atual.
- Não declarar um modelo vencedor sem teste no aparelho.
- Não fazer retrabalho no `nemo-pt` antes de concluir a comparação.

Se algum teste não puder ser realizado, documentar a limitação em vez de apresentar estimativas como resultados.