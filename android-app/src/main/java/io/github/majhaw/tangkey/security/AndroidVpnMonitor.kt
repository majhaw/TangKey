// SPDX-License-Identifier: GPL-3.0-only
package io.github.majhaw.tangkey.security

import android.Manifest
import android.annotation.TargetApi
import android.content.Context
import android.content.pm.PackageManager
import android.net.ConnectivityManager
import android.net.LinkAddress
import android.net.LinkProperties
import android.net.Network
import android.net.NetworkCapabilities
import android.net.RouteInfo
import android.os.Build
import java.net.Inet4Address
import java.net.InetAddress

/** Read-only candidate observer. No socket, VPN control, grant persistence or mode selection. */
internal class AndroidVpnMonitor(context: Context, private val profile: VpnProfile) : AutoCloseable {
    private val app = context.applicationContext
    private val connectivity = requireNotNull(app.getSystemService(ConnectivityManager::class.java))
    private val gate = VpnSessionGate()
    private data class LinkSnapshot(
        val name: String?,
        val addresses: Set<LinkAddress>,
        val routes: Set<RouteInfo>
    ) {
        companion object {
            fun from(properties: LinkProperties) = LinkSnapshot(
                properties.interfaceName, properties.linkAddresses.toSet(), properties.routes.toSet())
        }
    }
    private data class Observation(
        val network: Network? = null,
        val capabilities: NetworkCapabilities? = null,
        val link: LinkSnapshot? = null,
        val blocked: Boolean? = null
    )
    private var observation = Observation()
    private var registered = false
    private var closed = false

    private fun has(permission: String) =
        app.checkSelfPermission(permission) == PackageManager.PERMISSION_GRANTED

    private fun permissions() = has(Manifest.permission.ACCESS_NETWORK_STATE) &&
        (Build.VERSION.SDK_INT < 37 || has(Manifest.permission.ACCESS_LOCAL_NETWORK))

    private val callback = object : ConnectivityManager.NetworkCallback() {
        override fun onAvailable(network: Network) = available(network)
        override fun onLost(network: Network) = lost(network)
        override fun onCapabilitiesChanged(network: Network, caps: NetworkCapabilities) =
            update(network) { it.copy(capabilities = NetworkCapabilities(caps)) }
        override fun onLinkPropertiesChanged(network: Network, properties: LinkProperties) =
            update(network) { it.copy(link = LinkSnapshot.from(properties)) }
        override fun onBlockedStatusChanged(network: Network, blocked: Boolean) =
            update(network) { it.copy(blocked = blocked) }
    }

    @Synchronized fun start(): Boolean {
        if (closed) return false
        // Public RouteInfo.getType is available from API 33; don't silently
        // treat hidden throw/unreachable routes as successful on older devices.
        if (Build.VERSION.SDK_INT < 33 || safe { permissions() } != true) {
            if (registered) close()
            return false
        }
        if (registered) return true
        return try {
            connectivity.registerDefaultNetworkCallback(callback)
            registered = true
            true
        } catch (_: Exception) {
            close()
            false
        }
    }

    @Synchronized private fun available(network: Network) {
        if (closed) return
        observation = Observation(network = network)
        gate.invalidate()
    }

    @Synchronized private fun lost(network: Network) {
        if (closed || observation.network != network) return
        observation = Observation()
        gate.invalidate()
    }

    @Synchronized private fun update(network: Network, transform: (Observation) -> Observation) {
        if (closed || observation.network != network) return
        val next = safe { transform(observation) }
        if (next == null) {
            observation = Observation(network = network)
            gate.invalidate()
            return
        }
        if (next != observation) {
            gate.invalidate()
            observation = next
        }
        gate.observe(evidence(observation))
    }

    private fun eligible(caps: NetworkCapabilities): Boolean =
        caps.hasTransport(NetworkCapabilities.TRANSPORT_VPN) &&
        !caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_NOT_VPN) &&
        caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_NOT_SUSPENDED)

    private fun evidence(value: Observation): VpnEvidence? = safe {
        if (Build.VERSION.SDK_INT < 33 || value.blocked != false) return@safe null
        val network = value.network ?: return@safe null
        val caps = value.capabilities ?: return@safe null
        if (!eligible(caps)) return@safe null
        val link = value.link ?: return@safe null
        val name = link.name ?: return@safe null
        val address = link.addresses.filter { it.address is Inet4Address }.singleOrNull()
            ?: return@safe null
        val endpoint = VpnEndpoint(name, address.address as Inet4Address, address.prefixLength)
        if (endpoint.localAddress != profile.localAddress) return@safe null
        val routed = profile.clients.filterTo(linkedSetOf()) { directVpnRoute(name, it, link.routes) }
        if (routed != profile.clients) return@safe null
        VpnEvidence(network.networkHandle, endpoint, routed)
    }

    /** Independent live read outside callback and monitor locks. Blocked status
     * comes from the callback; Android does not expose a synchronous equivalent. */
    private fun live(): VpnEvidence? = safe {
        val before = synchronized(this) {
            if (closed || !registered) return@safe null
            observation
        }
        if (!permissions() || connectivity.boundNetworkForProcess != null) return@safe null
        val network = connectivity.activeNetwork ?: return@safe null
        if (network != before.network) return@safe null
        val caps = connectivity.getNetworkCapabilities(network) ?: return@safe null
        val properties = connectivity.getLinkProperties(network) ?: return@safe null
        val fresh = Observation(network, caps, LinkSnapshot.from(properties), before.blocked)
        if (fresh != before || connectivity.activeNetwork != network ||
            connectivity.boundNetworkForProcess != null || !permissions()) return@safe null
        if (synchronized(this) { closed || observation !== before }) return@safe null
        evidence(fresh)
    }

    fun review(): VpnSessionGate.Review? = gate.review(profile, ::live)
    fun confirm(review: VpnSessionGate.Review): VpnSessionGate.Session? = gate.confirm(review, ::live)
    fun current(session: VpnSessionGate.Session): Boolean = gate.current(session, ::live)

    @Synchronized override fun close() {
        if (closed) return
        closed = true
        gate.close()
        observation = Observation()
        if (registered) safe { connectivity.unregisterNetworkCallback(callback) }
        registered = false
    }

    private inline fun <T> safe(block: () -> T): T? =
        try { block() } catch (_: Exception) { null } catch (_: LinkageError) { null }
}

/** Longest-prefix route selection, including more-specific exclusions. Never
 * fall back to a less-specific route or an alternate interface on ambiguity. */
@TargetApi(33)
internal fun directVpnRoute(device: String, peer: InetAddress, routes: Collection<RouteInfo>): Boolean {
    if (Build.VERSION.SDK_INT < 33 || peer !is Inet4Address || !peer.isSiteLocalAddress) return false
    val matching = routes.filter { it.destination.address is Inet4Address && it.matches(peer) }
    val longest = matching.maxOfOrNull { it.destination.prefixLength } ?: return false
    val selected = matching.filter { it.destination.prefixLength == longest }.singleOrNull() ?: return false
    return selected.type == RouteInfo.RTN_UNICAST && selected.`interface` == device && !selected.hasGateway()
}
