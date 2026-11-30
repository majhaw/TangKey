// SPDX-License-Identifier: GPL-3.0-only
package io.github.majhaw.tangkey.security

import java.util.concurrent.atomic.AtomicReference

/** Platform evidence, not a client credential. Interface identity is compared on each probe. */
data class WifiInterface(val name: String, val subnet: PrivateIpv4Subnet) {
    init { require(name.isNotBlank()) }
}
data class FreshWifiEvidence(val handle: Long, val profile: WifiProfile, val link: WifiInterface)

/**
 * Callback state and independent live read must agree. On API31+ only, a positive
 * observation identical to complete callback evidence is a no-op. Availability,
 * loss, changed/incomplete evidence and all legacy callbacks still advance the
 * epoch. Every probe still performs an independent live read; failure discards
 * evidence. No locks are held across platform calls; close is irreversible.
 */
class WifiObservationGate(private val requireCallbackProfile: Boolean) : AutoCloseable {
    private data class State(
        val epoch: Long = 1,
        val closed: Boolean = false,
        val handle: Long? = null,
        val wifi: Boolean = false,
        val profile: WifiProfile? = null,
        val link: WifiInterface? = null,
        val blocked: Boolean? = null
    )
    private val state = AtomicReference(State())

    private fun State.completePositive(): Boolean =
        handle != null && wifi && profile != null && link != null && blocked == false

    private fun update(skipIdenticalPositive: Boolean = false, transform: (State) -> State?) {
        while (true) {
            val old = state.get()
            if (old.closed) return
            val candidate = transform(old) ?: return
            // Only modern, complete callback identity evidence can classify a
            // positive duplicate. CAS linearizes even a no-op against a change.
            if (skipIdenticalPositive && requireCallbackProfile &&
                old.completePositive() && candidate == old) {
                if (state.compareAndSet(old, old)) return
                continue
            }
            val next = if (old.epoch == Long.MAX_VALUE) State(closed = true)
                       else candidate.copy(epoch = old.epoch + 1)
            if (state.compareAndSet(old, next)) return
        }
    }

    fun available(handle: Long) = update { State(handle = handle) }
    fun lost(handle: Long) = update { if (it.handle == handle) State() else null }
    fun capabilities(handle: Long, wifi: Boolean, profile: WifiProfile?) = update(skipIdenticalPositive = true) {
        if (it.handle == handle) it.copy(wifi = wifi, profile = profile) else null
    }
    fun link(handle: Long, link: WifiInterface?) = update(skipIdenticalPositive = true) {
        if (it.handle == handle) it.copy(link = link) else null
    }
    fun blocked(handle: Long, blocked: Boolean) = update(skipIdenticalPositive = true) {
        if (it.handle == handle) it.copy(blocked = blocked) else null
    }

    fun probe(read: () -> FreshWifiEvidence?): WifiLink? {
        val old = state.get()
        if (old.closed || old.handle == null || !old.wifi || old.link == null ||
            old.blocked != false || (requireCallbackProfile && old.profile == null)) return null
        val fresh = try { read() } catch (_: Exception) { null }
        if (fresh == null || fresh.handle != old.handle || fresh.link != old.link ||
            (requireCallbackProfile && fresh.profile != old.profile)) {
            // Preserve a newer callback, but never authorize from this stale observation.
            val next = if (old.epoch == Long.MAX_VALUE) State(closed = true)
                       else State(epoch = old.epoch + 1, handle = old.handle)
            state.compareAndSet(old, next)
            return null
        }
        if (state.get() !== old) return null
        return try { WifiLink(old.epoch, fresh.profile, fresh.link.subnet, fresh.link.name) }
        catch (_: IllegalArgumentException) { null }
    }

    override fun close() = update { State(closed = true) }
}
