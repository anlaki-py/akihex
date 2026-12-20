package hex.anlaki.dev

import android.Manifest
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build

/** Android binds Accessibility independently, sometimes before this broadcast.
 * Reconcile either order. Never launch an activity or microphone service here. */
class RestoreReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val event = when (intent.action) {
            Intent.ACTION_BOOT_COMPLETED -> "Phone restarted"
            Intent.ACTION_MY_PACKAGE_REPLACED -> "akiHex updated"
            else -> return
        }
        val settings = Settings(context)
        settings.reconcileBoot()
        if (!settings.enabled) return
        val accessibility = HexAccessibilityService.instance
        if (accessibility != null) accessibility.refreshBubble() else remind(context)
        settings.noteRecovery(if (accessibility == null) "$event · Waiting for Accessibility" else "$event · Bubble restored")
    }

    // If the device delays or prevents re-binding, leave a route back to setup.
    // The reminder disappears as soon as the service connects.
    private fun remind(context: Context) {
        if (Build.VERSION.SDK_INT >= 33 &&
            context.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
        ) return
        val manager = context.getSystemService(NotificationManager::class.java)
        if (!manager.areNotificationsEnabled()) return
        val channel = "bubble_recovery"
        manager.createNotificationChannel(NotificationChannel(channel, "Bubble recovery", NotificationManager.IMPORTANCE_LOW))
        val open = PendingIntent.getActivity(context, 0, Intent(context, SettingsActivity::class.java), PendingIntent.FLAG_IMMUTABLE)
        manager.notify(REMINDER, Notification.Builder(context, channel)
            .setSmallIcon(R.drawable.ic_hex)
            .setContentTitle("akiHex is waiting for Accessibility")
            .setContentText("If the bubble doesn’t return, tap to check settings.")
            .setContentIntent(open)
            .setAutoCancel(true)
            .setOnlyAlertOnce(true)
            .build())
    }

    companion object {
        private const val REMINDER = 2
        fun dismissReminder(context: Context) {
            context.getSystemService(NotificationManager::class.java).cancel(REMINDER)
        }
    }
}
