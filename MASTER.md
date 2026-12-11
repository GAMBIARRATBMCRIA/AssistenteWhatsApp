# MASTER.md
# Assistente de Comunicação Acessível

**Documento mestre de definição do produto e direcionamento arquitetural**

Versão: 1.0  
Status: Planejamento arquitetural  
Plataforma inicial: Android  
Tecnologia preferencial: Kotlin  
Modelo de desenvolvimento: Incremental  
Processamento: Integralmente local (Offline First)

---

# 1. INSTRUÇÕES GERAIS AO CLAUDE

Você será responsável por atuar como arquiteto de software, engenheiro Android sênior e especialista em acessibilidade digital, reconhecimento de voz e automação de interfaces Android.

Sua responsabilidade inicial é analisar integralmente este documento e elaborar a arquitetura técnica completa do produto.

**ATENÇÃO: nesta primeira etapa, NÃO comece a implementar o aplicativo.**

Primeiro, você deverá:

1. Analisar os requisitos funcionais e não funcionais.
2. Investigar a viabilidade das tecnologias propostas.
3. Identificar limitações das APIs do Android e do WhatsApp.
4. Avaliar alternativas técnicas.
5. Definir a arquitetura do sistema.
6. Definir a organização dos módulos e diretórios.
7. Estabelecer os contratos de comunicação entre módulos.
8. Dividir o desenvolvimento em incrementos independentes.
9. Criar a documentação necessária para orientar conversas futuras.
10. Definir critérios objetivos de validação para cada incremento.

Não trate as tecnologias mencionadas neste documento como decisões imutáveis. Elas representam direções preferenciais, que deverão ser tecnicamente avaliadas.

Quando identificar uma alternativa mais adequada, apresente a justificativa, as vantagens, as limitações e o impacto da mudança.

Não invente capacidades de APIs. Diferencie claramente:
- Funcionalidades oficialmente suportadas.
- Funcionalidades possíveis mediante permissões.
- Funcionalidades dependentes de automação.
- Funcionalidades experimentais.
- Funcionalidades inviáveis ou não garantidas.

Todas as decisões importantes deverão ser registradas em `TECHNICAL_DECISIONS.md`.

---

# 2. VISÃO GERAL DO PRODUTO

## 2.1. Conceito

O projeto consiste no desenvolvimento de um assistente pessoal de comunicação para Android, inicialmente direcionado a pessoas com deficiência visual, baixa visão ou dificuldades de interação com interfaces convencionais.

O aplicativo deverá permitir que o usuário utilize as principais funcionalidades de comunicação do WhatsApp por meio de linguagem natural e comandos de voz.

A proposta é reduzir a dependência de outras pessoas para atividades cotidianas, como:

- Saber quem enviou mensagens.
- Ouvir mensagens recebidas.
- Reproduzir áudios.
- Responder mensagens.
- Gravar e enviar áudios.
- Identificar ligações recebidas.
- Consultar notificações.

O usuário não deverá precisar navegar visualmente pelo WhatsApp para realizar essas operações.

## 2.2. Problema identificado

Aplicativos convencionais de acessibilidade, leitores de tela e assistentes virtuais apresentam limitações de experiência para determinados usuários.

Entre os problemas identificados estão:

- Necessidade de aprender gestos e comandos específicos.
- Navegação excessiva entre elementos da interface.
- Lentidão em determinadas operações.
- Falhas ocasionais na interpretação de comandos.
- Dependência de serviços externos.
- Dependência de conexão com a internet.
- Dificuldade para realizar operações consecutivas.
- Necessidade de auxílio de terceiros para utilizar determinados recursos.

O projeto busca oferecer uma experiência mais direta, conversacional e previsível.

## 2.3. Proposta de valor

O usuário deverá conseguir pegar o celular e conversar com o assistente para realizar operações de comunicação.

Exemplo:

Usuário:
"Quero saber o que chegou no WhatsApp."

Assistente:
"Você recebeu três mensagens. Duas de Maria e uma de João."

Usuário:
"Escuta as mensagens da Maria."

Assistente:
"Maria enviou: Oi, tudo bem? Você vai amanhã?"

Usuário:
"Responde que sim, vou pela manhã."

Assistente:
"Você quer enviar: Sim, vou pela manhã?"

Usuário:
"Pode enviar."

Assistente:
"Mensagem enviada."

