// SPDX-License-Identifier: GPL-3.0-only
package io.github.majhaw.tangkey

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.os.Build
import android.os.UserManager
import io.github.majhaw.tangkey.security.NetworkPrerequisites

/** Nonsecret opt-in preference. Never saves a temporary/biometric grant. */
internal object BootRecoveryOptions {
    fun enabled(context: Context): Boolean = try {
        context.getSharedPreferences("recovery_boot", Context.MODE_PRIVATE).getBoolean("enabled", false)
    } catch (_: Exception) { false }

    fun save(context: Context, value: Boolean): Boolean = try {
        context.getSharedPreferences("recovery_boot", Context.MODE_PRIVATE)
            .edit().putBoolean("enabled", value).commit() && enabled(context) == value
    } catch (_: Exception) { false }
}

internal class RecoveryBootReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action != Intent.ACTION_BOOT_COMPLETED ||
            context.getSystemService(UserManager::class.java)?.isUserUnlocked != true ||
            !BootRecoveryOptions.enabled(context)) return
        // Android 11+ while-in-use restrictions: no background location
        // permission is requested. Offer a visible restart reminder instead.
        if (Build.VERSION.SDK_INT == 29 && NetworkPrerequisites.read(context).complete) {
            try {
                // Avoid the mandatory promotion deadline on a refused start.
                // Background regular-service start may be denied: fall back to
                // the existing explicit restart reminder.
                context.startService(Intent(context, TangRecoveryService::class.java)
                    .setAction(TangRecoveryService.AUTOMATIC))
                return
            } catch (_: Exception) { }
        }
        try {
            val manager = requireNotNull(context.getSystemService(NotificationManager::class.java))
            if (!manager.areNotificationsEnabled()) return
            val channel = "tangkey-restart"
            manager.createNotificationChannel(NotificationChannel(channel, "Recovery restart",
                NotificationManager.IMPORTANCE_DEFAULT))
            val open = PendingIntent.getActivity(context, 0, Intent(context, MainActivity::class.java),
                PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
            manager.notify(9092, Notification.Builder(context, channel)
                .setSmallIcon(android.R.drawable.ic_lock_lock)
                .setContentTitle("TangKey recovery is disabled after restart")
                .setContentText("Open TangKey to explicitly enable recovery on trusted Wi-Fi.")
                .setContentIntent(open).setAutoCancel(true).build())
        } catch (_: Exception) { }
    }
}
