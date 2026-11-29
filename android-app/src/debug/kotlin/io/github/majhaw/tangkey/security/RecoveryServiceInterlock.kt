// SPDX-License-Identifier: GPL-3.0-only
package io.github.majhaw.tangkey.security

/** Serialize reservation and primary-store mutations. No lock is held across
 * the service lifetime. A failed/uncertain socket close retains its lease.
 * Isolated instrumentation namespaces are not the live primary store.
 */
internal object RecoveryServiceInterlock {
    private val lock = Any()
    private var owner: Lease? = null

    class Lease internal constructor() : AutoCloseable {
        override fun close() = synchronized(lock) {
            if (owner === this) owner = null
        }
    }

    fun reserve(): Lease? = synchronized(lock) {
        if (owner != null) null else Lease().also { owner = it }
    }

    fun <T> mutate(namespace: String, action: () -> T): T {
        if (namespace != "primary") return action()
        return synchronized(lock) {
            check(owner == null) { "Stop the recovery service before changing identity or settings" }
            action()
        }
    }
}
