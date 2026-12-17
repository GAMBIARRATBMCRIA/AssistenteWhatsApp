# ANÁLISE ARQUITETURAL E PROPOSTA DE REFATORAÇÃO — IDENTIFICAÇÃO INTELIGENTE DE CONTATOS NO ASSISTENTEZAP

## 1. CONTEXTO E PAPEL

Atue como arquiteto de software sênior, especialista em ASR offline, processamento de linguagem natural, reconhecimento de entidades nomeadas, sistemas de diálogo e tecnologias assistivas.

Você está trabalhando no AssistenteZap, um aplicativo Android desenvolvido para permitir que pessoas cegas, idosas ou com dificuldades de interação visual utilizem o WhatsApp por comandos de voz.

O projeto já possui uma implementação funcional em desenvolvimento. Não trate o sistema como um projeto novo. Sua tarefa é investigar a arquitetura existente e propor melhorias fundamentadas, preservando o que funciona e identificando oportunidades reais de refatoração.

**Nesta etapa, não implemente alterações no código.** Primeiro, produza um diagnóstico técnico e uma proposta arquitetural suficientemente detalhada para orientar uma implementação posterior.

## 2. PROBLEMA CENTRAL

O reconhecimento de nomes de contatos é um dos pontos mais críticos do AssistenteZap.

Exemplos:
- O usuário diz "Nathan Silva", mas o ASR reconhece "Natan Silva".
- O usuário diz "Lucídio", mas o ASR reconhece "Luiz".
- O usuário menciona um nome incomum que não está adequadamente representado no vocabulário do modelo.
- Dois contatos possuem nomes foneticamente idênticos, como "Nathan" e "Natan".
- O usuário corrige explicitamente uma identificação anterior.
- O sistema encontra vários contatos foneticamente semelhantes e não consegue determinar qual foi mencionado.

O problema não é exclusivamente de reconhecimento acústico. Precisamos separar:

1. O que o usuário efetivamente pronunciou.
2. O que o ASR conseguiu reconhecer.
3. Quais contatos são candidatos plausíveis.
4. Qual candidato possui evidências suficientes para ser selecionado.
5. Quando o sistema deve admitir incerteza e solicitar esclarecimento.

A prioridade absoluta é evitar a seleção e o envio de mensagens para contatos incorretos.

## 3. ESTADO ATUAL DO PROJETO

Investigue o código real antes de assumir que estas informações continuam atualizadas.

A documentação anterior indicava:

- Android com Kotlin.
- Sherpa-ONNX 1.13.8.
- ASR NeMo FastConformer híbrido, ramo CTC, INT8.
- VAD Silero.
- TTS Piper pt-BR.
- NLU baseado em regras.
- `RuleBasedInterpreter` e `UniversalCommands`.
- `ContactMatcher` com normalização, fonética e distância de edição.
- `CompositeLexicon` com contatos e aliases.
- `AliasEntity` e `CorrectionEntity`.
- `DialogManager` responsável por parte significativa da lógica de diálogo.
- `AppGraph` responsável pela composição de dependências e parte da orquestração.

O projeto está passando por um experimento separado de comparação de modelos ASR. Outros modelos estão sendo avaliados.

**Não presuma que o NeMo CTC continuará sendo o modelo de produção.** A arquitetura proposta deve ser independente do modelo ASR sempre que tecnicamente possível.

Não altere nem interfira no experimento de comparação dos modelos.

## 4. PESQUISA CIENTÍFICA COMO BASE

Considere criticamente as seguintes linhas de pesquisa e seus respectivos trabalhos:

### A. Contextual Biasing e personalização do ASR

- Aleksic et al. (2015) — Improved Recognition of Contact Names in Voice Commands.
- McGraw et al. (2016) — Personalized Speech Recognition on Mobile Devices.
- Gourav et al. (2021) — Personalization Strategies for End-to-End Speech Recognition Systems.
- Bataev et al. (2026) — TurboBias 2.0: Streaming Context-Biasing for Production-Efficient ASR Systems.

Investigue:
- Shallow fusion.
- Contextual biasing.
- Inserção de vocabulário personalizado.
- Modelos de linguagem específicos do usuário.
- Calibração de recompensas para nomes de contatos.
- Segunda passagem de de-biasing.
- Controle de falsos positivos.

### B. Representações fonéticas e reconhecimento de entidades

- Pandey et al. (2023) — PROCTER: Pronunciation-Aware Contextual Adapter for Personalized Speech Recognition in Neural Transducers.
- He et al. (2025) — PARCO: Phoneme-Augmented Robust Contextual ASR via Contrastive Entity Disambiguation.
- Lei et al. (2024) — Personalization of CTC-Based End-to-End Speech Recognition Using Pronunciation-Driven Subword Tokenization.

