# Revisão técnica e aprimoramento da arquitetura de resolução de contatos — Assistente WhatsApp

## 1. CONTEXTO

Estamos desenvolvendo o Assistente WhatsApp, um aplicativo Android de assistência por voz, integralmente offline, voltado principalmente a pessoas cegas, idosas ou com dificuldades de interação visual com o smartphone.

O aplicativo permite interagir com o WhatsApp por comandos de voz, incluindo identificação de remetentes, leitura de mensagens, reprodução de áudios e envio de respostas.

Um dos problemas mais críticos do projeto é a resolução correta de contatos a partir da fala do usuário.

Exemplos:
- Nathan e Natan podem ser pronunciados de maneira indistinguível.
- Dois contatos podem ter exatamente o mesmo nome.
- O reconhecimento de voz pode produzir uma transcrição incorreta.
- Um nome pode ter semelhança fonética com outro, sem que sejam realmente homófonos.
- Um contato pode possuir vários números de telefone.
- O nome de um contato pode ser alterado na agenda depois de sua importação.

Uma resolução incorreta não representa apenas um erro de usabilidade. Pode provocar a leitura de mensagens privadas de outra pessoa ou o envio de informações para um destinatário errado.

A arquitetura proposta já foi documentada nos arquivos abaixo, localizados em `docs/contact_resolution/`:

1. `CONTACT_RESOLUTION_ARCHITECTURE.md`
2. `CONTACT_RESOLUTION_REFACTORING_PLAN.md`
3. `CONTACT_RESOLUTION_RESEARCH_MATRIX.md`
4. `CONTACT_RESOLUTION_TEST_PLAN.md`

Esses documentos foram criados a partir da análise do código existente e de pesquisas técnicas. A intenção é preservar as decisões arquiteturais que estão corretas, corrigir as lacunas identificadas e tornar os documentos suficientemente precisos para orientar uma implementação posterior.

## 2. OBJETIVO DA TAREFA

Faça uma revisão crítica e aprimoramento dos quatro documentos existentes.

Não quero uma nova arquitetura criada do zero. Quero que você preserve a direção arquitetural já escolhida, corrigindo os problemas de consistência, dependência entre componentes, identidade dos contatos, segurança da resolução e validação experimental.

A avaliação anterior identificou que a proposta geral é boa, mas ainda não fecha completamente a cadeia entre:

**Contato da agenda → número específico → identidade do destinatário → conversa efetivamente aberta → ação executada.**

Essa lacuna é prioritária.

Seu trabalho deve resultar em documentos tecnicamente coerentes, com decisões explícitas, responsabilidades bem delimitadas, dependências corretas e critérios verificáveis de implementação.

## 3. PRINCÍPIOS QUE DEVEM SER PRESERVADOS

Não descarte decisões válidas apenas para propor algo diferente.

Preserve, salvo justificativa técnica concreta:

- A manutenção e evolução do `ContactMatcher` existente.
- A extração de um `ContactResolver` para centralizar a política de decisão.
- A separação entre reconhecimento de voz (ASR), recuperação de candidatos e resolução de identidade.
- A utilização de grupos de homônimos/homófonos para impedir seleções automáticas inseguras.
- A preservação de identidades estáveis dos contatos.
- A utilização de atributos adicionais para desambiguar candidatos quando houver evidência suficiente.
- A correção explícita como uma nova resolução, invalidando a seleção anterior.
- A manutenção do processamento integralmente offline.
- A preferência por uma evolução incremental da arquitetura existente, sem criar abstrações ou módulos desnecessários.
- O adiamento de técnicas de ASR contextual, hotwords e aprendizado de apelidos até que exista evidência experimental suficiente.

Não introduza classes, camadas, módulos ou mecanismos adicionais sem demonstrar qual problema concreto resolvem e por que as estruturas existentes não são suficientes.

## 4. CORREÇÕES ARQUITETURAIS OBRIGATÓRIAS

### 4.1. Dependências entre camadas e localização dos contratos

Revise a localização dos contratos compartilhados, especialmente:

- `ContactIdentity`
- `ContactAttribute`
- `CandidateEvidence`
- `ContactQuery`
- `ContactDecision`
- `LexiconEntry`

A arquitetura não pode criar dependências circulares.

Verifique se os contratos de domínio precisam ficar em uma camada independente, como `core`, em vez de serem definidos dentro de `personalization` quando outros módulos, como `nlu`, também precisarem utilizá-los.

