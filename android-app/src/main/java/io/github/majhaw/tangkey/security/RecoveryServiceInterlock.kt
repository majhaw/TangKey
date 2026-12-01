// SPDX-License-Identifier: GPL-3.0-only
package io.github.majhaw.tangkey.security

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow

internal class RecoveryIdentityBusyException : IllegalStateException("Stop Recovery before modifying the identity.")

/** Serialize reservation and primary-store mutations. No lock is held across
 * the service lifetime. A failed/uncertain socket close retains its lease.
 * Isolated instrumentation namespaces are not the live primary store.
 */
internal object RecoveryServiceInterlock {
    private val lock = Any()
    private var owner: Lease? = null
    private val mutableReserved = MutableStateFlow(false)
    val reserved = mutableReserved.asStateFlow()

    class Lease internal constructor() : AutoCloseable {
        override fun close() = synchronized(lock) {
            if (owner === this) {
                owner = null
                mutableReserved.value = false
            }
        }
    }

    fun reserve(): Lease? = synchronized(lock) {
        if (owner != null) null else Lease().also { owner = it; mutableReserved.value = true }
    }

    fun <T> mutate(namespace: String, action: () -> T): T {
        if (namespace != "primary") return action()
        return synchronized(lock) {
            if (owner != null) throw RecoveryIdentityBusyException()
            action()
        }
    }
}