Investigue:
- Representações fonêmicas.
- Pronúncias alternativas.
- Desambiguação contrastiva.
- Recuperação de entidades foneticamente próximas.
- Normalização de probabilidades.
- Controle de entidades concorrentes.

### C. Recuperação fonética pós-reconhecimento

- Serrino et al. (2019) — Contextual Recovery of Out-of-Lattice Named Entities in Automatic Speech Recognition.
- Gandikota et al. (2026) — Real-Time Correction of Named Entities in Speech Transcriptions.
- Ceylan et al. (2026) — A Multilingual Speech-Driven Semantic Input Module for University Indoor Wayfinding.

Investigue:
- Recuperação de entidades que não apareceram na transcrição original.
- Hipóteses fonêmicas.
- Lattices e alternativas de reconhecimento.
- Recuperação de candidatos.
- Similaridade fonética combinada com similaridade textual.
- Segunda passagem especializada em entidades.

### D. Personalização offline

- Sim et al. (2019) — Personalization of End-to-End Speech Recognition on Mobile Devices for Named Entities.
- Taguchi et al. (2026) — BaLEEN: Biasing with Latent Encoded Entities for Context-Aware ASR.

Avalie o que pode ser aproveitado sem treinamento de modelos no aparelho.

### E. Acessibilidade

- Oumard et al. (2022) — Implementation and Evaluation of a Voice User Interface with Offline Speech Processing for People Who Are Blind or Visually Impaired.

Considere os requisitos de privacidade, funcionamento offline, autonomia e compreensão auditiva.

**Importante:** não reproduza percentuais dos estudos como se fossem garantias para o AssistenteZap. Verifique as arquiteturas, idiomas, datasets, condições experimentais e limitações. Diferencie resultados publicados de hipóteses de aplicação ao projeto.

Não invente capacidades do Sherpa-ONNX, dos modelos ou das bibliotecas. Consulte a documentação técnica e, quando possível, o código-fonte das versões efetivamente utilizadas.

## 5. OBJETIVO ARQUITETURAL

Avalie a viabilidade de evoluir o subsistema atual para um mecanismo de recuperação e resolução de entidades de contato.

Considere como referência conceitual as seguintes responsabilidades:

### 5.1. Lexicon centralizado

Uma fonte única de informações sobre contatos, contendo:

- Identificador interno estável.
- Nome oficial.
- Nome normalizado.
- Variantes fonéticas.
- Aliases explícitos.
- Pronúncias personalizadas, quando disponíveis.
- Sobrenome.
- Informações contextuais úteis e autorizadas.
- Metadados de origem e confiança.

Verifique como `CompositeLexicon` e os repositórios atuais podem ser aproveitados.

O léxico não deve depender de telas específicas, como `ConversationScreen`.

### 5.2. PhoneticEncoder

Responsabilidade conceitual:

- Gerar representações fonéticas de nomes.
- Normalizar variações ortográficas.
- Permitir múltiplas pronúncias.
- Considerar particularidades fonéticas do português brasileiro.
- Permitir pronúncias personalizadas.

Avalie algoritmos e bibliotecas viáveis em Android/Kotlin.

Não escolha automaticamente um algoritmo como Soundex ou Metaphone sem demonstrar sua adequação ao português brasileiro.

### 5.3. ContactCandidateRetriever

Responsabilidade conceitual:

Recuperar candidatos por diferentes mecanismos:

- Correspondência textual.
- Similaridade fonética.
- Distância de edição.
- Variantes de pronúncia.
- Contextual biasing, quando disponível.
- Alternativas ou hipóteses do ASR.
- Contexto da conversa.
- Aliases aprendidos.

A recuperação deve priorizar recall suficiente para não descartar prematuramente o contato correto.

### 5.4. ContactResolver

Responsabilidade conceitual:

Combinar evidências e classificar candidatos.

Considere:
- Compatibilidade fonética.
- Compatibilidade textual.
- Evidência acústica.
- Confiança do ASR, se disponível.
- Alternativas de reconhecimento.
- Contexto da intenção.
- Histórico de correções.
- Quantidade de candidatos concorrentes.
- Margem de confiança entre primeiro e segundo candidatos.

Investigue estratégias de pontuação, calibração e fusão de evidências.

Não invente valores de confiança nem limiares arbitrários. Proponha como calibrá-los com um corpus de avaliação.

O componente deve permitir três resultados:

