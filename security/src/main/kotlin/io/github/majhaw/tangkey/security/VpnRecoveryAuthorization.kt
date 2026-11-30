// SPDX-License-Identifier: GPL-3.0-only
package io.github.majhaw.tangkey.security

import io.github.majhaw.tangkey.server.RecoveryPolicy
import java.net.InetAddress

/**
 * One confirmed VPN session, never an automatic trust transfer to a later tunnel.
 * The caller owns the monitor and must transfer this policy only after explicit
 * foreground confirmation (and biometric approval if requested). No saved grant.
 */
class VpnRecoveryAuthorization(
    private val session: VpnSessionGate.Session,
    private val sessionCurrent: (VpnSessionGate.Session) -> Boolean,
    private val elapsedMillis: () -> Long,
    private val mode: RecoveryMode,
    private val authorizedAtMillis: Long,
    private val durationMillis: Long = 0L
) : ListenerAuthorization {
    private var revoked = !session.claimForRecovery()
    private var lastClock = authorizedAtMillis
    private var end: TemporaryGrantEnd? = null
    private val deadline = if (mode == RecoveryMode.TEMPORARY &&
        durationMillis in RecoveryAuthorization.MIN_GRANT_MS..RecoveryAuthorization.MAX_GRANT_MS &&
        authorizedAtMillis >= 0 && authorizedAtMillis <= Long.MAX_VALUE - durationMillis)
        authorizedAtMillis + durationMillis else null
    private val binding = RecoveryBinding(session.profile.localAddress, this, null, 1L, session)

    private fun revoke(reason: TemporaryGrantEnd) {
        if (!revoked) end = reason
        revoked = true
    }

    private fun active(): Boolean {
        if (revoked || mode == RecoveryMode.DISABLED) return false
        val now = try { elapsedMillis() } catch (_: Exception) { -1L }
        if (authorizedAtMillis < 0 || now < lastClock) {
            revoke(TemporaryGrantEnd.CLOCK_INVALID)
            return false
        }
        lastClock = now
        if (mode == RecoveryMode.TEMPORARY && (deadline == null || now >= deadline)) {
            revoke(TemporaryGrantEnd.EXPIRED)
            return false
        }
        val valid = try { sessionCurrent(session) }
            catch (_: Exception) { false } catch (_: LinkageError) { false }
        if (!valid) revoke(TemporaryGrantEnd.NETWORK_CHANGED)
        return valid && !revoked
    }

    @Synchronized override fun stop() = revoke(TemporaryGrantEnd.REVOKED)
    @Synchronized override fun networkChanged() = revoke(TemporaryGrantEnd.NETWORK_CHANGED)

    @Synchronized fun termination(): TemporaryGrantEnd? = end
    @Synchronized fun temporaryDeadlineMillis(): Long? = deadline.takeUnless { revoked }

    @Synchronized override fun openBinding(): RecoveryBinding? = binding.takeIf { active() }
    @Synchronized override fun bindingCurrent(binding: RecoveryBinding): Boolean =
        binding === this.binding && active()

    @Synchronized override fun connectionCurrent(binding: RecoveryBinding, actualLocal: InetAddress,
                                                  actualPeer: InetAddress): Boolean =
        bindingCurrent(binding) && actualLocal == binding.localAddress && actualPeer in session.profile.clients

    override fun connectionPolicy(binding: RecoveryBinding, actualLocal: InetAddress,
                                  actualPeer: InetAddress): RecoveryPolicy = object : RecoveryPolicy {
        override fun authorize(peer: InetAddress): Long? =
            if (peer == actualPeer && connectionCurrent(binding, actualLocal, actualPeer)) 1L else null
        override fun isCurrent(peer: InetAddress, permit: Long): Boolean =
            permit == 1L && authorize(peer) == permit
    }
}
