package com.kairo.android.accessibility

import android.app.Notification
import android.content.ComponentName
import android.content.Context
import android.provider.Settings
import android.service.notification.NotificationListenerService
import android.service.notification.StatusBarNotification

data class KairoNotification(
    val key: String,
    val packageName: String,
    val appLabel: String,
    val title: String,
    val text: String,
    val postedAt: Long
)

/**
 * Stores a small in-memory list of authorized notifications. Sensitive
 * notifications (PIN, OTP, password, card data) are dropped on arrival.
 */
class KairoNotificationService : NotificationListenerService() {
    override fun onListenerConnected() {
        super.onListenerConnected()
        instance = this
    }

    override fun onListenerDisconnected() {
        if (instance === this) instance = null
        super.onListenerDisconnected()
    }

    override fun onDestroy() {
        if (instance === this) instance = null
        super.onDestroy()
    }

    override fun onNotificationPosted(sbn: StatusBarNotification?) {
        if (sbn == null) return
        val pkg = sbn.packageName ?: return
        if (pkg == packageName) return
        val extras = sbn.notification?.extras ?: return
        val rawTitle = extras.getCharSequence(Notification.EXTRA_TITLE)?.toString()
        val rawText = extras.getCharSequence(Notification.EXTRA_BIG_TEXT)?.toString()
            ?: extras.getCharSequence(Notification.EXTRA_TEXT)?.toString()
            ?: extras.getCharSequence(Notification.EXTRA_SUB_TEXT)?.toString()
        if (rawTitle.isNullOrBlank() && rawText.isNullOrBlank()) return
        if (SensitiveTextFilter.isSensitive(rawTitle) ||
            SensitiveTextFilter.isSensitive(rawText)
        ) {
            return
        }
        val title = SensitiveTextFilter.clean(rawTitle, 80) ?: ""
        val text = SensitiveTextFilter.clean(rawText, 180) ?: ""
        if (title.isEmpty() && text.isEmpty()) return
        val appLabel = try {
            val info = packageManager.getApplicationInfo(pkg, 0)
            packageManager.getApplicationLabel(info).toString()
        } catch (e: Exception) {
            pkg
        }
        val item = KairoNotification(
            key = sbn.key ?: "$pkg:${sbn.postTime}",
            packageName = pkg,
            appLabel = appLabel,
            title = title,
            text = text,
            postedAt = sbn.postTime
        )
        synchronized(lock) {
            items.removeAll { it.key == item.key }
            items.add(item)
            while (items.size > MAX_ITEMS) items.removeAt(0)
        }
    }

    override fun onNotificationRemoved(sbn: StatusBarNotification?) {
        val key = sbn?.key ?: return
        synchronized(lock) {
            items.removeAll { it.key == key }
        }
    }

    companion object {
        private const val MAX_ITEMS = 20
        private val lock = Any()
        private val items = ArrayList<KairoNotification>()

        @Volatile
        var instance: KairoNotificationService? = null

        fun isEnabled(context: Context): Boolean {
            val expected = ComponentName(context, KairoNotificationService::class.java)
            val enabled = Settings.Secure.getString(
                context.contentResolver,
                "enabled_notification_listeners"
            ) ?: return false
            return enabled.split(':').any { entry ->
                ComponentName.unflattenFromString(entry) == expected
            }
        }

        fun describe(): Result<String> {
            val service = instance ?: return Result.failure(
                Exception("o acesso as notificacoes nao esta ativo")
            )
            // Touch the instance so a disconnected service is not reported as active.
            @Suppress("UNUSED_VARIABLE")
            val alive = service.packageName
            val copy = synchronized(lock) { items.toList() }
            if (copy.isEmpty()) return Result.success("Nao ha notificacoes recentes.")
            val recent = copy.sortedByDescending { it.postedAt }.take(5)
            val parts = recent.mapIndexed { index, n ->
                val title = if (n.title.isNotBlank()) "${n.title}: " else ""
                "${index + 1}. ${n.appLabel}: $title${n.text}"
            }
            val extra = if (copy.size > recent.size) " Mostro as 5 mais recentes." else ""
            return Result.success(
                "Ha ${copy.size} notificacoes. ${parts.joinToString(" ")}.$extra"
            )
        }

        fun clearAll() {
            synchronized(lock) { items.clear() }
        }
    }
}