Apresente a organização recomendada e justifique as dependências permitidas entre módulos.

Não crie um novo módulo Gradle apenas para organizar esses contratos se a estrutura atual comportar uma solução mais simples.

### 4.2. Identidade do contato e identidade do destinatário

Este é um dos pontos mais importantes da revisão.

Não trate `_ID` ou `LOOKUP_KEY` da agenda Android como se fossem, por si só, a identidade definitiva de uma conversa no WhatsApp.

A identidade do contato na agenda e a identidade do destino da ação precisam ser relacionadas, mas não confundidas.

Defina claramente a cadeia de resolução:

1. Identificação do contato na agenda.
2. Recuperação dos números associados ao contato.
3. Seleção de um número específico, quando houver múltiplos.
4. Estabelecimento da identidade do destino.
5. Abertura da conversa correspondente.
6. Verificação de que a conversa aberta corresponde ao destino pretendido.
7. Execução da ação somente quando houver evidência suficiente.

Considere que:
- Um contato pode ter vários números.
- Um número pode ser alterado.
- Um contato pode ser renomeado.
- Contatos podem ser mesclados ou separados na agenda.
- O identificador interno da agenda pode mudar.
- A interface do WhatsApp pode apresentar nomes personalizados, truncados ou diferentes do nome da agenda.

Não permita que o sistema selecione automaticamente o primeiro telefone encontrado quando houver múltiplos números sem uma regra confiável de identificação.

Se a identidade do destino não puder ser verificada com evidências suficientes, o sistema deve interromper a ação e solicitar esclarecimento.

Diferencie explicitamente:
- Identidade do registro da agenda.
- Identidade do número telefônico.
- Identidade da conversa.
- Evidência de que a conversa atualmente aberta corresponde ao destino selecionado.

Não presuma que a interface do WhatsApp sempre disponibiliza informações suficientes para verificar essa correspondência. Documente as limitações técnicas e os cenários em que a operação deve falhar de maneira segura.

### 4.3. Verificação da conversa aberta

Revise criticamente a estratégia atual baseada em correspondência textual do título da conversa.

A comparação de nomes, prefixos ou similaridade textual não deve ser tratada como prova de identidade.

Considere:
- Nomes truncados.
- Nomes personalizados pelo usuário.
- Contatos com nomes iguais.
- Conversas em grupo.
- Alterações de nome na agenda.
- Diferenças entre nome exibido e nome armazenado.
- Conversa aberta anteriormente que não corresponde à seleção atual.

Defina quais evidências são aceitáveis para confirmar a conversa e quais são apenas indícios.

Não invente capacidades da API de acessibilidade ou do WhatsApp. Se a plataforma não fornecer evidência suficiente, documente essa limitação e estabeleça o comportamento seguro.

A leitura de mensagens também deve ser tratada como uma operação sensível à privacidade. Não restrinja os requisitos de segurança apenas ao envio de mensagens.

### 4.4. Atualização e consistência da agenda

A importação de contatos precisa contemplar o ciclo de vida dos registros.

Documente como lidar com:
- Contatos novos.
- Contatos removidos.
- Contatos renomeados.
- Alterações de números.
- Contatos mesclados.
- Contatos separados.
- Múltiplos números associados a um mesmo registro.

Não trate `LOOKUP_KEY` como identificador absolutamente imutável.

Defina quais informações são persistidas, quais são atualizadas e quais precisam ser consultadas novamente no momento da resolução.

### 4.5. Homônimos, homófonos e colisões fonéticas

A arquitetura precisa diferenciar três situações:

1. Homônimos: contatos com o mesmo nome.
2. Homófonos: nomes diferentes com pronúncia indistinguível ou suficientemente semelhante para impedir identificação segura pela fala.
3. Colisões fonéticas: nomes diferentes que acabam produzindo a mesma representação por causa das limitações do algoritmo fonético.

Uma colisão no algoritmo não comprova que duas palavras sejam homófonas.

Revise a estratégia de `HomophoneGroups` considerando essa distinção.

O uso de TTS com pronúncia idêntica pode indicar que a voz utilizada não consegue diferenciar os nomes. Entretanto, isso não deve ser apresentado como prova de homofonia universal.

O sistema deve ser conservador: se não conseguir diferenciar candidatos com evidências confiáveis, não deve escolher automaticamente.

Exemplo obrigatório:

Se Nathan e Natan forem candidatos e o usuário não tiver fornecido nenhum atributo diferenciador, repetir o nome não resolve a ambiguidade. O sistema deve solicitar outra informação ou cancelar a operação.

