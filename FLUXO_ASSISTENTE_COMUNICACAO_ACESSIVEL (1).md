# Fluxo integrado — Assistente de Comunicação Acessível

**Documento de referência funcional e arquitetural**  
**Plataforma inicial:** Android  
**Interação do usuário:** exclusivamente por voz, após a configuração inicial  
**Processamento do assistente:** local/offline  
**Aplicativo de comunicação inicial:** WhatsApp

---

## 1. Objetivo e princípio central

O aplicativo deverá permitir que uma pessoa com deficiência visual utilize as funções de comunicação do WhatsApp **sem precisar interagir diretamente com o WhatsApp**.

Depois da configuração inicial, o usuário não deverá precisar:

- abrir o WhatsApp manualmente;
- localizar ou selecionar conversas na tela;
- tocar em mensagens, áudios ou botões;
- navegar por menus;
- pressionar manualmente os botões de gravação, envio ou reprodução;
- ler informações exibidas na interface do WhatsApp.

O usuário conversa somente com o assistente. O próprio aplicativo interpreta a solicitação, seleciona o contato, executa a operação necessária e informa o resultado por voz.

O WhatsApp continua sendo o aplicativo responsável pelo envio e recebimento das comunicações. Nosso aplicativo funciona como uma **camada de controle acessível**, utilizando primeiro os recursos oficiais do Android e, quando necessário, automação da interface por meio de `AccessibilityService`.

> **Regra fundamental:** nenhuma etapa cotidiana poderá depender de o usuário tocar, enxergar ou navegar pelo WhatsApp. Se uma automação não puder ser concluída, o assistente deverá informar a falha por voz. Não deverá transferir silenciosamente a operação para o usuário.

O requisito de interação zero com o WhatsApp não significa ignorar as proteções do Android. Desbloqueio do aparelho, autenticação, permissões revogadas e restrições do sistema não poderão ser contornados. Essas condições devem ser consideradas no projeto e validadas nos dispositivos-alvo.

## 2. Configuração inicial assistida

Uma pessoa com boa visão poderá ajudar na instalação e nas configurações que exigem navegação pelas telas do Android. O usuário deverá acompanhar a configuração por instruções faladas sempre que possível.

A assistência visual é prevista para a configuração inicial e para situações excepcionais de manutenção do aparelho, não para o uso cotidiano do WhatsApp.

### 2.1 Etapas de configuração

1. **Instalação e primeira abertura** — instalar o aplicativo e iniciar o assistente de configuração.
2. **Permissões** — conceder as permissões necessárias, incluindo microfone, notificações, contatos e demais acessos realmente utilizados.
3. **Acessibilidade** — habilitar o `AccessibilityService` do aplicativo nas configurações do Android.
4. **Assistente de voz** — investigar e configurar o aplicativo como assistente digital padrão, caso o dispositivo e a versão do Android ofereçam suporte adequado.
5. **Modelos offline** — instalar ou disponibilizar os modelos locais de reconhecimento e síntese de voz; validar que funcionam sem internet.
6. **Personalização inicial** — apresentar as frases de adaptação de voz, incluindo nomes reais de contatos do aparelho, mediante consentimento.
7. **WhatsApp** — verificar as configurações necessárias para notificações, prévias de mensagens e funcionamento das operações pretendidas. A pessoa que auxilia pode realizar as configurações visuais necessárias.
8. **Testes integrados** — validar recebimento, leitura, reprodução de áudio, resposta de texto, gravação e envio de áudio e anúncio de chamadas.
9. **Ativação autônoma** — confirmar que os mecanismos necessários estão habilitados e que o usuário consegue iniciar e concluir as operações por voz.

### 2.2 Critério de conclusão da configuração

A configuração não deverá ser considerada concluída apenas porque as permissões foram concedidas. O aplicativo deverá verificar, quando tecnicamente possível, se os serviços foram efetivamente conectados e se as operações essenciais funcionam.

Se algum recurso não estiver disponível, o assistente deverá explicar por voz:

- qual recurso está indisponível;
- qual função será afetada;
- se existe uma alternativa compatível;
- se será necessária assistência visual excepcional.

### 2.3 Diagrama da configuração inicial

