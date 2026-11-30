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
import android.os.Handler
import android.os.Looper
import android.os.IBinder
import android.os.SystemClock
import io.github.majhaw.tangkey.core.PublicJwk
import io.github.majhaw.tangkey.security.*
import io.github.majhaw.tangkey.server.RecoveryBudget
import io.github.majhaw.tangkey.server.TangKeyOperations
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicReference
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update

/** Nonsecret terminal outcome; no exception text or network identifiers. */
internal enum class RecoveryStopReason(val label: String, val failed: Boolean = true) {
    USER_OR_SYSTEM_STOP("Recovery stopped", false),
    TEMPORARY_AUTHORIZATION_ENDED("Temporary authorization revoked", false),
    TEMPORARY_EXPIRED("Temporary authorization expired", false),
    TEMPORARY_NETWORK_CHANGED("Temporary authorization revoked: network changed or evidence lost", false),
    TEMPORARY_CLOCK_INVALID("Temporary authorization revoked: monotonic clock unavailable"),
    NETWORK_PERMISSIONS_MISSING("Grant required network and precise location permissions"),
    NOTIFICATIONS_DISABLED("Allow recovery notifications"),
    INVALID_DURATION("Invalid temporary duration"),
    FOREGROUND_DENIED("Android denied foreground promotion"),
    IDENTITY_UNINITIALIZED("Initialize the cryptographic identity"),
    IDENTITY_UNAVAILABLE("Identity unavailable or changed"),
    SETTINGS_MISSING("Save recovery settings"),
    SETTINGS_UNAVAILABLE("Recovery settings unavailable"),
    NO_TRUSTED_PROFILES("Configure trusted Wi-Fi"),
    NO_ALLOWED_CLIENTS("Client filter is empty"),
    NETWORK_MONITOR_FAILED("Wi-Fi monitoring could not start"),
    VPN_PERMISSIONS_MISSING("VPN network permissions unavailable"),
    VPN_SESSION_REFUSED("Confirm a current VPN session first"),
    VPN_SESSION_ENDED("VPN session ended; confirm again", false),
    VPN_SETTINGS_CHANGED("VPN settings changed; confirm again"),
    TEMPORARY_GRANT_REFUSED("No current authorized Wi-Fi grant"),
    OWNER_BUSY("Recovery resources still owned; closure not established"),
    LISTENER_FAILED("Listener failed"),
    CLOSURE_UNCERTAIN("Listener closure uncertain; restart app process before retry"),
    INTERNAL_FAILURE("Recovery failed")
}

internal data class RecoveryOutcome(val reason: RecoveryStopReason, val nativeCode: Int? = null,
                                    val vpnObservation: VpnObservationEnd? = null,
                                    val vpnContinuity: VpnContinuityObservation? = null) {
    val detail: String get() = reason.label + (nativeCode?.let {
        if (it < 0) " (native result unknown)" else " (native stage ${it / 1000}, errno ${it % 1000})"
    } ?: "") + (vpnObservation?.let { " · VPN: ${it.name}" } ?: "")
}

