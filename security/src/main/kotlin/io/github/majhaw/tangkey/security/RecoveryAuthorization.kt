// SPDX-License-Identifier: GPL-3.0-only
package io.github.majhaw.tangkey.security

import io.github.majhaw.tangkey.server.RecoveryPolicy
import java.net.Inet4Address
import java.net.InetAddress

enum class RecoveryMode { DISABLED, AUTOMATIC, TEMPORARY }

/** First observed termination of a granted temporary capability. Advisory only. */
enum class TemporaryGrantEnd { EXPIRED, NETWORK_CHANGED, CLOCK_INVALID, REVOKED }

/** The common socket-owner and dispatcher boundary; neither transport may bypass it. */
interface ListenerAuthorization {
    fun stop()
    fun networkChanged()
    fun openBinding(): RecoveryBinding?
    fun bindingCurrent(binding: RecoveryBinding): Boolean
    fun connectionCurrent(binding: RecoveryBinding, actualLocal: InetAddress, actualPeer: InetAddress): Boolean
    fun connectionPolicy(binding: RecoveryBinding, actualLocal: InetAddress, actualPeer: InetAddress): RecoveryPolicy
}

/** Internal-process listener capability. Not a bearer token or proof of ingress interface. */
class RecoveryBinding internal constructor(
    val localAddress: Inet4Address,
    internal val owner: ListenerAuthorization,
    internal val link: WifiLink?,
    internal val generation: Long,
    internal val vpnSession: VpnSessionGate.Session? = null
) {
    init {
        require((link == null) != (vpnSession == null))
        require(localAddress == (link?.subnet?.localAddress ?: vpnSession?.evidence?.endpoint?.localAddress))
    }
    val interfaceName: String? get() = link?.interfaceName ?: vpnSession?.evidence?.endpoint?.interfaceName
    val prefixLength: Int get() = link?.subnet?.prefixLength ?: requireNotNull(vpnSession).evidence.endpoint.prefixLength
    val ssid: String? get() = link?.profile?.ssid
    val vpnClients: Set<Inet4Address>? get() = vpnSession?.profile?.clients
}

/**
 * In-memory fail-closed policy. A new instance is always disabled. No saved grants.
 * The trusted adapter must return a fresh verified snapshot on each invocation,
 * invalidate on every connectivity/permission change, and enforce the local
 * bind address and network identity at the socket boundary.
 *
 * Clock must be monotonic and include suspend time (Android elapsedRealtime).
 * A permit is an internal policy generation, not a bearer credential; dispatch
 * must supply the same actual socket peer to authorize and isCurrent.
 */