1. Candidato suficientemente sustentado.
2. Múltiplos candidatos que precisam de desambiguação.
3. Nenhum candidato confiável.

### 5.5. ContactDisambiguator

Responsabilidade conceitual:

Resolver ambiguidades utilizando informações que realmente diferenciem os contatos.

Considere:
- Sobrenome.
- Apelido.
- Grupos compartilhados.
- Conversas recentes.
- Histórico de interação.
- Número de telefone, apresentado parcialmente.
- Outras informações disponíveis e autorizadas.

Não use informações contextuais como prova automática de identidade.

Se dois contatos forem homófonos e não houver outro atributo diferenciador, o sistema deve admitir a incerteza e solicitar outro identificador.

### 5.6. Aprendizado por correção

Investigue como aproveitar `AliasEntity`, `CorrectionEntity`, `AliasWriter` e os mecanismos de personalização existentes.

O sistema deve distinguir:

- Correção explícita de um nome.
- Variação de pronúncia.
- Erro do ASR.
- Homofonia verdadeira.
- Correção ambígua.

Não transforme toda correção em alias automaticamente.

Não confunda aprendizado de aliases e pronúncias com treinamento dos pesos do modelo ASR.

## 6. REQUISITO CRÍTICO: SEGURANÇA DA IDENTIDADE

Considere este cenário:

Assistente: "Você quer enviar para Nathan Silva?"

Usuário: "Não, Natan Silva."

Assistente: "Certo, vou usar Natan Silva."

O problema é que Nathan e Natan podem ser homófonos. A confirmação falada do nome não necessariamente permite que uma pessoa cega perceba a diferença ortográfica.

A arquitetura deve impedir que a simples repetição ou confirmação de um nome homófono seja considerada evidência suficiente de identidade.

Regras obrigatórias:

1. Uma correção explícita deve invalidar a seleção anterior quando indicar rejeição.
2. A nova identificação deve ser resolvida novamente.
3. O sistema deve procurar atributos auditivamente diferenciadores.
4. A confirmação deve utilizar atributos que realmente diferenciem os candidatos.
5. Se não houver diferenciação, deve solicitar outro identificador.
6. Não deve inventar sobrenomes, grupos ou relações.
7. Não deve escolher automaticamente o candidato mais provável quando a evidência for insuficiente.
8. O envio deve continuar condicionado à confirmação final do destinatário.

Analise também ataques de ambiguidade acidental: um contato frequente não pode ser escolhido apenas porque é mais frequente.

## 7. INTEGRAÇÃO COM O ASR

Investigue especificamente as capacidades reais dos modelos e runtimes utilizados ou em avaliação.

Verifique:

- Disponibilidade de N-best.
- Disponibilidade de lattices.
- Scores acústicos.
- Scores de linguagem.
- Timestamp de tokens.
- Hotwords.
- Contextual biasing.
- Shallow fusion.
- Decodificação CTC com grafos FST.
- Possibilidade de segunda passagem.
- Recuperação de entidades fora do lattice.
- Custo de memória e processamento.

Considere separadamente:
- NeMo CTC.
- Parakeet TDT.
- Kroko ASR.
- Whisper, apenas como comparador quando pertinente.

Não presuma que recursos documentados para um modelo funcionam em outro.

Para cada recurso, informe:
- Se existe.
- Em qual camada é implementado.
- Se é compatível com a versão real do projeto.
- Se exige substituição do modelo.
- Se exige alteração no runtime.
- Se é viável em Android offline.
- Qual custo técnico e computacional possui.

A arquitetura de resolução de contatos deve funcionar mesmo quando o ASR disponibilizar apenas uma transcrição simples.

## 8. AVALIAÇÃO E TESTES

Proponha um plano de validação que permita comparar a arquitetura atual com a nova.

Inclua pelo menos:

- Contact Recall@K.
- Top-1 Accuracy.
- False Selection Rate.
- Taxa de abstenção correta.
- Taxa de esclarecimento.
- Sucesso end-to-end.
- Latência P50/P95.
- Uso de memória.
- Estabilidade em dispositivos modestos.

Monte cenários de teste envolvendo:

- Nomes comuns e incomuns.
- Nomes brasileiros e estrangeiros.
- Homófonos.
- Nomes foneticamente semelhantes.
- Contatos com nomes iguais.
- Pronúncias lentas.
- Hesitações.
- Voz baixa.
- Sotaques.
- Ruído ambiental.
- Contatos com aliases.
- Contatos sem candidatos válidos.
- Correções explícitas.
- Destinatários ambíguos.

Separe os erros de ASR dos erros de recuperação e dos erros de resolução.