### 4.6. Atributos de desambiguação

Revise a hierarquia e a confiabilidade dos atributos propostos.

Considere:
- Apelido explicitamente associado a um contato.
- Empresa.
- Grupo em comum.
- Final do telefone.
- Última interação.

Esses atributos não possuem a mesma força probatória.

Estabeleça critérios para que um atributo seja utilizado:
- Está efetivamente disponível?
- Está atualizado?
- Está associado ao contato correto?
- Diferencia os candidatos?
- Pode ser pronunciado e compreendido pelo usuário?
- É suficientemente confiável para justificar uma decisão?

Um atributo ausente não pode ser inventado ou inferido.

A informação de que dois contatos pertencem ao mesmo grupo, por exemplo, não deve ser utilizada como diferenciador quando ambos possuem essa característica.

O final do telefone pode ser útil, mas não deve ser tratado como garantia universal de disponibilidade ou unicidade.

Se não houver atributo diferenciador confiável, a decisão deve ser `NeedsDisambiguation` ou equivalente.

### 4.7. RecentSenderLexicon

Revise o uso de identificadores sintéticos no `RecentSenderLexicon`.

Não permita que um identificador sintético seja associado automaticamente a um contato da agenda apenas porque os nomes coincidem.

Documente como identificar a origem e a identidade de cada entrada, como evitar colisões e em quais condições uma entrada pode ser associada a um contato conhecido.

Se não houver evidência suficiente para realizar essa associação, mantenha as identidades separadas.

### 4.8. Correções e aprendizado

A correção explícita deve invalidar a seleção anterior e provocar uma nova resolução.

Revise o `CorrectionLog` e a evolução da tabela `correction`.

Não considere uma confirmação isolada como verdade de referência para aprendizado automático.

Mantenha o aprendizado de apelidos (`LEARNED`) fora da implementação inicial, a menos que exista uma justificativa experimental convincente.

Se permanecer no planejamento futuro, estabeleça requisitos de evidência, rastreabilidade, possibilidade de correção e proteção contra associações equivocadas.

## 5. REVISÃO DO PLANO DE REFATORAÇÃO

Revise `CONTACT_RESOLUTION_REFACTORING_PLAN.md`.

Mantenha a organização em etapas, mas corrija as dependências e os critérios de conclusão.

Pontos obrigatórios:

### E0 — Linha de base

Deve produzir uma referência mensurável do comportamento atual, separando:
- Erros de ASR.
- Falhas na recuperação de candidatos.
- Erros na decisão de resolução.
- Erros na abertura/verificação da conversa.
- Erros na execução da ação.

Não misture esses indicadores em uma única taxa de acerto.

### E1 — Extração do ContactResolver

Deve ser uma refatoração de comportamento equivalente.

Exija:
- Testes unitários próprios.
- Preservação dos comportamentos existentes.
- Comparação com os resultados de referência.
- Ausência de regressões nos testes golden.

Não considere a simples movimentação de métodos como prova de que a extração foi concluída corretamente.

### E2 — Identidade e atributos

Inclua os requisitos de identidade da agenda e atualização dos registros.

Diferencie os identificadores Android da identidade do destinatário no WhatsApp.

### E3 — Desambiguação

Inclua as regras de homônimos, homófonos e colisões fonéticas.

A ausência de atributos diferenciadores deve produzir abstenção, nunca uma escolha arbitrária.

### E4 — Correções

Exija nova resolução integral após correção e invalidação do estado anterior.

### E5 — Fonética

Mantenha a comparação entre as abordagens propostas, mas exija avaliação em português brasileiro e dados representativos do contexto de uso.

Não escolha um algoritmo apenas por apresentar melhor resultado em corpus externo.

### E6 — Integração com WhatsApp

O plano atual permite que essa etapa seja iniciada antes de toda a lógica de desambiguação estar consolidada.

Reorganize-a em duas partes:

- E6a: adequação dos contratos e integração da identidade do destinatário, sem ativar mudanças de comportamento que ainda não tenham sido validadas.
- E6b: ativação da execução baseada em identidade verificada, somente depois que os requisitos de resolução e desambiguação estiverem atendidos.

A separação é conceitual e de implementação, não uma exigência de criar novos módulos.

### E7 e E8

Mantenha evidências ASR e aprendizado de apelidos como etapas futuras, condicionadas a evidências experimentais.

