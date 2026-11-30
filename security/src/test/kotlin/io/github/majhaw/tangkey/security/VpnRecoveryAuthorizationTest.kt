// SPDX-License-Identifier: GPL-3.0-only
package io.github.majhaw.tangkey.security

import java.net.Inet4Address
import java.net.InetAddress
import org.junit.jupiter.api.Assertions.*
import org.junit.jupiter.api.Test

class VpnRecoveryAuthorizationTest {
    private fun ip(a: Int, b: Int, c: Int, d: Int) =
        InetAddress.getByAddress(byteArrayOf(a.toByte(), b.toByte(), c.toByte(), d.toByte())) as Inet4Address
    private val local = ip(10, 8, 0, 2)
    private val peer = ip(192, 168, 1, 20)
    private val other = ip(192, 168, 1, 21)
    private val gate = VpnSessionGate()
    private val profile = VpnProfile(local, setOf(peer))
    private val evidence = VpnEvidence(42, VpnEndpoint("tun0", local, 32), setOf(peer))
    private var now = 100L
    private fun make(mode: RecoveryMode = RecoveryMode.AUTOMATIC, duration: Long = 0L,
                     authorizedAt: Long = 100L): VpnRecoveryAuthorization {
        gate.observe(evidence)
        val review = requireNotNull(gate.review(profile) { evidence })
        val session = requireNotNull(gate.confirm(review) { evidence })
        return VpnRecoveryAuthorization(session, { gate.current(it) { evidence } }, { now },
            mode, authorizedAt, duration)
    }

    @Test fun automaticUsesExactRoutedBindingAndPeer() {
        val policy = make()
        val binding = requireNotNull(policy.openBinding())
        assertEquals(local, binding.localAddress)
        assertEquals("tun0", binding.interfaceName)
        assertEquals(32, binding.prefixLength)
        assertNull(binding.ssid)
        assertEquals(setOf(peer), binding.vpnClients)
        assertTrue(policy.connectionCurrent(binding, local, peer))
        assertFalse(policy.connectionCurrent(binding, local, other))
        assertFalse(policy.connectionCurrent(binding, other, peer))
        val bound = policy.connectionPolicy(binding, local, peer)
        val permit = requireNotNull(bound.authorize(peer))
        assertNull(bound.authorize(other))
        assertFalse(bound.isCurrent(other, permit))
        assertTrue(bound.isCurrent(peer, permit))
    }

    @Test fun lossAndReconnectionNeverReviveAutomaticBinding() {
        val policy = make()
        val binding = requireNotNull(policy.openBinding())
        val bound = policy.connectionPolicy(binding, local, peer)
        val permit = requireNotNull(bound.authorize(peer))
        gate.invalidate()
        gate.observe(evidence)
        assertFalse(bound.isCurrent(peer, permit))
        assertNull(policy.openBinding())
        assertEquals(TemporaryGrantEnd.NETWORK_CHANGED, policy.termination())
        assertNotNull(make().openBinding())
        assertFalse(policy.bindingCurrent(binding))
    }

    @Test fun deadlineRunsFromApprovalAndCannotBeExtended() {
        val policy = make(RecoveryMode.TEMPORARY, 1000)
        val binding = requireNotNull(policy.openBinding())
        now = 1099
        assertTrue(policy.bindingCurrent(binding))
        now = 1100
        assertFalse(policy.bindingCurrent(binding))
        assertEquals(TemporaryGrantEnd.EXPIRED, policy.termination())
        assertNull(policy.temporaryDeadlineMillis())
        now = 101
        assertNull(policy.openBinding())
    }

    @Test fun disabledInvalidClockAndInvalidDurationDeny() {
        assertNull(make(RecoveryMode.DISABLED).openBinding())
        assertNull(make(RecoveryMode.TEMPORARY, 999).openBinding())
        assertNull(make(RecoveryMode.TEMPORARY, 900001).openBinding())
        assertNull(make(authorizedAt = 101).openBinding())
        val policy = make()
        assertNotNull(policy.openBinding())
        now = 99
        assertNull(policy.openBinding())
        assertEquals(TemporaryGrantEnd.CLOCK_INVALID, policy.termination())
    }

    @Test fun stopForeignBindingAndNetworkChangeDeny() {
        val first = make()
        val old = requireNotNull(first.openBinding())
        val second = make()
        val binding = requireNotNull(second.openBinding())
        assertFalse(second.bindingCurrent(old))
        first.stop()
        assertNull(first.openBinding())
        second.networkChanged()
        assertFalse(second.bindingCurrent(binding))
        assertNull(second.openBinding())
    }

    @Test fun commonLifecycleClosesAndDoesNotReopenAfterVpnLoss() {
        val policy = make()
        var opens = 0
        var closes = 0
        val lifecycle = ListenerLifecycle(policy) { binding, port ->
            opens++
            object : ManagedRecoveryListener {
                override val localAddress = binding.localAddress
                override val localPort = port
                override fun close() { closes++ }
            }
        }
        assertEquals(ListenerState.LISTENING, lifecycle.start(9090))
        gate.invalidate()
        gate.observe(evidence)
        assertEquals(ListenerState.WAITING_FOR_AUTHORIZATION, lifecycle.reconcile())
        assertEquals(ListenerState.WAITING_FOR_AUTHORIZATION, lifecycle.reconcile())
        assertEquals(1, opens)
        assertEquals(1, closes)
        lifecycle.close()
    }

    @Test fun confirmedSessionCannotCreateTwoRecoveryPolicies() {
        gate.observe(evidence)
        val review = requireNotNull(gate.review(profile) { evidence })
        val session = requireNotNull(gate.confirm(review) { evidence })
        fun policy() = VpnRecoveryAuthorization(session, { gate.current(it) { evidence } },
            { now }, RecoveryMode.AUTOMATIC, now)
        val first = policy()
        assertNotNull(first.openBinding())
        assertNull(policy().openBinding())
        first.stop()
        assertNull(policy().openBinding())
    }
}
