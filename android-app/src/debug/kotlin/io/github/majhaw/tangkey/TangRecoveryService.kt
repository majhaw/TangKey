// SPDX-License-Identifier: GPL-3.0-only
package io.github.majhaw.tangkey

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import android.os.SystemClock
import io.github.majhaw.tangkey.core.PublicJwk
import io.github.majhaw.tangkey.security.*
import io.github.majhaw.tangkey.server.RecoveryBudget
import io.github.majhaw.tangkey.server.TangKeyOperations
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicBoolean
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update

/** Explicit debug service. No saved grant, boot restart or unbound fallback. */
internal class TangRecoveryService : Service() {
    private val executor = Executors.newSingleThreadExecutor()
    private val stopRequested = AtomicBoolean()
    private val finished = AtomicBoolean()
    private var ownsState = false
    private var started = false

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val action = intent?.action
        if (action == STOP || (action != AUTOMATIC && action != TEMPORARY)) {
            stopNow()
            stopSelf()
            return START_NOT_STICKY
        }
        if (started || stopRequested.get()) return START_NOT_STICKY
        if (!mutableState.compareAndSet(State.STOPPED, State.STARTING) &&
            !mutableState.compareAndSet(State.FAILED, State.STARTING)) {
            stopSelf()
            return START_NOT_STICKY
        }
        ownsState = true
        started = true
        val mode = if (action == AUTOMATIC) RecoveryMode.AUTOMATIC else RecoveryMode.TEMPORARY
        val duration = intent?.getLongExtra(DURATION, 0L) ?: 0L
        val discover = intent?.getBooleanExtra(DISCOVERY, false) == true
        try {
            check(NetworkPrerequisites.read(applicationContext).complete)
            val manager = requireNotNull(getSystemService(NotificationManager::class.java))
            val notice = notification(manager)
            check(notificationAvailable())
            if (mode == RecoveryMode.TEMPORARY)
                require(duration in RecoveryAuthorization.MIN_GRANT_MS..RecoveryAuthorization.MAX_GRANT_MS)
            startForeground(NOTIFICATION_ID, notice,
                ServiceInfo.FOREGROUND_SERVICE_TYPE_CONNECTED_DEVICE or ServiceInfo.FOREGROUND_SERVICE_TYPE_LOCATION)
            executor.execute { runService(mode, duration, discover) }
        } catch (_: Exception) {
            finished.set(true)
            mutableState.value = State.FAILED
            stopSelf()
        }
        return START_NOT_STICKY
    }

    private fun publish(value: State) {
        mutableState.update { old -> if (!stopRequested.get() && old != State.STOPPING) value else old }
    }

    private fun runService(mode: RecoveryMode, duration: Long, discover: Boolean) {
        var lease: RecoveryServiceInterlock.Lease? = null
        var monitor: AndroidNetworkMonitor? = null
        var lifecycle: ListenerLifecycle? = null
        var discovery: AutoCloseable? = null
        var advertised: BoundWifiListener? = null
        var failed = false
        val identityHealthy = AtomicBoolean(true)
        try {
            if (stopRequested.get()) return
            lease = requireNotNull(RecoveryServiceInterlock.reserve())
            val app = applicationContext
            val store = AndroidIdentityStore(app)
            val initial = store.state() as? IdentityState.Ready ?: error("Identity unavailable")
            val settings = (AndroidSettingsStore(app).load() as? SettingsState.Ready)?.settings
                ?: error("Settings unavailable")
            check(settings.profiles.isNotEmpty() && settings.allowedClients?.isEmpty() != true)
            val network = AndroidNetworkMonitor(app)
            monitor = network
            val policy = network.policy
            settings.applyDisabled(policy)
            check(network.start())
            policy.selectMode(mode)
            if (mode == RecoveryMode.TEMPORARY) {
                for (i in 0 until 20) {
                    if (stopRequested.get()) return
                    if (network.inspectLink() != null) break
                    Thread.sleep(100)
                }
                check(policy.grantTemporary(duration))
            }
            val keys = object : TangKeyOperations {
                private fun checkIdentity() {
                    if (store.state() != initial) {
                        identityHealthy.set(false)
                        throw IdentityUnavailableException()
                    }
                }
                override fun advertisement(signingKid: String?): String? {
                    checkIdentity()
                    return try { store.advertisement(signingKid) }
                    catch (e: Exception) { identityHealthy.set(false); throw e }
                }
                override fun recover(exchangeKid: String, request: PublicJwk): PublicJwk? {
                    checkIdentity()
                    return try { store.recover(exchangeKid, request) }
                    catch (e: Exception) { identityHealthy.set(false); throw e }
                }
            }
            val budget = RecoveryBudget(concurrency = 1)
            var listener: BoundWifiListener? = null
            val controller = ListenerLifecycle(policy) { binding, port ->
                BoundWifiListener.open(policy, binding, port, keys, budget) {
                    !stopRequested.get() && identityHealthy.get()
                }.also { listener = it }
            }
            lifecycle = controller
            var status = controller.start(settings.port)
            var lastIdentityCheck = SystemClock.elapsedRealtime()
            while (!stopRequested.get()) {
                if (!identityHealthy.get() || !NetworkPrerequisites.read(app).complete ||
                    !notificationAvailable()) {
                    failed = true
                    break
                }
                when (status) {
                    ListenerState.LISTENING -> {
                        val local = listener ?: error("Missing listener")
                        if (advertised !== local) {
                            discovery?.close()
                            discovery = null
                            advertised = local
                            if (discover && Build.VERSION.SDK_INT >= 33) {
                                try {
                                    val verified = network.verifiedNetwork(local.binding)
                                    if (verified != null && local.isListening())
                                        discovery = NetworkDiscovery.open(app, verified, local.localPort)
                                } catch (_: Exception) { }
                            }
                        }
                        publish(State.LISTENING("http://" + local.localAddress.hostAddress + ":" +
                            local.localPort, initial.identity.signingKid, mode))
                    }
                    ListenerState.WAITING_FOR_AUTHORIZATION -> {
                        discovery?.close()
                        discovery = null
                        advertised = null
                        if (mode == RecoveryMode.TEMPORARY) break
                        publish(State.WAITING)
                    }
                    else -> { failed = true; break }
                }
                Thread.sleep(250)
                val now = SystemClock.elapsedRealtime()
                if (now < lastIdentityCheck || now - lastIdentityCheck >= 2_000L) {
                    if (store.state() != initial) {
                        identityHealthy.set(false)
                        failed = true
                        break
                    }
                    lastIdentityCheck = now
                }
                if (!stopRequested.get()) status = controller.reconcile()
            }
        } catch (_: Exception) { failed = true }
        catch (_: LinkageError) { failed = true }
        finally {
            stopRequested.set(true)
            if (ownsState) mutableState.value = State.STOPPING
            try { discovery?.close() } catch (_: Exception) { }
            try { lifecycle?.close() }
            catch (_: Exception) { failed = true }
            catch (_: LinkageError) { failed = true }
            try { monitor?.close() }
            catch (_: Exception) { failed = true }
            if (lease != null && BoundWifiListener.ownerClear()) lease.close()
            else if (lease != null) failed = true
            finished.set(true)
            if (ownsState) mutableState.value = if (failed) State.FAILED else State.STOPPED
            stopSelf()
        }
    }

    private fun notificationAvailable(): Boolean = try {
        val manager = requireNotNull(getSystemService(NotificationManager::class.java))
        manager.areNotificationsEnabled() &&
            manager.getNotificationChannel(CHANNEL).importance != NotificationManager.IMPORTANCE_NONE
    } catch (_: Exception) { false }

    private fun stopNow() {
        stopRequested.set(true)
        if (ownsState && !finished.get()) mutableState.value = State.STOPPING
    }

    override fun onDestroy() {
        stopNow()
        executor.shutdown()
        stopForeground(STOP_FOREGROUND_REMOVE)
        super.onDestroy()
    }

    private fun notification(manager: NotificationManager): Notification {
        manager.createNotificationChannel(NotificationChannel(CHANNEL, "TangKey recovery service",
            NotificationManager.IMPORTANCE_LOW))
        val open = PendingIntent.getActivity(this, 0, Intent(this, MainActivity::class.java),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
        val stop = PendingIntent.getService(this, 1, Intent(this, TangRecoveryService::class.java).setAction(STOP),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
        return Notification.Builder(this, CHANNEL)
            .setSmallIcon(android.R.drawable.ic_lock_lock)
            .setContentTitle("TangKey experimental recovery")
            .setContentText("Only verified trusted Wi-Fi. Tap Stop to revoke.")
            .setContentIntent(open)
            .setOngoing(true)
            .addAction(Notification.Action.Builder(null, "Stop", stop).build())
            .build()
    }

    sealed interface State {
        data object STOPPED : State
        data object STARTING : State
        data object WAITING : State
        data class LISTENING(val url: String, val signingKid: String, val mode: RecoveryMode) : State
        data object STOPPING : State
        data object FAILED : State
    }

    companion object {
        const val AUTOMATIC = "io.github.majhaw.tangkey.debug.RECOVERY_AUTOMATIC"
        const val TEMPORARY = "io.github.majhaw.tangkey.debug.RECOVERY_TEMPORARY"
        const val STOP = "io.github.majhaw.tangkey.debug.RECOVERY_STOP"
        const val DURATION = "duration_ms"
        const val DISCOVERY = "discovery"
        private const val CHANNEL = "tangkey-recovery"
        private const val NOTIFICATION_ID = 9091
        private val mutableState = MutableStateFlow<State>(State.STOPPED)
        val state = mutableState.asStateFlow()
    }
}