```mermaid
flowchart TD
    A([Instalar aplicativo]) --> B[Iniciar configuração assistida]
    B --> C[Conceder permissões necessárias]
    C --> D[Habilitar NotificationListenerService]
    D --> E[Habilitar AccessibilityService]
    E --> F[Configurar mecanismo de ativação por voz]
    F --> G[Instalar e validar modelos offline]
    G --> H[Autorizar acesso aos contatos]
    H --> I[Personalizar vocabulário com contatos reais]
    I --> J[Verificar configurações necessárias do WhatsApp]
    J --> K[Executar testes de ponta a ponta]
    K --> L{Operações essenciais validadas?}
    L -- Não --> M[Informar pendências por voz]
    M --> N[Corrigir configuração com ajuda, se necessário]
    N --> K
    L -- Sim --> O[Ativar modo autônomo]
    O --> P([Usuário utiliza somente o assistente])
```

## 3. Experiência cotidiana: usuário interage somente com o assistente

O usuário deve conseguir iniciar uma sessão por palavra de ativação ou outro mecanismo acessível e suportado pelo aparelho.

O reconhecimento completo de fala deverá ser acionado após a ativação, evitando manter modelos pesados carregados e processando áudio continuamente sem necessidade.

### 3.1 Fluxo geral de interação

```mermaid
flowchart TD
    A([Celular em espera]) --> B[Mecanismo de ativação preparado]
    B --> C{Ativação detectada?}
    C -- Não --> B
    C -- Sim --> D[Iniciar sessão de voz]
    D --> E[Capturar fala do usuário]
    E --> F[Reconhecimento offline - Sherpa-ONNX ou motor validado]
    F --> G[Interpretar intenção, entidades e contexto]
    G --> H[Resolver contato e referências contextuais]
    H --> I{Solicitação compreendida?}
    I -- Não --> J[Solicitar esclarecimento por voz]
    J --> E
    I -- Sim --> K[Selecionar operação]
    K --> L[Executar por API Android ou automação necessária]
    L --> M{Operação confirmada?}
    M -- Não --> N[Informar falha por voz e oferecer alternativa]
    N --> O{Usuário deseja tentar novamente?}
    O -- Sim --> K
    O -- Não --> R[Encerrar sessão]
    M -- Sim --> P[Informar resultado por voz]
    P --> Q{Usuário deseja continuar?}
    Q -- Sim --> E
    Q -- Não --> R
    R --> S[Encerrar sessão e liberar recursos não necessários]
    S --> B
```

### 3.2 Regras da conversa

- O usuário fala naturalmente; não deve decorar comandos rígidos.
- O assistente mantém contexto durante a sessão.
- Referências como “a segunda”, “ela”, “responde”, “esse áudio” e “manda para ele” devem ser resolvidas com base no contexto disponível.
- Comandos universais devem ser reconhecidos em diferentes estados: “repetir”, “parar”, “cancelar”, “voltar”, “ajuda” e “confirmar”.
- Operações com risco de envio incorreto devem exigir confirmação por voz, conforme as regras definidas para a operação.
- A confirmação é feita com o assistente, nunca por meio de interação manual com o WhatsApp.
- A resposta falada deve ser curta e objetiva, sem expor conteúdo sensível automaticamente em situações configuradas como privadas.

## 4. Operações do WhatsApp sem interação do usuário com o WhatsApp

A implementação deverá escolher o mecanismo menos frágil para cada operação. A ordem de preferência é:

1. APIs e recursos oficiais do Android.
2. Ações de notificação e `RemoteInput`, quando disponíveis e adequadas.
3. Intents e mecanismos de compartilhamento, quando compatíveis com o resultado desejado.
4. Integrações oficiais disponíveis.
5. `AccessibilityService` para operar a interface do WhatsApp quando não houver alternativa viável.
6. Gestos programáticos e coordenadas somente como último recurso.

O usuário não deverá realizar nenhuma dessas etapas manualmente. A escolha do mecanismo é responsabilidade do aplicativo.

### 4.1 Consultar e ler mensagens

1. O usuário solicita, por voz, que suas mensagens sejam consultadas.
2. O assistente consulta as notificações recebidas e os dados locais que estejam legitimamente disponíveis.
3. Organiza as mensagens por remetente e contexto.
4. Informa quem enviou e pergunta ou inicia a leitura conforme a preferência configurada.
5. O conteúdo é reproduzido por síntese de voz offline.

