// SPDX-License-Identifier: GPL-3.0-only
package io.github.majhaw.tangkey.security

import java.net.Inet4Address
import java.net.InetAddress
import java.util.Collections
import java.util.concurrent.atomic.AtomicBoolean

/** Persistent profile candidate: addresses are selectors, not VPN or peer identity. */
class VpnProfile(val localAddress: Inet4Address, clients: Set<Inet4Address>) {
    val clients: Set<Inet4Address> = Collections.unmodifiableSet(LinkedHashSet(clients))
    init {
        require(localAddress.isSiteLocalAddress)
        require(this.clients.size in 1..64)
        require(this.clients.all { it.isSiteLocalAddress && it != localAddress })
    }
}

/** A TUN endpoint can have a /32 and routed rather than directly connected peers. */
data class VpnEndpoint(val interfaceName: String, val localAddress: Inet4Address, val prefixLength: Int) {
    init {
        require(interfaceName.matches(Regex("[A-Za-z0-9_.-]{1,15}")) &&
            interfaceName !in setOf("lo", ".", ".."))
        require(localAddress.isSiteLocalAddress && prefixLength in 1..32)
    }
}

/**
 * Evidence supplied only by a platform adapter, after checking an eligible default
 * VPN, permissions, unblocked state and unambiguous effective routes to these peers
 * through this exact interface. A handle is not a persistent VPN identity.
 */
class VpnEvidence(val handle: Long, val endpoint: VpnEndpoint, routedClients: Set<Inet4Address>) {
    val routedClients: Set<Inet4Address> = Collections.unmodifiableSet(LinkedHashSet(routedClients))
    init {
        require(handle != 0L)
        require(this.routedClients.size <= 64)
        require(this.routedClients.all { it.isSiteLocalAddress && it != endpoint.localAddress })
    }

    override fun equals(other: Any?): Boolean = other is VpnEvidence &&
        handle == other.handle && endpoint == other.endpoint && routedClients == other.routedClients
    override fun hashCode(): Int = 31 * (31 * handle.hashCode() + endpoint.hashCode()) + routedClients.hashCode()
}

/**
 * Isolated, not yet connected to the Android listener or recovery modes.
 *
 * Android does not disclose the identity of another app's VPN peer/configuration.
 * Each live session therefore requires explicit review and confirmation. The
 * adapter must invalidate on availability/loss, changed/incomplete capabilities,
 * link properties/routes, block/permission changes and any observation gap, even
 * if the next complete snapshot looks identical. An independent live probe must
 * corroborate the same complete evidence on every use. No platform calls under lock.
 */
class VpnSessionGate : AutoCloseable {
    private class State(val evidence: VpnEvidence?)
    private var state = State(null)
    private var closed = false
    private var pending: Review? = null
    private var active: Session? = null

    class Review internal constructor(val profile: VpnProfile, val evidence: VpnEvidence)
    class Session internal constructor(val profile: VpnProfile, val evidence: VpnEvidence) {
        private val claimed = AtomicBoolean()
        internal fun claimForRecovery(): Boolean = claimed.compareAndSet(false, true)
    }

    private fun replace(evidence: VpnEvidence?) {
        state = State(evidence)
        pending = null
        active = null
    }

    /** Only identical, complete positive duplicates may be passed without invalidation. */
    @Synchronized fun observe(evidence: VpnEvidence?) {
        if (!closed && (evidence == null || state.evidence != evidence)) replace(evidence)
    }

    @Synchronized fun invalidate() {
        if (!closed) replace(null)
    }

    private fun readSafely(read: () -> VpnEvidence?): VpnEvidence? =
        try { read() } catch (_: Exception) { null } catch (_: LinkageError) { null }

    private fun corroborate(snapshot: State, fresh: VpnEvidence?): Boolean {
        if (closed || state !== snapshot) return false
        if (fresh == null || fresh != snapshot.evidence) {
            replace(null)
            return false
        }
        return true
    }

    /** Start a fresh review; even a failed new attempt invalidates an older review/session. */
    fun review(profile: VpnProfile, read: () -> VpnEvidence?): Review? {
        val snapshot = synchronized(this) {
            if (closed) return null
            replace(state.evidence)
            state
        }
        val fresh = readSafely(read)
        return synchronized(this) {
            if (!corroborate(snapshot, fresh)) return@synchronized null
            val evidence = requireNotNull(snapshot.evidence)
            if (profile.localAddress != evidence.endpoint.localAddress ||
                !evidence.routedClients.containsAll(profile.clients)) return@synchronized null
            Review(profile, evidence).also { pending = it }
        }
    }

    /** Confirm exactly the review displayed to the user, once, after a second live read. */
    fun confirm(review: Review, read: () -> VpnEvidence?): Session? {
        val snapshot = synchronized(this) {
            if (closed || pending !== review) return null
            pending = null
            state
        }
        val fresh = readSafely(read)
        return synchronized(this) {
            if (!corroborate(snapshot, fresh)) return@synchronized null
            Session(review.profile, review.evidence).also { active = it }
        }
    }

    /** A stale, foreign or revoked session never regains validity. */
    fun current(session: Session, read: () -> VpnEvidence?): Boolean {
        val snapshot = synchronized(this) {
            if (closed || active !== session) return false
            state
        }
        val fresh = readSafely(read)
        return synchronized(this) { corroborate(snapshot, fresh) && active === session }
    }

    /** Requires actual kernel-verified endpoints and device, not HTTP metadata. */
    fun accepts(session: Session, actualInterface: String, actualLocal: InetAddress,
                actualPeer: InetAddress, read: () -> VpnEvidence?): Boolean {
        if (!current(session, read)) return false
        return actualInterface == session.evidence.endpoint.interfaceName &&
            actualLocal == session.profile.localAddress && actualPeer in session.profile.clients
    }

    @Synchronized override fun close() {
        closed = true
        replace(null)
    }
}
