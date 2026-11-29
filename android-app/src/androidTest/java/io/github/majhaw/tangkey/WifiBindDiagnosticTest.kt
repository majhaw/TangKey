// SPDX-License-Identifier: GPL-3.0-only
package io.github.majhaw.tangkey

import io.github.majhaw.tangkey.security.IngressCapabilityProbe
import io.github.majhaw.tangkey.security.PrivateIpv4Subnet
import io.github.majhaw.tangkey.security.WifiBindDiagnostic
import java.net.Inet4Address
import java.net.InetAddress
import org.junit.Assert.*
import org.junit.Test

class WifiBindDiagnosticTest {
    private val privateIp = byteArrayOf(192.toByte(), 168.toByte(), 7, 10)
    private val subnet = PrivateIpv4Subnet(InetAddress.getByAddress(privateIp) as Inet4Address, 24)
    private val candidate = WifiBindDiagnostic.Candidate(12, "wlan0", subnet)

    @Test fun noWifiNeverCallsNative() {
        val result = WifiBindDiagnostic({ null }, { _, _ -> error("must not bind") }).run()
        assertEquals(WifiBindDiagnostic.Status.NO_ELIGIBLE_WIFI, result.status)
    }

    @Test fun successfulBindRemainsDiagnostic() {
        val result = WifiBindDiagnostic({ candidate }, { device, ip ->
            assertArrayEquals("wlan0".toByteArray(), device)
            assertArrayEquals(privateIp, ip)
            0
        }).run()
        assertEquals(WifiBindDiagnostic.Status.BOUND_NOT_LISTENING, result.status)
    }

    @Test fun changedNetworkDiscardsSuccess() {
        var current = candidate
        val result = WifiBindDiagnostic({ current }, { _, _ ->
            current = candidate.copy(handle = 13)
            0
        }).run()
        assertEquals(WifiBindDiagnostic.Status.NETWORK_CHANGED, result.status)
    }

    @Test fun permissionRefusalIsUnavailable() {
        val result = WifiBindDiagnostic({ candidate }, { _, _ -> 2001 }).run()
        assertEquals(WifiBindDiagnostic.Result(WifiBindDiagnostic.Status.UNAVAILABLE, 2, 1), result)
    }

    @Test fun nativeRejectsInvalidDeviceAndNonPrivateAddress() {
        for (device in listOf("", "lo", "wlan0\u0000extra", "../wlan0", "x".repeat(16))) {
            assertEquals(9022, IngressCapabilityProbe.probeWifiBind(device.toByteArray(), privateIp))
        }
        assertEquals(9022, IngressCapabilityProbe.probeWifiBind("wlan0".toByteArray(), byteArrayOf(8, 8, 8, 8)))
        assertEquals(9022, IngressCapabilityProbe.probeWifiBind("wlan0".toByteArray(), byteArrayOf(1)))
    }
}