A métrica mais crítica é a seleção incorreta de destinatários.

## 9. RESTRIÇÕES DE IMPLEMENTAÇÃO

- Operação integralmente offline.
- Sem chamadas externas durante o uso.
- Sem envio de áudio ou contatos para servidores.
- Compatibilidade com Android.
- Atenção a dispositivos com pouca RAM e processamento limitado.
- Não exigir treinamento do modelo no aparelho.
- Não introduzir dependências pesadas sem justificativa.
- Preservar os módulos funcionais existentes.
- Evitar duplicação de responsabilidades.
- Não implementar funcionalidades futuras que não pertençam ao escopo atual.
- Não alterar o experimento de comparação dos modelos ASR.
- Não modificar o fluxo de envio de mensagens nesta etapa.

## 10. ENTREGÁVEIS

Produza os seguintes documentos na documentação do projeto:

### A. CONTACT_RESOLUTION_ARCHITECTURE.md

Documento principal contendo:

- Diagnóstico da arquitetura atual.
- Problemas encontrados no código real.
- Arquitetura proposta.
- Responsabilidades dos componentes.
- Fluxos de dados.
- Contratos e estruturas de dados sugeridos.
- Estratégias de recuperação e pontuação.
- Política de desambiguação.
- Integração com ASR.
- Estratégia de personalização.
- Tratamento de falhas.
- Justificativa das decisões arquiteturais.

Inclua diagramas Mermaid quando ajudarem a explicar os fluxos.

### B. CONTACT_RESOLUTION_REFACTORING_PLAN.md

Plano de execução incremental contendo:

- Etapas de refatoração.
- Dependências entre etapas.
- Arquivos atuais envolvidos.
- Arquivos novos eventualmente necessários.
- Responsabilidade de cada alteração.
- Testes de regressão.
- Critérios de aceite.
- Riscos técnicos.
- Estratégia de rollback.

Não divida artificialmente o projeto em muitos módulos. Justifique cada novo componente.

### C. CONTACT_RESOLUTION_RESEARCH_MATRIX.md

Matriz comparativa das técnicas estudadas:

- Técnica.
- Estudo de referência.
- Problema resolvido.
- Arquitetura exigida.
- Compatibilidade com o AssistenteZap.
- Custo computacional.
- Necessidade de treinamento.
- Viabilidade offline.
- Prioridade recomendada.
- Limitações e evidências ainda ausentes.

Separe técnicas prontas para experimentar de técnicas que exigem pesquisa adicional.

### D. CONTACT_RESOLUTION_TEST_PLAN.md

Defina o corpus, os cenários, as métricas, os critérios de avaliação e a metodologia de comparação entre a solução atual e a proposta.

## 11. MÉTODO DE TRABALHO

Siga esta ordem:

1. Inspecione a estrutura real do projeto.
2. Leia os documentos de arquitetura existentes.
3. Localize as implementações reais dos componentes citados.
4. Rastreie o fluxo completo desde a captura da fala até a identificação do destinatário.
5. Identifique responsabilidades duplicadas e acoplamentos.
6. Verifique as APIs e capacidades reais das bibliotecas.
7. Analise as pesquisas e suas limitações.
8. Compare pelo menos duas alternativas arquiteturais.
9. Escolha a solução mais adequada e justifique.
10. Elabore os quatro documentos solicitados.

Não comece a implementação.

## 12. CRITÉRIOS DE QUALIDADE

Seja crítico. Não tente validar a arquitetura proposta apenas porque ela está descrita neste prompt.

Se o `ContactMatcher` atual já resolver adequadamente alguma responsabilidade, preserve-a.

Se um componente proposto for desnecessário, não o crie.

Se uma técnica da literatura não for compatível com os modelos disponíveis, explique por quê.

Se houver uma solução mais simples e robusta, prefira-a.

Não confunda sofisticação arquitetural com qualidade.

Não faça afirmações sem evidência no código ou na documentação técnica.

Ao final, apresente uma conclusão executiva respondendo:

1. A arquitetura atual pode ser melhorada sem refatoração estrutural?
2. Qual é a principal limitação técnica atual?
3. Qual técnica tem melhor relação entre ganho esperado e custo de implementação?
4. Qual seria a primeira etapa de implementação?
5. Quais mudanças devem aguardar o resultado do benchmark ASR?
6. Qual é o risco residual de seleção incorreta de contatos?

**Resultado esperado:** uma proposta de arquitetura tecnicamente fundamentada, incremental, offline, segura e independente do modelo ASR, pronta para orientar uma futura implementação no AssistenteZap.