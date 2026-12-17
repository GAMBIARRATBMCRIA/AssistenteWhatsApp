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

    /**
     * Experimento ASR (ASR_TEST_CORPUS.md): frases com nomes de tools/asr_bench/manifest.tsv (mesmos ids).
     * Gravações `nom_*` = conjunto real_final, RESERVADO para a avaliação final (não usar para ajustar nada).
     */
    val names: List<Pair<String, String>> = listOf(
        "nom_n01" to "Manda um áudio para o Natan.",
        "nom_n02" to "Quero ouvir o que a Maria mandou.",
        "nom_n03" to "Vê as mensagens do Lucídio.",
        "nom_n04" to "Manda uma mensagem para o CTF.",
        "nom_n05" to "Responde para aquele rapaz do trabalho.",
        "nom_n06" to "Escuta o segundo áudio que a Ana mandou hoje.",
        "nom_n07" to "Lê as mensagens da Camila CTF Novo.",
        "nom_n08" to "Toca o áudio do Nonato Paraíba.",
        "nom_n09" to "Manda um áudio pro Bernan.",
        "nom_n10" to "Vê se o Kauã mandou alguma coisa.",
        "nom_n11" to "Lê a última mensagem da Thaís.",
        "nom_n12" to "Responde para o Luís Henrique que já estou indo.",
        "nom_n13" to "Quero ouvir o áudio da Iasmin.",
        "nom_n14" to "Manda um áudio para o Gleidson.",
        "nom_n15" to "Vê o que a Josefa mandou.",
        "nom_n16" to "Toca o último áudio do Raimundo.",
        "nom_n17" to "Lê as mensagens do Severino.",
        "nom_n18" to "Manda um zap pro Wellington dizendo que chego às oito.",
        "nom_n19" to "Escuta o áudio do Maicon.",
        "nom_n20" to "Responde para o Edivaldo que amanhã eu ligo.",
        "nom_n21" to "Vê se a Chica mandou mensagem.",
        "nom_n22" to "Lê as mensagens de hoje do Nyelson.",
        "nom_n23" to "Quero ouvir o que a Mariana mandou.",
        "nom_n24" to "Manda um áudio para a Sueli.",
        "nom_n25" to "Responde para o Cleiton que tudo bem.",
        "nom_n26" to "Toca o áudio da Joelma.",
        "nom_n27" to "Abre a conversa do Lucídio.",
        "nom_n28" to "Quais contatos têm o nome Ana?",
        "nom_n29" to "Manda uma mensagem para a Ana Paula dizendo que o almoço está pronto.",
        "nom_n30" to "Quero ouvir o segundo áudio do Pedro.",
        "nom_n31" to "Lê as mensagens do João.",
        "nom_n32" to "Manda um áudio para o Natan Silva.",
        "nom_h01" to "Não, Natan Silva.",
        "nom_h02" to "Manda um áudio para o Natan Silva.",
        "nom_h03" to "Manda um áudio para o Nathan Silva.",
        "nom_h04" to "Manda um áudio para o Nathan do trabalho.",
    )

    val all: List<Pair<String, String>> =
        commands.mapIndexed { i, t -> "cmd_%02d".format(i + 1) to t } +
            dictation.mapIndexed { i, t -> "dit_%02d".format(i + 1) to t } + names
}
