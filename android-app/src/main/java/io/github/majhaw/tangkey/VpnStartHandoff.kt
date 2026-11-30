// SPDX-License-Identifier: GPL-3.0-only
package io.github.majhaw.tangkey

import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import io.github.majhaw.tangkey.security.AndroidVpnMonitor
import io.github.majhaw.tangkey.security.RecoveryMode
import io.github.majhaw.tangkey.security.ServerSettings
import io.github.majhaw.tangkey.security.ServerSettingsCodec
import io.github.majhaw.tangkey.security.VpnSessionGate

/** Owned monitor and exact settings snapshot from a foreground review. No serialized session. */
internal class PreparedVpnStart(
    val monitor: AndroidVpnMonitor,
    val session: VpnSessionGate.Session,
    settings: ServerSettings,
    val mode: RecoveryMode,
    val duration: Long,
    val biometric: Boolean,
    val authorizedAtMillis: Long
) : AutoCloseable {
    private val snapshot = ServerSettingsCodec.encode(settings)
    init {
        require(mode == RecoveryMode.AUTOMATIC || mode == RecoveryMode.TEMPORARY)
        require(!biometric || mode == RecoveryMode.TEMPORARY)
        require(mode != RecoveryMode.AUTOMATIC || duration == 0L)
        require(settings.vpnProfile?.localAddress == session.profile.localAddress &&
            settings.vpnProfile?.clients == session.profile.clients)
    }

    fun matches(settings: ServerSettings): Boolean = snapshot.contentEquals(ServerSettingsCodec.encode(settings))
    override fun close() = monitor.close()
}

internal object VpnStartHandoff {
    private val slot = StartTicketSlot<PreparedVpnStart>(SystemClock::elapsedRealtime)
    private val main = Handler(Looper.getMainLooper())

    fun offer(value: PreparedVpnStart): Long {
        val id = slot.offer(value)
        if (!main.postDelayed({ slot.cancel(id) }, StartTicketSlot.TTL_MS)) {
            slot.cancel(id)
            error("VPN ticket expiry scheduling unavailable")
        }
        return id
    }

    fun take(id: Long): PreparedVpnStart? = slot.take(id)
    fun cancel(id: Long) = slot.cancel(id)
}
