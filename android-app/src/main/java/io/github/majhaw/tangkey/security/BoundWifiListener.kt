// SPDX-License-Identifier: GPL-3.0-only
package io.github.majhaw.tangkey.security

import android.os.SystemClock
import io.github.majhaw.tangkey.server.RecoveryBudget
import io.github.majhaw.tangkey.server.TangKeyOperations
import io.github.majhaw.tangkey.transport.NativeHttpCodec
import java.net.Inet4Address
import java.net.InetAddress
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executor
import java.util.concurrent.RejectedExecutionException
import java.util.concurrent.SynchronousQueue
import java.util.concurrent.ThreadPoolExecutor
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicReference

/**
 * One persistent interface-bound listener and one live child. Native code is
 * the sole socket owner. Private-key work runs separately, with no queue and
 * at most one worker process-wide; cancellation never waits for a provider
 * before closing sockets. A stuck provider can deny later work, not emit late.
 */
internal class BoundWifiListener internal constructor(
    private val policy: ListenerAuthorization,
    internal val binding: RecoveryBinding,
    override val localPort: Int,
    keys: TangKeyOperations,
    budget: RecoveryBudget,
    private val serviceCurrent: () -> Boolean,
    private val workExecutor: Executor,
    private val onNativeResult: (Int) -> Unit = {},
    private val onRequestFinished: (Boolean) -> Unit = {},
    advertisementBudget: RecoveryBudget = RecoveryBudget(concurrency = 1)
) : ManagedRecoveryListener {
    override val localAddress: Inet4Address get() = binding.localAddress
    private val dispatcher = BoundTangDispatcher(policy, binding, keys, budget, advertisementBudget)
    private val cancelled = AtomicBoolean()
    private val readySignal = CountDownLatch(1)
    private val listening = AtomicBoolean()
    private val result = AtomicReference<Int?>(null)
    private var child: Child? = null // native I/O thread only

    private sealed interface Reply {
        data object Pending : Reply
        data object Closed : Reply
        data class Ready(val bytes: ByteArray, val status: Int, val current: () -> Boolean) : Reply
    }

    private class Child(val codec: NativeHttpCodec, val deadline: Long) {
        val live = AtomicBoolean(true)
        val reply = AtomicReference<Reply>(Reply.Pending)
        var session: BoundTangDispatcher.Session? = null
        var framed = false // native I/O thread only

        fun publish(value: Reply) {
            if (!reply.compareAndSet(Reply.Pending, value) && value is Reply.Ready)
                value.bytes.fill(0)
        }

        fun close() {
            live.set(false)
            val previous = reply.getAndSet(Reply.Closed)
            if (previous is Reply.Ready) previous.bytes.fill(0)
            codec.close()
        }
    }

    private fun current(): Boolean {
        if (cancelled.get() || !serviceCurrent()) return false
        val valid = try { policy.bindingCurrent(binding) }
            catch (_: Exception) { false }
            catch (_: LinkageError) { false }
        if (!valid) cancelled.set(true)
        return valid && !cancelled.get()
    }

    private fun childCurrent(value: Child): Boolean =
        value.live.get() && SystemClock.elapsedRealtime() < value.deadline && current()

    internal val callbacks = object : BoundWifiNative.Callbacks {
        override fun current(): Boolean = this@BoundWifiListener.current()

        override fun ready(): Boolean {
            if (!current()) return false
            listening.set(true)
            readySignal.countDown()
            return current()
        }

        override fun accepted(peer: ByteArray): Boolean {
            if (child != null || peer.size != 4 || !current()) return false
            val address = InetAddress.getByAddress(peer)
            val next = Child(NativeHttpCodec(address), SystemClock.elapsedRealtime() + 5_000L)
            child = next
            next.session = dispatcher.openSession(localAddress, address) { childCurrent(next) }
            return next.session != null && childCurrent(next)
        }

        override fun received(bytes: ByteArray): Int {
            val value = child ?: return -1
            if (!childCurrent(value)) return -1
            return when (val decoded = value.codec.feed(bytes)) {
                NativeHttpCodec.Read.Pending -> 0
                is NativeHttpCodec.Read.Rejected -> {
                    value.framed = true
                    value.publish(Reply.Ready(NativeHttpCodec.encodeError(decoded.status), decoded.status) {
                        childCurrent(value)
                    })
                    1
                }
                is NativeHttpCodec.Read.Complete -> {
                    value.framed = true
                    val session = value.session ?: return -1
                    try {
                        workExecutor.execute {
                            try {
                                if (!childCurrent(value)) return@execute
                                session.dispatch(decoded.request) { response, guard ->
                                    if (childCurrent(value) && guard()) {
                                        val wire = NativeHttpCodec.encode(response)
                                        value.publish(Reply.Ready(wire, response.status) { childCurrent(value) && guard() })
                                    }
                                }
                            } catch (_: Exception) { }
                            catch (_: LinkageError) { }
                            finally { value.publish(Reply.Closed) }
                        }
                    } catch (_: RejectedExecutionException) {
                        value.publish(Reply.Ready(NativeHttpCodec.encodeError(503), 503) { childCurrent(value) })
                    }
                    1
                }
            }
        }

        override fun responseStatus(): Int = when (child?.reply?.get()) {
            Reply.Pending -> 0
            is Reply.Ready -> 1
            else -> -1
        }

        override fun response(): ByteArray? =
            (child?.reply?.get() as? Reply.Ready)?.bytes

        override fun deliveryCurrent(): Boolean {
            val value = child ?: return false
            val reply = value.reply.get() as? Reply.Ready ?: return false
            return childCurrent(value) && try { reply.current() }
                catch (_: Exception) { false }
                catch (_: LinkageError) { false }
        }

        override fun childClosed(responseWritten: Boolean) {
            val previous = child
            child = null
            if (previous != null) {
                val reply = previous.reply.get() as? Reply.Ready
                val accepted = responseWritten && reply != null && reply.status in 200..299
                try { previous.close() }
                finally {
                    if (previous.framed) try { onRequestFinished(accepted) } catch (_: Exception) { }
                }
            }
        }
    }

    private val io = Thread({
        var code = -1
        try {
            code = BoundWifiNative.run(binding, localPort, callbacks)
        } catch (_: Exception) { }
        catch (_: LinkageError) { }
        finally {
            cancelled.set(true)
            listening.set(false)
            try { callbacks.childClosed() }
            catch (_: Exception) { code = -1 }
            result.set(code)
            try { onNativeResult(code) } catch (_: Exception) { }
            readySignal.countDown()
            // A native close failure or unknown native exception is terminal
            // for this process. Do not start another socket owner on uncertainty.
            if (code >= 0 && code / 1000 != 25) owner.compareAndSet(this, null)
        }
    }, "TangKey-bound-io").apply { isDaemon = true }

    /** True only while the exact native listener is alive and not revoked. */
    override fun healthy(): Boolean = isListening()
    override fun failedAfterClose(): Boolean = result.get() != 0

    fun isListening(): Boolean = listening.get() && !cancelled.get() && io.isAlive

    override fun close() {
        cancelled.set(true)
        io.join(2_500L)
        check(!io.isAlive && result.get() != null && result.get()!! >= 0 &&
            result.get()!! / 1000 != 25) { "Native listener closure uncertain" }
    }

    companion object {
        private val owner = AtomicReference<BoundWifiListener?>(null)
        fun ownerClear(): Boolean = owner.get() == null
        private val workers = ThreadPoolExecutor(1, 1, 0, TimeUnit.SECONDS,
            SynchronousQueue<Runnable>(), { work -> Thread(work, "TangKey-bound-crypto").apply { isDaemon = true } },
            ThreadPoolExecutor.AbortPolicy())

        fun open(policy: ListenerAuthorization, binding: RecoveryBinding, port: Int,
                 keys: TangKeyOperations, budget: RecoveryBudget,
                 onNativeResult: (Int) -> Unit = {},
                 onRequestFinished: (Boolean) -> Unit = {},
                 advertisementBudget: RecoveryBudget = RecoveryBudget(concurrency = 1),
                 serviceCurrent: () -> Boolean): BoundWifiListener {
            require(port in 1024..65535 && binding.interfaceName != null)
            if (!policy.bindingCurrent(binding)) throw ListenerOpeningRevoked()
            val listener = BoundWifiListener(policy, binding, port, keys, budget, serviceCurrent, workers,
                onNativeResult, onRequestFinished, advertisementBudget)
            check(owner.compareAndSet(null, listener)) { "Native listener already owned or closure uncertain" }
            try {
                listener.io.start()
            } catch (e: Throwable) {
                owner.compareAndSet(listener, null)
                throw e
            }
            try {
                check(listener.readySignal.await(3, TimeUnit.SECONDS) && listener.isListening())
                check(policy.bindingCurrent(binding))
                return listener
            } catch (failure: Exception) {
                listener.close()
                // Only a clean native result, proven close and stale binding
                // may be treated as normal revocation, never errno/uncertainty.
                if (listener.result.get() == 0 && !policy.bindingCurrent(binding))
                    throw ListenerOpeningRevoked()
                throw failure
            }
        }
    }
}