Limitação: `NotificationListenerService` não concede acesso irrestrito ao histórico de conversas. O conteúdo depende das informações disponibilizadas pelo Android e pelas configurações de notificação do WhatsApp. Para dados que não estejam disponíveis nas notificações, será necessário avaliar automação da interface; não presumir acesso garantido.

### 4.2 Reproduzir áudio recebido

1. O usuário solicita, por voz, que um áudio seja reproduzido.
2. O assistente resolve o contato e identifica a mensagem pretendida.
3. O aplicativo abre ou traz o WhatsApp para a tela, quando necessário, e opera a interface por acessibilidade.
4. O `AccessibilityService` identifica a conversa e o controle de reprodução, priorizando identificadores, descrições, texto e hierarquia de elementos.
5. O aplicativo aciona a reprodução sem solicitar qualquer toque ou navegação do usuário.
6. O assistente anuncia que o áudio está sendo reproduzido.
7. O usuário pode solicitar por voz para parar, repetir ou avançar, quando a operação for suportada.

A reprodução deverá utilizar o próprio WhatsApp. Não é requisito capturar o áudio internamente, transcrevê-lo ou acessar diretamente arquivos privados do WhatsApp.

### 4.3 Responder com texto

1. O usuário dita a resposta em linguagem natural.
2. O assistente identifica o destinatário com base no contexto.
3. O texto é preparado e lido de volta quando necessário.
4. O usuário confirma ou corrige por voz.
5. O aplicativo utiliza `RemoteInput` ou outra API adequada quando disponível.
6. Na ausência de alternativa viável, o `AccessibilityService` abre a conversa, insere o texto e aciona o envio.
7. O assistente verifica o resultado disponível e informa se o envio foi concluído.

A operação não deverá depender de o usuário localizar a conversa, revisar a tela ou tocar em enviar.

### 4.4 Gravar e enviar áudio nativo do WhatsApp

A decisão atual é utilizar o mecanismo nativo de gravação de áudio do WhatsApp, em vez de enviar um arquivo anexado.

1. O usuário solicita o envio de áudio e informa o destinatário.
2. O assistente confirma o destinatário quando houver ambiguidade.
3. O aplicativo abre a conversa automaticamente.
4. O `AccessibilityService` identifica e aciona o controle nativo de gravação.
5. O assistente informa por voz que a gravação começou.
6. O usuário fala com o assistente enquanto o WhatsApp grava.
7. O usuário diz “enviar”, “finalizar” ou “cancelar”.
8. O aplicativo executa a ação correspondente na interface do WhatsApp, sem exigir toque do usuário.
9. O assistente verifica o resultado e anuncia a conclusão ou a falha.

A automação deverá investigar os estados e gestos necessários para iniciar, manter, bloquear (se disponível), finalizar, enviar e cancelar a gravação. Não presumir que o comportamento do botão seja idêntico em todas as versões do WhatsApp.

**Importante:** enquanto o WhatsApp estiver gravando, o sistema precisa manter a captura de voz do usuário funcionando de maneira compatível. Como o WhatsApp e o assistente podem competir pelo microfone, a arquitetura deverá resolver explicitamente o compartilhamento e o ciclo de vida do áudio. Não assumir que dois componentes conseguirão capturar o microfone simultaneamente. Se necessário, investigar uma estratégia de gravação controlada pelo assistente seguida de envio por outro mecanismo, mas somente se preservar o formato e a experiência desejados. A prioridade atual permanece a mensagem de voz nativa do WhatsApp.

### 4.5 Identificar chamadas recebidas

1. O sistema recebe a notificação de chamada do WhatsApp.
2. O `NotificationListenerService` verifica as informações disponibilizadas.
3. O assistente anuncia por voz quem está ligando, quando identificável.
4. Se o contato não puder ser identificado, informa que a chamada é de um número ou contato não identificado.

Nesta etapa, o escopo é anunciar a ligação. Atender ou rejeitar chamadas não faz parte do requisito inicial.

### 4.6 Diagrama das operações

