package com.kairo.android.control.actions

import android.app.SearchManager
import android.content.Context
import android.content.Intent
import android.net.Uri

/**
 * Online search: hands the query to the phone's browser/search app. KAIRO
 * does not scrape or invent results; the browser shows the real page.
 */
class WebSearchAction(private val context: Context) {
    fun search(query: String): Result<String> {
        val clean = query.trim()
        if (clean.isEmpty()) return Result.failure(Exception("pesquisa vazia"))
        if (clean.length > 300) return Result.failure(Exception("pesquisa demasiado longa"))
        return try {
            val intent = Intent(Intent.ACTION_WEB_SEARCH).apply {
                putExtra(SearchManager.QUERY, clean)
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            context.startActivity(intent)
            Result.success("Pesquisa aberta no navegador: $clean.")
        } catch (e: Exception) {
            try {
                val fallback = Intent(Intent.ACTION_VIEW).apply {
                    data = Uri.parse("https://www.google.com/search?q=" + Uri.encode(clean))
                    addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                }
                context.startActivity(fallback)
                Result.success("Pesquisa aberta no navegador: $clean.")
            } catch (e2: Exception) {
                Result.failure(Exception("nao encontrei um navegador para pesquisar"))
            }
        }
    }
}
