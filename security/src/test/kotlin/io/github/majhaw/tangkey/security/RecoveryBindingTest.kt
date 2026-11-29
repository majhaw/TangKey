// SPDX-License-Identifier: GPL-3.0-only
package io.github.majhaw.tangkey.security

import java.net.Inet4Address
import java.net.InetAddress
import org.junit.jupiter.api.Assertions.*
import org.junit.jupiter.api.Test

class RecoveryBindingTest {
    private fun ip(last: Int) = InetAddress.getByAddress(
        byteArrayOf(192.toByte(), 168.toByte(), 7, last.toByte())
    ) as Inet4Address
    private val profile = WifiProfile.of("Home", "10:22:33:44:55:66")
    private val local = ip(10)
    private val peer = ip(20)
    private val other = ip(21)
    private val link = WifiLink(1, profile, PrivateIpv4Subnet(local, 24))
    private var current: WifiLink? = link
    private var time = 100L
    private val config = TrustConfiguration(setOf(profile), setOf(peer, other))
    private val policy = RecoveryAuthorization({ time }, { current })
    private fun automatic() {
        policy.configure(config)
        policy.selectMode(RecoveryMode.AUTOMATIC)
    }
    private fun binding() = requireNotNull(policy.openBinding())

    @Test fun defaultDisabledAndUntrustedNetworkDenyBinding() {
        assertNull(policy.openBinding())
        automatic()
        current = link.copy(profile = profile.copy(ssid = "Other"))
        assertNull(policy.openBinding())
    }

    @Test fun validBindingChecksActualLocalAndPeer() {
        automatic()
        val binding = binding()
        assertEquals(local, binding.localAddress)
        assertTrue(policy.bindingCurrent(binding))
        assertTrue(policy.connectionCurrent(binding, local, peer))
        assertFalse(policy.connectionCurrent(binding, ip(11), peer))
        assertFalse(policy.connectionCurrent(binding, local, ip(22)))
        assertFalse(policy.connectionCurrent(binding, InetAddress.getByAddress(ByteArray(4)), peer))
        assertFalse(policy.connectionCurrent(binding, local, local))
    }

    @Test fun capturedPeerCannotBeReplacedEvenByAnotherAllowedPeer() {
        automatic()
        val binding = binding()
        val connection = policy.connectionPolicy(binding, local, peer)
        val permit = requireNotNull(connection.authorize(peer))
        assertTrue(connection.isCurrent(peer, permit))
        assertNull(connection.authorize(other))
        assertFalse(connection.isCurrent(other, permit))
        assertNull(policy.connectionPolicy(binding, ip(11), peer).authorize(peer))
    }

    @Test fun sameAddressNewNetworkRevokesOldListenerAndConnection() {
        automatic()
        val old = binding()
        val connection = policy.connectionPolicy(old, local, peer)
        val permit = requireNotNull(connection.authorize(peer))
        current = link.copy(sessionId = 2)
        assertFalse(policy.bindingCurrent(old))
        assertFalse(connection.isCurrent(peer, permit))
        assertNull(connection.authorize(peer))
        val next = binding()
        assertEquals(old.localAddress, next.localAddress)
        assertTrue(policy.connectionCurrent(next, local, peer))
    }

    @Test fun explicitEventAndConfigurationInvalidateBinding() {
        automatic()
        val first = binding()
        policy.networkChanged()
        assertFalse(policy.bindingCurrent(first))
        val second = binding()
        policy.configure(config)
        assertFalse(policy.bindingCurrent(second))
        assertNotNull(policy.openBinding())
    }

    @Test fun temporaryBindingRequiresGrantAndExpires() {
        policy.configure(config)
        policy.selectMode(RecoveryMode.TEMPORARY)
        assertNull(policy.openBinding())
        assertTrue(policy.grantTemporary(1000))
        val binding = binding()
        val connection = policy.connectionPolicy(binding, local, peer)
        val permit = requireNotNull(connection.authorize(peer))
        time += 999
        assertTrue(connection.isCurrent(peer, permit))
        time++
        assertFalse(policy.bindingCurrent(binding))
        assertFalse(connection.isCurrent(peer, permit))
        assertNull(policy.openBinding())
    }

    @Test fun grantReplacementDoesNotUpgradeOldListener() {
        policy.configure(config)
        policy.selectMode(RecoveryMode.TEMPORARY)
        assertTrue(policy.grantTemporary(1000))
        val old = binding()
        assertTrue(policy.grantTemporary(2000))
        assertFalse(policy.bindingCurrent(old))
        assertTrue(policy.bindingCurrent(binding()))
    }

    @Test fun bindingCannotCrossPolicyInstancesAndStopRevokes() {
        automatic()
        val binding = binding()
        val otherPolicy = RecoveryAuthorization({ time }, { current })
        otherPolicy.configure(config)
        otherPolicy.selectMode(RecoveryMode.AUTOMATIC)
        assertNotNull(otherPolicy.openBinding())
        assertFalse(otherPolicy.bindingCurrent(binding))
        assertNull(otherPolicy.connectionPolicy(binding, local, peer).authorize(peer))
        policy.stop()
        assertFalse(policy.bindingCurrent(binding))
        policy.selectMode(RecoveryMode.AUTOMATIC)
        assertFalse(policy.bindingCurrent(binding))
        assertNotNull(policy.openBinding())
    }
}
