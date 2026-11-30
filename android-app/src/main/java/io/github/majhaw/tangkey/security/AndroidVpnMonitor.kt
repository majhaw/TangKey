// SPDX-License-Identifier: GPL-3.0-only
package io.github.majhaw.tangkey.security

import android.Manifest
import android.annotation.TargetApi
import android.annotation.SuppressLint
import android.content.Context
import android.content.pm.PackageManager
import android.net.ConnectivityManager
import android.net.LinkAddress
import android.net.LinkProperties
import android.net.Network
import android.net.NetworkCapabilities
import android.net.NetworkRequest
import android.net.RouteInfo
import android.os.Build
import java.net.Inet4Address
import java.util.concurrent.atomic.AtomicReference

/** Non-identifying diagnostic categories; never a source of authorization. */
internal enum class VpnObservationEnd {
    AVAILABLE, LOST, BLOCKED_CHANGED, CAPABILITIES_CHANGED, LINK_CHANGED,
    CALLBACK_UNAVAILABLE, MONITOR_UNAVAILABLE, PERMISSION_LOST, PROCESS_BOUND,
    DEFAULT_NETWORK_CHANGED, LIVE_CAPABILITIES_MISSING, LIVE_LINK_MISSING,
    LIVE_CAPABILITIES_CHANGED, CAPABILITIES_WITH_METRIC_CHANGE,
    LIVE_CAPABILITIES_WITH_METRIC_CHANGE, LIVE_LINK_CHANGED, OBSERVATION_CHANGED,
    CAPABILITIES_PUBLIC_NON_METRIC_CHANGED, LIVE_CAPABILITIES_PUBLIC_NON_METRIC_CHANGED,
    CAPABILITIES_OPAQUE_ONLY_CHANGED, LIVE_CAPABILITIES_OPAQUE_ONLY_CHANGED,
    INELIGIBLE_EVIDENCE, PROBE_FAILED
}

/** Read-only candidate observer. No socket, VPN control, grant persistence or mode selection. */
internal class AndroidVpnMonitor(context: Context, private val profile: VpnProfile) : AutoCloseable {
    private val app = context.applicationContext
    private val connectivity = requireNotNull(app.getSystemService(ConnectivityManager::class.java))
    private val gate = VpnSessionGate()
    // Option C: independent passive observation, diagnostics only. Never
    // use its result as permission to serve a request or preserve a grant.
    private val continuity = VpnContinuityWitness()
    private var continuityRegistered = false
    fun continuityObservation(): VpnContinuityObservation = continuity.snapshot()

    private val continuityCallback = object : ConnectivityManager.NetworkCallback() {
        override fun onAvailable(network: Network) {
            continuity.available(network.networkHandle)
        }
        override fun onLost(network: Network) {
            continuity.lost(network.networkHandle)
        }
        override fun onCapabilitiesChanged(network: Network, caps: NetworkCapabilities) {
            continuity.eligibility(network.networkHandle, eligible(caps))
        }
        override fun onBlockedStatusChanged(network: Network, blocked: Boolean) {
            continuity.blocked(network.networkHandle, blocked)
        }
        override fun onUnavailable() { continuity.unavailable() }
    }

    private fun startContinuity() {
        try {
            // Clear implicit NOT_VPN, TRUSTED, NOT_RESTRICTED constraints.
            // Observe only applicable VPNs; no requestNetwork, no binding,
            // no other-UID visibility, no INTERNET/VALIDATED requirement.
            connectivity.registerNetworkCallback(vpnContinuityRequest(), continuityCallback)
            continuityRegistered = true
        } catch (_: Exception) { continuity.unavailable() }
          catch (_: LinkageError) { continuity.unavailable() }
    }
    private val firstEnd = AtomicReference<VpnObservationEnd?>(null)
    fun observationEnd(): VpnObservationEnd? = firstEnd.get()
    private fun note(reason: VpnObservationEnd) { firstEnd.compareAndSet(null, reason) }
    private fun deny(reason: VpnObservationEnd): VpnEvidence? { note(reason); return null }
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
    private var securityEpoch = Any()

    private fun invalidateEvidence() {
        securityEpoch = Any()
        gate.invalidate()
    }
    private var registered = false
    private var closed = false

    private fun permissions() = permissions(app)

    companion object {
        fun permissions(context: Context): Boolean = try {
            Build.VERSION.SDK_INT >= 33 &&
                context.checkSelfPermission(Manifest.permission.ACCESS_NETWORK_STATE) == PackageManager.PERMISSION_GRANTED &&
                (Build.VERSION.SDK_INT < 37 ||
                    context.checkSelfPermission(Manifest.permission.ACCESS_LOCAL_NETWORK) == PackageManager.PERMISSION_GRANTED)
        } catch (_: Exception) { false }
    }

