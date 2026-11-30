// SPDX-License-Identifier: GPL-3.0-only
package io.github.majhaw.tangkey

import android.Manifest
import android.content.pm.PackageManager
import androidx.test.platform.app.InstrumentationRegistry
import io.github.majhaw.tangkey.security.AndroidNetworkMonitor
import io.github.majhaw.tangkey.security.RecoveryMode
import io.github.majhaw.tangkey.security.TrustConfiguration
import io.github.majhaw.tangkey.security.WifiProfile
import java.net.InetAddress
import org.junit.Assert.*
import org.junit.Test

class NetworkMonitorTest {
    private val context = InstrumentationRegistry.getInstrumentation().targetContext
    private val peer = InetAddress.getByAddress(byteArrayOf(192.toByte(), 168.toByte(), 7, 20))
    private fun configure(monitor: AndroidNetworkMonitor) {
        monitor.policy.configure(TrustConfiguration(setOf(WifiProfile.of("Test", "10:22:33:44:55:66"))))
        monitor.policy.selectMode(RecoveryMode.AUTOMATIC)
    }

    @Test fun unstartedMonitorCannotAuthorize() {
        AndroidNetworkMonitor(context).use { monitor ->
            configure(monitor)
            assertNull(monitor.policy.bindingAddress())
            assertNull(monitor.policy.authorize(peer))
        }
    }

    @Test fun missingLocationPermissionPreventsStart() {
        assertEquals(PackageManager.PERMISSION_DENIED, context.checkSelfPermission(Manifest.permission.ACCESS_FINE_LOCATION))
        AndroidNetworkMonitor(context).use { monitor ->
            configure(monitor)
            assertFalse(monitor.start())
            assertNull(monitor.policy.authorize(peer))
        }
    }

    @Test fun closedMonitorCannotRestartOrAuthorize() {
        AndroidNetworkMonitor(context).use { monitor ->
            monitor.close()
            configure(monitor)
            assertFalse(monitor.start())
            assertNull(monitor.policy.bindingAddress())
            assertNull(monitor.policy.authorize(peer))
        }
    }

    @Test fun vpnUnstartedAndClosedMonitorDeny() {
        val local = InetAddress.getByAddress(byteArrayOf(10, 8, 0, 2)) as java.net.Inet4Address
        val profile = io.github.majhaw.tangkey.security.VpnProfile(local, setOf(peer as java.net.Inet4Address))
        io.github.majhaw.tangkey.security.AndroidVpnMonitor(context, profile).use { monitor ->
            assertNull(monitor.review())
            monitor.close()
            assertFalse(monitor.start())
            assertNull(monitor.review())
        }
    }

    @Test fun cleanEmulatorCannotReviewVpn() {
        val connectivity = requireNotNull(context.getSystemService(android.net.ConnectivityManager::class.java))
        val active = connectivity.activeNetwork
        assertFalse("No VPN is injected for instrumentation",
            active?.let { connectivity.getNetworkCapabilities(it)?.hasTransport(android.net.NetworkCapabilities.TRANSPORT_VPN) } == true)
        val local = InetAddress.getByAddress(byteArrayOf(10, 8, 0, 2)) as java.net.Inet4Address
        val profile = io.github.majhaw.tangkey.security.VpnProfile(local, setOf(peer as java.net.Inet4Address))
        io.github.majhaw.tangkey.security.AndroidVpnMonitor(context, profile).use { monitor ->
            assertEquals(android.os.Build.VERSION.SDK_INT >= 33 && android.os.Build.VERSION.SDK_INT < 37, monitor.start())
            androidx.test.platform.app.InstrumentationRegistry.getInstrumentation().waitForIdleSync()
            assertNull(monitor.review())
        }
    }

    @Test fun vpnDiagnosticDoesNotAuthorizeOrExposeNetworkValues() {
        val local = InetAddress.getByAddress(byteArrayOf(10, 8, 0, 2)) as java.net.Inet4Address
        val profile = io.github.majhaw.tangkey.security.VpnProfile(local, setOf(peer as java.net.Inet4Address))
        io.github.majhaw.tangkey.security.AndroidVpnMonitor(context, profile).use { monitor ->
            assertNull(monitor.observationEnd())
            assertNull(monitor.review())
            // The unstarted gate has no evidence, so no successful review or session.
            monitor.close()
            assertFalse(monitor.start())
            assertNull(monitor.review())
        }
        val category = io.github.majhaw.tangkey.security.VpnObservationEnd.LIVE_CAPABILITIES_WITH_METRIC_CHANGE
        val outcome = RecoveryOutcome(RecoveryStopReason.VPN_SESSION_ENDED, vpnObservation = category)
        assertTrue(outcome.detail.contains(category.name))
        assertFalse(outcome.detail.contains(local.hostAddress.orEmpty()))
        assertFalse(outcome.detail.contains(peer.hostAddress.orEmpty()))
    }

    @Test fun publicVpnCapabilityProjectionHandlesRealSdkObjectAndCopy() {
        if (android.os.Build.VERSION.SDK_INT < 33) return
        val connectivity = requireNotNull(context.getSystemService(android.net.ConnectivityManager::class.java))
        val active = connectivity.activeNetwork
        val original = active?.let { connectivity.getNetworkCapabilities(it) }
            ?: android.net.NetworkCapabilities()
        val copy = android.net.NetworkCapabilities(original)
        val a = io.github.majhaw.tangkey.security.capabilityObservation(original)
        val b = io.github.majhaw.tangkey.security.capabilityObservation(copy)
        assertTrue(a.corroborates(b, original == copy))
        assertTrue(a.difference(b, original == copy).permitsContinuation(true))
        assertFalse(a.difference(b, original == copy).permitsContinuation(false))
        assertEquals(original.capabilities.toSet(), a.capabilities)
        assertEquals(original.linkUpstreamBandwidthKbps, a.upstream)
        assertEquals(original.linkDownstreamBandwidthKbps, a.downstream)
        assertEquals(original.signalStrength, a.signal)
    }

    @Test fun passiveVpnWitnessUsesOnlyExplicitCriteriaAndNeverAuthorizesWithoutVpn() {
        if (android.os.Build.VERSION.SDK_INT < 33) return
        val request = io.github.majhaw.tangkey.security.vpnContinuityRequest()
        assertEquals(setOf(android.net.NetworkCapabilities.TRANSPORT_VPN), request.transportTypes.toSet())
        assertEquals(setOf(android.net.NetworkCapabilities.NET_CAPABILITY_NOT_SUSPENDED),
            request.capabilities.toSet())
        val local = InetAddress.getByAddress(byteArrayOf(10, 8, 0, 2)) as java.net.Inet4Address
        val profile = io.github.majhaw.tangkey.security.VpnProfile(local, setOf(peer as java.net.Inet4Address))
        io.github.majhaw.tangkey.security.AndroidVpnMonitor(context, profile).use { monitor ->
            assertTrue(monitor.start())
            assertEquals(io.github.majhaw.tangkey.security.VpnContinuityObservation.NOT_SELECTED,
                monitor.continuityObservation())
            assertNull(monitor.review())
            monitor.close()
            assertEquals(io.github.majhaw.tangkey.security.VpnContinuityObservation.CLOSED,
                monitor.continuityObservation())
        }
    }
}
