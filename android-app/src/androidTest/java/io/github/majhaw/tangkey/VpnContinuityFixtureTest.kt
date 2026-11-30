// SPDX-License-Identifier: GPL-3.0-only
package io.github.majhaw.tangkey

import android.accessibilityservice.AccessibilityServiceInfo
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.os.Build
import android.os.ParcelFileDescriptor
import android.os.SystemClock
import android.util.Log
import android.net.Network
import android.net.LinkProperties
import android.view.accessibility.AccessibilityNodeInfo
import androidx.test.platform.app.InstrumentationRegistry
import io.github.majhaw.tangkey.security.*
import java.net.Inet4Address
import java.net.InetAddress
import org.junit.Assert.*
import org.junit.Test

/** Separate invocation on a disposable API36 emulator after the clean suite. */
class VpnContinuityFixtureTest {
    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private val context = instrumentation.targetContext
    private val fixture = "io.github.majhaw.tangkey.vpnfixture"
    private val connectivity = requireNotNull(context.getSystemService(ConnectivityManager::class.java))

    private fun shell(command: String): String =
        ParcelFileDescriptor.AutoCloseInputStream(instrumentation.uiAutomation.executeShellCommand(command))
            .bufferedReader().use { it.readText() }

    private fun await(label: String, timeout: Long = 15_000, predicate: () -> Boolean) {
        val deadline = SystemClock.elapsedRealtime() + timeout
        while (SystemClock.elapsedRealtime() < deadline) {
            if (predicate()) return
            SystemClock.sleep(100)
        }
        assertTrue("Timed out: $label", predicate())
    }

    private fun hasVpn(): Boolean = connectivity.activeNetwork?.let {
        connectivity.getNetworkCapabilities(it)?.hasTransport(NetworkCapabilities.TRANSPORT_VPN)
    } == true

    private fun launch() {
        val output = shell("am start -W -n $fixture/.ConsentActivity")
        assertFalse(output, output.contains("Error:"))
    }

    private fun changeUnderlay(action: String) {
        require(action in setOf("NO_UNDERLAY", "RESTORE_UNDERLAY"))
        val output = shell("am start -W -a $fixture.$action -n $fixture/.ConsentActivity")
        assertFalse(output, output.contains("Error:"))
    }

    // NetworkCapabilities.getTransportTypes is not part of the public SDK.
    // Use the already qualified public projection, without hidden APIs.
    private fun transports(caps: NetworkCapabilities): Set<Int> = capabilityObservation(caps).transports

    private fun link(network: Network): LinkProperties =
        requireNotNull(connectivity.getLinkProperties(network))

    private fun consent() {
        val automation = instrumentation.uiAutomation
        val info = automation.serviceInfo
        info.flags = info.flags or AccessibilityServiceInfo.FLAG_REPORT_VIEW_IDS
        automation.serviceInfo = info
        await("official fixture VPN consent dialog") {
            val root = automation.rootInActiveWindow ?: return@await false
            if (root.packageName?.toString() != "com.android.vpndialogs" ||
                root.findAccessibilityNodeInfosByText("TangKey CI VPN fixture").isEmpty())
                return@await false
            val button = (root.findAccessibilityNodeInfosByViewId("android:id/button1") +
                root.findAccessibilityNodeInfosByViewId("com.android.vpndialogs:id/button_start_vpn"))
                .firstOrNull { it.isEnabled && it.isClickable } ?: return@await false
            button.performAction(AccessibilityNodeInfo.ACTION_CLICK)
        }
    }

