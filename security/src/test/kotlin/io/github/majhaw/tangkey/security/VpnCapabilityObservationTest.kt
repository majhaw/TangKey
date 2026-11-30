// SPDX-License-Identifier: GPL-3.0-only
package io.github.majhaw.tangkey.security

import org.junit.jupiter.api.Assertions.*
import org.junit.jupiter.api.Test
import java.net.Inet4Address
import java.net.InetAddress

class VpnCapabilityObservationTest {
    private val first = VpnCapabilityObservation(setOf(12, 21), setOf(4, 1),
        -1, null, null, emptySet(), emptySet(), 1000, 10000, -60)

    @Test fun changingMetricsDoNotRevokeKnownUnchangedPublicFields() {
        for (next in listOf(first.copy(upstream = 10), first.copy(downstream = 200),
            first.copy(signal = -80), first.copy(upstream = 0, downstream = 0, signal = Int.MIN_VALUE))) {
            assertTrue(first.corroborates(next, false))
            assertTrue(next.corroborates(first, false))
        }
        assertTrue(first.corroborates(first, true))
        assertFalse(first.corroborates(first, false))
    }

    @Test fun anyExposedNonMetricChangeDeniesEvenWhenMetricsAlsoChange() {
        for (next in listOf(first.copy(capabilities = setOf(12)), first.copy(capabilities = setOf(12,21,99)),
            first.copy(transports = setOf(4,0)), first.copy(ownerUid = 123),
            first.copy(specifier = "different"), first.copy(transportInfo = "different"),
            first.copy(enterpriseIds = setOf(1)), first.copy(subscriptionIds = setOf(2)))) {
            assertFalse(first.corroborates(next.copy(signal = -90), false))
            assertFalse(first.corroborates(next, true))
        }
    }

    @Test fun repeatedMetricChangesDoNotCreateOrRefreshSessionAndLossIsTerminal() {
        fun ip(a: Int,b: Int,c: Int,d: Int) = InetAddress.getByAddress(
            byteArrayOf(a.toByte(),b.toByte(),c.toByte(),d.toByte())) as Inet4Address
        val local = ip(10,8,0,2)
        val peer = ip(192,168,1,20)
        val profile = VpnProfile(local, setOf(peer))
        val evidence = VpnEvidence(42,VpnEndpoint("tun0",local,32),setOf(peer))
        val gate = VpnSessionGate()
        gate.observe(evidence)
        val session = requireNotNull(gate.confirm(requireNotNull(gate.review(profile) { evidence })) { evidence })
        var old = first
        repeat(600) { i ->
            val next = first.copy(upstream = i, signal = -50 - i % 30)
            assertTrue(old.corroborates(next, old == next))
            gate.observe(evidence)
            assertTrue(gate.current(session) { evidence })
            old = next
        }
        assertFalse(old.corroborates(old.copy(capabilities = setOf(12), signal = -91), false))
        gate.invalidate()
        gate.observe(evidence)
        assertFalse(gate.current(session) { evidence })
    }

    @Test fun aPlusRequiresPositiveWitnessForEqualityAndKnownMetricDelta() {
        val metric = first.copy(upstream = 7)
        for (difference in VpnCapabilityDifference.entries) {
            assertFalse(difference.permitsContinuation(false))
            assertEquals(difference in setOf(VpnCapabilityDifference.EQUAL,
                VpnCapabilityDifference.PUBLIC_METRIC_DELTA), difference.permitsContinuation(true))
        }
        assertTrue(first.difference(first, true).permitsContinuation(true))
        assertTrue(first.difference(metric, false).permitsContinuation(true))
        assertFalse(first.difference(first, false).permitsContinuation(true))
    }

    @Test fun aPlusChecksEveryPairAcrossInterleavedCallbackAndLiveRead() {
        val live = first.copy(upstream = 15)
        val later = first.copy(downstream = 42)
        assertTrue(first.difference(live, false).permitsContinuation(true))
        assertTrue(later.difference(live, false).permitsContinuation(true))
        assertTrue(first.difference(later, false).permitsContinuation(true))
        // Same metrics but framework inequality: no opaque-only exception.
        assertFalse(live.difference(live, false).permitsContinuation(true))
        // Lost upstream transport with metrics changing simultaneously.
        val removed = live.copy(transports = setOf(4), upstream = 0)
        assertFalse(live.difference(removed, false).permitsContinuation(true))
        assertFalse(later.difference(removed, false).permitsContinuation(true))
    }

    @Test fun diagnosticDifferenceDoesNotMistakeCombinedOrOpaqueChangesForTelemetry() {
        assertEquals(VpnCapabilityDifference.EQUAL, first.difference(first, true))
        assertEquals(VpnCapabilityDifference.OPAQUE_ONLY_CHANGED, first.difference(first, false))
        for (next in listOf(first.copy(upstream = 7), first.copy(downstream = 8),
            first.copy(signal = -91))) {
            assertEquals(VpnCapabilityDifference.PUBLIC_METRIC_DELTA, first.difference(next, false))
            assertEquals(VpnCapabilityDifference.PUBLIC_METRIC_DELTA, next.difference(first, false))
        }
        for (next in listOf(first.copy(capabilities = setOf(12)), first.copy(transports = setOf(4)),
            first.copy(ownerUid = 123), first.copy(specifier = "other"),
            first.copy(transportInfo = "other"), first.copy(enterpriseIds = setOf(1)),
            first.copy(subscriptionIds = setOf(2)))) {
            assertEquals(VpnCapabilityDifference.PUBLIC_NON_METRIC_CHANGED,
                first.difference(next.copy(signal = -91), false))
        }
    }
}
