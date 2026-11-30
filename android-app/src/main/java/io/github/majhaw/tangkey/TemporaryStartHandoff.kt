// SPDX-License-Identifier: GPL-3.0-only
package io.github.majhaw.tangkey

import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import io.github.majhaw.tangkey.security.AndroidNetworkMonitor
import io.github.majhaw.tangkey.security.WifiLink

/** The original monitor remains registered from preparation through worker teardown. */
internal class PreparedTemporaryStart(
    val monitor: AndroidNetworkMonitor,
    val link: WifiLink,
    val duration: Long,
    val discover: Boolean,
    val biometric: Boolean,
    val authorizedAtMillis: Long = SystemClock.elapsedRealtime()
) : AutoCloseable {
    override fun close() { monitor.close() }
}

/** Single-use resource ownership transfer, not a credential. */
internal class StartTicketSlot<T : AutoCloseable>(private val clock: () -> Long) {
    private data class Entry<T>(val id: Long, val started: Long, val value: T)
    private var sequence = 0L
    private var pending: Entry<T>? = null
    @Synchronized fun offer(value: T): Long {
        val old = pending
        pending = null
        old?.value?.close()
        if (sequence == Long.MAX_VALUE) {
            value.close()
            error("Ticket sequence exhausted")
        }
        val id = ++sequence
        pending = Entry(id, clock(), value)
        return id
    }
    @Synchronized fun take(id: Long): T? {
        val entry = pending ?: return null
        if (entry.id != id) return null
        pending = null
        val now = clock()
        if (now < entry.started || now - entry.started >= TTL_MS) {
            entry.value.close()
            return null
        }
        return entry.value
    }
    @Synchronized fun cancel(id: Long) {
        val entry = pending ?: return
        if (entry.id != id) return
        pending = null
        entry.value.close()
    }
    companion object { const val TTL_MS = 5_000L }
}

internal object TemporaryStartHandoff {
    private val slot = StartTicketSlot<PreparedTemporaryStart>(SystemClock::elapsedRealtime)
    private val main = Handler(Looper.getMainLooper())
    fun offer(value: PreparedTemporaryStart): Long {
        val id = slot.offer(value)
        if (!main.postDelayed({ slot.cancel(id) }, StartTicketSlot.TTL_MS)) {
            slot.cancel(id)
            error("Ticket expiry scheduling unavailable")
        }
        return id
    }
    fun take(id: Long): PreparedTemporaryStart? = slot.take(id)
    fun cancel(id: Long) = slot.cancel(id)
}
