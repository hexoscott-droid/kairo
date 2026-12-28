package com.kairo.android.control.actions

import android.content.Context
import android.content.Intent
import android.util.Log

class AppRegistry(private val context: Context) {

    private val appAliases: Map<String, List<String>> = mapOf(
        "com.whatsapp" to listOf("whatsapp", "whatsap", "zap", "zapzap", "watsap", "whats"),
        "com.google.android.youtube" to listOf("youtube", "yt", "tubas", "you tube", "youtub"),
        "com.instagram.android" to listOf("instagram", "insta", "instagran", "gram", "ig"),
        "com.facebook.katana" to listOf("facebook", "face", "feice", "fb", "feicebook"),
        "com.android.chrome" to listOf("chrome", "crom", "navegador", "browser", "internet"),
        "com.google.android.gm" to listOf("gmail", "email", "correio", "mail", "emails"),
        "com.spotify.music" to listOf("spotify", "spoti", "musica", "music"),
        "com.sec.android.app.camera" to listOf("camera", "camara", "fotografia"),
        "com.samsung.android.dialer" to listOf("telefone", "phone", "dialer", "marcador"),
        "com.samsung.android.messaging" to listOf("mensagens", "messages", "sms", "smses"),
        "com.android.settings" to listOf("definicoes", "settings", "configuracoes", "config"),
        "com.sec.android.app.popupcalculator" to listOf("calculadora", "calculator", "calc"),
        "com.sec.android.app.clockpackage" to listOf("relogio", "clock", "alarme", "despertador"),
        "com.google.android.apps.maps" to listOf("maps", "mapas", "google maps", "gps"),
        "com.google.android.apps.photos" to listOf("fotos", "photos", "galeria", "gallery"),
        "com.android.vending" to listOf("play store", "playstore", "loja", "loja de apps")
    )

    fun resolve(target: String): String? {
        val norm = target.lowercase().trim()
        // 1. Direct package name
        if (norm.contains(".") && isLaunchable(norm)) {
            Log.d("KAIRO-CTRL", "Pacote direto: $norm")
            return norm
        }
        // 2. Alias match
        for ((pkg, aliases) in appAliases) {
            for (alias in aliases) {
                // correspondencia exata, ou parcial apenas para aliases com 4+ letras
                // (evita que "config" case com "ig" e abra o Instagram)
                val partial = alias.length >= 4 && (alias.contains(norm) || norm.contains(alias))
                if (alias == norm || partial) {
                    if (isLaunchable(pkg)) {
                        Log.d("KAIRO-CTRL", "Alias: '$norm' -> $pkg (via '$alias')")
                        return pkg
                    }
                }
            }
        }
        // 3. Fallback: PackageManager label match
        return searchByLabel(target)
    }

    private fun isLaunchable(packageName: String): Boolean {
        return context.packageManager.getLaunchIntentForPackage(packageName) != null
    }

    private fun searchByLabel(target: String): String? {
        val pm = context.packageManager
        val intent = Intent(Intent.ACTION_MAIN, null).apply {
            addCategory(Intent.CATEGORY_LAUNCHER)
        }
        val activities = pm.queryIntentActivities(intent, 0)
        val norm = target.lowercase().trim()
        for (info in activities) {
            val label = info.loadLabel(pm).toString().lowercase()
            val words = label.split(" ", "-", "_")
            if (label == norm || words.contains(norm)) {
                Log.d("KAIRO-CTRL", "Label: '$norm' -> ${info.activityInfo.packageName}")
                return info.activityInfo.packageName
            }
        }
        return null
    }
}
