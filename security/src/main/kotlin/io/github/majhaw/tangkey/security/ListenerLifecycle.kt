// SPDX-License-Identifier: GPL-3.0-only
package io.github.majhaw.tangkey.security

import java.net.Inet4Address

/**
 * A transport-owned listener including all accepted children. close() must
 * stop accepting and close every child before returning successfully.
 */
interface ManagedRecoveryListener : AutoCloseable {
    val localAddress: Inet4Address
    val localPort: Int
    /** Native termination must not leave a stale LISTENING state. */
    fun healthy(): Boolean = true
    /** Consult only after close returns successfully; hard failure is not revocation. */
    fun failedAfterClose(): Boolean = false
    override fun close()
}

fun interface RecoveryListenerFactory {
    /** Bind the exact capability address and requested port, never a wildcard. */
    fun open(binding: RecoveryBinding, port: Int): ManagedRecoveryListener
}

/** Factory may report this ONLY when no sockets were created or all partial
 * resources are proven closed after normal authorization revocation. */
class ListenerOpeningRevoked : Exception()

enum class ListenerState { STOPPED, WAITING_FOR_AUTHORIZATION, LISTENING, FAILED, CLOSED }

/**
 * Serialized, transport-neutral lifecycle. Caller must reconcile on policy and
 * network changes and periodically for expiry; no scheduler or sockets here.
 *
 * The factory and close implementation must be bounded, must not call back into
 * this controller, and must close partial resources if open throws. Every actual
 * connection and response must still enforce the captured RecoveryBinding.
 * A failed close is terminal: do not open another listener on uncertain state.
 */
class ListenerLifecycle(
    private val policy: RecoveryAuthorization,
    private val factory: RecoveryListenerFactory
) : AutoCloseable {
    private data class Active(val binding: RecoveryBinding, val listener: ManagedRecoveryListener)
    private var active: Active? = null
    private var requestedPort: Int? = null
    private var state = ListenerState.STOPPED

    @Synchronized fun state(): ListenerState = state

    @Synchronized fun start(port: Int): ListenerState {
        require(port in 1024..65535)
        if (state == ListenerState.CLOSED || state == ListenerState.FAILED) return state
        if (requestedPort != null && requestedPort != port) {
            // Port changes retire the previous capability as well as its sockets.
            // Conservatively revoke temporary grants; automatic mode may reopen.
            policy.networkChanged()
            if (!closeActive()) return state
        }
        requestedPort = port
        return reconcile()
    }

    @Synchronized fun reconcile(): ListenerState {
        if (state == ListenerState.CLOSED || state == ListenerState.FAILED) return state
        val port = requestedPort ?: return ListenerState.STOPPED
        val current = active
        if (current != null) {
            if (policy.bindingCurrent(current.binding)) {
                val healthy = try { current.listener.healthy() } catch (_: Exception) { false }
                if (healthy && policy.bindingCurrent(current.binding)) return ListenerState.LISTENING
                if (!closeActive()) return state
                // Recheck after confirmed closure: a concurrent revocation can
                // explain clean termination, but not an unchanged capability.
                if (policy.bindingCurrent(current.binding)) {
                    fail()
                    return state
                }
            } else if (!closeActive()) return state
        }
        val binding = policy.openBinding()
        if (binding == null) {
            state = ListenerState.WAITING_FOR_AUTHORIZATION
            return state
        }
        val listener = try {
            factory.open(binding, port)
        } catch (_: ListenerOpeningRevoked) {
            if (!policy.bindingCurrent(binding)) state = ListenerState.WAITING_FOR_AUTHORIZATION
            else fail()
            return state
        } catch (_: Exception) {
            fail()
            return state
        }
        active = Active(binding, listener)
        val endpointMatches = try {
            listener.localAddress == binding.localAddress && listener.localPort == port
        } catch (_: Exception) { false }
        if (!endpointMatches) {
            fail()
            closeActive()
            return state
        }
        // The network or authorization may have changed during a blocking bind.
        if (!policy.bindingCurrent(binding)) {
            if (closeActive()) state = ListenerState.WAITING_FOR_AUTHORIZATION
            return state
        }
        state = ListenerState.LISTENING
        return state
    }

    /** Revokes the policy before attempting to close potentially live sockets. */
    @Synchronized fun stop(): ListenerState {
        policy.stop()
        requestedPort = null
        if (state == ListenerState.CLOSED || state == ListenerState.FAILED) return state
        if (closeActive()) state = ListenerState.STOPPED
        return state
    }

    @Synchronized override fun close() {
        policy.stop()
        requestedPort = null
        if (state == ListenerState.CLOSED) return
        // A previous close failure stays terminal; permit a cleanup retry only.
        val failed = state == ListenerState.FAILED
        if (closeActive() && !failed) state = ListenerState.CLOSED
    }

    private fun closeActive(): Boolean {
        val current = active ?: return true
        return try {
            current.listener.close()
            active = null
            if (current.listener.failedAfterClose()) {
                fail()
                false
            } else true
        } catch (_: Exception) {
            fail()
            false
        }
    }

    private fun fail() {
        policy.stop()
        requestedPort = null
        state = ListenerState.FAILED
    }
}