/** Explicit debug service. No saved grant or unbound fallback. */
internal class TangRecoveryService : Service() {
    private val executor = Executors.newSingleThreadExecutor()
    private val stopRequested = AtomicBoolean()
    private val main = Handler(Looper.getMainLooper())
    // All lifecycle bookkeeping below is main-thread-owned. A terminal state
    // is published only after BOTH teardown and Android destruction complete.
    private var ownsState = false
    private var started = false
    private var destroyed = false
    private var outcome: RecoveryOutcome? = null

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val action = intent?.action
        val vpn = action == VPN_AUTOMATIC || action == VPN_TEMPORARY
        if (action == STOP || (!vpn && action != AUTOMATIC && action != TEMPORARY)) {
            stopNow()
            if (!ownsState || outcome != null) stopSelf()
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
        mutableOutcome.value = null
        val mode = if (action == AUTOMATIC || action == VPN_AUTOMATIC) RecoveryMode.AUTOMATIC else RecoveryMode.TEMPORARY
        val ticket = intent?.getLongExtra(START_TICKET, 0L) ?: 0L
        val duration = intent?.getLongExtra(DURATION, 0L) ?: 0L
        val discover = intent?.getBooleanExtra(DISCOVERY, false) == true
        if (mode == RecoveryMode.TEMPORARY &&
            duration !in RecoveryAuthorization.MIN_GRANT_MS..RecoveryAuthorization.MAX_GRANT_MS) {
            complete(RecoveryOutcome(RecoveryStopReason.INVALID_DURATION))
            return START_NOT_STICKY
        }
        val preparedVpn = if (vpn) VpnStartHandoff.take(ticket) else null
        if (vpn && (preparedVpn == null || preparedVpn.mode != mode || preparedVpn.duration != duration || discover)) {
            preparedVpn?.close()
            complete(RecoveryOutcome(RecoveryStopReason.VPN_SESSION_REFUSED))
            return START_NOT_STICKY
        }
        if (if (vpn) !AndroidVpnMonitor.permissions(applicationContext) else
                !NetworkPrerequisites.read(applicationContext).complete) {
            preparedVpn?.close()
            complete(RecoveryOutcome(if (vpn) RecoveryStopReason.VPN_PERMISSIONS_MISSING else RecoveryStopReason.NETWORK_PERMISSIONS_MISSING))
            return START_NOT_STICKY
        }
        try {
            val manager = requireNotNull(getSystemService(NotificationManager::class.java))
            val notice = notification(manager, vpn)
            if (!notificationAvailable()) {
                preparedVpn?.close()
                complete(RecoveryOutcome(RecoveryStopReason.NOTIFICATIONS_DISABLED))
                return START_NOT_STICKY
            }
            startForeground(NOTIFICATION_ID, notice,
                if (vpn) ServiceInfo.FOREGROUND_SERVICE_TYPE_CONNECTED_DEVICE else
                    ServiceInfo.FOREGROUND_SERVICE_TYPE_CONNECTED_DEVICE or ServiceInfo.FOREGROUND_SERVICE_TYPE_LOCATION)
        } catch (_: Exception) {
            preparedVpn?.close()
            complete(RecoveryOutcome(RecoveryStopReason.FOREGROUND_DENIED))
            return START_NOT_STICKY
        }
        val prepared = if (!vpn && mode == RecoveryMode.TEMPORARY) TemporaryStartHandoff.take(ticket) else null
        if (!vpn && mode == RecoveryMode.TEMPORARY &&
            (prepared == null || prepared.duration != duration || prepared.discover != discover)) {
            prepared?.close()
            complete(RecoveryOutcome(RecoveryStopReason.TEMPORARY_GRANT_REFUSED))
            return START_NOT_STICKY
        }
        try {
            executor.execute { runService(mode, duration, discover, prepared, preparedVpn) }
        } catch (_: Exception) {
            prepared?.close()
            preparedVpn?.close()
            complete(RecoveryOutcome(RecoveryStopReason.INTERNAL_FAILURE))
        }
        return START_NOT_STICKY
    }

    private fun publish(value: State) {
        mutableState.update { old -> if (!stopRequested.get() && old != State.STOPPING) value else old }
    }

