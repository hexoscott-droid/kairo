package com.kairo.android.accessibility

import com.kairo.android.control.ActionPolicy

/**
 * Builds short descriptions from the last real accessibility snapshot.
 * Only explicit screen-related questions receive screen context.
 */
object ScreenContextProvider {
    private val screenQuestionWords = listOf(
        "ecra",
        "tela",
        "onde estou",
        "o que esta no ecra",
        "o que esta nesta",
        "o que esta aqui",
        "o que ves",
        "o que diz aqui",
        "neste ecra",
        "nesta janela",
        "nesta pagina",
        "esta aplicacao",
        "este botao",
        "esta opcao",
        "ajuda-me aqui",
        "le-me isto",
        "le isto"
    )

    fun shouldAttachContext(query: String): Boolean {
        val normalized = ActionPolicy.normalize(query)
        return screenQuestionWords.any { normalized.contains(it) }
    }

    /** Compact, filtered context for the model. Never includes coordinates. */
    fun contextSummary(): String? {
        val service = KairoAccessibilityService.instance ?: return null
        val snapshot = service.snapshot() ?: return null
        if (snapshot.elements.isEmpty()) return null
        val items = snapshot.elements
            .distinctBy { it.kind + "|" + it.label }
            .take(10)
            .joinToString("; ") { "${it.kind}: ${it.label.take(80)}" }
        if (items.isEmpty()) return null
        val title = if (snapshot.title.isNotBlank()) " Janela: ${snapshot.title}." else ""
        return "Aplicacao aberta: ${snapshot.appLabel}.$title Elementos encontrados: $items"
    }

    fun describeScreen(): Result<String> {
        val context = KairoAccessibilityService.instance
        if (context == null) {
            return Result.failure(
                Exception("o servico de acessibilidade nao esta ativo")
            )
        }
        val snapshot = context.snapshot()
            ?: return Result.success(
                "O servico de acessibilidade esta ativo, mas ainda nao consegui ler o ecra. " +
                    "Tente novamente."
            )
        if (snapshot.packageName == context.packageName) {
            return Result.success("Esta na aplicacao KAIRO.")
        }
        val buttons = snapshot.elements
            .filter { it.kind == "botao" }
            .map { it.label }
            .distinct()
            .take(6)
        val fields = snapshot.elements
            .filter { it.kind == "campo" }
            .map { it.label }
            .distinct()
            .take(4)
        val options = snapshot.elements
            .filter { it.kind == "opcao" }
            .map { it.label }
            .distinct()
            .take(5)
        val texts = snapshot.elements
            .filter { it.kind == "texto" }
            .map { it.label }
            .distinct()
            .take(3)

        val parts = ArrayList<String>()
        parts.add("A aplicacao aberta e ${snapshot.appLabel}.")
        if (snapshot.title.isNotBlank()) parts.add("Janela: ${snapshot.title}.")
        if (buttons.isNotEmpty()) parts.add("Botoes: ${buttons.joinToString(", ")}.")
        if (fields.isNotEmpty()) parts.add("Campos de texto: ${fields.joinToString(", ")}.")
        if (options.isNotEmpty()) parts.add("Opcoes: ${options.joinToString(", ")}.")
        if (texts.isNotEmpty()) parts.add("Textos: ${texts.joinToString(", ")}.")
        if (snapshot.elements.isEmpty()) {
            parts.add("Nao encontrei elementos legiveis no ecra.")
        }
        return Result.success(parts.joinToString(" "))
    }

}
