// SPDX-License-Identifier: GPL-3.0-only
package io.github.majhaw.tangkey

import android.content.Intent
import android.view.WindowManager
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test

class DashboardNavigationTest {
    // Use Compose's synchronized semantic tree of the actual MainActivity.
    // No mock content, hidden test navigation or fallback to an arbitrary click.
    @get:Rule
    val compose = createAndroidComposeRule<MainActivity>()

    private fun assertRecoveryInactive() {
        compose.runOnIdle {
            val state = TangRecoveryService.state.value
            assertTrue("Setup/navigation must not enable recovery",
                state == TangRecoveryService.State.STOPPED || state == TangRecoveryService.State.FAILED)
        }
    }

    private fun navigate(label: String, heading: String) {
        compose.onNodeWithText(label).assertIsDisplayed().performClick()
        compose.onNodeWithText(label).assertIsSelected()
        compose.onNodeWithText(heading).assertIsDisplayed()
        assertRecoveryInactive()
    }

    @Test fun fourDestinationsNavigateWithoutStartingRecovery() {
        compose.onNodeWithText("Recovery overview").assertIsDisplayed()
        compose.onNodeWithText("Home").assertIsSelected()
        assertRecoveryInactive()
        compose.onNodeWithText("Setup guide").assertIsDisplayed().performClick()
        compose.onNodeWithText("Set up TangKey").assertIsDisplayed()
        compose.onNodeWithText("Close").assertIsDisplayed().performClick()
        compose.onNodeWithText("Set up TangKey").assertDoesNotExist()
        assertRecoveryInactive()
        navigate("Keys", "Cryptographic identity")
        navigate("Settings", "Network readiness")
        navigate("Activity", "Recovery activity")
        navigate("Home", "Recovery overview")
    }

    @Test fun secureIdentityActivitiesProtectWindowWithoutMutation() {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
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
