// SPDX-License-Identifier: GPL-3.0-only
package io.github.majhaw.tangkey

import android.content.Intent
import android.os.SystemClock
import android.view.WindowManager
import android.view.accessibility.AccessibilityNodeInfo
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.*
import org.junit.Test

class DashboardNavigationTest {
    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private fun awaitText(text: String, click: Boolean = false) {
        val deadline = SystemClock.elapsedRealtime() + 8_000L
        do {
            instrumentation.waitForIdleSync()
            val nodes = instrumentation.uiAutomation.rootInActiveWindow
                ?.findAccessibilityNodeInfosByText(text).orEmpty()
            for (node in nodes) {
                if (node.text?.toString() != text && node.contentDescription?.toString() != text) continue
                if (!click) return
                var current: AccessibilityNodeInfo? = node
                while (current != null) {
                    if (current.isClickable && current.performAction(AccessibilityNodeInfo.ACTION_CLICK)) return
                    current = current.parent
                }
            }
            Thread.sleep(100)
        } while (SystemClock.elapsedRealtime() < deadline)
        fail("Accessible dashboard label unavailable: " + text)
    }

    @Test fun fourDestinationsNavigateWithoutStartingRecovery() {
        val context = instrumentation.targetContext
        val activity = instrumentation.startActivitySync(Intent(context, MainActivity::class.java)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        try {
            awaitText("Recovery overview")
            awaitText("Setup guide", true)
            awaitText("Set up TangKey")
            awaitText("Close", true)
            assertFalse(TangRecoveryService.state.value is TangRecoveryService.State.LISTENING)
            awaitText("Keys", true)
            awaitText("Cryptographic identity")
            awaitText("Settings", true)
            awaitText("Network readiness")
            awaitText("Activity", true)
            awaitText("Recovery activity")
            awaitText("Home", true)
            awaitText("Recovery overview")
            assertFalse(TangRecoveryService.state.value is TangRecoveryService.State.LISTENING)
        } finally {
            instrumentation.runOnMainSync { activity.finish() }
        }
    }

    @Test fun secureIdentityActivitiesProtectWindowWithoutMutation() {
        val context = instrumentation.targetContext
        for (type in listOf(SecureBackupActivity::class.java, SecureRestoreActivity::class.java)) {
            val activity = instrumentation.startActivitySync(Intent(context, type)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
            try {
                instrumentation.runOnMainSync {
                    assertTrue(activity.window.attributes.flags and WindowManager.LayoutParams.FLAG_SECURE != 0)
                }
            } finally {
                instrumentation.runOnMainSync { activity.finish() }
            }
        }
    }
}
