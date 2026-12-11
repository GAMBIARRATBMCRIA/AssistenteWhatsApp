package br.com.assistentezap.voice.bench

/** Frases para o corpus pt-BR de teste (MASTER §6.1 e PRODUCT §3). Gravadas pelo usuário em `files/bench/`. */
object BenchPrompts {
    val commands = listOf(
        "Tem mensagem nova?",
        "Lê as mensagens que chegaram.",
        "Quero saber o que mandaram.",
        "Vê o que chegou.",
        "Me diz o que Maria falou.",
        "Vê se a mainha mandou alguma coisa.",
        "Lê a última mensagem do João.",
        "A segunda.",
        "Responde para Maria que estou chegando.",
        "Quero ouvir o áudio da Maria.",
        "Toca o último áudio.",
        "Manda um áudio pra Pedro.",
        "Quem está ligando?",
        "Mainha é Ana.",
        "Fala mais devagar.",
        "Pode enviar.",
        "Não, cancela isso.",
        "Repete por favor.",
        "Para.",
        "Ajuda.",
        "Lê as mensagens da Ana Paula.",
        "Escuta o segundo áudio.",
        "Responde que sim, vou pela manhã.",
        "Manda um zap pro Carlos dizendo que já saí.",
        "Quantas mensagens eu tenho?",
    )

    val dictation = listOf(
        "Sim, vou pela manhã, por volta das nove horas.",
        "Oi, tudo bem? Estou chegando em dez minutos, pode me esperar na portaria.",
        "Não vou conseguir ir hoje, mas amanhã eu passo aí sem falta.",
        "Pode deixar que eu compro o pão e o leite no caminho de volta.",
        "Obrigado por avisar, depois a gente se fala com mais calma.",
    )

    val all: List<Pair<String, String>> =
        commands.mapIndexed { i, t -> "cmd_%02d".format(i + 1) to t } +
            dictation.mapIndexed { i, t -> "dit_%02d".format(i + 1) to t }
}