    private val callback = object : ConnectivityManager.NetworkCallback() {
        override fun onAvailable(network: Network) = available(network)
        override fun onLost(network: Network) = lost(network)
        override fun onCapabilitiesChanged(network: Network, caps: NetworkCapabilities) =
            update(network, VpnObservationEnd.CAPABILITIES_CHANGED) { it.copy(capabilities = NetworkCapabilities(caps)) }
        override fun onLinkPropertiesChanged(network: Network, properties: LinkProperties) =
            update(network, VpnObservationEnd.LINK_CHANGED) { it.copy(link = LinkSnapshot.from(properties)) }
        override fun onBlockedStatusChanged(network: Network, blocked: Boolean) =
            update(network, VpnObservationEnd.BLOCKED_CHANGED) { it.copy(blocked = blocked) }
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
            startContinuity()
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
        note(VpnObservationEnd.AVAILABLE)
        invalidateEvidence()
    }

    @Synchronized private fun lost(network: Network) {
        if (closed || observation.network != network) return
        observation = Observation()
        note(VpnObservationEnd.LOST)
        invalidateEvidence()
    }

    @Synchronized private fun update(network: Network, reason: VpnObservationEnd, transform: (Observation) -> Observation) {
        if (closed || observation.network != network) return
        val next = safe { transform(observation) }
        if (next == null) {
            note(VpnObservationEnd.CALLBACK_UNAVAILABLE)
            observation = Observation(network = network)
            invalidateEvidence()
            return
        }
        if (next != observation) {
            note(if (reason == VpnObservationEnd.CAPABILITIES_CHANGED)
                capabilityEnd(observation.capabilities, next.capabilities, live = false) else reason)
            invalidateEvidence()
            observation = next
        }
        gate.observe(evidence(observation))
    }

    // Called only for a strict discrepancy. The projection is diagnostic;
    // even an apparent metric-only delta revokes exactly as before.
    private fun capabilityEnd(previous: NetworkCapabilities?, next: NetworkCapabilities?,
                              live: Boolean): VpnObservationEnd {
        val fallback = if (live) VpnObservationEnd.LIVE_CAPABILITIES_CHANGED
            else VpnObservationEnd.CAPABILITIES_CHANGED
        if (previous == null || next == null) return fallback
        return when (safe { capabilityObservation(previous).difference(capabilityObservation(next), false) }) {
            VpnCapabilityDifference.PUBLIC_NON_METRIC_CHANGED ->
                if (live) VpnObservationEnd.LIVE_CAPABILITIES_PUBLIC_NON_METRIC_CHANGED
                else VpnObservationEnd.CAPABILITIES_PUBLIC_NON_METRIC_CHANGED
            VpnCapabilityDifference.PUBLIC_METRIC_DELTA ->
                if (live) VpnObservationEnd.LIVE_CAPABILITIES_WITH_METRIC_CHANGE
                else VpnObservationEnd.CAPABILITIES_WITH_METRIC_CHANGE
            VpnCapabilityDifference.OPAQUE_ONLY_CHANGED ->
                if (live) VpnObservationEnd.LIVE_CAPABILITIES_OPAQUE_ONLY_CHANGED
                else VpnObservationEnd.CAPABILITIES_OPAQUE_ONLY_CHANGED
            else -> fallback
        }
    }