class RecoveryAuthorization(
    private val elapsedMillis: () -> Long,
    private val networkProbe: () -> WifiLink?
) : RecoveryPolicy, ListenerAuthorization {
    private var mode = RecoveryMode.DISABLED
    private var config: TrustConfiguration? = null
    private var observed: WifiLink? = null
    private var generation = 1L
    private var lastClock: Long? = null
    private var grant: Grant? = null
    private var grantEnd: TemporaryGrantEnd? = null
    private data class Grant(val started: Long, val duration: Long)

    private fun invalidate(reason: TemporaryGrantEnd = TemporaryGrantEnd.REVOKED) {
        if (grant != null) grantEnd = reason
        grant = null
        // Never reuse an old generation, even in the theoretical overflow case.
        if (generation == Long.MAX_VALUE) {
            generation = 0
            mode = RecoveryMode.DISABLED
            config = null
        } else if (generation > 0) generation++
    }

    @Synchronized fun configure(configuration: TrustConfiguration?) {
        invalidate()
        if (generation != 0L) config = configuration
        if (configuration == null) mode = RecoveryMode.DISABLED
    }

    @Synchronized fun selectMode(value: RecoveryMode) {
        invalidate()
        if (generation != 0L) mode = value
    }

    /** Call for all network/permission changes, even if the next snapshot looks identical. */
    @Synchronized override fun networkChanged() {
        observed = null
        invalidate(TemporaryGrantEnd.NETWORK_CHANGED)
    }

    /** Emergency stop clears all outstanding permits and requires explicit mode selection again. */
    @Synchronized override fun stop() {
        invalidate()
        mode = RecoveryMode.DISABLED
    }

    private fun refresh(): WifiLink? {
        val current = try { networkProbe() } catch (_: Exception) { null }
        if (current != observed) {
            observed = current
            invalidate(TemporaryGrantEnd.NETWORK_CHANGED)
        }
        return current?.takeIf { generation != 0L && config?.trusts(it) == true }
    }

    private fun now(): Long? {
        val value = try { elapsedMillis() } catch (_: Exception) { -1L }
        val previous = lastClock
        if (value < 0 || (previous != null && value < previous)) {
            invalidate(TemporaryGrantEnd.CLOCK_INVALID)
            return null
        }
        lastClock = value
        return value
    }

    /** A new explicit grant replaces the old one, including when the new request fails. */
    @Synchronized fun grantTemporary(durationMillis: Long, expectedLink: WifiLink? = null, authorizedAtMillis: Long? = null): Boolean {
        invalidate()
        if (generation == 0L || mode != RecoveryMode.TEMPORARY ||
            durationMillis !in MIN_GRANT_MS..MAX_GRANT_MS) return false
        val link = refresh() ?: return false
        if (expectedLink != null && link != expectedLink) return false
        val time = now() ?: return false
        val start = authorizedAtMillis ?: time
        if (start < 0 || start > time || time - start >= durationMillis ||
            start > Long.MAX_VALUE - durationMillis) return false
        grant = Grant(start, durationMillis)
        grantEnd = null
        return true
    }

    /** Does not refresh or extend authorization; preserves the first observed end. */
    @Synchronized fun temporaryGrantEnd(): TemporaryGrantEnd? = grantEnd

    /** Advisory monotonic deadline for display; never a permission or renewal. */
    @Synchronized fun temporaryDeadlineMillis(): Long? =
        grant?.let { if (it.started <= Long.MAX_VALUE - it.duration) it.started + it.duration else null }

    /** Address is advisory for the future transport; never substitute a wildcard. */
    @Synchronized fun bindingAddress(): Inet4Address? {
        val link = refresh() ?: return null
        return if (mode == RecoveryMode.DISABLED) null else link.subnet.localAddress
    }

    private fun activeLink(): WifiLink? {
        val link = refresh() ?: return null
        if (generation == 0L || mode == RecoveryMode.DISABLED) return null
        if (mode == RecoveryMode.TEMPORARY) {
            val current = grant ?: return null
            val time = now() ?: return null
            if (time - current.started >= current.duration) {
                invalidate(TemporaryGrantEnd.EXPIRED)
                return null
            }
        }
        return link
    }

    private fun eligible(peer: InetAddress): Boolean =
        activeLink()?.let { config?.accepts(it, peer) == true } == true

    /**
     * Capture one current authorized listener epoch. Unlike the advisory address,
     * this requires a valid grant in temporary mode. Bind only this exact address.
     * The transport must close stale listeners and their children; never reuse a
     * binding across policy or network generations, even at the same address.
     */
    @Synchronized override fun openBinding(): RecoveryBinding? {
        val link = activeLink() ?: return null
        return RecoveryBinding(link.subnet.localAddress, this, link, generation)
    }

    private fun matchingLink(binding: RecoveryBinding): WifiLink? {
        if (binding.owner !== this) return null
        val link = activeLink() ?: return null
        return link.takeIf { generation == binding.generation && it == binding.link }
    }

    @Synchronized override fun bindingCurrent(binding: RecoveryBinding): Boolean =
        matchingLink(binding) != null

    /**
     * Both addresses must be obtained from the accepted socket, never HTTP metadata.
     * Also use this check for advertisement dispatch and before committing its response.
     */
    @Synchronized override fun connectionCurrent(
        binding: RecoveryBinding, actualLocal: InetAddress, actualPeer: InetAddress
    ): Boolean {
        if (actualLocal != binding.localAddress) return false
        val link = matchingLink(binding) ?: return false
        return config?.accepts(link, actualPeer) == true
    }

    @Synchronized private fun authorizeConnection(
        binding: RecoveryBinding, actualLocal: InetAddress, actualPeer: InetAddress
    ): Long? = if (connectionCurrent(binding, actualLocal, actualPeer)) generation else null

    /**
     * Per-connection policy for TangProtocol. Captures the actual socket endpoints
     * and listener capability; the request cannot replace its peer or upgrade the
     * capability to a newer generation. The transport still owns socket lifecycle,
     * ingress/interface qualification and final synchronous response emission.
     */
    override fun connectionPolicy(
        binding: RecoveryBinding, actualLocal: InetAddress, actualPeer: InetAddress
    ): RecoveryPolicy = object : RecoveryPolicy {
        override fun authorize(peer: InetAddress): Long? =
            if (peer == actualPeer) authorizeConnection(binding, actualLocal, actualPeer) else null

        override fun isCurrent(peer: InetAddress, permit: Long): Boolean =
            peer == actualPeer && authorizeConnection(binding, actualLocal, actualPeer) == permit
    }

    @Synchronized override fun authorize(peer: InetAddress): Long? =
        if (eligible(peer)) generation else null

    @Synchronized override fun isCurrent(peer: InetAddress, permit: Long): Boolean =
        eligible(peer) && permit == generation

    companion object {
        const val MIN_GRANT_MS = 1_000L
        const val MAX_GRANT_MS = 900_000L
    }
}