Não antecipe sua implementação.

### Feature flags e versionamento

Não crie mecanismos de reversão de código como requisito arquitetural.

O projeto já utiliza GitHub e branches distintas para isolar alterações e experimentar implementações. Portanto, não há necessidade de adicionar complexidade arquitetural apenas para facilitar rollback.

Feature flags devem ser propostas somente quando houver uma necessidade real de controlar comportamentos em execução, testar variantes ou proteger uma transição funcional.

Não confunda controle de comportamento com migração de banco de dados ou integridade dos dados.

As migrações precisam ser planejadas de maneira compatível com a estrutura atual, independentemente da existência de feature flags.

## 6. REVISÃO DO PLANO DE TESTES

Revise `CONTACT_RESOLUTION_TEST_PLAN.md`.

A estrutura atual de separação entre ASR, recuperação, resolução e E2E é correta e deve ser preservada.

Aprimore os seguintes pontos:

### 6.1. Métricas de segurança

Separe explicitamente:

- Seleção incorreta direta.
- Seleção incorreta após confirmação.
- Falha de desambiguação.
- Abstenção correta.
- Abstenção desnecessária.
- Conversa aberta incorretamente.
- Leitura de conversa incorreta.
- Envio para destinatário incorreto.

Não trate uma confirmação verbal como garantia de identidade quando o sistema apenas repetir o mesmo nome ambíguo.

### 6.2. Testes de identidade e execução

Inclua cenários de:
- Contato renomeado entre resolução e execução.
- Número alterado.
- Contato com múltiplos números.
- Contatos mesclados ou separados.
- Conversa aberta incorretamente.
- Conversa com nome personalizado.
- Título truncado.
- Notificação recebida durante uma desambiguação.
- Correção recebida depois de uma seleção.
- Cancelamento durante o fluxo.
- Mudança de estado do WhatsApp entre confirmação e execução.

### 6.3. Testes com usuários

Testes automatizados não são suficientes para validar a experiência de pessoas cegas e idosas.

Inclua uma etapa de avaliação de usabilidade que observe:
- Compreensão das perguntas de desambiguação.
- Capacidade de responder corretamente.
- Compreensão das confirmações.
- Necessidade de repetição.
- Tempo para concluir uma operação.
- Abandono do fluxo.
- Percepção de segurança.
- Dificuldades relacionadas à fala, audição e memória de curto prazo.

Não apresente testes com TTS como substitutos de testes com usuários reais.

### 6.4. Representatividade do corpus

O corpus atual é um ponto de partida, não uma amostra representativa da população-alvo.

Documente limitações relacionadas a:
- Quantidade de participantes.
- Faixa etária.
- Variações regionais.
- Sotaques.
- Velocidade de fala.
- Volume de voz.
- Hesitações.
- Ruído ambiental.
- Pronúncias de nomes próprios.

Evite coletar dados pessoais desnecessários.

### 6.5. Conjunto final de avaliação

Revise a estratégia de `real_test`.

Um conjunto reservado não deve ser utilizado repetidamente para orientar ajustes de versões sucessivas, pois isso provoca vazamento de informação e overfitting.

Defina claramente:
- Conjunto de desenvolvimento.
- Conjunto de validação.
- Conjunto final bloqueado.

O conjunto final deve ser utilizado para avaliação da versão congelada, e não para ajustes iterativos.

### 6.6. Interpretação estatística

Mantenha a discussão sobre a regra de três para estimar o limite superior aproximado de 95% para a taxa de erro quando nenhum erro é observado.

Entretanto, não utilize apenas o tamanho total da amostra.

Estratifique os casos críticos, especialmente:
- Homônimos.
- Homófonos.
- Colisões fonéticas.
- Contatos com múltiplos números.
- Conversas com nomes personalizados.
- Casos de baixa confiança do ASR.

Zero erros em uma amostra ampla não comprova segurança em categorias críticas com poucas observações.

## 7. REVISÃO DA MATRIZ DE PESQUISA

Revise `CONTACT_RESOLUTION_RESEARCH_MATRIX.md`.

Preserve as pesquisas úteis, mas deixe explícita a diferença entre quatro níveis de evidência:

1. Resultado efetivamente medido no aplicativo.
2. Resultado validado experimentalmente em corpus local.
3. Resultado sustentado por publicação científica ou documentação técnica, mas ainda não reproduzido no aplicativo.
4. Hipótese técnica que ainda precisa ser testada.

