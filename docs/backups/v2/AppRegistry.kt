package com.kairo.android.control.actions

import android.content.Context
import android.content.Intent
import android.util.Log

class AppRegistry(private val context: Context) {

    private val knownApps: Map<String, String> = mapOf(
        "whatsapp" to "com.whatsapp",
        "youtube" to "com.google.android.youtube",
        "chrome" to "com.android.chrome",
        "instagram" to "com.instagram.android",
        "gmail" to "com.google.android.gm",
        "camera" to "com.sec.android.app.camera",
        "camara" to "com.sec.android.app.camera",
        "telefone" to "com.samsung.android.dialer",
        "phone" to "com.samsung.android.dialer",
        "mensagens" to "com.samsung.android.messaging",
        "messages" to "com.samsung.android.messaging",
        "definicoes" to "com.android.settings",
        "settings" to "com.android.settings",
        "calculadora" to "com.sec.android.app.popupcalculator",
        "calculator" to "com.sec.android.app.popupcalculator",
        "relogio" to "com.sec.android.app.clockpackage",
        "clock" to "com.sec.android.app.clockpackage",
        "spotify" to "com.spotify.music",
        "facebook" to "com.facebook.katana",
        "play store" to "com.android.vending",
        "maps" to "com.google.android.apps.maps",
        "fotos" to "com.google.android.apps.photos",
        "photos" to "com.google.android.apps.photos",
    )

    fun resolve(target: String): String? {
        val key = target.lowercase().trim()
        knownApps[key]?.let { pkg ->
            if (isLaunchable(pkg)) {
                Log.d("KAIRO-CTRL", "Resolvido por tabela: '$key' -> $pkg")
                return pkg
            }
        }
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
            if (label.contains(norm) || norm.contains(label)) {
                Log.d("KAIRO-CTRL", "Resolvido por label: '$norm' -> ${info.activityInfo.packageName}")
                return info.activityInfo.packageName
            }
        }
        return null
    }
}
