// SPDX-License-Identifier: GPL-3.0-only
package io.github.majhaw.tangkey.security

import java.net.Inet4Address
import java.net.InetAddress
import org.junit.jupiter.api.Assertions.*
import org.junit.jupiter.api.Test

class WifiObservationGateTest {
    private fun ip(last: Int) = InetAddress.getByAddress(byteArrayOf(192.toByte(), 168.toByte(), 7, last.toByte())) as Inet4Address
    private val profile = WifiProfile.of("Home", "10:22:33:44:55:66")
    private val link = WifiInterface("wlan0", PrivateIpv4Subnet(ip(10), 24))
    private val evidence = FreshWifiEvidence(12, profile, link)
    private val gate = WifiObservationGate(true)
    private fun ready(g: WifiObservationGate = gate, identity: WifiProfile? = profile) {
        g.available(12)
        g.capabilities(12, true, identity)
        g.link(12, link)
        g.blocked(12, false)
    }
    private fun probe(g: WifiObservationGate = gate) = g.probe { evidence }

    @Test fun incompleteAndBlockedCallbacksDeny() {
        assertNull(probe())
        gate.available(12)
        gate.capabilities(12, true, profile)
        gate.link(12, link)
        assertNull(probe())
        gate.blocked(12, true)
        assertNull(probe())
        gate.blocked(12, false)
        assertNotNull(probe())
    }

    @Test fun modernRequiresIdentityAndLegacyCanCorroborate() {
        ready(identity = null)
        assertNull(probe())
        val legacy = WifiObservationGate(false)
        ready(legacy, null)
        assertEquals(profile, probe(legacy)?.profile)
    }

    @Test fun bindingCarriesCorroboratedInterfaceAndPrefix() {
        ready()
        val policy = RecoveryAuthorization({ 100L }) { probe() }
        policy.configure(TrustConfiguration(setOf(profile)))
        policy.selectMode(RecoveryMode.AUTOMATIC)
        val binding = requireNotNull(policy.openBinding())
        assertEquals("wlan0", binding.interfaceName)
        assertEquals(24, binding.prefixLength)
        gate.link(12, link.copy(name = "wlan1"))
        assertFalse(policy.bindingCurrent(binding))
    }

    @Test fun completeModernPositiveDuplicatesKeepEpoch() {
        ready()
        val first = requireNotNull(probe())
        gate.capabilities(12, true, profile)
        gate.link(12, link)
        gate.blocked(12, false)
        assertEquals(first, probe())
    }

    @Test fun legacyIdenticalCallbacksStillAdvanceEpoch() {
        val legacy = WifiObservationGate(false)
        ready(legacy, null)
        val first = requireNotNull(probe(legacy))
        legacy.capabilities(12, true, null)
        assertNotEquals(first.sessionId, probe(legacy)?.sessionId)
        val second = requireNotNull(probe(legacy))
        legacy.link(12, link)
        assertNotEquals(second.sessionId, probe(legacy)?.sessionId)
    }

    @Test fun repeatedAvailableForSameHandleRequiresFreshEvidence() {
        ready()
        val first = requireNotNull(probe())
        gate.available(12)
        assertNull(probe())
        ready()
        assertNotEquals(first.sessionId, probe()?.sessionId)
    }

    @Test fun wrongHandleAndInterfaceDeny() {
        ready()
        assertNull(gate.probe { evidence.copy(handle = 13) })
        assertNull(probe())
        ready()
        assertNull(gate.probe { evidence.copy(link = link.copy(name = "wlan1")) })
        assertNull(probe())
    }

    @Test fun changedAddressOrWifiIdentityDenies() {
        ready()
        assertNull(gate.probe { evidence.copy(profile = profile.copy(ssid = "Other")) })
        ready()
        assertNull(gate.probe { evidence.copy(link = link.copy(subnet = PrivateIpv4Subnet(ip(11), 24))) })
    }

    @Test fun failureDiscardsEvidenceUntilFreshCallbacks() {
        ready()
        assertNotNull(probe())
        assertNull(gate.probe { error("permission revoked") })
        assertNull(probe())
        ready()
        assertNotNull(probe())
    }