O objetivo é proporcionar autonomia sem exigir que o usuário memorize uma lista rígida de comandos.

---

# 3. PRINCÍPIOS FUNDAMENTAIS

As seguintes decisões orientam todo o desenvolvimento.

## 3.1. Funcionamento integralmente offline

O aplicativo deverá funcionar sem conexão com a internet.

Isso inclui:

- Reconhecimento de voz.
- Interpretação de linguagem natural.
- Síntese de voz.
- Gerenciamento de contexto.
- Personalização do reconhecimento.
- Armazenamento de preferências.
- Processamento das operações.

Não utilizar serviços externos de reconhecimento de voz ou síntese de fala.

Não depender de APIs de IA hospedadas em servidores.

Não enviar mensagens, gravações ou informações pessoais para servidores externos.

O funcionamento do WhatsApp continuará naturalmente dependendo da conectividade necessária ao próprio WhatsApp para receber e enviar mensagens.

A restrição de offline refere-se ao processamento realizado pelo nosso aplicativo.

## 3.2. Facilidade de utilização

O aplicativo deverá priorizar a experiência do usuário, não a quantidade de funcionalidades.

Evitar:

- Comandos excessivamente rígidos.
- Menus complexos.
- Excesso de confirmações.
- Navegação visual obrigatória.
- Gestos difíceis de memorizar.
- Respostas longas e desnecessárias.

A interação deverá ser predominantemente conversacional.

## 3.3. Automação inteligente

Sempre que existir uma API oficial ou mecanismo nativo do Android que permita realizar uma operação, priorizar essa alternativa.

Utilizar automação de interface somente quando não houver alternativa mais simples, confiável e viável.

Ordem de preferência:

1. APIs oficiais do Android.
2. Recursos de notificação e respostas diretas.
3. Compartilhamento e intents do Android.
4. Integrações oficialmente disponibilizadas.
5. AccessibilityService.
6. Gestos e coordenadas como último recurso.

## 3.4. Privacidade

Todas as informações de personalização deverão permanecer no dispositivo.

Não armazenar mensagens completas sem necessidade.

Gravações temporárias deverão ser excluídas após o envio, conforme a política de retenção definida.

Não utilizar serviços de terceiros para processar dados pessoais.

## 3.5. Confiabilidade

Uma operação somente poderá ser considerada concluída quando houver evidência suficiente de sua execução.

O assistente não deverá anunciar que uma mensagem foi enviada sem verificar o resultado da operação.

Quando ocorrer uma falha, deverá explicar ao usuário de maneira simples.

---

# 4. PÚBLICO-ALVO

Público inicial:

- Pessoas com cegueira total.
- Pessoas com baixa visão.
- Pessoas com dificuldades de interação visual com smartphones.

Público potencial futuro:

- Pessoas idosas.
- Pessoas com limitações motoras.
- Pessoas com dificuldades de interação com interfaces convencionais.

A experiência deverá ser projetada considerando que alguns usuários poderão não conseguir enxergar absolutamente nenhum elemento da tela.

Não presumir que o usuário conseguirá realizar configurações visuais sozinho.

---

# 5. ESCOPO FUNCIONAL

## 5.1. Leitura de notificações

O aplicativo deverá identificar notificações do WhatsApp e disponibilizar as informações ao assistente.

Funcionalidades:

- Identificar remetente.
- Recuperar conteúdo disponível.
- Organizar mensagens por contato.
- Identificar mensagens agrupadas.
- Informar quantidade de mensagens recebidas.
- Consultar notificações pendentes.
- Identificar notificações de chamadas.
- Identificar mensagens de grupos.

Tecnologia preferencial:

`NotificationListenerService`.

Considerar limitações relacionadas a:

- Prévia de mensagens desativada.
- Notificações agrupadas.
- Notificações removidas.
- Mensagens ocultadas pelo Android.
- Configurações de privacidade.
- Diferentes versões do WhatsApp.

Não presumir acesso irrestrito ao histórico de conversas.

## 5.2. Leitura de mensagens

O usuário poderá solicitar a leitura das mensagens recebidas.

Exemplos de solicitações:

- "Lê minhas mensagens."
- "O que chegou?"
- "Maria mandou alguma coisa?"
- "Quero ouvir as mensagens novas."
- "Lê a última mensagem do João."

O assistente deverá identificar o contato e o contexto da solicitação.

A leitura deverá ocorrer por síntese de voz local.