```mermaid
flowchart TD
    A([Solicitação por voz]) --> B[Reconhecimento e interpretação]
    B --> C[Resolver contato e contexto]
    C --> D{Operação}

    D -->|Consultar mensagens| E[NotificationListener e dados disponíveis]
    D -->|Ler mensagem| F[Obter conteúdo disponível]
    D -->|Reproduzir áudio| G[Automação do WhatsApp]
    D -->|Responder texto| H[RemoteInput ou automação]
    D -->|Enviar áudio| I[Automação da gravação nativa]
    D -->|Identificar chamada| J[Notificação de chamada]

    E --> K[Organizar resultado]
    F --> K
    G --> L[Localizar conversa e reproduzir]
    H --> M[Confirmar destinatário e conteúdo por voz]
    M --> N[Executar envio]
    I --> O[Gravar, finalizar e enviar sem toque do usuário]
    J --> P[Identificar remetente disponível]

    K --> Q[Verificar resultado]
    L --> Q
    N --> Q
    O --> Q
    P --> Q
    Q --> R[Informar resultado por voz]
```

## 5. Arquitetura e componentes

Os módulos devem trabalhar como um único assistente, com gerenciamento central de sessão, contexto, contatos, comandos e estados.

```mermaid
flowchart TB
    subgraph ANDROID[Android e serviços do sistema]
        VI[VoiceInteractionService / mecanismo de ativação]
        NL[NotificationListenerService]
        AS[AccessibilityService]
        MIC[Microfone e gerenciamento de áudio]
        CONTACTS[ContactsContract / contatos locais]
    end

    subgraph CORE[Núcleo compartilhado do assistente]
        SESSION[Voice Session Manager]
        STT[Reconhecimento de fala offline]
        INTERPRETER[Interpretador de linguagem natural]
        CONTEXT[Gerenciador de contexto e estados]
        CONTACT_RESOLVER[Resolução centralizada de contatos]
        PERSONALIZATION[Personalization Engine]
        TTS[Síntese de voz offline]
        HEALTH[Monitor de saúde dos serviços]
    end

    subgraph OPERATIONS[Operações de comunicação]
        NOTIFICATIONS[Gerenciador de notificações]
        MESSAGES[Gerenciador de mensagens]
        WHATSAPP[WhatsApp Automation Controller]
        AUDIO[Gerenciador de áudio]
        CALLS[Identificação de chamadas]
    end

    VI --> SESSION
    MIC --> STT
    SESSION --> STT
    STT --> INTERPRETER
    INTERPRETER --> CONTEXT
    CONTACTS --> CONTACT_RESOLVER
    PERSONALIZATION --> CONTACT_RESOLVER
    CONTACT_RESOLVER --> INTERPRETER
    CONTEXT --> MESSAGES
    CONTEXT --> WHATSAPP
    CONTEXT --> AUDIO
    NL --> NOTIFICATIONS
    NOTIFICATIONS --> MESSAGES
    NOTIFICATIONS --> CALLS
    AS <--> WHATSAPP
    WHATSAPP <--> AUDIO
    MESSAGES --> TTS
    AUDIO --> TTS
    CALLS --> TTS
    TTS --> SESSION
    HEALTH -. monitora .-> VI
    HEALTH -. monitora .-> NL
    HEALTH -. monitora .-> AS
    HEALTH -. monitora .-> SESSION
```

### 5.1 Responsabilidades centrais

- **Voice Session Manager:** controla início, continuidade e encerramento da sessão conversacional.
- **Speech Recognition:** converte a fala em texto usando motor e modelos locais, preferencialmente Sherpa-ONNX após validação.
- **Speech Interpreter:** identifica intenção, entidades e parâmetros sem exigir frases decoradas.
- **Conversation Context:** mantém a referência à mensagem, conversa, contato e operação atual.
- **Contact Resolver:** resolve nomes, apelidos, números e ambiguidades em um único lugar.
- **Personalization Engine:** mantém vocabulário e correções locais, incluindo nomes de contatos autorizados.
- **Speech Synthesis:** responde por voz sem depender de serviços remotos.
- **Notification Manager:** organiza as notificações disponíveis.
- **WhatsApp Automation Controller:** executa operações necessárias na interface do WhatsApp sem exigir interação do usuário.
- **Accessibility Controller:** encapsula o uso do `AccessibilityService` e os seletores de interface.
- **Audio Manager:** coordena microfone, gravação, reprodução, interrupção e conflitos de áudio.
- **Service Health Monitor:** verifica a disponibilidade lógica das permissões e dos serviços e informa falhas.

### 5.2 Compartilhamento de dados

