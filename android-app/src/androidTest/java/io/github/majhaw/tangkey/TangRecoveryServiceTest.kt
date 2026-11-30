// SPDX-License-Identifier: GPL-3.0-only
package io.github.majhaw.tangkey

import android.content.Intent
import android.os.SystemClock
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.*
import org.junit.Test

/** Actual Android started-service refusal, not a mock of onStartCommand.
 * Invalid duration is rejected before any identity, network or socket access. */
class TangRecoveryServiceTest {
    @Test fun invalidDurationCanBeRejectedRepeatedlyWithoutForegroundTimeout() {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val context = instrumentation.targetContext
        val activity = instrumentation.startActivitySync(Intent(context, MainActivity::class.java)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        val intent = Intent(context, TangRecoveryService::class.java)
            .setAction(TangRecoveryService.TEMPORARY)
            .putExtra(TangRecoveryService.DURATION, 0L)
        try {
            repeat(2) {
                instrumentation.runOnMainSync {
                    activity.startService(intent)
                    activity.startService(intent)
                }
                // Wait through Android's queued lifecycle callbacks before checking
                // the terminal result. STOPPING is not a restartable state.
                instrumentation.waitForIdleSync()
                val deadline = SystemClock.elapsedRealtime() + 10_000L
                while (TangRecoveryService.state.value != TangRecoveryService.State.FAILED &&
                    SystemClock.elapsedRealtime() < deadline) Thread.sleep(50)
                assertEquals(TangRecoveryService.State.FAILED, TangRecoveryService.state.value)
                assertEquals(RecoveryStopReason.INVALID_DURATION, TangRecoveryService.lastOutcome.value?.reason)
            }
        } finally {
            context.stopService(intent)
            instrumentation.runOnMainSync { activity.finish() }
        }
    }
}
