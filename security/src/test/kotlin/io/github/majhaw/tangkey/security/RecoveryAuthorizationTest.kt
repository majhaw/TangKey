// SPDX-License-Identifier: GPL-3.0-only
package io.github.majhaw.tangkey.security

import java.net.Inet4Address
import java.net.InetAddress
import org.junit.jupiter.api.Assertions.*
import org.junit.jupiter.api.Test

class RecoveryAuthorizationTest {
    private fun ip(s: String): Inet4Address = InetAddress.getByAddress(
        s.split('.').map { it.toInt().toByte() }.toByteArray()
    ) as Inet4Address
    private val profile = WifiProfile.of("Home", "10:22:33:44:55:66")
    private val subnet = PrivateIpv4Subnet(ip("192.168.7.10"), 24)
    private val peer = ip("192.168.7.20")
    private val other = ip("192.168.7.21")
    private val link = WifiLink(1, profile, subnet)
    private var current: WifiLink? = link
    private var time = 100L
    private var clockError = false
    private var probeError = false
    private val policy = RecoveryAuthorization(
        { if (clockError) error("clock unavailable") else time },
        { if (probeError) error("permission lost") else current }
    )
    private fun automatic(clients: Set<Inet4Address>? = null) {
        policy.configure(TrustConfiguration(setOf(profile), clients))
        policy.selectMode(RecoveryMode.AUTOMATIC)
    }
    private fun temporary() {
        policy.configure(TrustConfiguration(setOf(profile)))
        policy.selectMode(RecoveryMode.TEMPORARY)
    }

    @Test fun defaultDisabledAndRestart() {
        assertNull(policy.authorize(peer))
        assertNull(policy.bindingAddress())
        automatic()
        assertNotNull(policy.authorize(peer))
        val restarted = RecoveryAuthorization({ time }, { current })
        restarted.configure(TrustConfiguration(setOf(profile)))
        assertNull(restarted.authorize(peer))
    }

    @Test fun trustedAutomaticAndBindAddress() {
        automatic()
        val permit = requireNotNull(policy.authorize(peer))
        assertTrue(policy.isCurrent(peer, permit))
        assertEquals(subnet.localAddress, policy.bindingAddress())
    }

    @Test fun rejectsUntrustedSsidAndBssid() {
        automatic()
        val permit = requireNotNull(policy.authorize(peer))
        current = link.copy(profile = profile.copy(ssid = "home"))
        assertNull(policy.authorize(peer))
        assertNull(policy.bindingAddress())
        current = link.copy(profile = profile.copy(bssid = "10:22:33:44:55:67"))
        assertFalse(policy.isCurrent(peer, permit))
    }

    @Test fun rejectsRedactedAndInvalidWifiProfiles() {
        for (bssid in listOf("02:00:00:00:00:00","00:00:00:00:00:00","ff:ff:ff:ff:ff:ff","bad")) {
            assertThrows(IllegalArgumentException::class.java) { WifiProfile.of("Home", bssid) }
        }
        for (ssid in listOf("", "<unknown ssid>", "x".repeat(33), "a\u0000b")) {
            assertThrows(IllegalArgumentException::class.java) { WifiProfile.of(ssid, profile.bssid) }
        }
    }

    @Test fun rejectsSpecialAndOffLinkPeers() {
        automatic()
        for (address in listOf("192.168.8.20","192.168.7.0","192.168.7.255","192.168.7.10","127.0.0.1","0.0.0.0","224.0.0.1","169.254.1.2","8.8.8.8")) {
            assertNull(policy.authorize(ip(address)), address)
        }
        assertNull(policy.authorize(InetAddress.getByAddress(ByteArray(16).also { it[15] = 1 })))
    }

