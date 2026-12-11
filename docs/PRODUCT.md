# PRODUCT.md
Especificação funcional. Visão/princípios: ../MASTER.md. Aqui: comportamento observável. Viabilidade técnica: ARCHITECTURE.md §4.

## 1. Usuário e contexto
Pessoa cega/baixa visão que fala português brasileiro coloquial (inclui regionalismos como "mainha", "painho"), pode ter ajuda para configuração inicial, depois usa sozinha. Não vê a tela; a voz é a interface.

## 2. Ativação e sessão
- Ativar: segurar botão do assistente (power/home) → bip curto → escuta. (Alternativas: atalho de volume [Fase 04], tile.)
- Sessão: o usuário fala; assistente responde em ≤ 2 frases; sessão fica aberta até 8 s sem fala (configurável) ou "pode parar/tchau". Contexto vale 2 min.
- Feedback sonoro (não falado) para: escutando, entendi, erro, gravando.
- Anúncio proativo (opcional, padrão OFF): "Mensagem de Maria." ao chegar (só remetente; conteúdo só se pedido).

## 3. Funcionalidades (RF) e critérios comportamentais
| ID | Função | Exemplo de fala | Comportamento | Fase |
|---|---|---|---|---|
| RF-01 | Resumo de pendências | "Tem mensagem nova?" | "Três mensagens: duas de Maria, uma de João." Sem pendências: "Nada novo." | 03 |
| RF-02 | Ler mensagens | "Lê as da Maria" / "a última do João" | Lê remetente + texto; para cada mensagem não-texto diz o tipo ("áudio de 12 segundos", "foto"). Grupo: "No grupo Família, Ana disse…". Marca como lidas. | 03 |
| RF-03 | Seleção por posição | "A segunda" / "próxima" | Usa a lista anunciada. | 03 |
| RF-04 | Anunciar ligação | (automático) | "Ligação do WhatsApp de Maria." / "…de número não identificado." Sem atender/rejeitar nesta versão. | 03 |
| RF-05 | Tocar áudio | "Ouve o áudio da Maria" / "o último áudio" | Abre conversa, toca, diz "Tocando áudio de Maria". Ao terminar: aviso curto. | 04 |
| RF-06 | Controle de áudio | "Para" / "continua" | Pausa/retoma. | 04 |
| RF-07 | Responder texto | "Responde que sim, vou pela manhã" | Lê "Enviar para Maria: Sim, vou pela manhã?" → confirma → envia → "Enviada." | 05 |
| RF-08 | Enviar áudio | "Manda um áudio pra Maria" | Confirma destinatário → "Pode falar" + bip → grava → fim por tecla de volume ↓ (ou voz, se validada) → "Enviado." Cancelar: volume ↑ ou "cancela". | 05 |
| RF-09 | Correção/apelido | "Mainha é Ana" | Grava associação e confirma: "Certo, mainha é Ana." | 02 (estrutura) / 06 |
| RF-10 | Ajustes por voz | "Fala mais devagar" / "mais alto" | Altera TTS e confirma. | 02 |
| RF-11 | Ajuda | "Ajuda" | Diz 3–4 coisas possíveis no estado atual. | 02 |
| RF-12 | Diagnóstico | "O que está faltando?" | Lista permissões/serviços inativos. | 01/03 |

## 4. Comandos universais (qualquer estado, prioridade máxima)
Repetir · Cancelar · Voltar · Parar · Ajuda · Confirmar ("sim", "pode", "manda") · Não. Variantes coloquiais cobertas pelo corpus dourado.

## 5. Regras de interação
- Respostas curtas; sem repetir o que o usuário acabou de dizer, exceto em confirmação de escrita.
- Confirmação obrigatória antes de enviar texto (padrão); ajuste futuro para "enviar direto" em respostas curtas.
- Ambiguidade: no máximo 2 opções por pergunta ("Maria Silva ou Maria Souza?").
- Não entendeu: 1ª vez "Não entendi, pode repetir?"; 2ª vez oferece exemplo; 3ª volta a Idle com bip.
- Nunca afirmar sucesso sem evidência (ARCHITECTURE §7). Falha: motivo simples + ação ("O WhatsApp não abriu. Quer tentar de novo?").
- Tela bloqueada: leitura de notificações e resposta por RemoteInput funcionam; áudios/gravação pedem desbloqueio ("Desbloqueie o celular para eu tocar o áudio.").
- Dados sensíveis (mensagens) nunca saem do aparelho.

## 6. Fora de escopo (v1)
Atender/rejeitar ligações, fazer ligações, enviar imagens/arquivos, leitura de histórico completo, criar grupos, outros aplicativos, multi-idioma, qualquer funcionalidade online.
Decisão do usuário (2026-12-11): palavra de ativação entra como complemento opcional (PHASE_11), e um modelo de linguagem local entra como interpretador opcional em avaliação (PHASE_10; nunca obrigatório, MASTER §6.3).

## 7. Métricas de sucesso (para testes com usuários, MASTER §12.3)
Taxa de intenção correta ≥ 90% em fala natural; resposta a comandos de leitura ≤ 2 s após fim da fala (alvo, validar); tarefa "responder uma mensagem" concluída sem ajuda; zero envios indevidos; usuário relata autonomia.