    private fun runService(mode: RecoveryMode, duration: Long, discover: Boolean,
                           prepared: PreparedTemporaryStart?, preparedVpn: PreparedVpnStart?) {
        var lease: RecoveryServiceInterlock.Lease? = null
        var monitor: AutoCloseable? = preparedVpn?.monitor ?: prepared?.monitor
        val vpn = preparedVpn != null
        var lifecycle: ListenerLifecycle? = null
        var discovery: AutoCloseable? = null
        var advertised: BoundWifiListener? = null
        var reason = RecoveryStopReason.USER_OR_SYSTEM_STOP
        val nativeCode = AtomicReference<Int?>(null)
        val identityHealthy = AtomicBoolean(true)
        try {
            if (stopRequested.get()) return
            lease = RecoveryServiceInterlock.reserve()
            if (lease == null) { reason = RecoveryStopReason.OWNER_BUSY; return }
            val app = applicationContext
            val store = AndroidIdentityStore(app)
            val initial = when (val identity = store.state()) {
                IdentityState.Uninitialized -> { reason = RecoveryStopReason.IDENTITY_UNINITIALIZED; return }
                IdentityState.Unavailable -> { reason = RecoveryStopReason.IDENTITY_UNAVAILABLE; return }
                is IdentityState.Ready -> identity
            }
            val settings = when (val stored = AndroidSettingsStore(app).load()) {
                SettingsState.Missing -> { reason = RecoveryStopReason.SETTINGS_MISSING; return }
                SettingsState.Unavailable -> { reason = RecoveryStopReason.SETTINGS_UNAVAILABLE; return }
                is SettingsState.Ready -> stored.settings
            }
            var network: AndroidNetworkMonitor? = null
            val policy: ListenerAuthorization
            if (preparedVpn != null) {
                val approved = preparedVpn
                if (!approved.matches(settings)) {
                    reason = RecoveryStopReason.VPN_SETTINGS_CHANGED; return
                }
                val now = SystemClock.elapsedRealtime()
                if (stopRequested.get()) return
                if (approved.authorizedAtMillis < 0 || now < approved.authorizedAtMillis ||
                    now - approved.authorizedAtMillis >= StartTicketSlot.TTL_MS ||
                    !approved.monitor.current(approved.session)) {
                    reason = RecoveryStopReason.VPN_SESSION_REFUSED; return
                }
                policy = VpnRecoveryAuthorization(approved.session, approved.monitor::current,
                    SystemClock::elapsedRealtime, mode, approved.authorizedAtMillis, duration)
                if (policy.openBinding() == null) { reason = RecoveryStopReason.VPN_SESSION_REFUSED; return }
            } else {
                if (settings.profiles.isEmpty()) { reason = RecoveryStopReason.NO_TRUSTED_PROFILES; return }
                if (settings.allowedClients?.isEmpty() == true) {
                    reason = RecoveryStopReason.NO_ALLOWED_CLIENTS; return
                }
                val wifi = prepared?.monitor ?: AndroidNetworkMonitor(app)
                network = wifi
                monitor = wifi
                val wifiPolicy = wifi.policy
                settings.applyDisabled(wifiPolicy)
                if (!wifi.start()) { reason = RecoveryStopReason.NETWORK_MONITOR_FAILED; return }
                wifiPolicy.selectMode(mode)
                if (mode == RecoveryMode.TEMPORARY) {
                    val original = prepared?.link
                    if (stopRequested.get()) return
                    val authorizedAt = prepared?.authorizedAtMillis
                    val now = SystemClock.elapsedRealtime()
                    if (original == null || authorizedAt == null || authorizedAt < 0L ||
                        now < authorizedAt || now - authorizedAt >= StartTicketSlot.TTL_MS ||
                        !wifiPolicy.grantTemporary(duration, original, authorizedAt)) {
                        reason = RecoveryStopReason.TEMPORARY_GRANT_REFUSED; return
                    }
                }
                policy = wifiPolicy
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
                BoundWifiListener.open(policy, binding, port, keys, budget, { code ->
                    if (code != 0) nativeCode.set(code)
                }, RecoveryActivity::requestFinished) {
                    !stopRequested.get() && identityHealthy.get()
                }.also { listener = it }
            }
            lifecycle = controller
            var status = controller.start(settings.port)
            var lastIdentityCheck = SystemClock.elapsedRealtime()
            while (!stopRequested.get()) {
                if (!identityHealthy.get()) { reason = RecoveryStopReason.IDENTITY_UNAVAILABLE; break }
                if (if (vpn) !AndroidVpnMonitor.permissions(app) else !NetworkPrerequisites.read(app).complete) {
                    reason = if (vpn) RecoveryStopReason.VPN_PERMISSIONS_MISSING else RecoveryStopReason.NETWORK_PERMISSIONS_MISSING
                    break
                }
                if (!notificationAvailable()) { reason = RecoveryStopReason.NOTIFICATIONS_DISABLED; break }
                when (status) {
                    ListenerState.LISTENING -> {
                        val local = listener ?: error("Missing listener")
                        if (advertised !== local) {
                            discovery?.close()
                            discovery = null
                            advertised = local
                            if (!vpn && discover && Build.VERSION.SDK_INT >= 33) {
                                try {
                                    val verified = network?.verifiedNetwork(local.binding)
                                    if (verified != null && local.isListening())
                                        discovery = NetworkDiscovery.open(app, verified, local.localPort)
                                } catch (_: Exception) { }
                            }
                        }
                        val deadline = when (policy) {
                            is RecoveryAuthorization -> policy.temporaryDeadlineMillis()
                            is VpnRecoveryAuthorization -> policy.temporaryDeadlineMillis()
                            else -> null
                        }
                        if (!local.isListening() || !policy.bindingCurrent(local.binding)) {
                            publish(State.WAITING)
                            status = controller.reconcile()
                            continue
                        }
                        publish(State.LISTENING("http://" + local.localAddress.hostAddress + ":" +
                            local.localPort, initial.identity.signingKid, mode, deadline, prepared?.biometric == true || preparedVpn?.biometric == true,
                            local.binding.ssid, vpn))
                    }
                    ListenerState.WAITING_FOR_AUTHORIZATION -> {
                        discovery?.close()
                        discovery = null
                        advertised = null
                        if (vpn || mode == RecoveryMode.TEMPORARY) {
                            val termination = when (policy) {
                                is RecoveryAuthorization -> policy.temporaryGrantEnd()
                                is VpnRecoveryAuthorization -> policy.termination()
                                else -> null
                            }
                            reason = if (vpn && mode == RecoveryMode.AUTOMATIC) {
                                if (termination == TemporaryGrantEnd.CLOCK_INVALID) RecoveryStopReason.TEMPORARY_CLOCK_INVALID
                                else RecoveryStopReason.VPN_SESSION_ENDED
                            } else when (termination) {
                                TemporaryGrantEnd.EXPIRED -> RecoveryStopReason.TEMPORARY_EXPIRED
                                TemporaryGrantEnd.NETWORK_CHANGED -> RecoveryStopReason.TEMPORARY_NETWORK_CHANGED
                                TemporaryGrantEnd.CLOCK_INVALID -> RecoveryStopReason.TEMPORARY_CLOCK_INVALID
                                else -> RecoveryStopReason.TEMPORARY_AUTHORIZATION_ENDED
                            }
                            break
                        }
                        publish(State.WAITING)
                    }
                    else -> { reason = RecoveryStopReason.LISTENER_FAILED; break }
                }
                Thread.sleep(250)
                val now = SystemClock.elapsedRealtime()
                if (now < lastIdentityCheck || now - lastIdentityCheck >= 2_000L) {
                    if (store.state() != initial) {
                        identityHealthy.set(false)
                        reason = RecoveryStopReason.IDENTITY_UNAVAILABLE
                        break
                    }
                    lastIdentityCheck = now
                }
                if (!stopRequested.get()) status = controller.reconcile()
            }
        } catch (_: Exception) { reason = RecoveryStopReason.INTERNAL_FAILURE }
        catch (_: LinkageError) { reason = RecoveryStopReason.INTERNAL_FAILURE }
        finally {
            stopRequested.set(true)
            mutableState.value = State.STOPPING
            try { discovery?.close() } catch (_: Exception) { }
            try { lifecycle?.close() }
            catch (_: Exception) { reason = RecoveryStopReason.CLOSURE_UNCERTAIN }
            catch (_: LinkageError) { reason = RecoveryStopReason.CLOSURE_UNCERTAIN }
            val vpnContinuity = preparedVpn?.monitor?.continuityObservation()
            try { monitor?.close() }
            catch (_: Exception) { if (!reason.failed) reason = RecoveryStopReason.INTERNAL_FAILURE }
            if (lease != null && BoundWifiListener.ownerClear()) lease.close()
            else if (lease != null) reason = RecoveryStopReason.CLOSURE_UNCERTAIN
            val result = RecoveryOutcome(reason, nativeCode.get(), preparedVpn?.monitor?.observationEnd(), vpnContinuity)
            main.post { complete(result) }
        }
    }