    @Test fun subnetValidation() {
        for ((address, prefix) in listOf("8.8.8.8" to 24, "192.168.7.10" to 0, "192.168.7.10" to 15,
            "192.168.7.10" to 31, "192.168.7.0" to 24, "192.168.7.255" to 24)) {
            assertThrows(IllegalArgumentException::class.java) { PrivateIpv4Subnet(ip(address), prefix) }
        }
        assertTrue(PrivateIpv4Subnet(ip("172.16.1.2"), 12).accepts(ip("172.31.1.2")))
        assertFalse(PrivateIpv4Subnet(ip("10.1.1.2"), 16).accepts(ip("10.2.1.2")))
    }

    @Test fun clientAllowlistAndEmptyList() {
        automatic(setOf(peer))
        val permit = requireNotNull(policy.authorize(peer))
        assertNull(policy.authorize(other))
        assertFalse(policy.isCurrent(other, permit))
        policy.configure(TrustConfiguration(setOf(profile), emptySet()))
        assertNull(policy.authorize(peer))
    }

    @Test fun trustConfigurationCopiesInputs() {
        val profiles = mutableSetOf(profile)
        val clients = mutableSetOf(peer)
        policy.configure(TrustConfiguration(profiles, clients))
        policy.selectMode(RecoveryMode.AUTOMATIC)
        profiles.clear()
        clients.add(other)
        assertNotNull(policy.authorize(peer))
        assertNull(policy.authorize(other))
    }

    @Test fun temporaryRequiresExplicitBoundedGrant() {
        temporary()
        assertNull(policy.authorize(peer))
        assertFalse(policy.grantTemporary(999))
        assertFalse(policy.grantTemporary(900001))
        assertTrue(policy.grantTemporary(1000))
        val permit = requireNotNull(policy.authorize(peer))
        time += 999
        assertTrue(policy.isCurrent(peer, permit))
        time += 1
        assertFalse(policy.isCurrent(peer, permit))
        assertNull(policy.authorize(peer))
    }

    @Test fun grantHandoffRequiresOriginalLinkEpoch() {
        temporary()
        val original = requireNotNull(current)
        current = original.copy(sessionId = original.sessionId + 1)
        assertFalse(policy.grantTemporary(1000, original))
        assertNull(policy.authorize(peer))
        assertTrue(policy.grantTemporary(1000, requireNotNull(current)))
        assertNotNull(policy.authorize(peer))
    }

    @Test fun delayedHandoffCannotExtendAuthorization() {
        temporary()
        time = 800L
        assertTrue(policy.grantTemporary(1000, link, 100L))
        assertEquals(1100L, policy.temporaryDeadlineMillis())
        time = 1100L
        assertNull(policy.authorize(peer))
        assertFalse(policy.grantTemporary(1000, link, 100L))
        assertFalse(policy.grantTemporary(1000, link, 1101L))
        assertFalse(policy.grantTemporary(1000, link, -1L))
        assertNull(policy.authorize(peer))
    }

    @Test fun displayDeadlineNeverExtendsOrResurrectsGrant() {
        temporary()
        assertTrue(policy.grantTemporary(1000))
        assertEquals(1100L, policy.temporaryDeadlineMillis())
        time += 999
        assertEquals(1100L, policy.temporaryDeadlineMillis())
        time++
        assertNull(policy.authorize(peer))
        assertNull(policy.temporaryDeadlineMillis())
        assertEquals(TemporaryGrantEnd.EXPIRED, policy.temporaryGrantEnd())
    }

    @Test fun terminationReasonIsStickyUntilNewGrant() {
        temporary()
        assertTrue(policy.grantTemporary(1000))
        assertNull(policy.temporaryGrantEnd())
        time += 1000
        assertNull(policy.authorize(peer))
        assertEquals(TemporaryGrantEnd.EXPIRED, policy.temporaryGrantEnd())
        policy.networkChanged()
        policy.stop()
        assertEquals(TemporaryGrantEnd.EXPIRED, policy.temporaryGrantEnd())
        policy.selectMode(RecoveryMode.TEMPORARY)
        assertTrue(policy.grantTemporary(1000))
        assertNull(policy.temporaryGrantEnd())
        policy.networkChanged()
        assertEquals(TemporaryGrantEnd.NETWORK_CHANGED, policy.temporaryGrantEnd())
        assertNull(policy.authorize(peer))
    }