## 5.3. Respostas por texto

O usuário poderá responder mensagens utilizando fala natural.

Exemplo:

Usuário:
"Responde para Maria que estou chegando."

O assistente deverá:

1. Identificar o destinatário.
2. Interpretar a mensagem.
3. Resolver ambiguidades.
4. Preparar o texto.
5. Apresentar uma confirmação por voz.
6. Executar o envio.
7. Verificar o resultado.

Priorizar respostas diretas pelas notificações quando disponíveis.

Utilizar automação do WhatsApp quando necessário.

## 5.4. Reprodução de áudios recebidos

O usuário deverá conseguir solicitar a reprodução de áudios recebidos.

Exemplos:

- "Quero ouvir o áudio de Maria."
- "Reproduz o último áudio."
- "Escuta o segundo áudio."
- "Continua."
- "Para o áudio."

### Estratégia técnica

Priorizar a reprodução pelo próprio WhatsApp.

Não tentar acessar diretamente os mecanismos internos do WhatsApp para recuperar arquivos de áudio.

O aplicativo deverá:

1. Identificar o contato.
2. Abrir a conversa.
3. Localizar o áudio.
4. Acionar sua reprodução.
5. Informar que a reprodução começou.
6. Permitir interrupção por comando de voz.

Utilizar `AccessibilityService` quando necessário.

Priorizar identificação semântica dos elementos da interface.

Não depender inicialmente de coordenadas fixas.

Investigar como identificar o término da reprodução.

Não considerar garantida a capacidade de monitorar todos os estados internos do reprodutor do WhatsApp.

## 5.5. Envio de áudios

O usuário deverá conseguir gravar e enviar áudios pelo WhatsApp.

A decisão atual é utilizar o botão de gravação nativo do WhatsApp.

Não utilizar o compartilhamento de arquivos como estratégia principal.

### Fluxo esperado

1. Usuário solicita envio de áudio.
2. Assistente identifica o destinatário.
3. Abre a conversa.
4. Aciona o botão de gravação do WhatsApp.
5. Informa que pode começar a falar.
6. Usuário grava a mensagem.
7. Usuário solicita encerramento.
8. O aplicativo executa a ação de finalizar e enviar.
9. O assistente confirma o resultado.

Também deverá existir uma possibilidade de cancelar a gravação.

Investigar os mecanismos da interface do WhatsApp para:

- Iniciar gravação.
- Manter gravação ativa.
- Bloquear gravação, quando disponível.
- Finalizar gravação.
- Enviar.
- Cancelar.

A automação deverá utilizar a árvore de acessibilidade sempre que possível.

Gestos programáticos poderão ser utilizados quando não houver elementos acessíveis suficientes.

Não assumir que a interface ou os gestos permanecerão idênticos entre versões.

## 5.6. Identificação de ligações

Inicialmente, o aplicativo deverá apenas anunciar quem está ligando.

Não é necessário implementar atendimento ou rejeição automática nesta primeira versão.

Exemplo:

"Recebendo ligação pelo WhatsApp de Maria."

Ou:

"Ligação recebida de número não identificado."

Investigar o comportamento das notificações de chamadas do WhatsApp e suas particularidades.

Não prometer identificação quando o sistema não disponibilizar informações suficientes.

---

# 6. RECONHECIMENTO DE VOZ E LINGUAGEM NATURAL

Este é um dos principais diferenciais tecnológicos do projeto.

## 6.1. Objetivo

O aplicativo deverá compreender a maneira natural como o usuário fala.

Não queremos que o usuário precise decorar comandos.

As seguintes frases deverão poder representar a mesma intenção:

- "Lê as mensagens que chegaram."
- "Tem mensagem nova?"
- "Quero saber o que mandaram."
- "Vê o que chegou."
- "Me diz o que Maria falou."

O sistema deverá identificar a intenção independentemente da formulação exata, dentro dos limites do reconhecimento.

## 6.2. Tecnologia preferencial

Investigar o Sherpa-ONNX.

Documentação:

https://github.com/k2-fsa/sherpa-onnx

https://k2-fsa.github.io/sherpa/onnx/

Avaliar modelos compatíveis com reconhecimento de fala em português brasileiro.

Não selecionar um modelo apenas pela popularidade.

Realizar avaliação considerando:

- Precisão em português brasileiro.
- Latência.
- Consumo de memória.
- Consumo de bateria.
- Tamanho dos modelos.
- Compatibilidade Android.
- Funcionamento sem internet.
- Desempenho com fala espontânea.
- Desempenho com diferentes sotaques.

Considerar modelos baseados em Whisper e outras arquiteturas compatíveis, quando tecnicamente viáveis.

A seleção definitiva deverá ser justificada por testes.

## 6.3. Interpretação semântica

O reconhecimento de voz deverá ser separado da interpretação de intenção.

Fluxo:

`Áudio -> Reconhecimento -> Texto -> Interpretação -> Intenção -> Execução`

Exemplo:

Entrada:
"Vê se a Mainha mandou alguma coisa."

Interpretação:

```json
{
  "intent": "READ_MESSAGES",
  "contact": "Mainha",
  "scope": "RECENT",
  "confidence": 0.94
}
```

O formato é ilustrativo. Definir um contrato tipado adequado na arquitetura definitiva.

Não utilizar correspondência literal de frases como mecanismo principal.

Investigar abordagens locais de interpretação semântica, incluindo:

- Classificação de intenções.
- Extração de entidades.
- Regras contextuais.
- Dicionários personalizados.
- Resolução de referências.
- Máquinas de estados.

Um LLM local poderá ser investigado futuramente, mas não é requisito inicial.

## 6.4. Personalização adaptativa

O aplicativo deverá melhorar a interpretação ao longo do uso.

Criar um mecanismo de personalização local.

Informações que poderão ser utilizadas:

- Nomes dos contatos.
- Apelidos.
- Expressões frequentes.
- Correções explícitas.
- Histórico de ambiguidades.
- Preferências de interpretação.
- Vocabulário particular do usuário.

Exemplo:

O usuário diz:

"Chama a Mainha."

O aplicativo interpreta incorretamente e sugere outro contato.

O usuário corrige:

"Mainha é Ana."

O sistema registra a associação.

Em futuras interações, deverá priorizar essa interpretação.

### Evolução prevista

Nível 1:
Dicionário personalizado de contatos, apelidos e expressões.

Nível 2:
Correção contextual e adaptação das interpretações.

Nível 3:
Personalização acústica do reconhecimento de voz, caso seja tecnicamente viável.

Não implementar treinamento de redes neurais no aparelho sem demonstrar necessidade e benefício.

Evitar aprendizado automático baseado em suposições. Correções explícitas devem ter prioridade.

---

# 7. SÍNTESE DE VOZ

O aplicativo deverá conversar com o usuário utilizando síntese de voz offline.

Investigar:

- Android TextToSpeech com mecanismo local.
- Sherpa-ONNX TTS.
- Modelos de voz compatíveis com português brasileiro.

Avaliar:

- Naturalidade.
- Clareza.
- Pronúncia.
- Latência.
- Consumo de memória.
- Tamanho dos modelos.
- Funcionamento sem internet.

O sistema deverá permitir:

- Ajustar velocidade.
- Ajustar volume.
- Repetir falas.
- Interromper falas.
- Evitar interrupções desnecessárias.

A experiência auditiva é parte central do produto.

---

# 8. GERENCIAMENTO DE CONTEXTO

O aplicativo deverá manter contexto durante a interação.

Exemplo:

Usuário:
"Quero ouvir minhas mensagens."

Assistente:
"Você recebeu três mensagens."

Usuário:
"A segunda."

Assistente:
"João enviou: Estou chegando."

Usuário:
"Responde que estou esperando."

O sistema deverá compreender que a resposta está relacionada à conversa de João.

Implementar gerenciamento de contexto local.

O contexto deverá considerar:

- Operação atual.
- Contato selecionado.
- Mensagem selecionada.
- Últimas mensagens anunciadas.
- Estado de reprodução.
- Estado de gravação.
- Operação pendente.
- Confirmações necessárias.

Utilizar uma máquina de estados explícita.

Não depender de memória conversacional ilimitada.

## 8.1. Comandos universais

Disponibilizar comandos que possam ser reconhecidos em diferentes contextos:

- Repetir.
- Cancelar.
- Voltar.
- Parar.
- Ajuda.
- Confirmar.
- Não.

Esses comandos deverão possuir prioridade de interpretação.

---

# 9. ARQUITETURA TÉCNICA PREFERENCIAL

A arquitetura definitiva deverá ser proposta pelo Claude após análise de viabilidade.

