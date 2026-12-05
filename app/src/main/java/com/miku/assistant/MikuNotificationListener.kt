package com.miku.assistant

import android.app.Notification
import android.content.Context
import android.os.PowerManager
import android.provider.Settings
import android.service.notification.NotificationListenerService
import android.service.notification.StatusBarNotification

data class NotifItem(val key: String, val app: String, val title: String, val text: String, val time: Long, val whileOff: Boolean)

/** Хранилище свежих уведомлений (только в памяти, на диск не пишется). */
object NotifStore {
    val items = ArrayList<NotifItem>()
    @Synchronized fun add(n: NotifItem) {
        items.removeAll { it.key == n.key }
        items.add(n)
        while (items.size > 40) items.removeAt(0)
    }
    @Synchronized fun pending(): List<NotifItem> = items.filter { it.whileOff }.toList()
    @Synchronized fun recent(n: Int = 8): List<NotifItem> = items.takeLast(n).toList()
    @Synchronized fun markShown() { for (i in items.indices) items[i] = items[i].copy(whileOff = false) }
    @Synchronized fun remove(key: String) { items.removeAll { it.key == key } }

    fun isEnabled(ctx: Context): Boolean =
        Settings.Secure.getString(ctx.contentResolver, "enabled_notification_listeners")?.contains(ctx.packageName) == true

    /** Прячем коды и длинные числа — их не нужно ни озвучивать, ни отправлять в сеть. */
    fun redact(s: String) = s.replace(Regex("\\b\\d{4,8}\\b"), "•••")
}

class MikuNotificationListener : NotificationListenerService() {
    override fun onNotificationPosted(sbn: StatusBarNotification?) {
        sbn ?: return
        if (sbn.packageName == packageName) return
        val n = sbn.notification ?: return
        if (n.flags and Notification.FLAG_GROUP_SUMMARY != 0) return
        if (sbn.isOngoing) return
        if (n.visibility == Notification.VISIBILITY_SECRET) return
        val ex = n.extras
        val title = ex.getCharSequence(Notification.EXTRA_TITLE)?.toString().orEmpty()
        val text = (ex.getCharSequence(Notification.EXTRA_BIG_TEXT) ?: ex.getCharSequence(Notification.EXTRA_TEXT))?.toString().orEmpty()
        if (title.isBlank() && text.isBlank()) return
        val app = try { packageManager.getApplicationLabel(packageManager.getApplicationInfo(sbn.packageName, 0)).toString() } catch (_: Exception) { sbn.packageName }
        val pm = getSystemService(Context.POWER_SERVICE) as PowerManager
        NotifStore.add(NotifItem(sbn.key, app, NotifStore.redact(title).take(80), NotifStore.redact(text).take(200), System.currentTimeMillis(), !pm.isInteractive))
    }

    override fun onNotificationRemoved(sbn: StatusBarNotification?) { sbn?.key?.let { NotifStore.remove(it) } }
}
