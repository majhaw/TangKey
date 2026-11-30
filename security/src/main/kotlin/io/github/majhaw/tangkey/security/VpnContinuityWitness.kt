// SPDX-License-Identifier: GPL-3.0-only
package io.github.majhaw.tangkey.security

/** Passive evidence: necessary for A+ continuity, never sufficient for authorization or identity. */
enum class VpnContinuityObservation {
    NOT_SELECTED, OBSERVED_MATCH, UNKNOWN_AT_SELECTION, LOST_MATCH,
    BLOCKED, INELIGIBLE, DUPLICATE_AVAILABLE, UNAVAILABLE, CAPACITY_EXCEEDED, CLOSED
}

/** Independent passive request membership for the reviewed VPN handle.
 * Terminal evidence is sticky until a new explicit review selects a handle.
 * All state is volatile; no address, UID, key or handle is exported.
 */
class VpnContinuityWitness : AutoCloseable {
    private data class Candidate(var eligible: Boolean? = null, var blocked: Boolean? = null)
    private val observed = mutableMapOf<Long, Candidate>()
    private var selected: Long? = null
    private var result = VpnContinuityObservation.NOT_SELECTED
    private var unavailable = false
    private var overflow = false
    private var closed = false

    private fun end(handle: Long, reason: VpnContinuityObservation) {
        if (selected == handle && result == VpnContinuityObservation.OBSERVED_MATCH) result = reason
    }

    @Synchronized fun available(handle: Long) {
        if (closed || unavailable || overflow || handle == 0L) return
        if (observed.containsKey(handle)) end(handle, VpnContinuityObservation.DUPLICATE_AVAILABLE)
        if (!observed.containsKey(handle) && observed.size >= 32) {
            observed.clear()
            overflow = true
            result = VpnContinuityObservation.CAPACITY_EXCEEDED
            return
        }
        observed[handle] = Candidate()
    }

    @Synchronized fun lost(handle: Long) {
        if (closed || unavailable || overflow) return
        observed.remove(handle)
        end(handle, VpnContinuityObservation.LOST_MATCH)
    }

    @Synchronized fun eligibility(handle: Long, eligible: Boolean) {
        if (closed || unavailable || overflow) return
        observed[handle]?.eligible = eligible
        if (!eligible) end(handle, VpnContinuityObservation.INELIGIBLE)
    }

    @Synchronized fun blocked(handle: Long, blocked: Boolean) {
        if (closed || unavailable || overflow) return
        observed[handle]?.blocked = blocked
        if (blocked) end(handle, VpnContinuityObservation.BLOCKED)
    }

    @Synchronized fun select(handle: Long) {
        if (closed || unavailable || overflow) return
        selected = handle
        val candidate = observed[handle]
        result = if (candidate?.eligible == true && candidate.blocked == false)
            VpnContinuityObservation.OBSERVED_MATCH
        else VpnContinuityObservation.UNKNOWN_AT_SELECTION
    }

    @Synchronized fun unavailable() {
        if (closed || unavailable) return
        unavailable = true
        observed.clear()
        if (result == VpnContinuityObservation.OBSERVED_MATCH ||
            result == VpnContinuityObservation.NOT_SELECTED) result = VpnContinuityObservation.UNAVAILABLE
    }

    /** Match the actual selected handle, not merely a positive observation of some VPN. */
    @Synchronized fun matches(handle: Long): Boolean =
        !closed && !unavailable && !overflow && selected == handle &&
            result == VpnContinuityObservation.OBSERVED_MATCH

    @Synchronized fun snapshot(): VpnContinuityObservation = result

    @Synchronized override fun close() {
        if (closed) return
        closed = true
        observed.clear()
        selected = null
        result = VpnContinuityObservation.CLOSED
    }
}
