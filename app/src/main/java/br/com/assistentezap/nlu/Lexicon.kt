package br.com.assistentezap.nlu

/** Vocabulário fixo do interpretador (tokens já normalizados: minúsculas, sem acento). */
object Lexicon {
    /** Leitura/escuta explícita. */
    val READ_STRONG = setOf("le", "ler", "leia", "leio", "ouvir", "ouve", "ouca", "escuta", "escutar", "escute", "escuto")
    /** Verbos de "olhar/saber" (levam a CHECK_NEW, a menos que haja contato). */
    val READ_WEAK = setOf("ver", "ve", "veja", "olha", "olhar", "confere", "conferir", "checa", "checar", "mostra", "mostrar",
        "diz", "dizer", "fala", "falar", "conta", "contar", "saber", "sabe", "quero")
    val MSG = setOf("mensagem", "mensagens", "recado", "recados", "whatsapp", "conversa", "conversas",
        "notificacao", "notificacoes", "texto", "textos")
    val NEW = setOf("nova", "novas", "novo", "novos", "novidade", "novidades", "chegou", "chegaram", "chegando",
        "pendente", "pendentes", "recente", "recentes", "chegada", "chegadas")
    val SENT = setOf("mandou", "mandaram", "enviou", "enviaram", "falou", "falaram", "disse", "disseram",
        "escreveu", "escreveram", "avisou", "postou", "deixou", "respondeu", "chamou")
    val REPLY = setOf("responde", "responder", "responda", "respondo", "resposta", "avisa", "avisar", "retorna")
    val SAY_VERBS = setOf("manda", "mandar", "envia", "enviar", "diz", "dizer", "fala", "falar", "escreve", "escrever", "avisa", "pergunta")
    val AUDIO = setOf("audio", "audios", "voz", "gravacao", "gravacoes", "audiozinho", "vocal")
    val PLAY = setOf("toca", "tocar", "toque", "troca", "trocar", "reproduz", "reproduzir", "reproduza", "play", "roda", "rodar", "executa", "ouve", "ouvir", "ouca", "escuta", "escutar", "escute")
    val STOP_VERBS = setOf("para", "parar", "pare", "pausa", "pausar", "interrompe", "interromper", "cala", "silencia")
    val SEND_AUDIO_VERBS = setOf("manda", "mandar", "envia", "enviar", "grava", "gravar", "gravo", "faz", "fazer", "mande")
    val CALL = setOf("ligacao", "ligacoes", "ligou", "ligando", "chamada", "chamadas", "telefonou", "chamando")
    val FINISH = setOf("terminei", "acabei", "pronto", "pronta", "finaliza", "finalizar", "encerra", "encerrar", "fim", "termina", "terminar", "concluido")
    val SLOWER = setOf("devagar", "devagarzinho", "lento", "lenta")
    val FASTER = setOf("rapido", "rapida", "depressa", "acelera", "acelerar", "ligeiro")
    val VOL_UP = setOf("alto", "alta", "aumenta", "sobe", "subir", "aumentar")
    val VOL_DOWN = setOf("baixo", "baixa", "abaixa", "diminui", "diminuir", "abaixar")
    val PREF_CONTEXT = setOf("fala", "voz", "volume", "velocidade", "mais", "menos", "aumenta", "diminui", "abaixa", "sobe", "acelera", "mais", "fale")
    val LAST = setOf("ultima", "ultimo", "recente")
    val OPEN_VERBS = setOf("abre", "abrir", "abra", "entra", "entrar", "entre", "procura", "procurar", "procure", "pesquisa", "pesquisar", "pesquise", "busca", "buscar", "busque", "acha", "achar", "encontra", "encontrar", "encontre")
    val CHAT_WORDS = setOf("conversa", "contato", "chat", "conversas")
    val NEXT = setOf("proxima", "proximo", "seguinte")

    val ORDINALS = mapOf(
        "primeiro" to 1, "primeira" to 1, "segundo" to 2, "segunda" to 2, "terceiro" to 3, "terceira" to 3,
        "quarto" to 4, "quarta" to 4, "quinto" to 5, "quinta" to 5, "ultimo" to -1, "ultima" to -1, "penultimo" to -2, "penultima" to -2, "antepenultimo" to -3, "antepenultima" to -3,
        "proximo" to 0, "proxima" to 0,
    )
    val NUMBER_WORDS = mapOf("um" to 1, "uma" to 1, "dois" to 2, "duas" to 2, "tres" to 3, "quatro" to 4, "cinco" to 5)

    private val FUNCTION_WORDS = setOf(
        "a", "o", "as", "os", "um", "uma", "uns", "umas", "de", "da", "do", "das", "dos", "para", "que", "e", "em", "no", "na",
        "nos", "nas", "minha", "meu", "minhas", "meus", "sobre", "com", "me", "ja", "se", "la", "tem", "ha", "nao", "sim",
        "mais", "menos", "muito", "por", "favor", "quero", "queria", "preciso", "quem", "qual", "quais", "quantas", "quantos",
        "alguma", "algum", "algo", "coisa", "isso", "esse", "essa", "ao", "aos", "pelo", "pela", "voce", "eu", "ele", "ela",
        "mandar", "fazer", "numero", "pode", "poderia", "agora", "hoje", "outro", "outra", "todas", "todos", "tudo", "mesmo",
    )

    /** Palavras que nunca devem ser tomadas como nome de contato. */
    val STOP: Set<String> = FUNCTION_WORDS + READ_STRONG + READ_WEAK + MSG + NEW + SENT + REPLY + SAY_VERBS + AUDIO + PLAY +
        STOP_VERBS + SEND_AUDIO_VERBS + CALL + FINISH + SLOWER + FASTER + VOL_UP + VOL_DOWN + LAST + NEXT + ORDINALS.keys + NUMBER_WORDS.keys
}
