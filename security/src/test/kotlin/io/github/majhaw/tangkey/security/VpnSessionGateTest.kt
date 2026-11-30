// SPDX-License-Identifier: GPL-3.0-only
package io.github.majhaw.tangkey.security

import java.net.Inet4Address
import java.net.InetAddress
import org.junit.jupiter.api.Assertions.*
import org.junit.jupiter.api.Test

class VpnSessionGateTest {
    private fun ip(a: Int, b: Int, c: Int, d: Int) =
        InetAddress.getByAddress(byteArrayOf(a.toByte(), b.toByte(), c.toByte(), d.toByte())) as Inet4Address
    private val local = ip(10, 8, 0, 2)
    private val pi = ip(192, 168, 1, 20)
    private val other = ip(192, 168, 1, 21)
    private val profile = VpnProfile(local, setOf(pi))
    private val endpoint = VpnEndpoint("tun0", local, 32)
    private val evidence = VpnEvidence(12, endpoint, setOf(pi, other))
    private val gate = VpnSessionGate()
    private fun review(): VpnSessionGate.Review {
        gate.observe(evidence)
        return requireNotNull(gate.review(profile) { evidence })
    }
    private fun session(): VpnSessionGate.Session =
        requireNotNull(gate.confirm(review()) { evidence })

    @Test fun privateHostRouteAndRoutedPeerAreSupported() {
        val s = session()
        assertTrue(gate.current(s) { evidence })
        assertTrue(gate.accepts(s, "tun0", local, pi) { evidence })
        assertFalse(gate.accepts(s, "tun0", local, other) { evidence })
        assertFalse(gate.accepts(s, "wlan0", local, pi) { evidence })
        assertFalse(gate.accepts(s, "tun0", other, pi) { evidence })
    }

    @Test fun explicitNonemptyPrivateClientsAndImmutableSnapshots() {
        assertThrows(IllegalArgumentException::class.java) { VpnProfile(local, emptySet()) }
        assertThrows(IllegalArgumentException::class.java) { VpnProfile(local, setOf(local)) }
        assertThrows(IllegalArgumentException::class.java) { VpnProfile(local, setOf(ip(8, 8, 8, 8))) }
        assertThrows(IllegalArgumentException::class.java) { VpnEndpoint("lo", local, 32) }
        assertThrows(IllegalArgumentException::class.java) { VpnEndpoint("tun0", local, 0) }
        val mutable = mutableSetOf(pi)
        val p = VpnProfile(local, mutable)
        val e = VpnEvidence(12, endpoint, mutable)
        mutable.clear()
        assertEquals(setOf(pi), p.clients)
        assertEquals(setOf(pi), e.routedClients)
    }

    @Test fun absentOrMismatchedRouteAndLocalAddressDeny() {
        assertNull(gate.review(profile) { evidence })
        val missing = VpnEvidence(12, endpoint, setOf(other))
        gate.observe(missing)
        assertNull(gate.review(profile) { missing })
        gate.observe(evidence)
        assertNull(gate.review(VpnProfile(other, setOf(pi))) { evidence })
    }

    @Test fun confirmationIsOneUseAndNotTransferable() {
        val r = review()
        val foreign = VpnSessionGate()
        foreign.observe(evidence)
        assertNull(foreign.confirm(r) { evidence })
        val s = requireNotNull(gate.confirm(r) { evidence })
        assertNull(gate.confirm(r) { evidence })
        assertTrue(gate.current(s) { evidence })
        assertFalse(foreign.current(s) { evidence })
    }

    @Test fun newReviewRevokesOldSessionAndPendingReview() {
        val s = session()
        val first = review()
        val second = review()
        assertFalse(gate.current(s) { evidence })
        assertNull(gate.confirm(first) { evidence })
        assertNotNull(gate.confirm(second) { evidence })
    }

    @Test fun sameAddressReconnectRequiresNewConfirmation() {
        val s = session()
        gate.invalidate()
        gate.observe(evidence)
        assertFalse(gate.current(s) { evidence })
        val r = review()
        gate.invalidate()
        gate.observe(evidence)
        assertNull(gate.confirm(r) { evidence })
        assertTrue(gate.current(session()) { evidence })
    }

    @Test fun changedAndRestoredEvidenceRevokesWithoutInterveningProbe() {
        for (changed in listOf(VpnEvidence(13, endpoint, setOf(pi, other)),
            VpnEvidence(12, endpoint.copy(interfaceName = "tun1"), setOf(pi, other)),
            VpnEvidence(12, endpoint, setOf(pi)))) {
            val s = session()
            gate.observe(changed)
            gate.observe(evidence)
            assertFalse(gate.current(s) { evidence })
        }
    }

    @Test fun completeDuplicateDoesNotRevokeButFailedReadDoes() {
        val s = session()
        gate.observe(VpnEvidence(12, endpoint, setOf(other, pi)))
        assertTrue(gate.current(s) { evidence })
        assertFalse(gate.current(s) { error("lost permission") })
        gate.observe(evidence)
        assertFalse(gate.current(s) { evidence })
    }

    @Test fun callbackDuringReviewOrConfirmationCannotAuthorizeStaleEvidence() {
        gate.observe(evidence)
        assertNull(gate.review(profile) { gate.invalidate(); gate.observe(evidence); evidence })
        val r = review()
        assertNull(gate.confirm(r) { gate.invalidate(); gate.observe(evidence); evidence })
        val s = session()
        assertFalse(gate.current(s) { gate.invalidate(); gate.observe(evidence); evidence })
    }

    @Test fun closeIsTerminal() {
        val s = session()
        gate.close()
        gate.observe(evidence)
        assertFalse(gate.current(s) { evidence })
        assertNull(gate.review(profile) { evidence })
    }

    @Test fun longestPrefixDeniesExclusionsAndAlternateIngress() {
        val direct = VpnRoute(ip(192, 168, 1, 0), 24, "tun0", true)
        assertTrue(directVpnRoute("tun0", pi, listOf(direct)))
        val excluded = VpnRoute(pi, 32, "tun0", false)
        val otherDevice = VpnRoute(pi, 32, "wlan0", true)
        for (bad in listOf(excluded, otherDevice))
            assertFalse(directVpnRoute("tun0", pi, listOf(direct, bad)))
        assertFalse(directVpnRoute("tun0", pi, listOf(direct, direct)))
        assertFalse(directVpnRoute("tun0", pi, emptyList()))
        assertFalse(directVpnRoute("tun0", ip(8, 8, 8, 8), listOf(VpnRoute(ip(0, 0, 0, 0), 0, "tun0", true))))
    }

    @Test fun defaultRouteAndExactHostRouteMustBeCanonical() {
        val default = VpnRoute(ip(0, 0, 0, 0), 0, "tun0", true)
        assertTrue(directVpnRoute("tun0", pi, listOf(default)))
        val host = VpnRoute(pi, 32, "tun0", true)
        assertTrue(directVpnRoute("tun0", pi, listOf(host)))
        assertFalse(directVpnRoute("tun0", other, listOf(host)))
        assertThrows(IllegalArgumentException::class.java) { VpnRoute(pi, 24, "tun0", true) }
        assertThrows(IllegalArgumentException::class.java) { VpnRoute(pi, 33, "tun0", true) }
    }
}