    @Test fun independentMembershipObservesRealVpnLossWithoutRevivingConsent() {
        // Never start or approve a VPN on an ordinary Android device.
        assertEquals(36, Build.VERSION.SDK_INT)
        assertTrue(Build.HARDWARE in setOf("ranchu", "goldfish"))
        assertEquals("io.github.majhaw.tangkey.debug", context.packageName)
        assertFalse("Expected clean emulator before fixture", hasVpn())
        val local = InetAddress.getByAddress(byteArrayOf(10,77,0,2)) as Inet4Address
        val peer = InetAddress.getByAddress(byteArrayOf(10,77,0,1)) as Inet4Address
        try {
            launch()
            consent()
            await("fixture is the applicable VPN") { hasVpn() }
            AndroidVpnMonitor(context, VpnProfile(local, setOf(peer))).use { monitor ->
                assertTrue(monitor.start())
                var selected: VpnSessionGate.Review? = null
                // Initial callback delivery may be incomplete. No grant has
                // been issued; allow a bounded review readiness window only.
                await("complete default and passive VPN observations") {
                    selected = monitor.review()
                    selected != null &&
                        monitor.continuityObservation() == VpnContinuityObservation.OBSERVED_MATCH
                }
                val session = requireNotNull(monitor.confirm(requireNotNull(selected)))
                assertTrue("Initial strict authorization", monitor.current(session))
                val original = requireNotNull(connectivity.activeNetwork)
                val originalLink = link(original)
                val originalCaps = requireNotNull(connectivity.getNetworkCapabilities(original))
                assertTrue("Fixture must have an initial underlying transport",
                    transports(originalCaps).any { it != NetworkCapabilities.TRANSPORT_VPN })

                // An unchanged handle + VPN membership do not prove that the
                // tunnel has an upstream connection. Real Android mutation,
                // no HTTP, no packets forwarded by the fixture.
                changeUnderlay("NO_UNDERLAY")
                await("same VPN handle with no underlying transport") {
                    connectivity.activeNetwork == original &&
                        connectivity.getNetworkCapabilities(original)?.let(::transports) ==
                        setOf(NetworkCapabilities.TRANSPORT_VPN)
                }
                val noUnderlay = requireNotNull(connectivity.getNetworkCapabilities(original))
                assertNotEquals(originalCaps, noUnderlay)
                val noUnderlayLink = link(original)
                assertEquals(originalLink.interfaceName, noUnderlayLink.interfaceName)
                assertEquals(originalLink.linkAddresses.toSet(), noUnderlayLink.linkAddresses.toSet())
                assertEquals(originalLink.routes.toSet(), noUnderlayLink.routes.toSet())
                await("strict denial despite unchanged tunnel endpoint") { !monitor.current(session) }
                assertEquals("Passive request membership can remain despite missing upstream",
                    VpnContinuityObservation.OBSERVED_MATCH, monitor.continuityObservation())
                Log.i("TangKeyVpnFixtureTest", "UNDERLAY_REMOVED same_handle=true same_link=true " +
                    "strict=DENIED witness=${monitor.continuityObservation().name} " +
                    "reason=${monitor.observationEnd()?.name ?: "none"}")

                changeUnderlay("RESTORE_UNDERLAY")
                await("same VPN handle with restored underlying transport") {
                    connectivity.activeNetwork == original &&
                        connectivity.getNetworkCapabilities(original)?.let(::transports)?.any {
                            it != NetworkCapabilities.TRANSPORT_VPN
                        } == true
                }
                assertFalse("Restoring underlying connectivity must not revive a strict grant",
                    monitor.current(session))
                Log.i("TangKeyVpnFixtureTest", "UNDERLAY_RESTORED same_handle=true old_grant=DENIED")
                // Explicit fresh review, not automatic resurrection, for the
                // existing positive loss/recreate scenario.
                selected = null
                await("complete observations after underlying restoration") {
                    selected = monitor.review()
                    selected != null &&
                        monitor.continuityObservation() == VpnContinuityObservation.OBSERVED_MATCH
                }
                val renewed = requireNotNull(monitor.confirm(requireNotNull(selected)))
                assertTrue("Fresh reviewed authorization", monitor.current(renewed))
                assertFalse(monitor.current(session))
                shell("am force-stop $fixture")
                await("VPN removed") { !hasVpn() }
                await("passive loss event") {
                    monitor.continuityObservation() in setOf(VpnContinuityObservation.LOST_MATCH,
                        VpnContinuityObservation.BLOCKED, VpnContinuityObservation.INELIGIBLE)
                }
                assertFalse(monitor.current(renewed))
                // Same fixture configuration, no new TangKey review/consent.
                launch()
                await("fixture VPN recreated") { hasVpn() }
                assertFalse("Old session must never revive", monitor.current(renewed))
                assertFalse(monitor.current(session))
                assertNotEquals(VpnContinuityObservation.OBSERVED_MATCH, monitor.continuityObservation())
            }
        } finally {
            shell("am force-stop $fixture")
            await("fixture teardown") { !hasVpn() }
        }
    }
}