Os módulos não devem manter cadastros independentes de contatos, contextos ou intenções. O vocabulário personalizado e o resolvedor de contatos serão compartilhados.

Exemplo: se o usuário ensinou que “Mainha” corresponde ao contato Ana, a mesma associação deverá ser utilizada para consultar mensagens, reproduzir áudios e enviar mensagens.

Dados de contato e personalização devem permanecer no aparelho. O acesso aos contatos deve ser limitado ao necessário e autorizado pelo usuário.

## 6. Estado lógico do assistente

O estado lógico do assistente deve ser separado do ciclo de vida real dos serviços Android. `NotificationListenerService`, `AccessibilityService` e `VoiceInteractionService` são componentes gerenciados segundo as regras do sistema operacional; não devem ser tratados como um único serviço monolítico.

### 6.1 Estados principais

| Estado | Significado |
|---|---|
| `NOT_CONFIGURED` | Configuração inicial incompleta. |
| `READY` | Configuração validada e componentes essenciais disponíveis. |
| `STANDBY` | Aguardando ativação pelo mecanismo suportado. |
| `LISTENING` | Capturando a solicitação do usuário. |
| `PROCESSING` | Reconhecendo e interpretando a fala. |
| `EXECUTING` | Executando a operação solicitada. |
| `SPEAKING` | Respondendo por voz. |
| `WAITING_RESPONSE` | Aguardando continuação ou confirmação por voz. |
| `DEGRADED` | Um componente necessário está indisponível ou uma operação não pode ser concluída. |
| `PAUSED` | O usuário desativou temporariamente o assistente. |

### 6.2 Diagrama de estados

```mermaid
stateDiagram-v2
    [*] --> NOT_CONFIGURED
    NOT_CONFIGURED --> READY: Configuração validada
    NOT_CONFIGURED --> DEGRADED: Configuração incompleta
    READY --> STANDBY: Preparar ativação
    STANDBY --> LISTENING: Ativação reconhecida
    LISTENING --> PROCESSING: Fala capturada
    PROCESSING --> EXECUTING: Intenção identificada
    PROCESSING --> SPEAKING: Solicitar esclarecimento
    EXECUTING --> SPEAKING: Resultado disponível
    EXECUTING --> DEGRADED: Falha ou recurso indisponível
    SPEAKING --> WAITING_RESPONSE: Aguardar continuação
    SPEAKING --> STANDBY: Encerrar interação
    WAITING_RESPONSE --> LISTENING: Nova solicitação
    WAITING_RESPONSE --> STANDBY: Encerrar interação
    DEGRADED --> READY: Serviço recuperado
    DEGRADED --> PAUSED: Usuário interrompeu
    STANDBY --> PAUSED: Desativação solicitada
    PAUSED --> READY: Reativação
    READY --> DEGRADED: Serviço ou permissão indisponível
    STANDBY --> DEGRADED: Falha do mecanismo de ativação
```

## 7. Gerenciamento dos serviços Android

Não manter todos os componentes pesados ativos continuamente. Utilizar os mecanismos de ciclo de vida do Android e carregar recursos sob demanda, respeitando as restrições de cada versão do sistema.

| Componente | Comportamento pretendido |
|---|---|
| `VoiceInteractionService` ou mecanismo equivalente | Gerenciar ativação, se houver suporte e se o aplicativo puder ser configurado como assistente padrão. |
| Detecção de palavra-chave | Utilizar mecanismo compatível e de baixo consumo quando disponível. |
| Reconhecimento completo | Iniciar após a ativação e liberar recursos quando a sessão terminar, conforme viabilidade. |
| `NotificationListenerService` | Permanecer habilitado e ser conectado pelo Android para receber eventos de notificação. |
| `AccessibilityService` | Permanecer habilitado e ser vinculado pelo Android; atuar quando uma automação for solicitada. |
| Síntese de voz | Disponibilizar resposta local, carregando ou mantendo o modelo conforme consumo de memória e latência. |
| Automação do WhatsApp | Inativa até uma operação exigir interação com a interface. |
| Gerenciador de áudio | Coordenar microfone e reprodução somente durante operações que necessitem desses recursos. |
| Monitor de saúde | Verificar estados e detectar indisponibilidade sem manter modelos pesados carregados. |

### 7.1 Ativação por voz