    @Test fun newNetworkRejectsOldCallbacksAndLoss() {
        ready()
        gate.available(13)
        gate.lost(12)
        gate.capabilities(12, true, profile)
        gate.link(12, link)
        gate.blocked(12, false)
        assertNull(probe())
        gate.capabilities(13, true, profile)
        gate.link(13, link)
        gate.blocked(13, false)
        assertNotNull(gate.probe { evidence.copy(handle = 13) })
        gate.lost(13)
        assertNull(gate.probe { evidence.copy(handle = 13) })
    }

    @Test fun changedCallbackDuringProbeCannotAuthorizeOldState() {
        ready()
        assertNull(gate.probe {
            gate.blocked(12, true)
            evidence
        })
        assertNull(probe())
    }

    @Test fun positiveDuplicateDuringProbeDoesNotDiscardCorroboratedEvidence() {
        ready()
        val first = requireNotNull(probe())
        assertEquals(first, gate.probe {
            gate.capabilities(12, true, profile)
            evidence
        })
    }

    @Test fun closeCannotBeReopenedByLateCallbacks() {
        ready()
        gate.close()
        ready()
        assertNull(probe())
    }

    @Test fun completePositiveDuplicatesDoNotPrematurelyExpireFiveMinuteGrant() {
        ready()
        var time = 100L
        val policy = RecoveryAuthorization({ time }) { probe() }
        policy.configure(TrustConfiguration(setOf(profile)))
        policy.selectMode(RecoveryMode.TEMPORARY)
        assertTrue(policy.grantTemporary(300_000L))
        val permit = requireNotNull(policy.authorize(ip(20)))
        repeat(299) {
            time += 1000
            gate.capabilities(12, true, profile)
            gate.link(12, link)
            gate.blocked(12, false)
            assertTrue(policy.isCurrent(ip(20), permit))
        }
        time += 999
        assertTrue(policy.isCurrent(ip(20), permit))
        time++
        assertFalse(policy.isCurrent(ip(20), permit))
        assertEquals(TemporaryGrantEnd.EXPIRED, policy.temporaryGrantEnd())
        assertNull(policy.authorize(ip(20)))
    }

    @Test fun hiddenBetweenProbeTransitionsNeverResurrectGrant() {
        for (transition in listOf<() -> Unit>(
            { gate.blocked(12, true); gate.blocked(12, false) },
            { gate.capabilities(12, true, profile.copy(bssid = "10:22:33:44:55:67")); gate.capabilities(12, true, profile) },
            { gate.capabilities(12, true, profile.copy(ssid = "Other")); gate.capabilities(12, true, profile) },
            { gate.capabilities(12, false, null); gate.capabilities(12, true, profile) },
            { gate.capabilities(12, true, null); gate.capabilities(12, true, profile) },
            { gate.link(12, link.copy(name = "wlan1")); gate.link(12, link) },
            { gate.link(12, link.copy(subnet = PrivateIpv4Subnet(ip(11), 24))); gate.link(12, link) },
            { gate.link(12, null); gate.link(12, link) },
            { gate.lost(12); ready() },
            { ready() }
        )) {
            ready()
            val policy = RecoveryAuthorization({ 100L }) { probe() }
            policy.configure(TrustConfiguration(setOf(profile)))
            policy.selectMode(RecoveryMode.TEMPORARY)
            assertTrue(policy.grantTemporary(1000))
            val permit = requireNotNull(policy.authorize(ip(20)))
            transition()
            assertFalse(policy.isCurrent(ip(20), permit))
            assertNull(policy.authorize(ip(20)))
            assertEquals(TemporaryGrantEnd.NETWORK_CHANGED, policy.temporaryGrantEnd())
        }
    }

    @Test fun liveReadMismatchAfterPositiveDuplicateStillRevokes() {
        ready()
        var current: FreshWifiEvidence? = evidence
        val policy = RecoveryAuthorization({ 100L }) { gate.probe { current } }
        policy.configure(TrustConfiguration(setOf(profile)))
        policy.selectMode(RecoveryMode.TEMPORARY)
        assertTrue(policy.grantTemporary(1000))
        val permit = requireNotNull(policy.authorize(ip(20)))
        gate.capabilities(12, true, profile)
        current = null
        assertFalse(policy.isCurrent(ip(20), permit))
        current = evidence
        ready()
        assertNull(policy.authorize(ip(20)))
    }
}
