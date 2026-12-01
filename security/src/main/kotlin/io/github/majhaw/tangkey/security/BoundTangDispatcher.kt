// SPDX-License-Identifier: GPL-3.0-only
package io.github.majhaw.tangkey.security

import io.github.majhaw.tangkey.server.RecoveryBudget
import io.github.majhaw.tangkey.server.RecoveryPolicy
import io.github.majhaw.tangkey.server.TangKeyOperations
import io.github.majhaw.tangkey.server.TangProtocol
import io.github.majhaw.tangkey.server.TangRequest
import io.github.majhaw.tangkey.server.TangResponse
import java.net.InetAddress
import java.util.concurrent.atomic.AtomicBoolean

/**
 * One listener capability, shared route budgets, and socket-specific protocol sessions.
 * The caller must supply actual endpoints and a trusted live ingress verifier
 * from the transport. Address equality alone cannot prove the ingress interface.
 * No socket is opened here. Missing ingress evidence denies every request.
 */
class BoundTangDispatcher(
    private val policy: ListenerAuthorization,
    private val binding: RecoveryBinding,
    private val keys: TangKeyOperations,
    private val budget: RecoveryBudget,
    private val advertisementBudget: RecoveryBudget = RecoveryBudget()
) {
    fun openSession(
        local: InetAddress,
        peer: InetAddress,
        ingressCurrent: () -> Boolean = { false }
    ): Session? {
        val revoked = AtomicBoolean()
        val current = {
            val valid = !revoked.get() && try {
                ingressCurrent() && policy.connectionCurrent(binding, local, peer)
            } catch (_: Exception) { false }
            if (!valid) revoked.set(true)
            valid && !revoked.get()
        }
        if (!current()) return null
        val bound = policy.connectionPolicy(binding, local, peer)
        val guarded = object : RecoveryPolicy {
            override fun authorize(peerAddress: InetAddress): Long? =
                if (peerAddress == peer && current()) bound.authorize(peerAddress) else null
            override fun isCurrent(peerAddress: InetAddress, permit: Long): Boolean =
                peerAddress == peer && current() && bound.isCurrent(peerAddress, permit)
        }
        return Session(peer, current, TangProtocol(keys, guarded, budget, advertisementBudget))
    }

    class Session internal constructor(
        private val peer: InetAddress,
        private val current: () -> Boolean,
        private val protocol: TangProtocol
    ) {
        private val used = AtomicBoolean()

        /**
         * One request per accepted connection. No delivery callback on a denied
         * or stale session; caller closes the socket in that case. A provisional
         * response (including an advertisement) must pass its final guard on the
         * actual I/O context immediately before emission. The response body
         * is borrowed only for this synchronous callback: encode/copy it here,
         * never retain it. The session clears it even on refusal or exception;
         * the transport owns and clears any independent wire representation.
         */
        fun dispatch(request: TangRequest, deliver: (TangResponse, () -> Boolean) -> Unit): Boolean {
            if (!used.compareAndSet(false, true) || request.peer != peer || !current()) return false
            var delivered = false
            protocol.dispatchGuarded(request) { response, permitCurrent ->
                val ready = { current() && permitCurrent() }
                try {
                    if (ready()) {
                        delivered = true
                        deliver(response, ready)
                    }
                } finally { response.body.fill(0) }
            }
            return delivered
        }
    }
}
