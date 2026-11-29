// SPDX-License-Identifier: GPL-3.0-only
package io.github.majhaw.tangkey.security

import io.github.majhaw.tangkey.server.RecoveryPolicy
import java.net.Inet4Address
import java.net.InetAddress

enum class RecoveryMode { DISABLED, AUTOMATIC, TEMPORARY }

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
) : RecoveryPolicy {
    private var mode = RecoveryMode.DISABLED
    private var config: TrustConfiguration? = null
    private var observed: WifiLink? = null
    private var generation = 1L
    private var lastClock: Long? = null
    private var grant: Grant? = null
    private data class Grant(val started: Long, val duration: Long)

    private fun invalidate() {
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
    @Synchronized fun networkChanged() {
        observed = null
        invalidate()
    }

    /** Emergency stop clears all outstanding permits and requires explicit mode selection again. */
    @Synchronized fun stop() {
        invalidate()
        mode = RecoveryMode.DISABLED
    }

    private fun refresh(): WifiLink? {
        val current = try { networkProbe() } catch (_: Exception) { null }
        if (current != observed) {
            observed = current
            invalidate()
        }
        return current?.takeIf { generation != 0L && config?.trusts(it) == true }
    }

    private fun now(): Long? {
        val value = try { elapsedMillis() } catch (_: Exception) { -1L }
        val previous = lastClock
        if (value < 0 || (previous != null && value < previous)) {
            invalidate()
            return null
        }
        lastClock = value
        return value
    }

    /** A new explicit grant replaces the old one, including when the new request fails. */
    @Synchronized fun grantTemporary(durationMillis: Long): Boolean {
        invalidate()
        if (generation == 0L || mode != RecoveryMode.TEMPORARY ||
            durationMillis !in MIN_GRANT_MS..MAX_GRANT_MS || refresh() == null) return false
        val start = now() ?: return false
        grant = Grant(start, durationMillis)
        return true
    }

    /** Address is advisory for the future transport; never substitute a wildcard. */
    @Synchronized fun bindingAddress(): Inet4Address? {
        val link = refresh() ?: return null
        return if (mode == RecoveryMode.DISABLED) null else link.subnet.localAddress
    }

    private fun eligible(peer: InetAddress): Boolean {
        val link = refresh() ?: return false
        if (generation == 0L || mode == RecoveryMode.DISABLED) return false
        if (mode == RecoveryMode.TEMPORARY) {
            val current = grant ?: return false
            val time = now() ?: return false
            if (time - current.started >= current.duration) {
                invalidate()
                return false
            }
        }
        return config?.accepts(link, peer) == true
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
