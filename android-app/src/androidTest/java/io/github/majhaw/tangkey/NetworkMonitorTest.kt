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
}
