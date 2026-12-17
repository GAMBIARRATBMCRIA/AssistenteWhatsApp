# Implementação de adaptação fonética individual — AssistenteWhatsApp

## Contexto e objetivo

Quero evoluir o reconhecimento de nomes de contatos no AssistenteWhatsApp por meio de uma memória fonética individual, capaz de aprender como o usuário costuma pronunciar determinados nomes e reconhecer futuras variações nas transcrições produzidas pelo ASR.

A decisão aprovada é priorizar a adaptação no próprio aplicativo, em uma camada posterior à transcrição, mantendo o modelo ASR original como referência.

O objetivo é melhorar o reconhecimento de nomes próprios, especialmente aqueles que o ASR transcreve de maneiras diferentes da grafia cadastrada.

Exemplo:

O contato está cadastrado como **Nyelson**, mas o usuário pode pronunciá-lo de uma maneira que o ASR transcreva como:

- Neelsen
- Nee else
- Nelson
- Nilson

O aplicativo deve conseguir aprender associações fonéticas individuais e utilizar esse conhecimento em buscas futuras, sem comprometer a identificação correta do destinatário.

## 1. Decisão arquitetural aprovada

Adotar uma camada de adaptação lexical contextual, separada do ASR.

O fluxo conceitual desejado é:

1. O ASR realiza a transcrição normalmente, sem receber viés dos nomes cadastrados.
2. A camada de adaptação fonética analisa a transcrição original.
3. O sistema compara a transcrição com nomes cadastrados, aliases, variantes fonéticas aprendidas e possíveis variações de segmentação.
4. O ContactMatcher recupera e ordena candidatos.
5. O ContactResolver decide se existe evidência suficiente para identificar o destinatário ou se é necessário esclarecer a identidade.
6. Somente após a resolução segura o fluxo existente de envio pode prosseguir.

Não substituir a transcrição original por uma interpretação aprendida. Manter separadas a saída bruta do ASR e a interpretação contextual.

## 2. Memória fonética individual

Investigar uma estrutura capaz de armazenar associações entre:

- ID estável do contato;
- nome cadastrado;
- transcrição original produzida pelo ASR;
- variante fonética aprendida;
- contexto em que ocorreu;
- origem da associação;
- nível de confiabilidade;
- quantidade de observações;
- data da última utilização;
- histórico de correções ou invalidações.

A memória deve ser individual para cada usuário e permanecer totalmente offline.

Não armazenar apenas uma lista de apelidos. O objetivo é aprender relações entre formas de pronúncia/transcrição e a identidade do contato.

Exemplo conceitual:

Contato: Nyelson

Variantes observadas:
- Neelsen → Nyelson
- Nee else → Nyelson
- Nelson → Nyelson

Essas associações são apenas ilustrativas. Não devem ser cadastradas automaticamente sem evidência adequada.

Preservar a transcrição bruta e permitir que uma associação aprendida seja contestada, corrigida ou suspensa.

## 3. Quando o sistema pode aprender

Este é um dos pontos mais importantes da implementação.

Não considerar uma identificação correta apenas porque:
- o ASR reconheceu uma grafia;
- o contato foi selecionado;
- uma mensagem foi enviada;
- não houve reclamação posterior.

Isso criaria um ciclo de auto-reforço: uma identificação errada poderia ensinar o sistema a repetir o mesmo erro.

A associação precisa de evidência confiável, como:
- correção explícita do usuário;
- identificação independente e tecnicamente validada;
- confirmação inequívoca da identidade, sem depender exclusivamente da mesma interpretação fonética que está sendo aprendida.

Separar observações provisórias de associações efetivamente validadas.

Uma observação ainda não validada não deve adquirir força suficiente para alterar a decisão de identidade ou provocar um envio.

Se o usuário corrigir uma associação, suspender sua influência e reavaliá-la. Não manter uma variante incorreta apenas porque foi utilizada muitas vezes.

## 4. Frequência de contatos

Considerar também o histórico de utilização dos contatos.

A frequência pode ajudar a ordenar candidatos, especialmente quando o usuário costuma conversar com determinadas pessoas.

Entretanto:
- frequência não comprova identidade;
- recência não comprova identidade;
- popularidade de um contato não pode desempatar homônimos;
- contatos frequentes não devem receber prioridade capaz de sobrepor evidências contrárias.

Preferir uma ponderação temporal, com decaimento de observações antigas.

A frequência deve atuar apenas como critério auxiliar de recuperação e ordenação, nunca como critério de autorização de envio.

## 5. Melhorias fonéticas e segmentação

Analisar a implementação atual de:

- ContactMatcher.kt
- Phonetics.kt
- Lexicon.kt
- RecentSenderLexicon.kt

Já existe uma base fonética implementada. Não começar do zero nem simplesmente ampliar globalmente a tolerância do matcher.

Investigar especialmente:

- variações de grafia com pronúncia semelhante;
- substituições de vogais;
- variações envolvendo Y, I, E e combinações semelhantes;
- simplificação de consoantes;
- segmentação incorreta de nomes em múltiplos tokens;
- possibilidade de combinar tokens quando o ASR separa um nome próprio em palavras diferentes;
- associação entre padrões de confusão observados e contatos específicos.

