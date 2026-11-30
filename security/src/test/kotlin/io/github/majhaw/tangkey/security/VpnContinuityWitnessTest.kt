// SPDX-License-Identifier: GPL-3.0-only
package io.github.majhaw.tangkey.security

import org.junit.jupiter.api.Assertions.*
import org.junit.jupiter.api.Test

class VpnContinuityWitnessTest {
    private fun ready(w: VpnContinuityWitness, handle: Long = 42) {
        w.available(handle)
        w.eligibility(handle, true)
        w.blocked(handle, false)
    }

    @Test fun matchingUpdatesAreAdvisoryAndLossIsSticky() {
        val w = VpnContinuityWitness()
        ready(w)
        w.select(42)
        repeat(2400) {
            w.eligibility(42, true)
            w.blocked(42, false)
            assertEquals(VpnContinuityObservation.OBSERVED_MATCH, w.snapshot())
        }
        w.lost(42)
        ready(w)
        assertEquals(VpnContinuityObservation.LOST_MATCH, w.snapshot())
        w.select(42)
        assertEquals(VpnContinuityObservation.OBSERVED_MATCH, w.snapshot())
    }

    @Test fun incompleteAndForeignEvidenceCannotBecomeMatching() {
        val w = VpnContinuityWitness()
        w.select(42)
        ready(w, 43)
        ready(w)
        assertEquals(VpnContinuityObservation.UNKNOWN_AT_SELECTION, w.snapshot())
        w.select(42)
        w.lost(43)
        assertEquals(VpnContinuityObservation.OBSERVED_MATCH, w.snapshot())
    }

    @Test fun blockAndIneligibleAndDuplicateAreTerminal() {
        for (event in listOf<(VpnContinuityWitness) -> Unit>(
            { it.blocked(42, true) }, { it.eligibility(42, false) }, { it.available(42) })) {
            val w = VpnContinuityWitness()
            ready(w)
            w.select(42)
            event(w)
            val terminal = w.snapshot()
            assertTrue(terminal in setOf(VpnContinuityObservation.BLOCKED,
                VpnContinuityObservation.INELIGIBLE, VpnContinuityObservation.DUPLICATE_AVAILABLE))
            w.eligibility(42, true)
            w.blocked(42, false)
            assertEquals(terminal, w.snapshot())
        }
    }

    @Test fun unavailableOverflowAndCloseDoNotRecover() {
        val w = VpnContinuityWitness()
        repeat(33) { ready(w, it.toLong()+1) }
        w.select(42)
        assertEquals(VpnContinuityObservation.CAPACITY_EXCEEDED, w.snapshot())
        val failed = VpnContinuityWitness()
        ready(failed)
        failed.select(42)
        failed.unavailable()
        ready(failed)
        failed.select(42)
        assertEquals(VpnContinuityObservation.UNAVAILABLE, failed.snapshot())
        failed.close()
        ready(failed)
        failed.select(42)
        assertEquals(VpnContinuityObservation.CLOSED, failed.snapshot())
    }

    @Test fun aPlusWitnessMustMatchTheSelectedHandleAndCannotRecoverWithoutReview() {
        val w = VpnContinuityWitness()
        ready(w, 42)
        ready(w, 43)
        assertFalse(w.matches(42))
        w.select(42)
        assertTrue(w.matches(42))
        assertFalse(w.matches(43))
        w.lost(43)
        assertTrue(w.matches(42))
        w.blocked(42, true)
        assertFalse(w.matches(42))
        ready(w, 42)
        assertFalse(w.matches(42))
        w.select(42)
        assertTrue(w.matches(42))
        w.unavailable()
        assertFalse(w.matches(42))
        w.select(42)
        assertFalse(w.matches(42))
        w.close()
        assertFalse(w.matches(42))
    }

    @Test fun aPlusEveryTerminalWitnessDeniesContinuationEvenWhenCapabilitiesEqual() {
        for (event in listOf<(VpnContinuityWitness) -> Unit>(
            { it.lost(42) }, { it.blocked(42, true) }, { it.eligibility(42, false) },
            { it.available(42) }, { it.unavailable() }, { it.close() },
            { repeat(33) { n -> ready(it, 100L + n) } })) {
            val w = VpnContinuityWitness()
            ready(w)
            w.select(42)
            assertTrue(VpnCapabilityDifference.EQUAL.permitsContinuation(w.matches(42)))
            event(w)
            assertFalse(VpnCapabilityDifference.EQUAL.permitsContinuation(w.matches(42)))
            assertFalse(VpnCapabilityDifference.PUBLIC_METRIC_DELTA.permitsContinuation(w.matches(42)))
        }
    }

    @Test fun matchingWitnessCannotReviveRevokedSessionOrAuthorizeAnotherPeer() {
        fun ip(a: Int,b: Int,c: Int,d: Int) = java.net.InetAddress.getByAddress(
            byteArrayOf(a.toByte(),b.toByte(),c.toByte(),d.toByte())) as java.net.Inet4Address
        val local = ip(10,8,0,2)
        val peer = ip(192,168,1,20)
        val other = ip(192,168,1,21)
        val profile = VpnProfile(local, setOf(peer))
        val evidence = VpnEvidence(42,VpnEndpoint("tun0",local,32),setOf(peer))
        val gate = VpnSessionGate()
        val w = VpnContinuityWitness()
        ready(w)
        w.select(42)
        gate.observe(evidence)
        val session = requireNotNull(gate.confirm(requireNotNull(gate.review(profile) { evidence })) { evidence })
        val policy = VpnRecoveryAuthorization(session, { gate.current(it) { evidence } }, { 100L },
            RecoveryMode.AUTOMATIC, 100L)
        val binding = requireNotNull(policy.openBinding())
        assertTrue(policy.connectionCurrent(binding, local, peer))
        assertFalse(policy.connectionCurrent(binding, local, other))
        // Even positive passive membership is not permission. The gate
        // revokes independently, including while the witness sees no loss.
        gate.invalidate()
        gate.observe(evidence)
        assertEquals(VpnContinuityObservation.OBSERVED_MATCH, w.snapshot())
        assertFalse(policy.bindingCurrent(binding))
        assertFalse(policy.connectionCurrent(binding, local, peer))
        assertNull(policy.openBinding())
        assertEquals(TemporaryGrantEnd.NETWORK_CHANGED, policy.termination())
    }
}
