// SPDX-License-Identifier: GPL-3.0-only
package io.github.majhaw.tangkey.security

import java.net.Inet4Address
import java.net.InetAddress
import java.util.Locale

/** Exact, case-sensitive UTF-8 SSID and canonical unicast BSSID; not authentication. */
data class WifiProfile(val ssid: String, val bssid: String) {
    init {
        require(Charsets.UTF_8.newEncoder().canEncode(ssid) &&
            ssid.toByteArray(Charsets.UTF_8).size in 1..32 &&
            ssid.none { it.isISOControl() } &&
            ssid != "<unknown ssid>" && ssid != "<unknown>") { "Invalid SSID" }
        require(bssid.matches(Regex("[0-9a-f]{2}(:[0-9a-f]{2}){5}")) &&
            (bssid.substring(0, 2).toInt(16) and 1) == 0 &&
            bssid != "00:00:00:00:00:00" && bssid != "02:00:00:00:00:00") { "Invalid BSSID" }
    }

    companion object {
        fun of(ssid: String, bssid: String) = WifiProfile(ssid, bssid.lowercase(Locale.ROOT))
    }
}

/**
 * Initial qualification profile: one directly connected RFC 1918 IPv4 subnet.
 * No DNS lookups, wildcard addresses, IPv6, VPN, hotspot, loopback or public IPs.
 * Prefix must remain inside a private address block; /31 and /32 are unsupported.
 */
data class PrivateIpv4Subnet(val localAddress: Inet4Address, val prefixLength: Int) {
    private val local = number(localAddress)
    private val minimumPrefix = privatePrefix(local)
    private val mask = if (prefixLength in 1..30) (0xffffffffL shl (32 - prefixLength)) and 0xffffffffL else 0L
    private val network = local and mask
    private val broadcast = network or (mask xor 0xffffffffL)

    init {
        require(minimumPrefix != null && prefixLength in minimumPrefix..30 &&
            local != network && local != broadcast) { "Invalid private IPv4 link" }
    }

    fun accepts(peer: InetAddress): Boolean {
        if (peer !is Inet4Address) return false
        val ip = number(peer)
        return privatePrefix(ip) != null && (ip and mask) == network &&
            ip != network && ip != broadcast && ip != local
    }

    companion object {
        private fun number(ip: Inet4Address): Long =
            ip.address.fold(0L) { acc, b -> (acc shl 8) or (b.toLong() and 255L) }

        private fun privatePrefix(ip: Long): Int? = when {
            ip ushr 24 == 10L -> 8
            ip ushr 20 == 0xac1L -> 12
            ip ushr 16 == 0xc0a8L -> 16
            else -> null
        }
    }
}

/**
 * Immutable observation supplied ONLY by the future Android network adapter.
 * sessionId identifies a live link epoch, not an SSID or a persistent network ID.
 * Adapter must reject missing/redacted identity, VPN, unverified transport,
 * ambiguous interfaces and permission loss before returning an observation.
 */
data class WifiLink(val sessionId: Long, val profile: WifiProfile, val subnet: PrivateIpv4Subnet,
                    val interfaceName: String? = null) {
    init {
        require(sessionId > 0)
        require(interfaceName == null || (interfaceName.matches(Regex("[A-Za-z0-9_.-]{1,15}")) &&
            interfaceName !in setOf("lo", ".", "..")))
    }
}

/** Immutable trust configuration. null client set means any permitted on-link peer; empty denies all. */
class TrustConfiguration(profiles: Set<WifiProfile>, allowedClients: Set<Inet4Address>? = null) {
    private val trusted = profiles.toSet()
    private val clients = allowedClients?.toSet()

    init {
        require(trusted.size <= 32 && (clients?.size ?: 0) <= 64)
    }

    internal fun trusts(link: WifiLink) = link.profile in trusted
    internal fun accepts(link: WifiLink, peer: InetAddress) =
        trusts(link) && link.subnet.accepts(peer) && (clients == null || peer in clients)
}
