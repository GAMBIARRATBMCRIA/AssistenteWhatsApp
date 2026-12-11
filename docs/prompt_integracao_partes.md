Estamos iniciando uma nova etapa do projeto: **integração dos módulos em uma única experiência funcional**.

O aplicativo já possui módulos implementados e executando testes separadamente dentro do mesmo projeto Android. Agora precisamos revisar os resultados, identificar o que já está funcionando e integrar os componentes para que operem em conjunto.

Consulte inicialmente `PROJECT_CONTEXT.md` e `PROJECT_STATE.md`. Consulte os documentos específicos somente quando necessário. Não releia todo o projeto sem necessidade.

## 1. Auditoria do estado atual

Antes de modificar o código:

1. Identifique os módulos existentes e suas funcionalidades.
2. Consulte os critérios de aceitação definidos nas respectivas fases.
3. Localize e analise capturas de tela, gravações de interação, logs e resultados dos testes já realizados.
4. Compare as evidências com os critérios de aceitação.
5. Examine o código apenas nos pontos necessários para confirmar o funcionamento e compreender as integrações.

Crie uma matriz objetiva contendo:

| Módulo/funcionalidade | Critério | Resultado observado | Situação |
|---|---|---|---|
| Nome do módulo | O que deveria funcionar | Evidência encontrada | Cumprido/Parcial/Não cumprido/Não verificado |

Não considere uma funcionalidade concluída apenas porque sua interface aparece em uma captura. Diferencie evidência visual, execução observada e funcionamento efetivamente comprovado.

Não repita testes já comprovados, salvo quando houver necessidade de verificar regressões ou integração.

## 2. Estudo da integração

O objetivo é transformar os módulos isolados em um único assistente conversacional.

Analise principalmente:

- Compartilhamento do reconhecimento de voz.
- Compartilhamento da síntese de voz.
- Interpretador de linguagem natural.
- Gerenciamento de contexto e estados.
- Gerenciamento de comandos e intenções.
- Integração com notificações.
- Integração com AccessibilityService.
- Reprodução e gravação de áudio.
- Gerenciamento de permissões.
- Comunicação entre módulos.
- Execução em segundo plano.

Identifique funcionalidades duplicadas, serviços independentes que deveriam ser compartilhados, conflitos de recursos e inconsistências de implementação.

Defina uma arquitetura de integração que preserve os componentes já funcionais, evitando reconstruções desnecessárias.

O resultado deve permitir que uma solicitação do usuário transite naturalmente entre os módulos, sem exigir que ele abra telas ou execute manualmente cada funcionalidade.

## 3. Fluxo integrado esperado

A experiência deverá funcionar aproximadamente assim:

Usuário: "Quero saber o que chegou."

Aplicativo:
"Você recebeu três mensagens. Duas de Maria e uma de João."

Usuário: "Escuta o áudio que Maria mandou."

Aplicativo:
Localiza a conversa, abre o WhatsApp e reproduz o áudio.

Usuário: "Agora responde para João que estou chegando."

Aplicativo:
Interpreta a solicitação, prepara a mensagem e confirma antes do envio.

Usuário: "Pode enviar."

Aplicativo:
Executa o envio e confirma o resultado.

Também deverá ser possível solicitar o envio de áudio, reproduzir mensagens, consultar notificações e identificar ligações utilizando o mesmo assistente.

Esse fluxo é uma referência de integração, não uma exigência de implementar novamente funcionalidades que já estejam prontas.

## 4. Melhoria do reconhecimento de voz com contatos reais

Quero aprimorar o mecanismo de personalização que atualmente utiliza aproximadamente 30 frases faladas pelo usuário para adaptar o reconhecimento.

**Nova necessidade:** incorporar nomes reais dos contatos existentes no aparelho Android durante esse processo.

A intenção é melhorar o reconhecimento de nomes próprios, apelidos e destinatários, que frequentemente são interpretados incorretamente por modelos de reconhecimento de voz.

Investigue e implemente uma estratégia que contemple:

1. Solicitar permissão de leitura dos contatos somente quando necessária, explicando sua finalidade.
2. Utilizar `ContactsContract` para recuperar os nomes disponíveis no aparelho.
3. Selecionar uma quantidade pequena e representativa de contatos, permitindo ao usuário escolher ou confirmar por voz.
4. Inserir esses nomes nas frases utilizadas no processo de personalização.
5. Distribuir os nomes entre diferentes contextos de comunicação.

