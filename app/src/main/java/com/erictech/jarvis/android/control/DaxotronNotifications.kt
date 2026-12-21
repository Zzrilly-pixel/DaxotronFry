package com.erictech.jarvis.android.control

import android.app.Notification
import android.content.ComponentName
import android.content.Context
import android.provider.Settings
import android.service.notification.NotificationListenerService
import android.service.notification.StatusBarNotification
import java.util.concurrent.ConcurrentHashMap

/**
 * Optional capability: reads the notifications that arrive while DaxotronG is helping, so you can ask "what did I
 * miss?". It only works after the user turns on "Notification access" for DaxotronG in Android settings, the phone
 * keeps showing every notification normally, and nothing here is ever written to disk.
 */
class DaxotronNotifications : NotificationListenerService() {
    data class Item(val pkg: String, val app: String, val title: String, val text: String, val time: Long)

    companion object {
        private const val MAX = 40
        private val live = ConcurrentHashMap<String, Item>()

        @Volatile private var service: DaxotronNotifications? = null

        fun enabled(ctx: Context): Boolean {
            val flat = Settings.Secure.getString(ctx.contentResolver, "enabled_notification_listeners") ?: return false
            val me = ComponentName(ctx, DaxotronNotifications::class.java).flattenToString()
            return flat.split(":").any { it.equals(me, true) || it.startsWith(ctx.packageName + "/") }
        }

        fun snapshot(): List<Item> = live.values.sortedByDescending { it.time }.take(MAX)

        fun cancelAll() { service?.cancelAllNotifications() }
    }

    override fun onListenerConnected() { service = this }
    override fun onListenerDisconnected() { service = null; live.clear() }

    override fun onNotificationPosted(sbn: StatusBarNotification?) {
        val s = sbn ?: return
        if (s.packageName == packageName) return
        val e = s.notification.extras
        val title = e.getCharSequence(Notification.EXTRA_TITLE)?.toString().orEmpty()
        val text = (e.getCharSequence(Notification.EXTRA_TEXT)?.toString()
            ?: e.getCharSequence(Notification.EXTRA_BIG_TEXT)?.toString()).orEmpty()
        val app = try {
            val pm = packageManager
            pm.getApplicationLabel(pm.getApplicationInfo(s.packageName, 0)).toString()
        } catch (ex: Exception) { s.packageName }
        live[s.key] = Item(
            s.packageName, app,
            title.replace('\n', ' ').trim().take(80),
            text.replace('\n', ' ').trim().take(140),
            s.postTime,
        )
        if (live.size > MAX) {
            live.entries.sortedByDescending { it.value.time }.drop(MAX).forEach { live.remove(it.key) }
        }
    }

    override fun onNotificationRemoved(sbn: StatusBarNotification?) { sbn?.let { live.remove(it.key) } }
}
