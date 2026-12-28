package com.kairo.android.ai

/** Pure prompt assembly for the VPS chat API, kept separate for tests. */
object PromptBuilder {
    const val SCREEN_CONTEXT_PROMPT =
        "Contexto real do ecra do telemovel, obtido da arvore de acessibilidade. " +
            "Usa apenas estes elementos. Nao inventes botoes, posicoes ou textos."

    const val NEW_TOPIC_PROMPT =
        "O utilizador iniciou um assunto novo e independente. A acao anterior terminou " +
            "e ja nao esta pendente. Nao retomes acoes antigas nem pecas confirmacao de " +
            "algo ja concluido. Responde apenas ao assunto atual."

    const val SYSTEM_RULES =
        "Regras obrigatorias do KAIRO para este pedido:\n" +
            "- Nunca inventes menus, configuracoes, botoes ou funcionalidades. Se nao tens a certeza, diz que nao sabes e explica a limitacao.\n" +
            "- Distingue as funcionalidades do WhatsApp das funcionalidades do Android. O WhatsApp nao tem um menu de comandos de voz do KAIRO.\n" +
            "- Usa apenas elementos reais do ecra fornecidos pelo contexto de acessibilidade. Nao inventes posicoes, textos nem passos.\n" +
            "- Responde em portugues de Mocambique, curto e claro, para uma pessoa cega ou com baixa visao. Quando explica, da passos numerados e curtos.\n" +
            "- Nao inventes noticias nem informacao em tempo real. Se nao tiveres uma fonte actualizada, diz claramente que nao consegues consultar. Se a pergunta estiver incompleta, pede para especificar o assunto.\n" +
            "- Os alarmes, chamadas, mensagens e apps sao executados pelo telefone. Nunca afirmes que criaste, cancelaste ou abriste algo sem confirmacao do Android.\n" +
            "- Nunca executes codigo, comandos de sistema nem acoes fora da lista de acoes permitidas do Android."

    fun buildUserText(
        message: String,
        screenContext: String?,
        newTopic: Boolean = false
    ): String {
        val parts = ArrayList<String>()
        parts.add(SYSTEM_RULES)
        if (newTopic) parts.add(NEW_TOPIC_PROMPT)
        if (!newTopic && !screenContext.isNullOrBlank()) {
            parts.add(
                SCREEN_CONTEXT_PROMPT + "\n" +
                    screenContext.trim().take(MAX_SCREEN_CONTEXT)
            )
        }
        parts.add(message)
        return parts.joinToString("\n\n")
    }

    private const val MAX_SCREEN_CONTEXT = 1200
}