Investigar `VoiceInteractionService`, `VoiceInteractionSessionService`, `HotwordDetector` e os mecanismos de ativação suportados pela versão do Android e pelo dispositivo.

Não presumir que todos os fabricantes oferecem detecção de palavra-chave local ou integração de baixo consumo para aplicativos de terceiros. Validar o comportamento em aparelhos físicos.

Caso a ativação por palavra-chave não seja suportada, definir alternativa acessível que não dependa de navegação pelo WhatsApp. A alternativa poderá utilizar mecanismo do sistema, botão físico/acessível ou outro método compatível, claramente documentado.

### 7.2 Reinicialização e execução em segundo plano

Após reinicialização, o aplicativo deverá verificar quais componentes foram reconectados pelo Android e qual o estado do mecanismo de ativação. Não presumir que todos os serviços podem ser iniciados livremente no `BOOT_COMPLETED`.

Respeitar as restrições de execução em segundo plano, permissões de microfone, serviços em primeiro plano e políticas de bateria. Não tentar contornar bloqueios de segurança ou autenticação do Android.

A meta é que a rotina não exija assistência visual, mas o documento não deve prometer funcionamento ininterrupto em todos os fabricantes e versões do Android.

## 8. Monitoramento, falhas e recuperação por voz

O usuário não deverá ficar sem resposta quando um componente falhar.

O monitor de saúde deve identificar, quando tecnicamente possível:

- serviço de notificações desconectado;
- serviço de acessibilidade desabilitado ou indisponível;
- permissão necessária revogada;
- modelo offline ausente ou não carregável;
- microfone indisponível;
- mecanismo de ativação indisponível;
- WhatsApp ausente, desatualizado ou em estado incompatível;
- elemento da interface não localizado;
- automação interrompida;
- operação sem confirmação de sucesso.

### 8.1 Resposta a falhas

O assistente deverá explicar por voz o problema e seu impacto. Exemplos:

- “Não estou conseguindo acessar as notificações. O acesso às notificações precisa ser habilitado novamente.”
- “Não consegui localizar o botão de reprodução do áudio. Não iniciei a reprodução.”
- “Não consegui confirmar o envio da mensagem. Ela pode não ter sido enviada.”
- “O mecanismo de ativação por voz está indisponível. Será necessário utilizar o método alternativo configurado.”

Quando possível, oferecer uma orientação falada para abrir a tela de configuração relevante do Android. Se o sistema exigir intervenção visual, informar claramente que será necessária assistência excepcional.

### 8.2 Diagrama de recuperação

```mermaid
flowchart TD
    A[Monitor de saúde verifica componentes] --> B{Todos os componentes necessários disponíveis?}
    B -- Sim --> C[Manter estado operacional]
    B -- Não --> D[Identificar componente indisponível]
    D --> E[Determinar impacto na funcionalidade]
    E --> F[Informar problema por voz]
    F --> G{Existe recuperação programática segura?}
    G -- Sim --> H[Tentar recuperação limitada]
    H --> I{Recuperado?}
    I -- Sim --> C
    I -- Não --> J[Orientar configuração por voz]
    G -- Não --> J
    J --> K{Ação exige intervenção visual?}
    K -- Não --> L[Usuário executa orientação acessível]
    K -- Sim --> M[Solicitar assistência excepcional]
    L --> A
    M --> A
```

## 9. Privacidade e segurança

- Todo reconhecimento, interpretação, síntese e personalização deve ocorrer localmente.
- Não enviar mensagens, gravações, contatos ou histórico para servidores externos.
- Não armazenar conteúdo de mensagens além do necessário para a operação e o contexto imediato.
- Armazenar o mínimo necessário de dados de personalização.
- Excluir dados temporários de áudio quando não forem mais necessários.
- Solicitar permissões com explicação clara e finalidade específica.
- Não contornar bloqueio de tela, autenticação ou restrições do Android.
- Evitar anunciar conteúdo sensível automaticamente sem respeitar as preferências de privacidade do usuário.
- Confirmar destinatário e conteúdo antes de operações que possam causar envio incorreto.

## 10. Limitações e pontos que precisam de validação

A arquitetura deve ser implementada com base em evidências, não em suposições. Os seguintes pontos exigem prova de conceito ou validação em aparelho físico:

