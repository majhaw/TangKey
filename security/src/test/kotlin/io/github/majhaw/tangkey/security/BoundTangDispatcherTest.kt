// SPDX-License-Identifier: GPL-3.0-only
package io.github.majhaw.tangkey.security

import io.github.majhaw.tangkey.core.Es512
import io.github.majhaw.tangkey.core.PublicJwk
import io.github.majhaw.tangkey.server.*
import java.net.Inet4Address
import java.net.InetAddress
import java.security.interfaces.ECPublicKey
import org.junit.jupiter.api.Assertions.*
import org.junit.jupiter.api.Test

class BoundTangDispatcherTest {
    private fun ip(last: Int) = InetAddress.getByAddress(
        byteArrayOf(192.toByte(), 168.toByte(), 7, last.toByte())
    ) as Inet4Address
    private val local = ip(10)
    private val peer = ip(20)
    private val other = ip(21)
    private val profile = WifiProfile.of("Home", "10:22:33:44:55:66")
    private var network: WifiLink? = WifiLink(1, profile, PrivateIpv4Subnet(local, 24))
    private val policy = RecoveryAuthorization({ 100L }, { network })
    private var ingress = true
    private var calls = 0
    private var advertisementCalls = 0
    private var duringRecovery: () -> Unit = {}
    private val key = PublicJwk.fromJava(Es512.generateSigningKey().public as ECPublicKey)
    private val keys = object : TangKeyOperations {
        override fun advertisement(signingKid: String?): String {
            advertisementCalls++
            return "{}"
        }
        override fun recover(exchangeKid: String, request: PublicJwk): PublicJwk {
            calls++
            duringRecovery()
            return request
        }
    }
    private fun dispatcher(budget: RecoveryBudget = RecoveryBudget(),
                           advertisementBudget: RecoveryBudget = RecoveryBudget()) : BoundTangDispatcher {
        policy.configure(TrustConfiguration(setOf(profile), setOf(peer, other)))
        policy.selectMode(RecoveryMode.AUTOMATIC)
        return BoundTangDispatcher(policy, requireNotNull(policy.openBinding()), keys, budget, advertisementBudget)
    }
    private fun session(dispatcher: BoundTangDispatcher, address: InetAddress = peer) =
        requireNotNull(dispatcher.openSession(local, address) { ingress })
    private fun get(from: InetAddress = peer) = TangRequest("GET", "/adv", null, byteArrayOf(), from)
    private fun rec(from: InetAddress = peer) = TangRequest("POST", "/rec/" + key.thumbprint(),
        "application/jwk+json", key.exchangeJson().toByteArray(), from)
    private fun result(s: BoundTangDispatcher.Session, request: TangRequest): Int {
        var status = -1
        assertTrue(s.dispatch(request) { response, current ->
            assertTrue(current())
            status = response.status
        })
        return status
    }

    @Test fun absentFailedOrWrongEndpointEvidenceDeniesSession() {
        val d = dispatcher()
        assertNull(d.openSession(local, peer))
        assertNull(d.openSession(local, peer) { false })
        assertNull(d.openSession(local, peer) { error("no proof") })
        assertNull(d.openSession(ip(11), peer) { true })
        assertNull(d.openSession(local, ip(22)) { true })
        assertEquals(0, calls)
    }

    @Test fun actualPeerAndOneRequestPerSessionEnforced() {
        val d = dispatcher()
        val s = session(d)
        assertFalse(s.dispatch(get(other)) { _, _ -> fail<Unit>("wrong peer") })
        assertFalse(s.dispatch(get()) { _, _ -> fail<Unit>("reused session") })
        val fresh = session(d)
        assertEquals(200, result(fresh, get()))
        assertFalse(fresh.dispatch(rec()) { _, _ -> fail<Unit>("reused session") })
        assertEquals(0, calls)
    }

    @Test fun ingressRevocationBeforeDispatchDenies() {
        val s = session(dispatcher())
        ingress = false
        assertFalse(s.dispatch(rec()) { _, _ -> fail<Unit>("stale ingress") })
        assertEquals(0, calls)
    }

    @Test fun networkChangeDuringRecoveryDiscardsResponse() {
        val s = session(dispatcher())
        duringRecovery = { network = network!!.copy(sessionId = 2) }
        assertFalse(s.dispatch(rec()) { _, _ -> fail<Unit>("revoked response") })
        assertEquals(1, calls)
    }

    @Test fun deferredRecoveryGuardRejectsOldGenerationAndIngress() {
        val d = dispatcher()
        var guard: (() -> Boolean)? = null
        assertTrue(session(d).dispatch(rec()) { response, current ->
            assertEquals(200, response.status)
            guard = current
        })
        val ready = requireNotNull(guard)
        assertTrue(ready())
        ingress = false
        assertFalse(ready())
        ingress = true
        assertFalse(ready())
        policy.networkChanged()
        assertFalse(ready())
        assertNull(d.openSession(local, peer) { true })
    }

    @Test fun borrowedResponseBodyClearedAfterDeliveryAndDeliveryFailure() {
        val d = dispatcher()
        var borrowed: ByteArray? = null
        var wireCopy: ByteArray? = null
        assertTrue(session(d).dispatch(rec()) { response, current ->
            assertTrue(current())
            assertEquals(200, response.status)
            borrowed = response.body
            assertEquals(key, PublicJwk.parseRecovery(response.body))
            wireCopy = response.body.copyOf()
        })
        assertTrue(requireNotNull(borrowed).all { it == 0.toByte() })
        assertEquals(key, PublicJwk.parseRecovery(requireNotNull(wireCopy)))
        requireNotNull(wireCopy).fill(0)
        assertThrows(IllegalStateException::class.java) {
            session(d).dispatch(rec()) { response, _ ->
                borrowed = response.body
                error("synthetic delivery failure")
            }
        }
        assertTrue(requireNotNull(borrowed).all { it == 0.toByte() })
    }

    @Test fun advertisementAlsoRequiresFinalGuard() {
        var guard: (() -> Boolean)? = null
        val s = session(dispatcher())
        assertTrue(s.dispatch(get()) { response, current ->
            assertEquals(200, response.status)
            guard = current
        })
        assertTrue(requireNotNull(guard)())
        policy.stop()
        assertFalse(requireNotNull(guard)())
    }

    @Test fun advertisementBudgetSharedAcrossPeersSessionsAndNewBinding() {
        var time = 0L
        val advertisementBudget = RecoveryBudget(1, 1) { time }
        val recoveryBudget = RecoveryBudget(1, 1) { time }
        val d = dispatcher(recoveryBudget, advertisementBudget)
        assertEquals(200, result(session(d), get()))
        assertEquals(429, result(session(d, other), get(other)))
        assertEquals(1, advertisementCalls)
        assertEquals(200, result(session(d, other), rec(other)))
        assertEquals(1, calls)
        // The owning service can construct a new listener after rebind; the
        // injected budgets, not the socket or dispatcher, own the window.
        val rebound = dispatcher(recoveryBudget, advertisementBudget)
        assertEquals(429, result(session(rebound), get()))
        assertEquals(429, result(session(rebound), rec()))
        time += 1_000_000_000L
        assertEquals(200, result(session(rebound), get()))
        assertEquals(200, result(session(rebound), rec()))
        assertEquals(2, advertisementCalls)
        assertEquals(2, calls)
    }

    @Test fun budgetIsSharedAcrossSocketSessions() {
        val d = dispatcher(RecoveryBudget(1, 1) { 0L })
        assertEquals(200, result(session(d), rec()))
        assertEquals(429, result(session(d, other), rec(other)))
        assertEquals(1, calls)
    }
}