    @Test fun clockFailureAndExplicitStopHaveDistinctReasons() {
        temporary()
        assertTrue(policy.grantTemporary(1000))
        clockError = true
        assertNull(policy.authorize(peer))
        assertEquals(TemporaryGrantEnd.CLOCK_INVALID, policy.temporaryGrantEnd())
        clockError = false
        assertTrue(policy.grantTemporary(1000))
        policy.stop()
        assertEquals(TemporaryGrantEnd.REVOKED, policy.temporaryGrantEnd())
    }

    @Test fun grantReplacementInvalidatesOldPermit() {
        temporary()
        assertTrue(policy.grantTemporary(1000))
        val permit = requireNotNull(policy.authorize(peer))
        assertTrue(policy.grantTemporary(2000))
        assertFalse(policy.isCurrent(peer, permit))
        assertNotNull(policy.authorize(peer))
        assertFalse(policy.grantTemporary(0))
        assertNull(policy.authorize(peer))
    }

    @Test fun networkChangeRevokesTemporaryEvenWithIdenticalSnapshot() {
        temporary()
        assertTrue(policy.grantTemporary(1000))
        val permit = requireNotNull(policy.authorize(peer))
        policy.networkChanged()
        assertFalse(policy.isCurrent(peer, permit))
        assertNull(policy.authorize(peer))
    }

    @Test fun freshProbeDetectsLinkEpochAndAddressChange() {
        temporary()
        assertTrue(policy.grantTemporary(1000))
        val permit = requireNotNull(policy.authorize(peer))
        current = link.copy(sessionId = 2)
        assertFalse(policy.isCurrent(peer, permit))
        assertTrue(policy.grantTemporary(1000))
        val second = requireNotNull(policy.authorize(peer))
        current = current!!.copy(subnet = PrivateIpv4Subnet(ip("192.168.7.11"), 24))
        assertFalse(policy.isCurrent(peer, second))
    }

    @Test fun permissionLossAndProbeFailureFailClosed() {
        temporary()
        assertTrue(policy.grantTemporary(1000))
        val permit = requireNotNull(policy.authorize(peer))
        probeError = true
        assertFalse(policy.isCurrent(peer, permit))
        assertNull(policy.bindingAddress())
        probeError = false
        assertNull(policy.authorize(peer))
        automatic()
        current = null
        assertNull(policy.authorize(peer))
    }

    @Test fun monotonicClockFailureRevokesGrant() {
        temporary()
        assertTrue(policy.grantTemporary(1000))
        val permit = requireNotNull(policy.authorize(peer))
        time = 99
        assertFalse(policy.isCurrent(peer, permit))
        time = 101
        assertNull(policy.authorize(peer))
        assertTrue(policy.grantTemporary(1000))
        clockError = true
        assertNull(policy.authorize(peer))
        clockError = false
        assertNull(policy.authorize(peer))
    }

    @Test fun configurationAndModeChangeRevokeInFlightPermit() {
        automatic()
        val permit = requireNotNull(policy.authorize(peer))
        policy.configure(TrustConfiguration(setOf(profile)))
        assertFalse(policy.isCurrent(peer, permit))
        val next = requireNotNull(policy.authorize(peer))
        policy.selectMode(RecoveryMode.TEMPORARY)
        assertFalse(policy.isCurrent(peer, next))
        assertNull(policy.authorize(peer))
        policy.configure(null)
        assertNull(policy.bindingAddress())
    }

    @Test fun emergencyStopAndExplicitRestart() {
        automatic()
        val permit = requireNotNull(policy.authorize(peer))
        policy.stop()
        assertFalse(policy.isCurrent(peer, permit))
        assertNull(policy.bindingAddress())
        policy.selectMode(RecoveryMode.AUTOMATIC)
        assertNotNull(policy.authorize(peer))
        assertFalse(policy.isCurrent(peer, permit))
    }
}