Não transfira automaticamente resultados obtidos em inglês, chinês ou ambientes laboratoriais para português brasileiro e Android offline.

Revise especialmente:

- Hotwords.
- Shallow fusion.
- Modelos CTC e Transducer.
- `ysProbs`.
- Confiança do ASR.
- TTS como indicador de indistinguibilidade.
- Algoritmos fonéticos.

Não trate `ysProbs` como confiança calibrada sem demonstrar correlação com erros reais.

Não recomende hotwords apenas porque são tecnicamente disponíveis. Considere os resultados experimentais já documentados, inclusive o aumento observado de envios incorretos.

As referências bibliográficas devem ser preservadas quando verificáveis. Não invente publicações, DOI, resultados ou conclusões. Se uma referência não puder ser confirmada, mantenha a indicação de que ela não foi verificada.

## 8. PRIVACIDADE E MINIMIZAÇÃO DE DADOS

Inclua na documentação uma análise objetiva dos dados utilizados para resolução:

- Nome.
- Apelido.
- Telefone.
- Empresa.
- Grupos.
- Última interação.
- Correções realizadas pelo usuário.

Para cada atributo, documente:
- Origem.
- Finalidade.
- Necessidade de persistência.
- Atualização.
- Validade.
- Possibilidade de exclusão.
- Risco de associação incorreta.

Prefira consultar informações no momento da resolução quando isso for suficiente, em vez de persistir dados desnecessariamente.

O funcionamento offline não elimina riscos de privacidade.

## 9. CRITÉRIOS DE QUALIDADE DOS DOCUMENTOS

Os quatro arquivos precisam ser coerentes entre si.

Verifique:
- Se os nomes dos componentes são consistentes.
- Se as responsabilidades não se contradizem.
- Se a ordem das etapas respeita as dependências.
- Se os contratos apresentados são compatíveis com as responsabilidades dos módulos.
- Se os testes cobrem os requisitos arquiteturais.
- Se as pesquisas justificam as decisões atribuídas a elas.
- Se as decisões futuras estão claramente separadas das decisões aprovadas.
- Se as limitações técnicas estão explícitas.

Não transforme hipóteses em requisitos definitivos.

Não apresente uma solução como garantida quando ela depende de capacidades não verificadas do Android ou do WhatsApp.

Quando uma decisão não puder ser fechada com as informações disponíveis, registre:
- A questão em aberto.
- O motivo da incerteza.
- As alternativas possíveis.
- O experimento ou inspeção necessário para decidir.

## 10. LIMITES DA TAREFA

Esta tarefa é exclusivamente documental.

**NÃO implemente código.**

**NÃO altere arquivos Kotlin, Java, XML, Gradle, banco de dados ou qualquer outro arquivo da aplicação.**

**NÃO execute a refatoração.**

**NÃO crie classes ou módulos no projeto.**

**NÃO altere a implementação existente.**

Você pode consultar o código-fonte para verificar se os documentos descrevem corretamente a arquitetura atual e para identificar inconsistências.

Edite somente os quatro documentos listados na seção 1.

Não apague achados técnicos válidos apenas para simplificar o texto.

Não invente resultados de testes, benchmarks ou pesquisas.

Não assuma que algo está implementado apenas porque aparece na documentação.

## 11. RESULTADO ESPERADO

Ao concluir, apresente:

1. Os quatro documentos revisados e atualizados nos respectivos caminhos.
2. Um resumo das principais alterações realizadas.
3. Uma relação das decisões arquiteturais que foram mantidas.
4. Uma relação das decisões que foram corrigidas.
5. Uma relação das questões que permanecem em aberto e precisam de validação.
6. Uma confirmação explícita de que nenhum código da aplicação foi alterado.

Por fim, faça uma verificação cruzada dos quatro documentos e identifique qualquer contradição que ainda permaneça.

## 12. DIRETRIZ FINAL

Atue como um arquiteto de software sênior com experiência em Android, acessibilidade, sistemas de diálogo por voz, resolução de entidades e sistemas críticos de identificação.

Seja rigoroso e questione as próprias propostas quando necessário.

O objetivo não é produzir documentos mais extensos ou sofisticados. É produzir uma arquitetura que possa ser implementada sem ambiguidades, com responsabilidades claras e critérios objetivos de segurança.

A prioridade absoluta é impedir que o assistente leia mensagens privadas ou execute ações para o contato errado.

Quando não houver evidência suficiente para identificar um destinatário, a resposta correta do sistema é não executar a ação.