Tecnologias inicialmente consideradas:

| Camada | Tecnologia |
|---|---|
| Linguagem | Kotlin |
| Plataforma | Android nativo |
| Interface | Jetpack Compose |
| Reconhecimento | Sherpa-ONNX |
| Síntese de voz | Sherpa-ONNX TTS ou Android TTS local |
| Notificações | NotificationListenerService |
| Automação | AccessibilityService |
| Gravação | Android MediaRecorder ou alternativa adequada |
| Banco local | Room |
| Preferências | DataStore |
| Segurança | Android Keystore |
| Injeção de dependência | Avaliar Hilt ou alternativa |
| Concorrência | Kotlin Coroutines e Flow |

Não adicionar dependências desnecessárias.

Priorizar uma arquitetura modular, testável e sustentável.

## 9.1. Módulos conceituais

- Voice Recognition.
- Speech Interpreter.
- Voice Synthesis.
- Personalization Engine.
- Conversation Context.
- Notification Manager.
- WhatsApp Automation.
- Accessibility Controller.
- Audio Recording.
- Audio Playback.
- Contact Resolver.
- Local Data Management.

O Claude deverá definir se esses módulos serão módulos Gradle independentes, pacotes internos ou outra organização mais adequada.

Não criar modularização excessiva sem justificativa.

---

# 10. REQUISITOS NÃO FUNCIONAIS

## 10.1. Desempenho

Priorizar baixa latência.

O usuário não deverá aguardar longos períodos para receber respostas simples.

Avaliar o consumo de memória dos modelos de voz.

Considerar aparelhos Android intermediários.

## 10.2. Compatibilidade

Definir uma versão mínima do Android após avaliar:

- Disponibilidade das APIs necessárias.
- Restrições de execução em segundo plano.
- Compatibilidade com o Sherpa-ONNX.
- Recursos de acessibilidade.
- Compatibilidade com versões atuais do WhatsApp.

Não escolher a versão mínima arbitrariamente.

## 10.3. Execução em segundo plano

Investigar:

- Foreground Services.
- Restrições de execução em segundo plano.
- Gerenciamento de bateria.
- Reinicialização do aparelho.
- Permissões de microfone.
- Restrições de fabricantes.

Não prometer disponibilidade contínua sem considerar as políticas do Android.

## 10.4. Segurança

Considerar:

- Proteção dos dados locais.
- Armazenamento seguro.
- Exclusão de gravações temporárias.
- Controle de permissões.
- Proteção contra envios acidentais.
- Privacidade das notificações.

---

# 11. ROADMAP DE DESENVOLVIMENTO

O desenvolvimento será realizado em incrementos.

Cada fase deverá ampliar o mesmo projeto Android.

Não criar aplicativos independentes para cada experimento.

Cada incremento deverá:

1. Partir da versão anterior.
2. Implementar um conjunto delimitado de funcionalidades.
3. Preservar funcionalidades já validadas.
4. Possuir testes próprios.
5. Ser executável em aparelho físico.
6. Ter critérios objetivos de conclusão.
7. Atualizar a documentação do projeto.

## FASE 01 — Fundação Android

Objetivo:

Criar a estrutura inicial do aplicativo e validar os mecanismos básicos de execução.

Escopo esperado:

- Projeto Kotlin.
- Configuração Gradle.
- Estrutura arquitetural.
- Configuração de permissões.
- Banco de dados local.
- Configuração de serviços Android.
- Estrutura de logs.
- Primeira execução em aparelho físico.

Resultado:

Aplicativo inicial executando no celular, com arquitetura preparada para os próximos incrementos.

## FASE 02 — Sistema de voz offline

Objetivo:

Construir a base conversacional.

Escopo:

- Integração Sherpa-ONNX.
- Avaliação de modelos em português brasileiro.
- Reconhecimento offline.
- Síntese de voz offline.
- Interpretador de intenções.
- Gerenciamento de contexto.
- Comandos universais.
- Estrutura inicial de personalização.

Resultado:

Usuário consegue conversar com o aplicativo sem internet e executar operações demonstrativas.

## FASE 03 — Notificações e identificação de chamadas

Objetivo:

Integrar o assistente às notificações do WhatsApp.

Escopo:

- NotificationListenerService.
- Identificação de remetentes.
- Leitura de conteúdo disponível.
- Organização de notificações.
- Fila de mensagens.
- Identificação de chamadas.
- Anúncio de ligações.
- Leitura de mensagens por voz.

