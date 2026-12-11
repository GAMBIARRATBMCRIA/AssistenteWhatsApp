Leia integralmente o MASTER.md e atue como arquiteto principal do projeto.

Sua primeira tarefa é elaborar toda a arquitetura técnica e os documentos Markdown previstos no documento mestre. **Não comece a programar nesta etapa.**

## 1. Análise arquitetural

Analise criticamente os requisitos e investigue a viabilidade das tecnologias propostas, principalmente:

- Sherpa-ONNX e reconhecimento de fala natural em português brasileiro.
- Personalização progressiva do reconhecimento de voz.
- Síntese de voz offline.
- NotificationListenerService.
- AccessibilityService e automação do WhatsApp.
- Reprodução e gravação de áudios.
- Restrições do Android e execução em segundo plano.

Não presuma que uma funcionalidade é viável sem verificar suas limitações. Priorize APIs oficiais e alternativas simples, conforme as diretrizes do MASTER.md.

## 2. Economia de contexto e tokens

Aplique técnicas avançadas de engenharia de contexto para reduzir o consumo de tokens sem prejudicar a qualidade técnica.

Diretrizes obrigatórias:

- Não releia todo o projeto a cada tarefa. Consulte somente os documentos e trechos necessários para a atividade atual.
- Considere os arquivos Markdown como fonte principal de contexto, evitando precisar inspecionar o código para recuperar decisões já documentadas.
- Não repita informações entre documentos. Utilize referências cruzadas quando necessário.
- Evite explicações extensas, reformulações e resumos de informações já conhecidas.
- Não apresente raciocínios longos, alternativas irrelevantes ou justificativas óbvias.
- Não produza código, documentação ou abstrações que não tenham utilidade concreta.
- Prefira alterações pontuais em arquivos existentes em vez de reescrever documentos inteiros.
- Não faça análises completas do projeto quando a tarefa envolve apenas um módulo isolado.
- Evite leituras repetidas de arquivos e chamadas de ferramentas redundantes.
- Não gere relatórios extensos de progresso.

Mantenha a qualidade técnica. Economia de tokens nunca deve justificar omissão de requisitos, decisões importantes, verificações necessárias ou documentação indispensável.

## 3. Documentação otimizada para continuidade

Os arquivos Markdown devem ser suficientes para que uma nova conversa consiga implementar uma fase sem precisar revisar todo o histórico, a arquitetura ou o código-fonte.

Para isso:

- Cada documento de fase deve ser autocontido quanto às informações necessárias à sua implementação.
- Registre contratos entre módulos, interfaces, dependências, responsabilidades e restrições relevantes.
- Documente os caminhos dos arquivos envolvidos e os pontos de integração.
- Registre decisões técnicas já tomadas e alternativas descartadas quando relevante.
- Inclua informações necessárias para evitar decisões contraditórias.
- Mantenha um mapa compacto da estrutura do projeto.
- Registre o estado real de implementação, sem confundir planejado com concluído.
- Não replique a arquitetura inteira em cada documento.

Crie um `PROJECT_CONTEXT.md` compacto, contendo as informações operacionais necessárias para iniciar qualquer nova conversa: arquitetura resumida, módulos, contratos importantes, convenções, dependências, decisões vigentes e localização dos principais componentes.

Cada documento de fase deverá conter seu próprio contexto específico, evitando obrigar o Claude a consultar documentos de outras fases sem necessidade.

O `PROJECT_STATE.md` deverá registrar apenas o estado atual, pendências, problemas conhecidos e próxima atividade.

A documentação deverá ser atualizada junto com as implementações, evitando divergência entre o que está documentado e o que realmente existe.

## 4. Estratégia de testes proporcional ao risco

Não crie testes apenas para cumprir formalidades ou aumentar artificialmente a cobertura.

Não escreva nem execute testes para códigos triviais, determinísticos e de baixo risco quando sua implementação for suficientemente simples e não houver motivo concreto para suspeitar de problemas.

Evite executar toda a suíte de testes a cada alteração pequena.

Adote validação baseada em risco:

- Código simples e isolado: não exige testes formais desnecessários.
- Alterações documentais ou cosméticas: não exigem execução de testes de código.
- Lógica com regras, estados ou condições relevantes: validar de forma direcionada.
- Integrações Android, permissões, serviços e automações: validar quando houver risco de incompatibilidade.
- Alterações que possam comprometer funcionalidades anteriores: executar verificações de regressão pertinentes.
- Problemas reportados ou comportamentos incertos: reproduzir e investigar antes de modificar.

Execute builds, testes ou verificações quando houver justificativa técnica concreta, especialmente para identificar erros de compilação, integração, comportamento ou regressão.

Não deixe de verificar operações críticas apenas para economizar tokens. Priorize a validação onde uma falha comprometeria a autonomia ou a segurança do usuário.

Documente brevemente o que foi efetivamente validado e o que permaneceu sem verificação. Nunca declare sucesso de um teste que não foi executado.

## 5. Organização das conversas e incrementos

O projeto será desenvolvido incrementalmente, mantendo um único aplicativo Android.

Cada nova conversa deverá receber apenas:

- MASTER.md, quando necessário para consultar princípios gerais.
- PROJECT_CONTEXT.md.
- PROJECT_STATE.md.
- Documento da fase atual.

Consulte ARCHITECTURE.md ou outros documentos somente quando a tarefa exigir detalhes não contemplados nesses arquivos.

Não implemente fases futuras antecipadamente.

Não reestruture componentes funcionais sem necessidade.

Não altere contratos entre módulos sem atualizar a documentação correspondente.

Ao concluir cada incremento, atualize os documentos afetados e o estado do projeto.

## 6. Formato das respostas

Mantenha as respostas extremamente objetivas.

Não apresente explicações altamente detalhadas sobre o que já foi solicitado ou sobre as fases que já conheço.

Ao concluir uma implementação, informe somente:

1. O que foi implementado.
2. Arquivos relevantes alterados.
3. Verificações efetivamente realizadas.
4. Pendências ou limitações, caso existam.
5. Próxima atividade.

Utilize frases curtas e informações técnicas somente quando necessárias.

Não repita o planejamento do projeto a cada conversa.

## 7. Entrega desta primeira tarefa

Produza os documentos previstos na seção 15 do MASTER.md, incluindo o PROJECT_CONTEXT.md.

A arquitetura deverá ser realista, modular, sustentável e adequada ao desenvolvimento assistido por IA.

Não gere código nesta etapa.

Ao finalizar, apresente apenas um resumo objetivo das decisões arquiteturais, dos documentos criados e dos principais riscos técnicos que precisam de validação.