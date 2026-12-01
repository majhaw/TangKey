// SPDX-License-Identifier: GPL-3.0-only
package io.github.majhaw.tangkey

import android.Manifest
import android.app.NotificationChannel
import android.app.NotificationManager
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.provider.Settings

internal enum class RecoveryNotificationState {
    AVAILABLE, PERMISSION_REQUIRED, APP_BLOCKED, CHANNEL_BLOCKED, UNAVAILABLE
}

/** One channel and one fail-closed availability policy for both settings and service. */
internal object RecoveryNotifications {
    const val CHANNEL = "tangkey-recovery"

    fun actionLabel(state: RecoveryNotificationState): String =
        if (state == RecoveryNotificationState.AVAILABLE) "Manage recovery notifications"
        else "Allow recovery notifications"

    fun requestPermissionFirst(state: RecoveryNotificationState, api: Int, alreadyRequested: Boolean): Boolean =
        api >= 33 && state == RecoveryNotificationState.PERMISSION_REQUIRED && !alreadyRequested

    // Navigation hint only. Actual permission/app/channel status is always read
    // from Android independently. Persist across tabs and process recreation.
    private const val UI_PREFS = "recovery_notification_ui"
    private const val ATTEMPTED = "permission_request_attempted"

    fun requestAttempted(context: Context): Boolean = try {
        context.getSharedPreferences(UI_PREFS, Context.MODE_PRIVATE).getBoolean(ATTEMPTED, false)
    } catch (_: Exception) { false }

    fun rememberRequest(context: Context, attempted: Boolean) {
        try {
            context.getSharedPreferences(UI_PREFS, Context.MODE_PRIVATE)
                .edit().putBoolean(ATTEMPTED, attempted).apply()
        } catch (_: Exception) { /* Session-local hint still permits settings access. */ }
    }

    fun ensureChannel(manager: NotificationManager) {
        if (manager.getNotificationChannel(CHANNEL) == null) {
            manager.createNotificationChannel(NotificationChannel(CHANNEL, "TangKey recovery service",
                NotificationManager.IMPORTANCE_LOW))
        }
    }

    fun classify(permissionGranted: Boolean, appEnabled: Boolean, channelImportance: Int?): RecoveryNotificationState =
        when {
            !permissionGranted -> RecoveryNotificationState.PERMISSION_REQUIRED
            !appEnabled -> RecoveryNotificationState.APP_BLOCKED
            channelImportance == null || channelImportance < NotificationManager.IMPORTANCE_NONE ->
                RecoveryNotificationState.UNAVAILABLE
            channelImportance == NotificationManager.IMPORTANCE_NONE -> RecoveryNotificationState.CHANNEL_BLOCKED
            else -> RecoveryNotificationState.AVAILABLE
        }

    fun state(context: Context, prepareChannel: Boolean = false): RecoveryNotificationState = try {
        val manager = requireNotNull(context.getSystemService(NotificationManager::class.java))
        if (prepareChannel) ensureChannel(manager)
        val granted = Build.VERSION.SDK_INT < 33 ||
            context.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED
        classify(granted, manager.areNotificationsEnabled(), manager.getNotificationChannel(CHANNEL)?.importance)
    } catch (_: Exception) { RecoveryNotificationState.UNAVAILABLE }

    fun settingsIntent(context: Context, state: RecoveryNotificationState): Intent =
        if (state == RecoveryNotificationState.CHANNEL_BLOCKED) {
            Intent(Settings.ACTION_CHANNEL_NOTIFICATION_SETTINGS)
                .putExtra(Settings.EXTRA_APP_PACKAGE, context.packageName)
                .putExtra(Settings.EXTRA_CHANNEL_ID, CHANNEL)
        } else {
            Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS)
                .putExtra(Settings.EXTRA_APP_PACKAGE, context.packageName)
        }
}
