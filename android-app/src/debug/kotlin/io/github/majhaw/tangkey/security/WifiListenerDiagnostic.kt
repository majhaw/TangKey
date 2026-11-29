// SPDX-License-Identifier: GPL-3.0-only
package io.github.majhaw.tangkey.security

import android.content.Context
import android.net.ConnectivityManager
import java.util.concurrent.atomic.AtomicBoolean

/** One bounded debug-only TCP handshake, never application data or recovery. */
internal class WifiListenerDiagnostic(
    private val snapshot: () -> WifiBindDiagnostic.Candidate?,
    private val listen: (ByteArray, ByteArray, Int, IngressCapabilityProbe.ListenerCallbacks) -> Int
) {
    enum class Status { ACCEPTED_BOUND, TIMEOUT, CANCELLED_OR_CHANGED, NO_ELIGIBLE_WIFI, BUSY, FAILED }
    data class Result(val status: Status, val stage: Int = 0, val errno: Int = 0)

    fun run(cancelled: AtomicBoolean, ready: (String, Int) -> Unit): Result {
        if (!active.compareAndSet(false, true)) return Result(Status.BUSY)
        try {
            if (cancelled.get()) return Result(Status.CANCELLED_OR_CHANGED)
            val before = snapshot() ?: return Result(Status.NO_ELIGIBLE_WIFI)
            val callbacks = object : IngressCapabilityProbe.ListenerCallbacks {
                override fun current(): Boolean {
                    if (cancelled.get()) return false
                    // Latch all observed uncertainty; never resume a revoked probe.
                    if (try { snapshot() != before } catch (_: Exception) { true }) {
                        cancelled.set(true)
                        return false
                    }
                    return !cancelled.get()
                }

                override fun ready(port: Int): Boolean {
                    if (port !in 1..65535 || !current()) return false
                    ready(requireNotNull(before.subnet.localAddress.hostAddress), port)
                    return current()
                }
            }
            if (!callbacks.current()) return Result(Status.CANCELLED_OR_CHANGED)
            val code = listen(before.device.toByteArray(Charsets.US_ASCII),
                before.subnet.localAddress.address, before.subnet.prefixLength, callbacks)
            return when {
                !callbacks.current() || code == 12000 -> Result(Status.CANCELLED_OR_CHANGED)
                code == 0 -> Result(Status.ACCEPTED_BOUND)
                code == 11000 -> Result(Status.TIMEOUT)
                else -> Result(Status.FAILED, code / 1000, code % 1000)
            }
        } catch (_: Exception) {
            return Result(Status.FAILED)
        } catch (_: LinkageError) {
            return Result(Status.FAILED)
        } finally {
            active.set(false)
        }
    }

    companion object {
        private val active = AtomicBoolean(false)
        fun forContext(context: Context): WifiListenerDiagnostic {
            val manager = requireNotNull(context.getSystemService(ConnectivityManager::class.java))
            return WifiListenerDiagnostic({ WifiBindDiagnostic.readCandidate(manager) }) { device, ip, prefix, callbacks ->
                IngressCapabilityProbe.probeWifiListener(device, ip, prefix, callbacks)
            }
        }
    }
}
