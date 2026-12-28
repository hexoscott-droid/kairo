package com.kairo.android.notifications

import org.json.JSONArray
import org.json.JSONObject

/**
 * Notificacoes recebidas pelo KairoNotificationListener (apenas com acesso concedido
 * pelo utilizador nas definicoes). Guardadas em memoria, as mais recentes primeiro.
 */
object NotificationStore {
    private const val MAX = 100

    data class Item(
        val pkg: String,
        val label: String,
        val title: String,
        val text: String,
        val time: Long
    )

    private val items = ArrayDeque<Item>()

    @Synchronized
    fun add(item: Item) {
        items.addFirst(item)
        while (items.size > MAX) items.removeLast()
    }

    @Synchronized
    fun snapshot(): List<Item> = items.toList()

    @Synchronized
    fun clear() = items.clear()

    fun toJson(): JSONArray {
        val arr = JSONArray()
        for (i in snapshot()) {
            arr.put(
                JSONObject()
                    .put("package", i.pkg)
                    .put("label", i.label)
                    .put("title", i.title)
                    .put("text", i.text)
                    .put("time", i.time)
            )
        }
        return arr
    }
}
