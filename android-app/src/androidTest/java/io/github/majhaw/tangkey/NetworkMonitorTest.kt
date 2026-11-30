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

    @Test fun vpnRouteSelectionRejectsExclusionsAmbiguityAndFallback() {
        val address = peer
        val direct = android.net.RouteInfo(android.net.IpPrefix("192.168.7.0/24"), null, "tun0")
        if (android.os.Build.VERSION.SDK_INT < 33) {
            assertFalse(io.github.majhaw.tangkey.security.directVpnRoute("tun0", address, listOf(direct)))
            return
        }
        assertTrue(io.github.majhaw.tangkey.security.directVpnRoute("tun0", address, listOf(direct)))
        val host = android.net.IpPrefix("192.168.7.20/32")
        val excluded = android.net.RouteInfo(host, null, "tun0", android.net.RouteInfo.RTN_THROW)
        val unreachable = android.net.RouteInfo(host, null, "tun0", android.net.RouteInfo.RTN_UNREACHABLE)
        val other = android.net.RouteInfo(host, null, "wlan0")
        val gateway = android.net.RouteInfo(host, InetAddress.getByAddress(byteArrayOf(10, 8, 0, 1)), "tun0")
        for (bad in listOf(excluded, unreachable, other, gateway))
            assertFalse(io.github.majhaw.tangkey.security.directVpnRoute("tun0", address, listOf(direct, bad)))
        assertFalse(io.github.majhaw.tangkey.security.directVpnRoute("tun0", address, listOf(direct, direct)))
        assertFalse(io.github.majhaw.tangkey.security.directVpnRoute("tun0", address, emptyList()))
    }
}
