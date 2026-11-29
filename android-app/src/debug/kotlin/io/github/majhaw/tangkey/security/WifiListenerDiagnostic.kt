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
    enum class FailureOrigin { INITIAL_SNAPSHOT, LISTENER_EXCEPTION, NATIVE, LINKAGE }
    data class Result(
        val status: Status,
        val stage: Int = 0,
        val errno: Int = 0,
        val failureOrigin: FailureOrigin? = null,
        val revocationObserved: Boolean = false
    )

    fun run(cancelled: AtomicBoolean, ready: (String, Int) -> Unit): Result {
        if (!active.compareAndSet(false, true)) return Result(Status.BUSY)
        var origin = FailureOrigin.INITIAL_SNAPSHOT
        var recheck: (() -> Boolean)? = null
        fun observedRevocation(): Boolean =
            cancelled.get() || try { recheck?.invoke() == false } catch (_: Exception) { false }
            catch (_: LinkageError) { false }
        try {
            if (cancelled.get()) return Result(Status.CANCELLED_OR_CHANGED)
            val before = snapshot() ?: return Result(Status.NO_ELIGIBLE_WIFI)
            val callbacks = object : IngressCapabilityProbe.ListenerCallbacks {
                override fun current(): Boolean {
                    if (cancelled.get()) return false
                    // Latch all observed uncertainty; never resume a revoked probe.
                    if (try { snapshot() != before } catch (_: Exception) { true } catch (_: LinkageError) { true }) {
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
            recheck = callbacks::current
            origin = FailureOrigin.LISTENER_EXCEPTION
            if (!callbacks.current()) return Result(Status.CANCELLED_OR_CHANGED)
            val code = listen(before.device.toByteArray(Charsets.US_ASCII),
                before.subnet.localAddress.address, before.subnet.prefixLength, callbacks)
            val revoked = !callbacks.current()
            // Revocation does not prove successful closure: preserve native errors.
            return when {
                code != 0 && code != 11000 && code != 12000 ->
                    Result(Status.FAILED, code / 1000, code % 1000, FailureOrigin.NATIVE, revoked)
                revoked || code == 12000 -> Result(Status.CANCELLED_OR_CHANGED)
                code == 0 -> Result(Status.ACCEPTED_BOUND)
                else -> Result(Status.TIMEOUT)
            }
        } catch (_: Exception) {
            return Result(Status.FAILED, failureOrigin = origin, revocationObserved = observedRevocation())
        } catch (_: LinkageError) {
            return Result(Status.FAILED, failureOrigin = FailureOrigin.LINKAGE,
                revocationObserved = observedRevocation())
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