1. **Ativação por palavra-chave:** verificar se `VoiceInteractionService` e os mecanismos de hotword podem oferecer ativação local e de baixo consumo nos dispositivos-alvo.
2. **Operação do WhatsApp por acessibilidade:** confirmar que os elementos necessários aparecem na árvore de acessibilidade e podem ser acionados sem toque do usuário.
3. **Tela e bloqueio do aparelho:** determinar quais automações exigem que a tela esteja ligada ou o aparelho desbloqueado. Nunca contornar autenticação.
4. **Reprodução de áudio:** validar localização e acionamento de áudios, inclusive em conversas com muitas mensagens.
5. **Envio de áudio nativo:** validar gravação, manutenção, finalização, envio e cancelamento pela interface do WhatsApp.
6. **Conflito de microfone:** resolver como o assistente reconhece “enviar” ou “cancelar” enquanto o WhatsApp utiliza o microfone para gravar. Não presumir captura simultânea.
7. **Notificações:** testar mensagens agrupadas, prévias desativadas, grupos, contatos sem identificação e chamadas.
8. **Mudanças do WhatsApp:** criar automações resilientes a mudanças de interface e informar falhas sem executar ações incertas.
9. **Execução em segundo plano:** verificar políticas do Android e otimizações de bateria dos fabricantes.
10. **Confirmação de envio:** identificar quais evidências são suficientes para afirmar que uma mensagem ou áudio foi enviado.

Se uma operação não puder ser automatizada de maneira confiável, o aplicativo deverá informar a limitação. Não poderá exigir silenciosamente que o usuário assuma o controle visual do WhatsApp.

## 11. Critérios de aceitação do fluxo integrado

O fluxo integrado será considerado validado quando, em aparelho físico e nas condições documentadas:

- O usuário conseguir iniciar o assistente sem navegar pelo WhatsApp.
- O usuário conseguir consultar quem enviou mensagens por voz.
- O assistente conseguir ler o conteúdo disponibilizado de mensagens.
- O usuário conseguir solicitar a reprodução de um áudio, sem tocar na interface do WhatsApp.
- O usuário conseguir ditar, confirmar e enviar uma resposta de texto sem interagir diretamente com o WhatsApp.
- O usuário conseguir solicitar, gravar, finalizar e enviar uma mensagem de voz nativa do WhatsApp sem tocar na interface.
- O assistente conseguir anunciar chamadas recebidas quando os dados estiverem disponíveis.
- O contexto permitir referências naturais a contatos, mensagens e operações anteriores.
- Falhas de permissão, serviço ou automação serem informadas por voz.
- O processamento de reconhecimento, interpretação, síntese e personalização funcionar sem depender de servidores externos.
- A aplicação não declarar uma operação concluída sem evidência suficiente.

## 12. Diretrizes para implementação pelo Claude

- Tratar este arquivo como referência única do fluxo funcional e de estados descritos aqui.
- Integrar os módulos existentes; não recriar módulos que já estejam implementados e validados.
- Antes de alterar código, auditar evidências de testes, capturas, logs e critérios de aceitação.
- Diferenciar funcionamento isolado de integração ponta a ponta.
- Centralizar sessão, contexto, resolução de contatos, vocabulário e gerenciamento de áudio.
- Não criar serviços pesados permanentes sem justificativa técnica.
- Não utilizar coordenadas fixas como mecanismo principal de automação.
- Não exigir interação visual ou manual do usuário com o WhatsApp em operações cotidianas.
- Se a automação precisar trazer o WhatsApp para primeiro plano, o aplicativo deverá controlá-lo integralmente; o usuário não deverá ser instruído a tocar ou navegar nele.
- Considerar explicitamente conflitos de microfone durante envio de áudio nativo.
- Atualizar apenas os documentos afetados e manter o estado do projeto fiel ao que foi implementado e verificado.
- Usar validação proporcional ao risco, concentrando testes nos fluxos integrados e nas operações críticas.
- Ao concluir uma atividade, apresentar somente: integração realizada, arquivos relevantes alterados, verificações executadas, limitações e próxima ação.

**Resultado esperado:** uma pessoa com deficiência visual utiliza o WhatsApp por meio do assistente, falando naturalmente com ele. O assistente assume todas as operações necessárias no WhatsApp, sem exigir que o usuário abra, enxergue, navegue ou toque no aplicativo de mensagens.
