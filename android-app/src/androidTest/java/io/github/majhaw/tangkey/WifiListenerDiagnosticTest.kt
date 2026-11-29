// SPDX-License-Identifier: GPL-3.0-only
package io.github.majhaw.tangkey

import io.github.majhaw.tangkey.security.IngressCapabilityProbe
import io.github.majhaw.tangkey.security.PrivateIpv4Subnet
import io.github.majhaw.tangkey.security.WifiBindDiagnostic
import io.github.majhaw.tangkey.security.WifiListenerDiagnostic
import java.net.Inet4Address
import java.net.InetAddress
import java.util.concurrent.atomic.AtomicBoolean
import org.junit.Assert.*
import org.junit.Test

class WifiListenerDiagnosticTest {
    private val ip = byteArrayOf(192.toByte(), 168.toByte(), 7, 10)
    private val candidate = WifiBindDiagnostic.Candidate(12, "wlan0",
        PrivateIpv4Subnet(InetAddress.getByAddress(ip) as Inet4Address, 24))

    @Test fun missingNetworkNeverListens() {
        val result = WifiListenerDiagnostic({ null }, { _, _, _, _ -> error("must not listen") })
            .run(AtomicBoolean(false)) { _, _ -> error("must not publish") }
        assertEquals(WifiListenerDiagnostic.Status.NO_ELIGIBLE_WIFI, result.status)
    }

    @Test fun handshakeSuccessPublishesOnlyLocalEndpoint() {
        var endpoint = ""
        val result = WifiListenerDiagnostic({ candidate }, { device, address, prefix, callbacks ->
            assertArrayEquals("wlan0".toByteArray(), device)
            assertArrayEquals(ip, address)
            assertEquals(24, prefix)
            assertTrue(callbacks.ready(49152))
            assertTrue(callbacks.current())
            0
        }).run(AtomicBoolean(false)) { host, port -> endpoint = "$host:$port" }
        assertEquals("192.168.7.10:49152", endpoint)
        assertEquals(WifiListenerDiagnostic.Status.ACCEPTED_BOUND, result.status)
    }

    @Test fun observedChangeLatchesRevocation() {
        var current = candidate
        val result = WifiListenerDiagnostic({ current }, { _, _, _, callbacks ->
            current = candidate.copy(handle = 13)
            assertFalse(callbacks.current())
            current = candidate
            assertFalse(callbacks.current())
            0
        }).run(AtomicBoolean(false)) { _, _ -> error("must not publish") }
        assertEquals(WifiListenerDiagnostic.Status.CANCELLED_OR_CHANGED, result.status)
    }

    @Test fun cancellationAndTimeout() {
        val stop = AtomicBoolean(false)
        val diagnostic = WifiListenerDiagnostic({ candidate }, { _, _, _, callbacks ->
            stop.set(true)
            assertFalse(callbacks.current())
            12000
        })
        assertEquals(WifiListenerDiagnostic.Status.CANCELLED_OR_CHANGED,
            diagnostic.run(stop) { _, _ -> }.status)
        assertEquals(WifiListenerDiagnostic.Status.TIMEOUT,
            WifiListenerDiagnostic({ candidate }, { _, _, _, _ -> 11000 })
                .run(AtomicBoolean(false)) { _, _ -> }.status)
    }

    @Test fun rejectsConcurrentAndInvalidReady() {
        val nested = WifiListenerDiagnostic({ candidate }, { _, _, _, _ -> error("must not listen") })
        val result = WifiListenerDiagnostic({ candidate }, { _, _, _, callbacks ->
            assertEquals(WifiListenerDiagnostic.Status.BUSY,
                nested.run(AtomicBoolean(false)) { _, _ -> }.status)
            assertFalse(callbacks.ready(0))
            12000
        }).run(AtomicBoolean(false)) { _, _ -> error("must not publish") }
        assertEquals(WifiListenerDiagnostic.Status.CANCELLED_OR_CHANGED, result.status)
    }

