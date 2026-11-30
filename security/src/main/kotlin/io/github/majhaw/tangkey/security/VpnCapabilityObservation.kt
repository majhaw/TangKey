// SPDX-License-Identifier: GPL-3.0-only
package io.github.majhaw.tangkey.security

/** A+ capability comparison; necessary but not sufficient for authorization. */
enum class VpnCapabilityDifference {
    EQUAL, PUBLIC_NON_METRIC_CHANGED, PUBLIC_METRIC_DELTA, OPAQUE_ONLY_CHANGED;

    /** A positive selected-handle witness is mandatory, including for equality. */
    fun permitsContinuation(witnessMatches: Boolean): Boolean =
        witnessMatches && (this == EQUAL || this == PUBLIC_METRIC_DELTA)
}

/**
 * Public capability projection for comparison of observations of one VPN.
 * This is not peer identity. Opaque platform fields cannot be individually
 * compared through the public SDK. An opaque-only change with no metric
 * difference is still denied. A simultaneous hidden change with a metric
 * delta cannot be distinguished: see VPN_TRUST.md. Exact default Network,
 * blocked status, complete link/route evidence and kernel ingress remain
 * independently mandatory, including callback barriers and live reads.
 */
data class VpnCapabilityObservation(
    val capabilities: Set<Int>,
    val transports: Set<Int>,
    val ownerUid: Int,
    val specifier: Any?,
    val transportInfo: Any?,
    val enterpriseIds: Set<Int>,
    val subscriptionIds: Set<Int>,
    val upstream: Int,
    val downstream: Int,
    val signal: Int
) {
    /** A public metric delta does not prove that opaque fields are unchanged. */
    fun difference(other: VpnCapabilityObservation, frameworkEqual: Boolean): VpnCapabilityDifference {
        if (capabilities != other.capabilities || transports != other.transports ||
            ownerUid != other.ownerUid || specifier != other.specifier ||
            transportInfo != other.transportInfo || enterpriseIds != other.enterpriseIds ||
            subscriptionIds != other.subscriptionIds)
            return VpnCapabilityDifference.PUBLIC_NON_METRIC_CHANGED
        if (upstream != other.upstream || downstream != other.downstream || signal != other.signal)
            return VpnCapabilityDifference.PUBLIC_METRIC_DELTA
        return if (frameworkEqual) VpnCapabilityDifference.EQUAL
            else VpnCapabilityDifference.OPAQUE_ONLY_CHANGED
    }

    /** Historical option A comparator; not an authorization predicate. */
    fun corroborates(other: VpnCapabilityObservation, frameworkEqual: Boolean): Boolean {
        if (capabilities != other.capabilities || transports != other.transports ||
            ownerUid != other.ownerUid || specifier != other.specifier ||
            transportInfo != other.transportInfo || enterpriseIds != other.enterpriseIds ||
            subscriptionIds != other.subscriptionIds) return false
        // Only a known telemetry difference can account for unequal opaque
        // observations. Unknown discrepancies are not treated as continuity.
        return frameworkEqual || upstream != other.upstream ||
            downstream != other.downstream || signal != other.signal
    }
}