Exemplos de frases personalizadas:

- "Leia as mensagens de Maria."
- "Quero ouvir o que João mandou."
- "Enviar mensagem para Ana."
- "Reproduzir o áudio de Carlos."
- "Responder Maria."
- "Mandar um áudio para José."
- "Verifique se Pedro me mandou alguma coisa."

Utilize os nomes reais dos contatos, não apenas nomes fictícios ou exemplos genéricos.

As 30 frases devem contemplar diferentes intenções, estruturas linguísticas e nomes de contatos, evitando repetições artificiais.

### Estratégia técnica de personalização

Antes de alterar o mecanismo atual, investigue como o reconhecimento está sendo adaptado.

Verifique se o modelo utilizado suporta:

- Hotwords.
- Vocabulário personalizado.
- Phrase biasing.
- N-best ou alternativas de transcrição.
- Adaptação contextual.

Priorize mecanismos nativos do motor de reconhecimento utilizado, especialmente se houver suporte no Sherpa-ONNX.

Caso o modelo não permita treinamento acústico personalizado, utilize vocabulário contextual, resolução de entidades e correção posterior, conforme a arquitetura existente.

Não apresente inclusão de nomes em um dicionário como se fosse treinamento dos pesos da rede neural.

O objetivo é obter uma melhoria mensurável no reconhecimento dos contatos.

Os dados dos contatos, exemplos de fala e personalizações deverão permanecer no aparelho. Não transmitir informações pessoais para servidores.

## 5. Integração do aprendizado com o assistente

Os nomes cadastrados na personalização deverão estar disponíveis também para os outros módulos.

Exemplo:

Se o usuário ensinou que "Mainha" corresponde ao contato Ana, o interpretador deverá reconhecer essa associação ao consultar mensagens, reproduzir áudios ou enviar mensagens.

Não criar dicionários independentes em cada módulo.

Centralize a resolução de contatos e o vocabulário personalizado.

Considere nomes duplicados e ambiguidades: não execute operações de comunicação para um destinatário incerto.

## 6. Regras de implementação

- Preserve o código e as funcionalidades já validadas.
- Não reconstrua módulos que já funcionam.
- Não introduza dependências desnecessárias.
- Não utilize serviços externos.
- Preserve o funcionamento offline do processamento de voz.
- Priorize APIs oficiais do Android.
- Utilize automação de acessibilidade quando necessário.
- Não dependa de coordenadas fixas como estratégia principal.
- Evite interfaces e estados duplicados.
- Centralize gerenciamento de contexto e execução de comandos.
- Não antecipe funcionalidades futuras sem necessidade.

Faça a integração em etapas pequenas e coerentes, mantendo o aplicativo executável.

## 7. Validação proporcional

Não escreva ou execute testes desnecessários.

Priorize verificações que comprovem a integração entre os módulos e detectem erros reais.

Execute builds, testes direcionados ou testes manuais quando houver risco de:

- Erros de compilação.
- Conflitos entre serviços.
- Problemas de ciclo de vida.
- Perda de contexto.
- Conflitos de áudio e microfone.
- Falhas de automação.
- Regressões em funcionalidades existentes.

Priorize a validação de fluxos completos no aparelho físico.

Não considere a integração concluída apenas porque os módulos compilam individualmente.

## 8. Documentação e continuidade

Atualize somente os documentos afetados.

Mantenha `PROJECT_CONTEXT.md` e `PROJECT_STATE.md` sincronizados com o estado real.

Registre contratos de integração, responsabilidades compartilhadas e decisões técnicas relevantes.

Não replique informações já documentadas.

## 9. Formato de execução e respostas

Trabalhe com máxima economia de tokens, sem comprometer a qualidade técnica.

Não produza relatórios extensos nem explique novamente as fases do projeto.

Ao concluir, apresente somente:

1. Critérios já cumpridos e pendentes.
2. Integrações realizadas.
3. Personalização dos contatos implementada.
4. Verificações efetivamente executadas.
5. Problemas restantes.

**Objetivo final:** transformar os módulos atualmente testados de maneira independente em um único assistente de comunicação acessível, funcional, offline e capaz de compreender progressivamente a linguagem natural do usuário.