Resultado:

Usuário consegue consultar notificações e ouvir mensagens recebidas.

## FASE 04 — Automação e reprodução de áudios

Objetivo:

Permitir que o assistente opere o WhatsApp para reproduzir áudios.

Escopo:

- AccessibilityService.
- Abertura de conversas.
- Localização de mensagens.
- Identificação de elementos.
- Reprodução de áudios.
- Interrupção de reprodução.
- Navegação assistida.
- Recuperação de falhas.

Resultado:

Usuário consegue solicitar a reprodução de áudios por voz.

## FASE 05 — Respostas e envio de áudios

Objetivo:

Permitir comunicação ativa pelo WhatsApp.

Escopo:

- Respostas por texto.
- Integração com RemoteInput, quando disponível.
- Automação de envio de texto quando necessário.
- Gravação utilizando o botão nativo de áudio do WhatsApp.
- Finalização e envio da gravação.
- Cancelamento.
- Confirmação de envio.

Resultado:

Usuário consegue responder mensagens e enviar áudios sem navegar visualmente pelo WhatsApp.

## FASE 06 — Personalização e refinamento

Objetivo:

Melhorar a experiência e a compreensão individual do usuário.

Escopo:

- Dicionário adaptativo.
- Apelidos.
- Correções de reconhecimento.
- Contextualização.
- Preferências individuais.
- Otimização de latência.
- Melhorias de acessibilidade.
- Testes extensivos de confiabilidade.
- Refinamento da experiência conversacional.

Resultado:

Assistente mais adaptado à linguagem e aos hábitos do usuário.

---

# 12. ESTRATÉGIA DE TESTES

Os testes deverão ocorrer durante o desenvolvimento.

Não esperar a conclusão do projeto para validar integrações.

## 12.1. Ambiente

Priorizar:

- Android Studio.
- Aparelho Android físico.
- Depuração USB.
- Wireless Debugging.
- Testes com WhatsApp instalado.

O aplicativo deverá ser executável diretamente pelo Android Studio.

Não é necessário gerar um APK de distribuição a cada incremento.

## 12.2. Categorias de testes

- Testes unitários.
- Testes de integração.
- Testes instrumentados Android.
- Testes de acessibilidade.
- Testes de reconhecimento de voz.
- Testes de desempenho.
- Testes de funcionamento offline.
- Testes com diferentes resoluções.
- Testes com diferentes versões do WhatsApp.

## 12.3. Testes com usuários

Quando houver uma versão funcional, realizar testes com pessoas que enfrentam dificuldades de visão.

Avaliar:

- Facilidade de aprendizado.
- Naturalidade da interação.
- Tempo necessário para operações.
- Erros de interpretação.
- Quantidade de intervenções.
- Percepção de autonomia.
- Confiabilidade.

Não presumir que uma interface é acessível apenas porque funciona tecnicamente.

---

# 13. ORGANIZAÇÃO DA DOCUMENTAÇÃO

O projeto deverá manter documentação centralizada.

Estrutura proposta:

```text
docs/
│
├── MASTER.md
├── PRODUCT.md
├── ARCHITECTURE.md
├── TECHNICAL_DECISIONS.md
├── DEVELOPMENT_ROADMAP.md
├── PROJECT_STATE.md
│
├── phases/
│   ├── PHASE_01.md
│   ├── PHASE_02.md
│   ├── PHASE_03.md
│   ├── PHASE_04.md
│   ├── PHASE_05.md
│   └── PHASE_06.md
│
└── testing/
    ├── TEST_STRATEGY.md
    ├── VALIDATION.md
    └── KNOWN_LIMITATIONS.md
```

## 13.1. MASTER.md

Este documento contém a visão geral e os princípios fundamentais.

Deverá ser atualizado somente quando houver mudanças relevantes de escopo ou decisões estruturais.

## 13.2. ARCHITECTURE.md

Deverá conter:

- Arquitetura geral.
- Módulos.
- Responsabilidades.
- Dependências.
- Fluxos.
- Contratos.
- Gerenciamento de estados.
- Persistência.
- Segurança.

## 13.3. TECHNICAL_DECISIONS.md

Registrar decisões técnicas importantes.

Para cada decisão:

- Problema.
- Alternativas.
- Decisão.
- Justificativa.
- Consequências.
- Limitações.