    // Restore the strict full comparison while evaluating Option C. The
    // previous metric exception remains only on the frozen #36 snapshot.
    private fun equivalentCapabilities(previous: NetworkCapabilities?, next: NetworkCapabilities?): Boolean =
        safe { previous == next } == true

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
        val routes = ipv4Routes(link.routes)
        val routed = profile.clients.filterTo(linkedSetOf()) { directVpnRoute(name, it, routes) }
        if (routed != profile.clients) return@safe null
        VpnEvidence(network.networkHandle, endpoint, routed)
    }

    /** Independent live read outside callback and monitor locks. Blocked status
     * comes from the callback; Android does not expose a synchronous equivalent. */
    private fun live(): VpnEvidence? {
        return try {
        val (before, epoch) = synchronized(this) {
            if (closed || !registered) return deny(VpnObservationEnd.MONITOR_UNAVAILABLE)
            observation to securityEpoch
        }
        if (!permissions()) return deny(VpnObservationEnd.PERMISSION_LOST)
        if (connectivity.boundNetworkForProcess != null) return deny(VpnObservationEnd.PROCESS_BOUND)
        val network = connectivity.activeNetwork ?: return deny(VpnObservationEnd.DEFAULT_NETWORK_CHANGED)
        if (network != before.network) return deny(VpnObservationEnd.DEFAULT_NETWORK_CHANGED)
        val caps = connectivity.getNetworkCapabilities(network) ?: return deny(VpnObservationEnd.LIVE_CAPABILITIES_MISSING)
        val properties = connectivity.getLinkProperties(network) ?: return deny(VpnObservationEnd.LIVE_LINK_MISSING)
        val fresh = Observation(network, caps, LinkSnapshot.from(properties), before.blocked)
        if (!equivalentCapabilities(fresh.capabilities, before.capabilities)) return deny(
            capabilityEnd(before.capabilities, fresh.capabilities, live = true))
        if (fresh.link != before.link) return deny(VpnObservationEnd.LIVE_LINK_CHANGED)
        if (connectivity.activeNetwork != network)
            return deny(VpnObservationEnd.DEFAULT_NETWORK_CHANGED)
        if (connectivity.boundNetworkForProcess != null) return deny(VpnObservationEnd.PROCESS_BOUND)
        if (!permissions()) return deny(VpnObservationEnd.PERMISSION_LOST)
        // A changed callback, even if later restored, remains a revocation
        // barrier. The independent observer cannot override this decision.
        if (synchronized(this) {
                closed || securityEpoch !== epoch || observation.network != fresh.network ||
                    observation.link != fresh.link || observation.blocked != fresh.blocked ||
                    !equivalentCapabilities(observation.capabilities, fresh.capabilities)
            }) return deny(VpnObservationEnd.OBSERVATION_CHANGED)
        evidence(fresh) ?: deny(VpnObservationEnd.INELIGIBLE_EVIDENCE)
    } catch (_: Exception) { deny(VpnObservationEnd.PROBE_FAILED) }
      catch (_: LinkageError) { deny(VpnObservationEnd.PROBE_FAILED) }
    }

    fun review(): VpnSessionGate.Review? {
        firstEnd.set(null)
        return gate.review(profile, ::live)?.also { continuity.select(it.evidence.handle) }
    }
    fun confirm(review: VpnSessionGate.Review): VpnSessionGate.Session? {
        firstEnd.set(null)
        return gate.confirm(review, ::live)
    }
    fun current(session: VpnSessionGate.Session): Boolean = gate.current(session, ::live)

    @Synchronized override fun close() {
        if (closed) return
        closed = true
        securityEpoch = Any()
        gate.close()
        observation = Observation()
        if (registered) safe { connectivity.unregisterNetworkCallback(callback) }
        if (continuityRegistered) safe { connectivity.unregisterNetworkCallback(continuityCallback) }
        continuityRegistered = false
        continuity.close()
        registered = false
    }

    private inline fun <T> safe(block: () -> T): T? =
        try { block() } catch (_: Exception) { null } catch (_: LinkageError) { null }
}

/** Public API 33+ exposes the route type, including exclusions. */
@TargetApi(33)
private fun ipv4Routes(routes: Collection<RouteInfo>): List<VpnRoute> {
    check(Build.VERSION.SDK_INT >= 33)
    return routes.mapNotNull { route ->
        val destination = route.destination.address as? Inet4Address ?: return@mapNotNull null
        VpnRoute(destination, route.destination.prefixLength, route.`interface`,
            route.type == RouteInfo.RTN_UNICAST && !route.hasGateway())
    }
}

/** Public SDK observation only; no reflection, hidden builder or parcel surgery. */
@TargetApi(33)
@SuppressLint("WrongConstant")
internal fun capabilityObservation(caps: NetworkCapabilities): VpnCapabilityObservation {
    // All transport bit positions in current AOSP's 32-bit mask, including
    // reserved positions. hasTransport returns false for invalid values on
    // AOSP; an exception on a vendor implementation denies via safe().
    val transports = (0..31).filter { caps.hasTransport(it) }.toSet()
    return VpnCapabilityObservation(
        capabilities = caps.capabilities.toSet(),
        transports = transports,
        ownerUid = caps.ownerUid,
        specifier = caps.networkSpecifier,
        transportInfo = caps.transportInfo,
        enterpriseIds = caps.enterpriseIds.toSet(),
        subscriptionIds = if (Build.VERSION.SDK_INT >= 35) caps.subscriptionIds.toSet() else emptySet(),
        upstream = caps.linkUpstreamBandwidthKbps,
        downstream = caps.linkDownstreamBandwidthKbps,
        signal = caps.signalStrength
    )
}

/** Passive membership only; never request a network or expose other UIDs. */
@TargetApi(33)
internal fun vpnContinuityRequest(): NetworkRequest = NetworkRequest.Builder().clearCapabilities()
    .addTransportType(NetworkCapabilities.TRANSPORT_VPN)
    .addCapability(NetworkCapabilities.NET_CAPABILITY_NOT_SUSPENDED)
    .build()
