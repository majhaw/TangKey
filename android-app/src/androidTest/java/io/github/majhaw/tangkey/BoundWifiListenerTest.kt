// SPDX-License-Identifier: GPL-3.0-only
package io.github.majhaw.tangkey

import io.github.majhaw.tangkey.core.PublicJwk
import io.github.majhaw.tangkey.security.*
import io.github.majhaw.tangkey.server.*
import java.net.Inet4Address
import java.net.InetAddress
import java.util.concurrent.Executor
import org.junit.Assert.*
import org.junit.Test

class BoundWifiListenerTest {
    private fun ip(n: Int) = InetAddress.getByAddress(byteArrayOf(10, 0, 0, n.toByte())) as Inet4Address
    private val profile = WifiProfile.of("Home", "10:22:33:44:55:66")
    private val local = ip(1)
    private val peer = ip(2)
    private val policy = RecoveryAuthorization({ 100L }, {
        WifiLink(1, profile, PrivateIpv4Subnet(local, 24), "wlan0")
    })
    private var advertisements = 0
    private val keys = object : TangKeyOperations {
        override fun advertisement(signingKid: String?): String {
            advertisements++
            return "{}"
        }
        override fun recover(exchangeKid: String, request: PublicJwk): PublicJwk? = error("not requested")
    }
    private fun listener(executor: Executor = Executor { it.run() }, finished: (Boolean) -> Unit = {},
                         advertisementBudget: RecoveryBudget = RecoveryBudget(concurrency = 1)): BoundWifiListener {
        policy.configure(TrustConfiguration(setOf(profile), setOf(peer)))
        policy.selectMode(RecoveryMode.AUTOMATIC)
        return BoundWifiListener(policy, requireNotNull(policy.openBinding()), 9090, keys, RecoveryBudget(),
            { true }, executor, onRequestFinished = finished, advertisementBudget = advertisementBudget)
    }

    @Test fun countsOneFramedRequestOnlyAfterClose() {
        val results = mutableListOf<Boolean>()
        val cb = listener(finished = { results += it }).callbacks
        assertTrue(cb.accepted(peer.address))
        assertEquals(1, cb.received("GET /adv HTTP/1.1\r\nHost: tang\r\n\r\n".toByteArray()))
        assertTrue(results.isEmpty())
        cb.childClosed(true)
        cb.childClosed(true)
        assertEquals(listOf(true), results)
        assertTrue(cb.accepted(peer.address))
        assertEquals(1, cb.received("GET /adv HTTP/1.1\r\nHost: tang\r\n\r\n".toByteArray()))
        cb.childClosed(false)
        assertEquals(listOf(true, false), results)
        assertTrue(cb.accepted(peer.address))
        assertEquals(0, cb.received("GET /adv HTTP/1.1\r\n".toByteArray()))
        cb.childClosed(false)
        assertEquals(listOf(true, false), results)
    }

    @Test fun fragmentedAdvertisementAndRevocationBeforeSend() {
        val cb = listener().callbacks
        try {
            assertTrue(cb.accepted(peer.address))
            assertEquals(0, cb.received("GET /adv HTTP/1.1\r\n".toByteArray()))
            assertEquals(1, cb.received("Host: tang\r\n\r\n".toByteArray()))
            assertEquals(1, cb.responseStatus())
            assertTrue(requireNotNull(cb.response()).decodeToString().startsWith("HTTP/1.1 200"))
            assertEquals(1, advertisements)
            assertTrue(cb.deliveryCurrent())
            policy.networkChanged()
            assertFalse(cb.deliveryCurrent())
        } finally { cb.childClosed() }
        assertNull(cb.response())
    }

    @Test fun advertisementQuotaSurvivesFreshNativeChildren() {
        var time = 0L
        val cb = listener(advertisementBudget = RecoveryBudget(1, 1) { time }).callbacks
        fun request(): String {
            assertTrue(cb.accepted(peer.address))
            try {
                assertEquals(1, cb.received("GET /adv HTTP/1.1\r\nHost: tang\r\n\r\n".toByteArray()))
                assertEquals(1, cb.responseStatus())
                assertTrue(cb.deliveryCurrent())
                return requireNotNull(cb.response()).decodeToString()
            } finally { cb.childClosed(true) }
        }
        assertTrue(request().startsWith("HTTP/1.1 200"))
        val limited = request()
        assertTrue(limited.startsWith("HTTP/1.1 429"))
        assertTrue(limited.endsWith("\r\n\r\n"))
        assertEquals(1, advertisements)
        time += 1_000_000_000L
        assertTrue(request().startsWith("HTTP/1.1 200"))
        assertEquals(2, advertisements)
    }

    @Test fun independentWireCopySurvivesEncodingAndIsClearedOnClose() {
        val cb = listener().callbacks
        assertTrue(cb.accepted(peer.address))
        var wire: ByteArray? = null
        try {
            assertEquals(1, cb.received("GET /adv HTTP/1.1\r\nHost: tang\r\n\r\n".toByteArray()))
            assertEquals(1, cb.responseStatus())
            wire = requireNotNull(cb.response())
            assertTrue(wire.decodeToString().endsWith("\r\n\r\n{}"))
            assertTrue(cb.deliveryCurrent())
        } finally { cb.childClosed(true) }
        assertTrue(requireNotNull(wire).all { it == 0.toByte() })
        assertNull(cb.response())
    }

    @Test fun unauthorizedActualPeerCannotDispatch() {
        val cb = listener().callbacks
        try {
            assertFalse(cb.accepted(ip(3).address))
            assertFalse(cb.deliveryCurrent())
            assertEquals(0, advertisements)
        } finally { cb.childClosed() }
    }

    @Test fun closedChildCannotPublishLateWorkerResponse() {
        var queued: Runnable? = null
        val cb = listener(Executor { queued = it }).callbacks
        assertTrue(cb.accepted(peer.address))
        assertEquals(1, cb.received("GET /adv HTTP/1.1\r\nHost: tang\r\n\r\n".toByteArray()))
        cb.childClosed()
        requireNotNull(queued).run()
        assertNull(cb.response())
        assertFalse(cb.deliveryCurrent())
        assertEquals(0, advertisements)
    }
}
