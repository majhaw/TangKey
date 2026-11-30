// SPDX-License-Identifier: GPL-3.0-only
package io.github.majhaw.tangkey.security

import java.net.Inet4Address
import java.net.InetAddress
import java.security.MessageDigest
import org.junit.jupiter.api.Assertions.*
import org.junit.jupiter.api.Test

class ServerSettingsTest {
    private val profile = WifiProfile.of("Home", "10:22:33:44:55:66")
    private val second = WifiProfile.of("Étage", "10:22:33:44:55:67")
    private fun ip(last: Int) = InetAddress.getByAddress(
        byteArrayOf(192.toByte(), 168.toByte(), 7, last.toByte())
    ) as Inet4Address
    private val peer = ip(20)
    private val codec = ServerSettingsCodec
    private fun recalculate(record: ByteArray, change: (ByteArray) -> Unit): ByteArray {
        val body = record.copyOfRange(0, record.size - 32)
        change(body)
        return body + MessageDigest.getInstance("SHA-256").digest(body)
    }

    @Test fun canonicalRoundTripAndOrderIndependent() {
        val first = ServerSettings(65535, linkedSetOf(profile, second), linkedSetOf(peer, ip(21)))
        val reordered = ServerSettings(65535, linkedSetOf(second, profile), linkedSetOf(ip(21), peer))
        val encoded = codec.encode(first)
        assertArrayEquals(encoded, codec.encode(reordered))
        val restored = codec.decode(encoded)
        assertEquals(first.port, restored.port)
        assertEquals(first.profiles, restored.profiles)
        assertEquals(first.allowedClients, restored.allowedClients)
    }

    @Test fun distinguishesOpenAllowlistFromEmptyDenyAll() {
        val open = codec.decode(codec.encode(ServerSettings()))
        val empty = codec.decode(codec.encode(ServerSettings(allowedClients = emptySet())))
        assertNull(open.allowedClients)
        assertEquals(emptySet<Inet4Address>(), empty.allowedClients)
        assertFalse(codec.encode(open).contentEquals(codec.encode(empty)))
    }

    @Test fun rejectsCorruptionTruncationAndOversize() {
        val record = codec.encode(ServerSettings(profiles = setOf(profile)))
        val changed = record.clone().apply { this[5] = (this[5].toInt() xor 1).toByte() }
        assertThrows(Exception::class.java) { codec.decode(changed) }
        assertThrows(Exception::class.java) { codec.decode(record.copyOf(record.size - 1)) }
        assertThrows(Exception::class.java) { codec.decode(ByteArray(codec.MAX_BYTES + 1)) }
    }

    @Test fun rejectsUnknownVersionAndMalformedUtf8EvenWithValidDigest() {
        val record = codec.encode(ServerSettings(profiles = setOf(profile)))
        assertThrows(Exception::class.java) { codec.decode(recalculate(record) { it[3] = 2 }) }
        assertThrows(Exception::class.java) { codec.decode(recalculate(record) { it[8] = 0xff.toByte() }) }
    }

    @Test fun boundsAndPrivateClientValidation() {
        assertThrows(IllegalArgumentException::class.java) { ServerSettings(1023) }
        assertThrows(IllegalArgumentException::class.java) { ServerSettings(65536) }
        val public = InetAddress.getByAddress(byteArrayOf(8, 8, 8, 8)) as Inet4Address
        assertThrows(IllegalArgumentException::class.java) { ServerSettings(allowedClients = setOf(public)) }
        assertThrows(IllegalArgumentException::class.java) {
            ServerSettings(allowedClients = (1..65).map(::ip).toSet())
        }
    }

    @Test fun snapshotsInputCollections() {
        val profiles = mutableSetOf(profile)
        val clients = mutableSetOf(peer)
        val settings = ServerSettings(profiles = profiles, allowedClients = clients)
        profiles.clear()
        clients.clear()
        assertEquals(setOf(profile), settings.profiles)
        assertEquals(setOf(peer), settings.allowedClients)
    }

    @Test fun applyingPersistedSettingsAlwaysRevokesExistingAuthorization() {
        val settings = ServerSettings(profiles = setOf(profile))
        val policy = RecoveryAuthorization({ 100L }) {
            WifiLink(1, profile, PrivateIpv4Subnet(ip(10), 24))
        }
        settings.applyDisabled(policy)
        policy.selectMode(RecoveryMode.TEMPORARY)
        assertTrue(policy.grantTemporary(1000))
        val permit = requireNotNull(policy.authorize(peer))
        codec.decode(codec.encode(settings)).applyDisabled(policy)
        assertFalse(policy.isCurrent(peer, permit))
        assertNull(policy.openBinding())
        assertNull(policy.authorize(peer))
        policy.selectMode(RecoveryMode.AUTOMATIC)
        assertNotNull(policy.authorize(peer))
    }

    @Test fun legacyRecordRemainsByteIdenticalAndNeverEnablesVpn() {
        val body = byteArrayOf(0x54, 0x4b, 0x53, 1, 0x23, 0x82.toByte(), 0, 0xff.toByte())
        val record = body + MessageDigest.getInstance("SHA-256").digest(body)
        val restored = codec.decode(record)
        assertEquals(9090, restored.port)
        assertNull(restored.vpnProfile)
        assertNull(restored.allowedClients)
        assertArrayEquals(record, codec.encode(restored))
    }

    @Test fun vpnRoundTripPreservesWifiAndCanonicalClientOrder() {
        val a = ServerSettings(9091, setOf(profile), emptySet(), VpnProfile(ip(10), linkedSetOf(peer, ip(21))))
        val b = ServerSettings(9091, setOf(profile), emptySet(), VpnProfile(ip(10), linkedSetOf(ip(21), peer)))
        val encoded = codec.encode(a)
        assertEquals(2, encoded[3].toInt())
        assertArrayEquals(encoded, codec.encode(b))
        val restored = codec.decode(encoded)
        assertEquals(a.profiles, restored.profiles)
        assertEquals(a.allowedClients, restored.allowedClients)
        assertEquals(ip(10), restored.vpnProfile?.localAddress)
        assertEquals(setOf(peer, ip(21)), restored.vpnProfile?.clients)
        assertArrayEquals(encoded, codec.encode(restored))
    }

    @Test fun malformedVpnRecordFailsEvenWithCorrectDigest() {
        val record = codec.encode(ServerSettings(vpnProfile = VpnProfile(ip(10), setOf(peer, ip(21)))))
        // V2 suffix is local (4), count (1), peers (8).
        val offset = record.size - 32 - 13
        assertThrows(Exception::class.java) { codec.decode(recalculate(record) { it[offset + 4] = 0 }) }
        assertThrows(Exception::class.java) { codec.decode(recalculate(record) { it[offset] = 8 }) }
        assertThrows(Exception::class.java) {
            codec.decode(recalculate(record) { it.copyInto(it, offset + 9, offset + 5, offset + 9) })
        }
        assertThrows(Exception::class.java) {
            codec.decode(recalculate(record) { it.copyInto(it, offset + 5, offset, offset + 4) })
        }
        assertThrows(Exception::class.java) { codec.decode(recalculate(record) { it[3] = 1 }) }
    }
}
