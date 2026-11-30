// SPDX-License-Identifier: GPL-3.0-only
package io.github.majhaw.tangkey.security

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