    @Test fun wifiLossAfterListenerStartCancels() {
        var current: WifiBindDiagnostic.Candidate? = candidate
        val result = WifiListenerDiagnostic({ current }, { _, _, _, callbacks ->
            assertTrue(callbacks.ready(49152))
            current = null
            assertFalse(callbacks.current())
            12000
        }).run(AtomicBoolean(false)) { _, _ -> }
        assertEquals(WifiListenerDiagnostic.Status.CANCELLED_OR_CHANGED, result.status)
    }

    @Test fun nativeFailureDuringRevocationKeepsErrorEvidence() {
        var current: WifiBindDiagnostic.Candidate? = candidate
        val result = WifiListenerDiagnostic({ current }, { _, _, _, _ ->
            current = null
            10005
        }).run(AtomicBoolean(false)) { _, _ -> }
        assertEquals(WifiListenerDiagnostic.Status.FAILED, result.status)
        assertEquals(WifiListenerDiagnostic.FailureOrigin.NATIVE, result.failureOrigin)
        assertTrue(result.revocationObserved)
        assertEquals(10, result.stage)
        assertEquals(5, result.errno)
    }

    @Test fun stableNativeFailureIsNotCancellation() {
        val result = WifiListenerDiagnostic({ candidate }, { _, _, _, _ -> 7005 })
            .run(AtomicBoolean(false)) { _, _ -> }
        assertEquals(WifiListenerDiagnostic.Status.FAILED, result.status)
        assertEquals(WifiListenerDiagnostic.FailureOrigin.NATIVE, result.failureOrigin)
        assertFalse(result.revocationObserved)
        assertEquals(7, result.stage)
        assertEquals(5, result.errno)
    }

    @Test fun listenerExceptionDuringWifiLossReportsBothFacts() {
        var current: WifiBindDiagnostic.Candidate? = candidate
        val result = WifiListenerDiagnostic({ current }, { _, _, _, _ ->
            current = null
            throw IllegalStateException("test")
        }).run(AtomicBoolean(false)) { _, _ -> }
        assertEquals(WifiListenerDiagnostic.Status.FAILED, result.status)
        assertEquals(WifiListenerDiagnostic.FailureOrigin.LISTENER_EXCEPTION, result.failureOrigin)
        assertTrue(result.revocationObserved)
    }

    @Test fun initialSnapshotFailureIsNotNoEligibleWifi() {
        var calls = 0
        val result = WifiListenerDiagnostic({ throw IllegalStateException("test") }, { _, _, _, _ ->
            calls++
            0
        }).run(AtomicBoolean(false)) { _, _ -> }
        assertEquals(WifiListenerDiagnostic.Status.FAILED, result.status)
        assertEquals(WifiListenerDiagnostic.FailureOrigin.INITIAL_SNAPSHOT, result.failureOrigin)
        assertFalse(result.revocationObserved)
        assertEquals(0, calls)
    }

    @Test fun nativeValidationBeforeListening() {
        val callbacks = object : IngressCapabilityProbe.ListenerCallbacks {
            override fun current(): Boolean = false
            override fun ready(port: Int): Boolean = error("must not publish")
        }
        for (device in listOf("", "lo", "wlan0\u0000extra", "x".repeat(16))) {
            assertEquals(9022, IngressCapabilityProbe.probeWifiListener(device.toByteArray(), ip, 24, callbacks))
        }
        assertEquals(9022, IngressCapabilityProbe.probeWifiListener("wlan0".toByteArray(), ip, 8, callbacks))
        assertEquals(9022, IngressCapabilityProbe.probeWifiListener("wlan0".toByteArray(), byteArrayOf(8,8,8,8), 24, callbacks))
        assertEquals(12000, IngressCapabilityProbe.probeWifiListener("wlan0".toByteArray(), ip, 24, callbacks))
    }
}
