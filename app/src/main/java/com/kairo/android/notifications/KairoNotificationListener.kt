package com.kairo.android.notifications

import android.app.Notification
import android.content.pm.PackageManager
import android.service.notification.NotificationListenerService
import android.service.notification.StatusBarNotification

/**
 * Recebe as notificacoes quando o utilizador ativa o acesso em
 * Definicoes > Aplicacoes > Acesso especial > Acesso a notificacoes > KAIRO.
 * O KAIRO nao consegue ativar este acesso sozinho e nao o tenta contornar.
 */
class KairoNotificationListener : NotificationListenerService() {

    override fun onNotificationPosted(sbn: StatusBarNotification?) {
        sbn ?: return
        if (sbn.packageName == packageName || sbn.isOngoing) return
        val extras = sbn.notification.extras
        val title = extras.getCharSequence(Notification.EXTRA_TITLE)?.toString().orEmpty()
        val text = extras.getCharSequence(Notification.EXTRA_TEXT)?.toString().orEmpty()
        val label = try {
            packageManager.getApplicationLabel(
                packageManager.getApplicationInfo(sbn.packageName, 0)
            ).toString()
        } catch (e: PackageManager.NameNotFoundException) {
            sbn.packageName
        }
        NotificationStore.add(
            NotificationStore.Item(sbn.packageName, label, title, text, sbn.postTime)
        )
    }
}
