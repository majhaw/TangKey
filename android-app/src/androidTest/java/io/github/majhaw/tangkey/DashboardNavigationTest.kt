// SPDX-License-Identifier: GPL-3.0-only
package io.github.majhaw.tangkey

import android.content.Intent
import android.view.WindowManager
import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.performKeyInput
import androidx.compose.ui.unit.dp
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.assertIsOff
import androidx.compose.ui.test.assertIsOn
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isSelected
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.click
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.performScrollTo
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

    @Test fun threeDestinationsNavigateWithoutStartingRecovery() {
        compose.onNodeWithText("Recovery overview").assertIsDisplayed()
        compose.onNodeWithText("Home").assertIsSelected()
        assertRecoveryInactive()
        compose.onNodeWithText("Setup guide").assertIsDisplayed().performClick()
        compose.onNodeWithText("Set up TangKey").assertIsDisplayed()
        compose.onNodeWithText("Close").assertIsDisplayed().performClick()
        compose.onNodeWithText("Set up TangKey").assertDoesNotExist()
        assertRecoveryInactive()
        compose.onNodeWithText("Keys").assertDoesNotExist()
        navigate("Settings", "Network readiness")
        navigate("Activity", "Recovery activity")
        navigate("Home", "Recovery overview")
    }

    private fun assertSettingsTargetTop(anchor: String, label: String) {
        // Unclipped bounds prevent a partially hidden control from falsely
        // passing the top-alignment assertion.
        var lastGeometry = "Not measured"
        try {
            compose.waitUntil(5_000) {
                try {
                    val top = compose.onNodeWithTag("settings-scroll-viewport").getUnclippedBoundsInRoot().top.value
                    val target = compose.onNodeWithTag("settings-anchor-$anchor").getUnclippedBoundsInRoot().top.value
                    val control = compose.onNodeWithText(label).getUnclippedBoundsInRoot().top.value
                    // A Material button may reserve its ordinary minimum touch
                    // target padding. The layout anchor itself must still align.
                    val controlTolerance = if (anchor == "IDENTITY" || anchor == "BACKUP") 8f else 2f
                    lastGeometry = "viewport=$top anchor=$target control=$control delta=${target - top}dp"
                    val restoring = runCatching {
                        compose.onNodeWithTag("settings-restoring", useUnmergedTree = true).assertDoesNotExist()
                    }.isSuccess
                    restoring && kotlin.math.abs(top - target) <= 2f &&
                        control >= top - 2f && control <= top + controlTolerance
                } catch (e: AssertionError) {
                    lastGeometry = "Missing anchor or viewport"
                    false
                }
            }
        } catch (e: androidx.compose.ui.test.ComposeTimeoutException) {
            throw AssertionError("Settings anchor $anchor did not align: $lastGeometry", e)
        }
        compose.onNodeWithText(label).assertIsDisplayed()
    }

    private fun awaitGuideRestored() {
        compose.waitUntil(5_000) {
            runCatching {
                compose.onNodeWithText("Set up TangKey").assertIsDisplayed()
                compose.onNodeWithTag("guide-restoring", useUnmergedTree = true).assertDoesNotExist()
            }.isSuccess
        }
    }

    @Test fun guideCategoryReturnsWithAndroidBack() {
        compose.onNodeWithText("Setup guide").performClick()
        awaitGuideRestored()
        compose.onNodeWithText("Advanced key management").performScrollTo().performClick()
        compose.onNodeWithText("Settings").assertIsSelected()
        assertSettingsTargetTop("IDENTITY", "Advanced key management")
        compose.activityRule.scenario.onActivity { it.onBackPressedDispatcher.onBackPressed() }
        awaitGuideRestored()
        val backup = compose.onNodeWithText("Open backup settings").performScrollTo()
        val previousBackupTop = backup.getUnclippedBoundsInRoot().top.value
        backup.performClick()
        compose.onNodeWithText("Backup & restore").assertIsDisplayed()
        compose.onNodeWithText("Export identity").assertIsDisplayed()
        compose.onNodeWithText("Settings").assertDoesNotExist()
        compose.activityRule.scenario.onActivity { it.onBackPressedDispatcher.onBackPressed() }
        awaitGuideRestored()
        compose.waitUntil(5_000) {
            runCatching {
                val restored = compose.onNodeWithText("Open backup settings").getUnclippedBoundsInRoot().top.value
                kotlin.math.abs(restored - previousBackupTop) <= 2f
            }.getOrDefault(false)
        }
        compose.onNodeWithText("Review Android permissions").performScrollTo().performClick()
        assertSettingsTargetTop("PERMISSIONS", "Network readiness")
        compose.activityRule.scenario.onActivity { it.onBackPressedDispatcher.onBackPressed() }
        awaitGuideRestored()
        compose.onNodeWithText("Network settings").performScrollTo().performClick()
        compose.onNodeWithText("Settings").assertIsSelected()
        assertSettingsTargetTop("NETWORK", "Network settings")
        compose.activityRule.scenario.onActivity { it.onBackPressedDispatcher.onBackPressed() }
        awaitGuideRestored()
        compose.onNodeWithText("Close").performClick()
        assertRecoveryInactive()
    }

    // SharedPreferences can expose the new value while the IO coroutine
    // has not yet returned to the main thread to publish the Compose state.
    // Wait for BOTH observations, not for a delay or another click.
    private fun awaitAppearance(context: android.content.Context, mode: AppearanceMode) {
        compose.waitUntil(5_000) {
            AppearancePreferences.read(context) == mode &&
                compose.onAllNodes(hasText(mode.label) and isSelected()).fetchSemanticsNodes().size == 1
        }
        compose.onNodeWithText(mode.label).assertIsSelected()
        assertEquals(mode, AppearancePreferences.read(context))
        assertRecoveryInactive()
    }

    @Test fun appearanceSelectionPersistsWithoutChangingRecovery() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val original = AppearancePreferences.read(context)
        try {
            compose.onNodeWithText("Settings").performClick()
            for (mode in listOf(AppearanceMode.DARK, AppearanceMode.LIGHT, AppearanceMode.SYSTEM)) {
                compose.onNodeWithText(mode.label).performScrollTo().performClick()
                awaitAppearance(context, mode)
            }
            compose.onNodeWithText("Dark").performScrollTo().performClick()
            awaitAppearance(context, AppearanceMode.DARK)
            compose.activityRule.scenario.recreate()
            compose.onNodeWithText("Dark").performScrollTo()
            awaitAppearance(context, AppearanceMode.DARK)
            assertFalse(AppearanceMode.LIGHT.isDark(true))
            assertTrue(AppearanceMode.DARK.isDark(false))
            assertTrue(AppearanceMode.SYSTEM.isDark(true))
            assertFalse(AppearanceMode.SYSTEM.isDark(false))
        } finally {
            assertTrue(AppearancePreferences.save(context, original))
        }
    }

    @Test fun recoveryNotificationActionIsUniqueAndRoutesDeniedPermissionToSettings() {
        compose.onNodeWithText("Settings").performClick()
        val allow = "Allow recovery notifications"
        val manage = "Manage recovery notifications"
        val matcher = hasText(allow) or hasText(manage)
        compose.waitUntil(5_000) { compose.onAllNodes(matcher).fetchSemanticsNodes().size == 1 }
        assertEquals(1, compose.onAllNodes(matcher).fetchSemanticsNodes().size)
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val before = RecoveryNotifications.requestAttempted(context)
        try {
            RecoveryNotifications.rememberRequest(context, true)
            assertTrue(RecoveryNotifications.requestAttempted(context))
            RecoveryNotifications.rememberRequest(context, false)
            assertFalse(RecoveryNotifications.requestAttempted(context))
        } finally { RecoveryNotifications.rememberRequest(context, before) }
        for (state in RecoveryNotificationState.entries) {
            assertEquals(if (state == RecoveryNotificationState.AVAILABLE) manage else allow,
                RecoveryNotifications.actionLabel(state))
            assertEquals(state == RecoveryNotificationState.PERMISSION_REQUIRED,
                RecoveryNotifications.requestPermissionFirst(state, 36, false))
            assertFalse(RecoveryNotifications.requestPermissionFirst(state, 36, true))
            assertFalse(RecoveryNotifications.requestPermissionFirst(state, 29, false))
        }
        assertRecoveryInactive()
    }

    @Test fun aboutShowsInstalledVersionAndBuildProvenance() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val build = requireNotNull(BuildProvenance.read(context))
        val report = aboutReport(context)
        assertTrue(report.contains("Package: " + context.packageName))
        assertTrue(report.contains("Variant: Debug"))
        assertTrue(report.contains("Native provider: OpenSSL"))
        assertTrue(report.contains("Build ID: " + build.buildId))
        assertTrue(report.contains("Source tree: " + build.sourceTree))
        assertTrue(report.contains("Checkout commit: " + build.checkoutCommit))
        @Suppress("DEPRECATION")
        val installed = context.packageManager.getPackageInfo(context.packageName, 0)
        assertTrue(report.contains("TangKey ${installed.versionName} (version code ${installed.longVersionCode})"))
        if (build.buildId.startsWith("github:")) {
            assertTrue(installed.longVersionCode > 900)
            assertTrue(installed.versionName?.endsWith(".${installed.longVersionCode}-debug") == true)
            assertTrue(report.contains("Build number: ${installed.longVersionCode}"))
        }
        compose.onNodeWithText("Settings").performClick()
        compose.onNodeWithText("About TangKey").performScrollTo().assertIsDisplayed()
        compose.onNodeWithText("Copy build information").performScrollTo().assertIsDisplayed().assertIsEnabled().performClick()
        compose.onNodeWithText("Build information copied.").performScrollTo().assertIsDisplayed()
        // The sanitized journal has its own explicit export, even with privacy off.
        val journal = io.github.majhaw.tangkey.security.DebugActivityJournal.journal
        try {
            journal.record(io.github.majhaw.tangkey.security.LocalActivityJournal.Kind.IDENTITY_REFRESH,
                io.github.majhaw.tangkey.security.LocalActivityJournal.Outcome.AVAILABLE)
            compose.onNodeWithText("Activity").performClick()
            compose.onNodeWithText("Copy diagnostic report").performScrollTo().assertIsEnabled().performClick()
            compose.onNodeWithText("Sanitized report copied.").performScrollTo().assertIsDisplayed()
        } finally { journal.clear() }
        assertRecoveryInactive()
    }

    @Test fun providerSelfCheckIsExplicitAndRefusesExistingRecoveryReservation() {
        val lease = requireNotNull(io.github.majhaw.tangkey.security.RecoveryServiceInterlock.reserve())
        try {
            compose.onNodeWithText("Settings").performClick()
            compose.onNodeWithText("Cryptographic provider self-check").performScrollTo().assertIsDisplayed()
            compose.onNodeWithText("Copy provider report").assertDoesNotExist()
            compose.onNodeWithText("Run provider self-check").performScrollTo().performClick()
            val busy = "Provider self-check: BUSY"
            compose.waitUntil(5_000) {
                compose.onAllNodesWithText(busy, substring = true).fetchSemanticsNodes().size == 1
            }
            compose.onNodeWithText("Copy provider report").performScrollTo().assertIsDisplayed().assertIsEnabled().performClick()
            compose.onNodeWithText("Provider report copied.").performScrollTo().assertIsDisplayed()
            assertNull(io.github.majhaw.tangkey.security.RecoveryServiceInterlock.reserve())
            assertRecoveryInactive()
        } finally { lease.close() }
        requireNotNull(io.github.majhaw.tangkey.security.RecoveryServiceInterlock.reserve()).close()
    }

    @Test fun publicKeyManagementMenuIsSeparateAndContainsOnlyStaticActions() {
        compose.onNodeWithText("Settings").performClick()
        compose.onNodeWithText("Advanced key management").performScrollTo().performClick()
        compose.waitUntil(5_000) {
            compose.onAllNodesWithText("Checking identity...").fetchSemanticsNodes().isEmpty() &&
                compose.onAllNodesWithText("Checking settings...").fetchSemanticsNodes().isEmpty()
        }
        val opening = compose.onNodeWithText("Open secure key management").performScrollTo()
        val previousTop = compose.onNodeWithTag("settings-anchor-ADVANCED_MENU").getUnclippedBoundsInRoot().top.value
        opening.performClick()
        compose.onNodeWithText("Advanced key management").assertIsDisplayed()
        for (action in KeyManagementAction.entries.filter { it !in setOf(KeyManagementAction.EXPORT, KeyManagementAction.VERIFY, KeyManagementAction.RESTORE) }) {
            compose.onNodeWithText(action.label).performScrollTo().assertIsDisplayed()
        }
        compose.onNodeWithText("Cryptographic identity").assertDoesNotExist()
        compose.onNodeWithText("Export to Clipboard").assertDoesNotExist()
        compose.onNodeWithText("Recovery credential").assertDoesNotExist()
        compose.activityRule.scenario.onActivity {
            assertTrue(it.window.attributes.flags and WindowManager.LayoutParams.FLAG_SECURE != 0)
        }
        // Each advanced child returns to its parent, not the dashboard.
        for (action in listOf(KeyManagementAction.PROMOTE, KeyManagementAction.RETIRE, KeyManagementAction.DELETE_IDENTITY)) {
            visitNative(action.label, SecureIdentityActivity::class.java)
            compose.onNodeWithText("Advanced key management").assertIsDisplayed()
            compose.onNodeWithText("Settings").assertDoesNotExist()
        }
        compose.onNodeWithText("Close").performScrollTo().performClick()
        compose.onNodeWithText("Settings").assertIsSelected()
        compose.waitUntil(5_000) {
            runCatching {
                val restored = compose.onNodeWithTag("settings-anchor-ADVANCED_MENU").getUnclippedBoundsInRoot().top.value
                kotlin.math.abs(restored - previousTop) <= 2f
            }.getOrDefault(false)
        }
        compose.onNodeWithText("Open secure key management").assertIsDisplayed()
        assertRecoveryInactive()
    }

    @Test fun keyMenuDisablesOnlyMutationsWhileRecoveryLeaseIsHeld() {
        compose.onNodeWithText("Home").performClick()
        compose.onNodeWithText("Backup & restore").assertDoesNotExist()
        compose.onNodeWithText("Settings").performClick()
        compose.onNodeWithText("Backup & restore").performScrollTo().performClick()
        val actions = listOf(KeyManagementAction.EXPORT, KeyManagementAction.VERIFY, KeyManagementAction.RESTORE)
        val lease = requireNotNull(io.github.majhaw.tangkey.security.RecoveryServiceInterlock.reserve())
        try {
            compose.onNodeWithText("Stop Recovery before modifying the identity.").assertIsDisplayed()
            for (action in actions) {
                val node = compose.onNodeWithText(action.label).performScrollTo()
                if (action.mutation) node.assertIsNotEnabled() else node.assertIsEnabled()
            }
        } finally { lease.close() }
        for (action in actions)
            compose.onNodeWithText(action.label).performScrollTo().assertIsEnabled()
        compose.onNodeWithText("Close").performScrollTo().performClick()
        assertRecoveryInactive()
    }

    @Test fun advancedMutationsRemainDisabledUntilRecoveryLeaseReleased() {
        compose.onNodeWithText("Settings").performClick()
        compose.onNodeWithText("Advanced key management").performScrollTo().performClick()
        compose.onNodeWithText("Open secure key management").performScrollTo().performClick()
        val actions = listOf(KeyManagementAction.ROTATE, KeyManagementAction.PROMOTE,
            KeyManagementAction.RETIRE, KeyManagementAction.DELETE_IDENTITY)
        val lease = requireNotNull(io.github.majhaw.tangkey.security.RecoveryServiceInterlock.reserve())
        try {
            compose.onNodeWithText("Stop Recovery before modifying the identity.").assertIsDisplayed()
            actions.forEach { compose.onNodeWithText(it.label).performScrollTo().assertIsNotEnabled() }
        } finally { lease.close() }
        actions.forEach { compose.onNodeWithText(it.label).performScrollTo().assertIsEnabled() }
        compose.onNodeWithText("Close").performScrollTo().performClick()
        assertRecoveryInactive()
    }

    @Test fun firstUseOffersRestoreWithoutAutomaticallyGeneratingDuringRead() {
        val app = InstrumentationRegistry.getInstrumentation().targetContext
        val store = io.github.majhaw.tangkey.security.AndroidIdentityStore(app)
        val before = store.state()
        if (store.startupState() == io.github.majhaw.tangkey.security.IdentityStartup.FRESH) {
            compose.waitUntil(5_000) {
                compose.onAllNodesWithText("First-time setup").fetchSemanticsNodes().size == 1
            }
            compose.onNodeWithText("Create new identity").performScrollTo().assertIsDisplayed()
            visitNative("Import or restore an identity", SecureRestoreActivity::class.java)
        }
        compose.onNodeWithText("Backup & restore").assertDoesNotExist()
        compose.onNodeWithText("Settings").performClick()
        compose.onNodeWithText("Backup & restore").performScrollTo().assertIsDisplayed()
        for (status in listOf("Backup verified", "Backup not verified", "Backup exported", "Backup outdated"))
            compose.onNodeWithText(status).assertDoesNotExist()
        assertEquals(before, store.state())
        assertRecoveryInactive()
    }

    @Test fun secureIdentityActivitiesProtectWindowWithoutMutation() {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val context = instrumentation.targetContext
        for (type in listOf(SecureBackupActivity::class.java, SecureRestoreActivity::class.java, SecureIdentityActivity::class.java)) {
            val activity = instrumentation.startActivitySync(Intent(context, type)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
            try {
                instrumentation.runOnMainSync {
                    assertTrue(activity.window.attributes.flags and WindowManager.LayoutParams.FLAG_SECURE != 0)
                    if (android.os.Build.VERSION.SDK_INT >= 30) {
                        val content = activity.findViewById<android.view.ViewGroup>(android.R.id.content)
                        val scroll = content.getChildAt(0) as android.widget.ScrollView
                        val bars = android.view.WindowInsets.Type.systemBars()
                        val ime = android.view.WindowInsets.Type.ime()
                        val synthetic = android.view.WindowInsets.Builder()
                            .setInsets(bars, android.graphics.Insets.of(0, 40, 0, 24))
                            .setVisible(bars, true)
                            .setInsets(ime, android.graphics.Insets.of(0, 0, 0, 280))
                            .setVisible(ime, true).build()
                        repeat(2) { scroll.dispatchApplyWindowInsets(synthetic) }
                        assertEquals(40, scroll.paddingTop)
                        assertEquals(280, scroll.paddingBottom)
                    }
                }
            } finally {
                instrumentation.runOnMainSync { activity.finish() }
            }
        }
    }

    @Test fun vpnControlsRequireConfiguredProfileAndDoNotStartService() {
        if (android.os.Build.VERSION.SDK_INT < 33) {
            compose.onNodeWithText("VPN automatic").assertDoesNotExist()
            assertRecoveryInactive()
            return
        }
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val stored = io.github.majhaw.tangkey.security.AndroidSettingsStore(context).load()
        assertNull((stored as? io.github.majhaw.tangkey.security.SettingsState.Ready)?.settings?.vpnProfile)
        val identity = io.github.majhaw.tangkey.security.IdentityPanelActions.forContext(context).refresh()
        val vpn = compose.onNodeWithText("VPN automatic").performScrollTo()
        if (identity is io.github.majhaw.tangkey.security.IdentityState.Ready) {
            vpn.performClick()
            compose.waitUntil(5_000) {
                compose.onAllNodesWithText("Configure a VPN profile and grant required network permissions in Settings.").fetchSemanticsNodes().isNotEmpty()
            }
        } else vpn.assertIsNotEnabled()
        compose.onNodeWithText("Confirm current VPN session").assertDoesNotExist()
        assertRecoveryInactive()
    }

    /** Actual activity-result route, not a mock navigation state. No secrets
     * are entered and no identity changes are authorized by this helper.
     */
    private fun visitNative(label: String, type: Class<out android.app.Activity>) {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val monitor = instrumentation.addMonitor(type.name, null, false)
        try {
            compose.onNodeWithText(label).performScrollTo().performClick()
            val activity = requireNotNull(instrumentation.waitForMonitorWithTimeout(monitor, 10_000))
            instrumentation.runOnMainSync {
                @Suppress("DEPRECATION")
                activity.onBackPressed()
            }
            instrumentation.waitForIdleSync()
        } finally { instrumentation.removeMonitor(monitor) }
    }

    @Test fun backupChildrenReturnToParentAndSettingsKeepsBackupAnchor() {
        compose.onNodeWithText("Settings").performClick()
        compose.waitUntil(5_000) {
            compose.onAllNodesWithText("Checking settings...").fetchSemanticsNodes().isEmpty()
        }
        val opening = compose.onNodeWithText("Backup & restore").performScrollTo()
        val previousTop = compose.onNodeWithTag("settings-anchor-BACKUP").getUnclippedBoundsInRoot().top.value
        opening.performClick()
        visitNative(KeyManagementAction.EXPORT.label, SecureBackupActivity::class.java)
        compose.onNodeWithText("Backup & restore").assertIsDisplayed()
        visitNative(KeyManagementAction.VERIFY.label, SecureRestoreActivity::class.java)
        compose.onNodeWithText("Backup & restore").assertIsDisplayed()
        visitNative(KeyManagementAction.RESTORE.label, SecureRestoreActivity::class.java)
        compose.onNodeWithText("Backup & restore").assertIsDisplayed()
        compose.onNodeWithText("Close").performScrollTo().performClick()
        compose.onNodeWithText("Settings").assertIsSelected()
        compose.waitUntil(5_000) {
            runCatching {
                val restored = compose.onNodeWithTag("settings-anchor-BACKUP").getUnclippedBoundsInRoot().top.value
                kotlin.math.abs(restored - previousTop) <= 2f
            }.getOrDefault(false)
        }
        compose.onNodeWithText("Backup & restore").assertIsDisplayed()
        assertRecoveryInactive()
    }

    @Test fun settingsAnchorGeometrySupportsTopAndPreservedOffsets() {
        assertEquals(850, settingsScrollTarget(1000, 150, 0))
        assertEquals(600, settingsScrollTarget(1000, 150, 250))
        assertEquals(0, settingsScrollTarget(100, 150, 0))
        assertEquals(150, settingsScrollTail(850, 500, 1200))
        assertEquals(0, settingsScrollTail(600, 500, 1200))
    }

    @Test fun textCopySharesVolatileScreenshotGrantAndRevocation() {
        compose.activityRule.scenario.onActivity { activity ->
            val text = NativePrivacyText(activity).apply { this.text = "Public test message" }
            val label = android.widget.Button(activity).apply { this.text = "Public test action" }
            ScreenshotPolicy.disable()
            ScreenshotPolicy.registerText(text)
            ScreenshotPolicy.registerControlLabel(label)
            var publications = 0
            try {
                assertFalse(text.isTextSelectable)
                assertFalse(label.isLongClickable)
                val paragraphs = android.widget.LinearLayout(activity)
                val first = appendNativePrivacyLine(paragraphs, "First sentence.", 8)
                assertSame(first, appendNativePrivacyLine(paragraphs, "Second paragraph.", 8))
                assertEquals("First sentence.\n\nSecond paragraph.", first.text.toString())
                val status = appendNativePrivacyLine(paragraphs, "Status", 8, standalone = true)
                val last = appendNativePrivacyLine(paragraphs, "Last paragraph.", 8)
                assertNotSame(status, last)
                assertEquals(3, paragraphs.childCount)
                assertFalse(first.isTextSelectable)
                assertFalse(publishInterfaceText("synthetic") { publications++ })
                assertEquals(0, publications)
                assertTrue(ScreenshotPolicy.approve(ScreenshotPolicy.begin(), true))
                assertTrue(text.isTextSelectable)
                assertTrue(first.isTextSelectable)
                assertTrue(label.isLongClickable)
                assertTrue(publishInterfaceText("synthetic") { publications++ })
                assertEquals(1, publications)
                ScreenshotPolicy.disable()
                assertFalse(text.isTextSelectable)
                assertFalse(label.isLongClickable)
                assertFalse(publishInterfaceText("synthetic") { publications++ })
                assertEquals(1, publications)
            } finally { ScreenshotPolicy.disable() }
        }
        // Exercise real touch dispatch with selection enabled, rather than
        // invoking only semantic click handlers. No key operation is launched.
        try {
            compose.activityRule.scenario.onActivity {
                assertTrue(ScreenshotPolicy.approve(ScreenshotPolicy.begin(), true))
            }
            compose.onNodeWithText("Settings").performTouchInput { click() }
            compose.onNodeWithText("Backup & restore").performScrollTo().performTouchInput { click() }
            compose.onNodeWithText("Backup & restore").assertIsDisplayed()
            compose.onNodeWithText("Close").performScrollTo().performTouchInput { click() }
            compose.onNodeWithText("Settings").assertIsSelected()
        } finally { compose.activityRule.scenario.onActivity { ScreenshotPolicy.disable() } }
        assertRecoveryInactive()
    }

    @OptIn(ExperimentalTestApi::class)
    @Test fun commonSelectionCopiesMultipleBlocksAndClearsOnOutsideTap() {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val clipboard = instrumentation.targetContext.getSystemService(android.content.ClipboardManager::class.java)
            ?: error("Clipboard unavailable")
        val sentinel = "RC5 synthetic selection sentinel"
        fun resetClipboard() = compose.runOnIdle {
            clipboard.setPrimaryClip(android.content.ClipData.newPlainText("Test", sentinel))
        }
        fun clipboardText(): String? {
            var value: String? = null
            compose.activityRule.scenario.onActivity {
                value = clipboard.primaryClip?.getItemAt(0)?.text?.toString()
            }
            return value
        }
        try {
            compose.activityRule.scenario.onActivity { activity ->
                ScreenshotPolicy.disable()
                assertTrue(ScreenshotPolicy.approve(ScreenshotPolicy.begin(), true))
                activity.setContent {
                    TangKeyTheme {
                        PrivacySelectionScope {
                            Column(Modifier.fillMaxWidth().padding(20.dp).testTag("selection-body")) {
                                PrivacyText("Alpha", modifier = Modifier.testTag("selection-first"))
                                PrivacyText("Beta", modifier = Modifier.testTag("selection-second"))
                                Spacer(Modifier.fillMaxWidth().height(64.dp).testTag("selection-empty"))
                            }
                        }
                    }
                }
            }
            val body = compose.onNodeWithTag("selection-body")
            fun selectBoth() {
                val origin = body.getUnclippedBoundsInRoot()
                val a = compose.onNodeWithTag("selection-first").getUnclippedBoundsInRoot()
                val b = compose.onNodeWithTag("selection-second").getUnclippedBoundsInRoot()
                val start = with(compose.density) {
                    Offset((a.left - origin.left + 4.dp).toPx(), ((a.top + a.bottom) / 2f - origin.top).toPx())
                }
                val end = with(compose.density) {
                    Offset((b.right - origin.left - 1.dp).toPx(), ((b.top + b.bottom) / 2f - origin.top).toPx())
                }
                body.performTouchInput {
                    down(start)
                    advanceEventTime(1000L)
                    moveTo(end)
                    up()
                }
            }
            fun copySelection() {
                body.performKeyInput {
                    keyDown(Key.CtrlLeft)
                    keyDown(Key.C)
                    keyUp(Key.C)
                    keyUp(Key.CtrlLeft)
                }
            }
            resetClipboard()
            selectBoth()
            copySelection()
            compose.waitUntil(5_000) {
                val value = clipboardText()
                value != null && value.contains("Alpha") && value.contains("Beta")
            }
            resetClipboard()
            selectBoth()
            compose.onNodeWithTag("selection-empty").performTouchInput { click() }
            copySelection()
            compose.waitForIdle()
            assertEquals(sentinel, clipboardText())
            selectBoth()
            compose.activityRule.scenario.onActivity { ScreenshotPolicy.disable() }
            copySelection()
            compose.waitForIdle()
            assertEquals(sentinel, clipboardText())
        } finally { compose.activityRule.scenario.onActivity { ScreenshotPolicy.disable() } }
    }

    @Test fun screenshotSessionGateAndActualWindowsAreFailClosedByDefault() {
        compose.onNodeWithText("Settings").performClick()
        compose.onNodeWithText("Allow screenshots and text copying").performScrollTo().assertIsDisplayed()
        compose.onNodeWithContentDescription("Allow screenshots and text copying").performScrollTo().assertIsOff()
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val context = instrumentation.targetContext
        try {
            compose.activityRule.scenario.onActivity { main ->
                val flag = WindowManager.LayoutParams.FLAG_SECURE
                assertTrue(main.window.attributes.flags and flag != 0)
                val stale = ScreenshotPolicy.begin()
                ScreenshotPolicy.disable()
                assertFalse(ScreenshotPolicy.approve(stale, true))
                val background = ScreenshotPolicy.begin()
                assertFalse(ScreenshotPolicy.approve(background, false))
                val refused = ScreenshotPolicy.begin()
                ScreenshotPolicy.reject(refused)
                assertFalse(ScreenshotPolicy.approve(refused, true))
                assertFalse(ScreenshotPolicy.allowed.value)
                assertTrue(ScreenshotPolicy.approve(ScreenshotPolicy.begin(), true))
                assertEquals(0, main.window.attributes.flags and flag)
            }
            compose.onNodeWithContentDescription("Allow screenshots and text copying").assertIsOn()
            compose.activityRule.scenario.recreate()
            compose.onNodeWithContentDescription("Allow screenshots and text copying").performScrollTo().assertIsOn()
            for (type in listOf(SecureBackupActivity::class.java, SecureRestoreActivity::class.java, SecureIdentityActivity::class.java)) {
                val child = instrumentation.startActivitySync(Intent(context, type).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
                try {
                    instrumentation.runOnMainSync {
                        val flag = WindowManager.LayoutParams.FLAG_SECURE
                        assertEquals(0, child.window.attributes.flags and flag)
                        ScreenshotPolicy.disable()
                        assertTrue(child.window.attributes.flags and flag != 0)
                        assertTrue(ScreenshotPolicy.approve(ScreenshotPolicy.begin(), true))
                    }
                } finally { instrumentation.runOnMainSync { child.finish() } }
            }
            compose.activityRule.scenario.onActivity { main ->
                ScreenshotPolicy.attach(main, newSession = true)
                assertFalse(ScreenshotPolicy.allowed.value)
                assertTrue(main.window.attributes.flags and WindowManager.LayoutParams.FLAG_SECURE != 0)
            }
        } finally { instrumentation.runOnMainSync { ScreenshotPolicy.disable() } }
        assertRecoveryInactive()
    }
}
