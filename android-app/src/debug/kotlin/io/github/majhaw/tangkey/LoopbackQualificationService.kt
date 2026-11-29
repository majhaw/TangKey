// SPDX-License-Identifier: GPL-3.0-only
package io.github.majhaw.tangkey

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.IBinder
import io.github.majhaw.tangkey.core.PublicJwk
import io.github.majhaw.tangkey.server.TangKeyOperations
import io.github.majhaw.tangkey.server.TangProtocol
import io.github.majhaw.tangkey.transport.NettyLoopbackServer
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicBoolean
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow

/** Debug-only foreground lifecycle qualification, never uses the actual identity. */
internal class LoopbackQualificationService : Service() {
    private val executor = Executors.newSingleThreadExecutor()
    private val stopped = AtomicBoolean()
    private var server: NettyLoopbackServer? = null // accessed only by executor
    private var started = false // main thread only
    private var ownsState = false
    private val failed = AtomicBoolean()

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action != ACTION_START || stopped.get()) {
            stopSelf()
            return START_NOT_STICKY
        }
        if (started) return START_NOT_STICKY
        if (!mutableState.compareAndSet(State.STOPPED, State.STARTING)) {
            stopSelf()
            return START_NOT_STICKY
        }
        ownsState = true
        started = true
        try {
            startForeground(NOTIFICATION_ID, notification(), ServiceInfo.FOREGROUND_SERVICE_TYPE_CONNECTED_DEVICE)
        } catch (_: Exception) {
            failed.set(true)
            mutableState.value = State.FAILED
            stopSelf()
            return START_NOT_STICKY
        }
        executor.execute {
            if (stopped.get()) return@execute
            try {
                val protocol = TangProtocol(object : TangKeyOperations {
                    override fun advertisement(signingKid: String?) = "{}"
                    override fun recover(exchangeKid: String, request: PublicJwk): PublicJwk? = null
                })
                val opened = NettyLoopbackServer.start(protocol)
                server = opened
                if (!stopped.get()) {
                    mutableState.compareAndSet(State.STARTING, State.LISTENING(opened.localAddress.port))
                }
            } catch (_: Exception) {
                if (!stopped.get()) {
                    failed.set(true)
                    mutableState.compareAndSet(State.STARTING, State.FAILED)
                }
                stopSelf()
            }
        }
        return START_NOT_STICKY
    }

    override fun onDestroy() {
        stopped.set(true)
        // Serialized close follows any in-flight start. No main-thread socket wait.
        if (ownsState) mutableState.value = State.STOPPING
        executor.execute {
            try {
                server?.close()
                if (ownsState) mutableState.value = if (failed.get()) State.FAILED else State.STOPPED
            } catch (_: Exception) {
                if (ownsState) mutableState.value = State.FAILED
            } finally {
                server = null
            }
        }
        executor.shutdown()
        stopForeground(STOP_FOREGROUND_REMOVE)
        super.onDestroy()
    }

    private fun notification(): Notification {
        val manager = requireNotNull(getSystemService(NotificationManager::class.java))
        manager.createNotificationChannel(NotificationChannel(CHANNEL, "Local service test", NotificationManager.IMPORTANCE_LOW))
        val stop = PendingIntent.getService(this, 0, Intent(this, LoopbackQualificationService::class.java).setAction(ACTION_STOP),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
        return Notification.Builder(this, CHANNEL)
            .setSmallIcon(android.R.drawable.ic_lock_lock)
            .setContentTitle("TangKey local test")
            .setContentText("Loopback only. LAN recovery disabled.")
            .setOngoing(true)
            .addAction(Notification.Action.Builder(null, "Stop", stop).build())
            .build()
    }

    sealed interface State {
        data object STOPPED : State
        data object STARTING : State
        data class LISTENING(val port: Int) : State
        data object STOPPING : State
        data object FAILED : State
    }

    companion object {
        const val ACTION_START = "io.github.majhaw.tangkey.debug.LOCAL_START"
        const val ACTION_STOP = "io.github.majhaw.tangkey.debug.LOCAL_STOP"
        private const val CHANNEL = "tangkey-local-test"
        private const val NOTIFICATION_ID = 9090
        private val mutableState = MutableStateFlow<State>(State.STOPPED)
        val state = mutableState.asStateFlow()
    }
}
