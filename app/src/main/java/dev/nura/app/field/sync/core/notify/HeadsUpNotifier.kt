package dev.nura.app.field.sync.core.notify

import android.Manifest
import android.app.ActivityManager
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import androidx.annotation.DrawableRes
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import dev.nura.app.field.sync.MainActivity

/** A notification channel for alerts that need someone now (sound + vibration). */
enum class AlertChannel(val id: String, val title: String, val description: String) {
    READY("order_ready", "Orders ready to pick up", "Alerts when the kitchen has finished one of your orders."),
    NEW_ORDER("order_new", "New orders", "Alerts the kitchen when a waiter sends an order."),
    CANCELLED("order_cancelled", "Cancelled orders", "Alerts when the kitchen cancels one of your orders."),
    PAIRING("link_pairing", "Linking a new phone", "Asks you to check the code when a new phone links with this one."),
}

/** Posts and removes heads-up notifications that open the app when tapped. */
object HeadsUpNotifier {

    fun post(
        context: Context,
        channel: AlertChannel,
        tag: String,
        id: Int,
        title: String,
        text: String,
        @DrawableRes icon: Int,
    ) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
        ) {
            return
        }
        context.getSystemService(NotificationManager::class.java).createNotificationChannel(
            NotificationChannel(channel.id, channel.title, NotificationManager.IMPORTANCE_HIGH).apply {
                description = channel.description
                enableVibration(true)
            },
        )
        val openApp = PendingIntent.getActivity(
            context,
            id,
            Intent(context, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP),
            PendingIntent.FLAG_IMMUTABLE,
        )
        val notification = NotificationCompat.Builder(context, channel.id)
            .setSmallIcon(icon)
            .setContentTitle(title)
            .setContentText(text)
            .setStyle(NotificationCompat.BigTextStyle().bigText(text))
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setCategory(NotificationCompat.CATEGORY_MESSAGE)
            .setDefaults(NotificationCompat.DEFAULT_ALL)
            .setAutoCancel(true)
            .setContentIntent(openApp)
            .build()
        runCatching { NotificationManagerCompat.from(context).notify(tag, id, notification) }
    }

    fun cancel(context: Context, tag: String, id: Int) = NotificationManagerCompat.from(context).cancel(tag, id)

    /** True while one of the app's screens is visible (the link's foreground service doesn't count). */
    fun isAppVisible(): Boolean {
        val info = ActivityManager.RunningAppProcessInfo()
        ActivityManager.getMyMemoryState(info)
        return info.importance <= ActivityManager.RunningAppProcessInfo.IMPORTANCE_FOREGROUND
    }
}
