// SPDX-License-Identifier: GPL-3.0-only
package io.github.majhaw.tangkey.security

import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.DataInputStream
import java.io.DataOutputStream
import java.net.Inet4Address
import java.net.InetAddress
import java.security.MessageDigest
import java.util.Collections

/** Persistent preferences only. No active mode, grant, key or live network epoch. */
class ServerSettings(
    val port: Int = 9090,
    profiles: Set<WifiProfile> = emptySet(),
    allowedClients: Set<Inet4Address>? = null,
    val vpnProfile: VpnProfile? = null
) {
    val profiles: Set<WifiProfile> = Collections.unmodifiableSet(LinkedHashSet(profiles))
    val allowedClients: Set<Inet4Address>? =
        allowedClients?.let { Collections.unmodifiableSet(LinkedHashSet(it)) }
    init {
        require(port in 1024..65535)
        require(this.profiles.size <= 32 && (this.allowedClients?.size ?: 0) <= 64)
        require(this.allowedClients.orEmpty().all { it.isSiteLocalAddress })
    }
    fun trustConfiguration() = TrustConfiguration(profiles, allowedClients)

    /** Applying preferences always disables authorization and revokes existing grants. */
    fun applyDisabled(policy: RecoveryAuthorization) = synchronized(policy) {
        policy.stop()
        policy.configure(trustConfiguration())
    }
}

/** Bounded canonical binary record with an unkeyed corruption check, not authentication. */
object ServerSettingsCodec {
    const val MAX_BYTES = 4096
    private val magic = byteArrayOf(0x54, 0x4b, 0x53)
    // Keep exact V1 bytes when no VPN is configured; V2 always contains one VPN profile.
    private const val DIGEST_BYTES = 32

    fun encode(settings: ServerSettings): ByteArray {
        val output = ByteArrayOutputStream()
        DataOutputStream(output).use { out ->
            out.write(magic)
            out.writeByte(if (settings.vpnProfile == null) 1 else 2)
            out.writeShort(settings.port)
            out.writeByte(settings.profiles.size)
            for (profile in settings.profiles.sortedWith(compareBy(WifiProfile::ssid, WifiProfile::bssid))) {
                val ssid = profile.ssid.toByteArray(Charsets.UTF_8)
                out.writeByte(ssid.size)
                out.write(ssid)
                out.write(profile.bssid.toByteArray(Charsets.US_ASCII))
            }
            val clients = settings.allowedClients
            out.writeByte(clients?.size ?: 255)
            for (client in clients.orEmpty().sortedBy { it.hostAddress }) out.write(client.address)
            settings.vpnProfile?.let { vpn ->
                out.write(vpn.localAddress.address)
                out.writeByte(vpn.clients.size)
                for (client in vpn.clients.sortedBy { it.hostAddress }) out.write(client.address)
            }
        }
        val body = output.toByteArray()
        return (body + MessageDigest.getInstance("SHA-256").digest(body)).also {
            check(it.size <= MAX_BYTES)
        }
    }

    fun decode(record: ByteArray): ServerSettings {
        require(record.size in (magic.size + 5 + DIGEST_BYTES)..MAX_BYTES)
        val body = record.copyOfRange(0, record.size - DIGEST_BYTES)
        val digest = record.copyOfRange(body.size, record.size)
        require(MessageDigest.isEqual(MessageDigest.getInstance("SHA-256").digest(body), digest))
        val settings = DataInputStream(ByteArrayInputStream(body)).use { input ->
            fun bytes(size: Int) = ByteArray(size).also { input.readFully(it) }
            require(bytes(magic.size).contentEquals(magic))
            val version = input.readUnsignedByte()
            require(version == 1 || version == 2)
            val port = input.readUnsignedShort()
            val count = input.readUnsignedByte()
            require(count <= 32)
            val profiles = linkedSetOf<WifiProfile>()
            repeat(count) {
                val size = input.readUnsignedByte()
                require(size in 1..32)
                val raw = bytes(size)
                val ssid = Charsets.UTF_8.newDecoder().decode(java.nio.ByteBuffer.wrap(raw)).toString()
                val bssid = bytes(17).toString(Charsets.US_ASCII)
                require(profiles.add(WifiProfile(ssid, bssid)))
            }
            val clientCount = input.readUnsignedByte()
            require(clientCount == 255 || clientCount <= 64)
            val clients = if (clientCount == 255) null else linkedSetOf<Inet4Address>().also { set ->
                repeat(clientCount) { require(set.add(InetAddress.getByAddress(bytes(4)) as Inet4Address)) }
            }
            val vpn = if (version == 1) null else {
                val local = InetAddress.getByAddress(bytes(4)) as Inet4Address
                val vpnCount = input.readUnsignedByte()
                require(vpnCount in 1..64)
                val peers = linkedSetOf<Inet4Address>()
                repeat(vpnCount) { require(peers.add(InetAddress.getByAddress(bytes(4)) as Inet4Address)) }
                VpnProfile(local, peers)
            }
            require(input.read() == -1)
            ServerSettings(port, profiles, clients, vpn)
        }
        require(encode(settings).contentEquals(record))
        return settings
    }
}