Exemplo: o nome Nyelson pode ser transcrito como "Nee else". Uma comparação convencional entre palavras isoladas pode não recuperar adequadamente esse candidato.

Investigar uma estratégia de comparação fonética que considere sequências de tokens e não apenas palavras individuais.

Cuidado com falsos positivos: palavras comuns podem apresentar similaridade com nomes próprios sem representar a pronúncia pretendida.

Não transformar qualquer palavra semelhante em uma variante aprendida.

## 6. Notificações e informações contextuais

Uma informação já esclarecida: a notificação do WhatsApp apresenta o nome completo exatamente como está cadastrado na agenda.

Exemplo:
- Agenda: Natan Oliveira.
- Notificação: Natan Oliveira.

A notificação não abrevia o nome e não fornece uma pronúncia alternativa.

Ela pode funcionar como referência textual, mas não deve ser tratada como evidência fonética independente. A associação com uma identidade deve depender de identificadores confiáveis quando disponíveis, e não apenas da coincidência de nomes.

## 7. Restrições de segurança

Estas regras são obrigatórias:

1. Homófonos verdadeiros não podem ser diferenciados apenas pela pronúncia.
2. Frequência, recência e memória fonética não podem comprovar identidade.
3. Se dois candidatos forem indistinguíveis pelas evidências disponíveis, solicitar um identificador adicional ou cancelar.
4. Repetir o nome não é prova de identidade.
5. Uma correção explícita invalida a seleção anterior e exige nova resolução.
6. Uma variante aprendida nunca pode autorizar diretamente um envio.
7. O destinatário precisa passar pelas validações técnicas de identidade e destino já previstas na arquitetura.
8. Não anunciar sucesso sem evidência de que a operação foi efetivamente concluída.

A memória fonética melhora a recuperação de candidatos, não substitui o ContactResolver nem as validações de destino.

## 8. Relação com o ASR e os benchmarks existentes

Não implementar treinamento incremental do ASR nesta etapa.

É importante distinguir:

**Fine-tuning acústico:** exige gravações de áudio rotuladas com transcrições confiáveis e um processo de treinamento compatível com a arquitetura do modelo.

**Adaptação lexical no aplicativo:** aprende associações entre transcrições alternativas e nomes de contatos, sem modificar os parâmetros acústicos do modelo.

As gravações já utilizadas no projeto foram principalmente destinadas aos benchmarks. Investigar se parte delas pode ser reaproveitada para treinamento futuro, verificando a existência de transcrições de referência, origem e qualidade das amostras. Não assumir que todo o corpus está apto para fine-tuning.

Há também um resultado importante nos testes de hotwords do Parakeet pt-BR:
- Reconhecimento correto de nomes: 72% para 82%.
- Execuções erradas: de 1 para 6.

Isso demonstra que melhorar o reconhecimento de nomes pode aumentar a indução de contatos incorretos.

Portanto:
- não introduzir hotwords globais no ASR de produção;
- não presumir compatibilidade de hotwords com o modelo CTC atual;
- não modificar o ASR em produção nesta etapa;
- manter benchmark e produção isolados.

O modelo atual e a arquitetura de inferência devem permanecer preservados enquanto a nova abordagem é avaliada.

## 9. Requisitos técnicos e integração

A solução precisa:
- funcionar integralmente offline;
- não adicionar dependências de internet;
- preservar a privacidade das gravações e dos dados;
- integrar-se à arquitetura atual, sem duplicar responsabilidades;
- preservar o funcionamento das intenções e do fluxo de envio;
- permitir evolução futura para outras formas de adaptação;
- possuir testes determinísticos para os casos de ambiguidade e colisão fonética.

Evitar criar outro mecanismo paralelo de resolução de contatos.

Aproveitar ContactMatcher, Lexicon e a separação de responsabilidades prevista para ContactResolver.

## 10. O que espero da sua análise e implementação

Antes de alterar o código:

1. Inspecione a implementação atual e os documentos de arquitetura e testes em `docs/contact_resolution/`.
2. Identifique os pontos exatos de integração da memória fonética.
3. Verifique quais informações já existem e quais precisam ser introduzidas.
4. Avalie como evitar aprendizado incorreto e contaminação de associações.
5. Identifique impactos na resolução de contatos, no gerenciamento de diálogos e no envio.
6. Apresente uma proposta técnica coerente com a arquitetura atual.

Depois, implemente a solução aprovada, incluindo persistência local, integração com o matcher e testes.

Não faça refatorações extensas sem necessidade. Se identificar uma incompatibilidade real com a arquitetura, explique antes de introduzir uma mudança estrutural.

### Critério de sucesso

O aplicativo deve aprender gradualmente como aquele usuário pronuncia os nomes de seus contatos, recuperar candidatos mesmo quando o ASR produz transcrições alternativas ou segmentações incorretas e, ao mesmo tempo, manter intacta a garantia de que uma associação fonética não seja confundida com uma comprovação de identidade.

**A prioridade é melhorar o reconhecimento sem aumentar o risco de enviar mensagens para a pessoa errada.**