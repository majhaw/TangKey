// SPDX-License-Identifier: GPL-3.0-only
package io.github.majhaw.tangkey

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.os.SystemClock
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.*
import org.junit.Test

/** Actual Android started-service refusal, not a mock of onStartCommand.
 * The emulator must remain unprivileged and have no precise location grant. */
class TangRecoveryServiceTest {
    @Test fun notificationPolicyRequiresPermissionAppAndChannel() {
        val low = android.app.NotificationManager.IMPORTANCE_LOW
        val none = android.app.NotificationManager.IMPORTANCE_NONE
        assertEquals(RecoveryNotificationState.PERMISSION_REQUIRED, RecoveryNotifications.classify(false, true, low))
        assertEquals(RecoveryNotificationState.APP_BLOCKED, RecoveryNotifications.classify(true, false, low))
        assertEquals(RecoveryNotificationState.CHANNEL_BLOCKED, RecoveryNotifications.classify(true, true, none))
        assertEquals(RecoveryNotificationState.UNAVAILABLE, RecoveryNotifications.classify(true, true, null))
        assertEquals(RecoveryNotificationState.UNAVAILABLE, RecoveryNotifications.classify(true, true, -1))
        assertEquals(RecoveryNotificationState.AVAILABLE, RecoveryNotifications.classify(true, true, low))
    }

    @Test fun notificationSettingsTargetOnlyOwnPackageAndRecoveryChannel() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val app = RecoveryNotifications.settingsIntent(context, RecoveryNotificationState.PERMISSION_REQUIRED)
        assertEquals(android.provider.Settings.ACTION_APP_NOTIFICATION_SETTINGS, app.action)
        assertEquals(context.packageName, app.getStringExtra(android.provider.Settings.EXTRA_APP_PACKAGE))
        val channel = RecoveryNotifications.settingsIntent(context, RecoveryNotificationState.CHANNEL_BLOCKED)
        assertEquals(android.provider.Settings.ACTION_CHANNEL_NOTIFICATION_SETTINGS, channel.action)
        assertEquals(context.packageName, channel.getStringExtra(android.provider.Settings.EXTRA_APP_PACKAGE))
        assertEquals(RecoveryNotifications.CHANNEL, channel.getStringExtra(android.provider.Settings.EXTRA_CHANNEL_ID))
    }


    private fun assertRepeatedRefusal(action: String, reason: RecoveryStopReason, invalidDuration: Boolean) {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val context = instrumentation.targetContext
        val activity = instrumentation.startActivitySync(Intent(context, MainActivity::class.java)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        val intent = Intent(context, TangRecoveryService::class.java).setAction(action)
        if (invalidDuration) intent.putExtra(TangRecoveryService.DURATION, 0L)
        else if (action == TangRecoveryService.VPN_TEMPORARY) intent.putExtra(TangRecoveryService.DURATION, 1000L)
        try {
            repeat(2) {
                val previous = TangRecoveryService.lastOutcome.value
                instrumentation.runOnMainSync {
                    activity.startService(intent)
                    activity.startService(intent)
                }
                // An old FAILED state is not evidence that the next request ran.
                instrumentation.waitForIdleSync()
                val deadline = SystemClock.elapsedRealtime() + 10_000L
                while ((TangRecoveryService.state.value != TangRecoveryService.State.FAILED ||
                        TangRecoveryService.lastOutcome.value == null ||
                        TangRecoveryService.lastOutcome.value === previous) &&
                    SystemClock.elapsedRealtime() < deadline) Thread.sleep(50)
                val current = TangRecoveryService.lastOutcome.value
                assertNotNull(current)
                assertNotSame("Each attempt must publish a fresh terminal result", previous, current)
                assertEquals(TangRecoveryService.State.FAILED, TangRecoveryService.state.value)
                assertEquals(reason, current?.reason)
            }
            // Observe beyond the foreground promotion timeout implicated in
            // the original physical crash. No injected authorization or FGS.
            SystemClock.sleep(6_000)
            instrumentation.waitForIdleSync()
            assertEquals(TangRecoveryService.State.FAILED, TangRecoveryService.state.value)
            assertEquals(reason, TangRecoveryService.lastOutcome.value?.reason)
        } finally {
            context.stopService(intent)
            instrumentation.runOnMainSync { activity.finish() }
        }
    }

    @Test fun invalidDurationCanBeRejectedRepeatedlyWithoutForegroundTimeout() {
        assertRepeatedRefusal(TangRecoveryService.TEMPORARY, RecoveryStopReason.INVALID_DURATION, true)
    }

    @Test fun missingLocationCanBeRejectedRepeatedlyWithoutForegroundTimeout() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        assertEquals("Clean emulator must not grant location implicitly",
            PackageManager.PERMISSION_DENIED, context.checkSelfPermission(Manifest.permission.ACCESS_FINE_LOCATION))
        assertRepeatedRefusal(TangRecoveryService.AUTOMATIC, RecoveryStopReason.NETWORK_PERMISSIONS_MISSING, false)
    }

    @Test fun vpnAutomaticWithoutSessionTicketIsRejectedRepeatedly() {
        assertRepeatedRefusal(TangRecoveryService.VPN_AUTOMATIC, RecoveryStopReason.VPN_SESSION_REFUSED, false)
    }

    @Test fun vpnTemporaryWithoutSessionTicketIsRejectedRepeatedly() {
        assertRepeatedRefusal(TangRecoveryService.VPN_TEMPORARY, RecoveryStopReason.VPN_SESSION_REFUSED, false)
    }
}