## 13.4. DEVELOPMENT_ROADMAP.md

Descrever as fases e suas dependências.

## 13.5. PROJECT_STATE.md

Arquivo obrigatório para continuidade entre conversas.

Deverá informar:

- Fase atual.
- Funcionalidades implementadas.
- Funcionalidades testadas.
- Funcionalidades pendentes.
- Problemas conhecidos.
- Decisões recentes.
- Próxima atividade.

Deverá ser atualizado ao final de cada incremento.

---

# 14. DIRETRIZES PARA DIFERENTES CONVERSAS COM CLAUDE

O projeto será desenvolvido utilizando diferentes conversas.

Cada conversa poderá trabalhar em um incremento específico.

Para evitar perda de contexto:

1. Consultar MASTER.md.
2. Consultar ARCHITECTURE.md.
3. Consultar PROJECT_STATE.md.
4. Consultar o documento da fase correspondente.
5. Verificar o código existente antes de modificá-lo.

Não reconstruir o projeto desnecessariamente.

Não substituir funcionalidades já implementadas sem justificativa.

Não alterar contratos entre módulos sem atualizar a documentação.

Não inventar funcionalidades que não estejam previstas.

Não implementar fases futuras antecipadamente sem autorização.

Ao finalizar uma fase, atualizar PROJECT_STATE.md e registrar os resultados dos testes.

---

# 15. TAREFA ATUAL: ELABORAÇÃO DA ARQUITETURA

Esta é a tarefa inicial.

Você deverá produzir a arquitetura completa do projeto.

Não implementar código nesta etapa.

## Entregáveis obrigatórios

### 1. ARCHITECTURE.md

Documento completo da arquitetura técnica.

### 2. PRODUCT.md

Especificação funcional do produto.

### 3. TECHNICAL_DECISIONS.md

Registro das decisões técnicas e alternativas avaliadas.

### 4. DEVELOPMENT_ROADMAP.md

Plano de implementação dividido em incrementos.

### 5. PROJECT_STATE.md

Estado inicial do projeto.

### 6. Documentos das fases

Criar:

- PHASE_01.md
- PHASE_02.md
- PHASE_03.md
- PHASE_04.md
- PHASE_05.md
- PHASE_06.md

Cada documento deverá conter:

- Objetivo.
- Contexto.
- Escopo.
- Funcionalidades.
- Dependências.
- Arquivos e módulos envolvidos.
- Critérios de implementação.
- Testes.
- Critérios de aceitação.
- Resultado esperado.
- Limitações conhecidas.

### 7. TEST_STRATEGY.md

Definir como o projeto será testado durante o desenvolvimento.

### 8. KNOWN_LIMITATIONS.md

Registrar limitações técnicas conhecidas e pontos que precisam de investigação.

---

# 16. ORIENTAÇÕES FINAIS AO ARQUITETO

Quero uma arquitetura realista, não uma arquitetura idealizada.

Considere que o projeto será desenvolvido incrementalmente, com auxílio de ferramentas de IA para programação.

Isso significa que a organização deverá facilitar:

- Entendimento do código.
- Continuidade entre conversas.
- Manutenção.
- Testes.
- Identificação de erros.
- Evolução independente dos módulos.

Evite complexidade arquitetural desnecessária.

Não utilize microserviços: trata-se de um aplicativo Android local.

Não introduza dependências de servidores.

Não implemente um LLM local como requisito obrigatório.

Não dependa de APIs privadas ou engenharia reversa do WhatsApp.

Não utilize coordenadas fixas como estratégia principal de automação.

Não presuma que o Android permitirá execução irrestrita em segundo plano.

Investigue cuidadosamente as limitações do AccessibilityService e das políticas de distribuição do Google Play.

Se determinada funcionalidade não puder ser implementada de maneira confiável, documente a limitação e apresente alternativas.

**Prioridade absoluta: autonomia do usuário, funcionamento offline, simplicidade e confiabilidade.**

O sucesso do projeto não será medido pela quantidade de recursos implementados, mas pela capacidade de uma pessoa com deficiência visual utilizar o WhatsApp sem depender de outra pessoa para realizar suas atividades cotidianas de comunicação.

Sua primeira entrega deverá ser exclusivamente documental e arquitetural.

Após a aprovação da arquitetura, o desenvolvimento começará pela FASE 01.