    private fun notificationAvailable(): Boolean = try {
        val manager = requireNotNull(getSystemService(NotificationManager::class.java))
        manager.areNotificationsEnabled() &&
            manager.getNotificationChannel(CHANNEL).importance != NotificationManager.IMPORTANCE_NONE
    } catch (_: Exception) { false }

    private fun stopNow() {
        stopRequested.set(true)
        if (ownsState) mutableState.value = State.STOPPING
    }

    private fun complete(result: RecoveryOutcome) {
        check(Looper.myLooper() == Looper.getMainLooper())
        if (!ownsState || outcome != null) return
        stopNow()
        outcome = result
        if (destroyed) publishTerminal() else stopSelf()
    }

    private fun publishTerminal() {
        val result = outcome ?: return
        if (!ownsState || !destroyed) return
        ownsState = false
        mutableOutcome.value = result
        RecoveryActivity.record(result)
        mutableState.value = if (result.reason.failed) State.FAILED else State.STOPPED
    }

    override fun onDestroy() {
        stopNow()
        executor.shutdown()
        try {
            stopForeground(STOP_FOREGROUND_REMOVE)
        } finally {
            super.onDestroy()
            destroyed = true
            publishTerminal()
        }
    }

    private fun notification(manager: NotificationManager, vpn: Boolean): Notification {
        manager.createNotificationChannel(NotificationChannel(CHANNEL, "TangKey recovery service",
            NotificationManager.IMPORTANCE_LOW))
        val open = PendingIntent.getActivity(this, 0, Intent(this, MainActivity::class.java),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
        val stop = PendingIntent.getService(this, 1, Intent(this, TangRecoveryService::class.java).setAction(STOP),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
        return Notification.Builder(this, CHANNEL)
            .setSmallIcon(android.R.drawable.ic_lock_lock)
            .setContentTitle("TangKey experimental recovery")
            .setContentText(if (vpn) "Only the confirmed VPN session. Tap Stop to revoke."
                else "Only verified trusted Wi-Fi. Tap Stop to revoke.")
            .setContentIntent(open)
            .setOngoing(true)
            .addAction(Notification.Action.Builder(null, "Stop", stop).build())
            .build()
    }

    sealed interface State {
        data object STOPPED : State
        data object STARTING : State
        data object WAITING : State
        data class LISTENING(val url: String, val signingKid: String, val mode: RecoveryMode,
                             val deadlineMillis: Long? = null, val biometric: Boolean = false,
                             val ssid: String? = null, val vpn: Boolean = false) : State
        data object STOPPING : State
        data object FAILED : State
    }

    companion object {
        const val AUTOMATIC = "io.github.majhaw.tangkey.debug.RECOVERY_AUTOMATIC"
        const val TEMPORARY = "io.github.majhaw.tangkey.debug.RECOVERY_TEMPORARY"
        const val VPN_AUTOMATIC = "io.github.majhaw.tangkey.debug.RECOVERY_VPN_AUTOMATIC"
        const val VPN_TEMPORARY = "io.github.majhaw.tangkey.debug.RECOVERY_VPN_TEMPORARY"
        const val STOP = "io.github.majhaw.tangkey.debug.RECOVERY_STOP"
        const val DURATION = "duration_ms"
        const val DISCOVERY = "discovery"
        const val START_TICKET = "temporary_start_ticket"
        private const val CHANNEL = "tangkey-recovery"
        private const val NOTIFICATION_ID = 9091
        private val mutableState = MutableStateFlow<State>(State.STOPPED)
        val state = mutableState.asStateFlow()
        private val mutableOutcome = MutableStateFlow<RecoveryOutcome?>(null)
        val lastOutcome = mutableOutcome.asStateFlow()
    }
}
