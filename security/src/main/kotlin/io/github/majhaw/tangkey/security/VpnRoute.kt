// SPDX-License-Identifier: GPL-3.0-only
package io.github.majhaw.tangkey.security

import java.net.Inet4Address
import java.net.InetAddress

/** Candidate from the platform route table. A default route is allowed only
 * when no more-specific route overrides it and the exact device matches. */
data class VpnRoute(
    val destination: Inet4Address,
    val prefixLength: Int,
    val interfaceName: String?,
    val directUnicast: Boolean
) {
    init {
        require(prefixLength in 0..32)
        require(number(destination) and mask(prefixLength) == number(destination))
    }

    internal fun matches(peer: Inet4Address): Boolean =
        number(peer) and mask(prefixLength) == number(destination)

    private fun number(ip: Inet4Address): Long =
        ip.address.fold(0L) { acc, b -> (acc shl 8) or (b.toLong() and 255L) }

    private fun mask(prefix: Int): Long =
        if (prefix == 0) 0L else (0xffffffffL shl (32 - prefix)) and 0xffffffffL
}

/** Never fall back to a less-specific route or alternate device on ambiguity. */
fun directVpnRoute(device: String, peer: InetAddress, routes: Collection<VpnRoute>): Boolean {
    if (peer !is Inet4Address || !peer.isSiteLocalAddress) return false
    val matching = routes.filter { it.matches(peer) }
    val longest = matching.maxOfOrNull { it.prefixLength } ?: return false
    val selected = matching.filter { it.prefixLength == longest }.singleOrNull() ?: return false
    return selected.directUnicast && selected.interfaceName == device
}
