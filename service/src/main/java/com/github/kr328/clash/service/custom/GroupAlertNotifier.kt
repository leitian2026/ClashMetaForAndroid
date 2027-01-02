package com.github.kr328.clash.service.custom

import android.annotation.SuppressLint
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import com.github.kr328.clash.core.custom.CustomConnections
import com.github.kr328.clash.service.R

// CUSTOM (CUSTOM.md #185): the group test notices as a notification of its own (own channel, id and group, so that
// it does not merge with the running one). Read only when the core reports a change; there is no timer.
object GroupAlertNotifier {
    private const val CHANNEL = "custom_group_alert_channel"
    private const val GROUP = "custom_group_alert"
    private const val NOTIFICATION_ID = 0x1ECB // fixed: one notification that is updated in place
    private const val PAGE = "com.github.kr328.clash.ProxyActivity" // the proxy page, lives in the app module

    private val notified = HashSet<String>() // notices that already alerted
    private var posted: String? = null // null = unknown (a new process), "" = none

    @Synchronized
    fun update(context: Context) {
        val app = context.applicationContext

        val alert = try {
            GroupAlert.parse(CustomConnections.query(CustomConnections.SORT_AUTOPICK, ""))
        } catch (e: Throwable) {
            return
        }

        val lines = alert.lines(app)

        if (lines.isEmpty()) {
            if (posted != "") clear(app)
            return
        }

        val text = lines.joinToString("\n")

        if (text == posted) return

        val keys = alert.keys()

        notified.retainAll(keys)

        var fresh = false
        keys.forEach { if (notified.add(it)) fresh = true }

        posted = text

        post(app, text, fresh)
    }

    @Synchronized
    fun clear(context: Context) {
        notified.clear()
        posted = ""

        NotificationManagerCompat.from(context).cancel(NOTIFICATION_ID)
    }

    @SuppressLint("MissingPermission") // without the notification permission notify() does nothing
    private fun post(app: Context, text: String, alert: Boolean) {
        val manager = NotificationManagerCompat.from(app)

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            manager.createNotificationChannel(
                NotificationChannel(CHANNEL, app.getString(R.string.custom_group_alert_channel), NotificationManager.IMPORTANCE_DEFAULT),
            )
        }

        val title = app.getString(R.string.custom_group_alert_title)

        val open = PendingIntent.getActivity(
            app,
            NOTIFICATION_ID,
            Intent().setClassName(app, PAGE).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )

        val notification = NotificationCompat.Builder(app, CHANNEL)
            .setSmallIcon(R.drawable.ic_logo_service)
            .setContentTitle(title)
            .setContentText(text.substringBefore('\n'))
            .setStyle(NotificationCompat.BigTextStyle().bigText(text))
            .setContentIntent(open)
            .setGroup(GROUP)
            .setAutoCancel(false)
            .setOnlyAlertOnce(!alert)
            .setCategory(NotificationCompat.CATEGORY_STATUS)
            .build()

        manager.notify(NOTIFICATION_ID, notification)
    }
}
