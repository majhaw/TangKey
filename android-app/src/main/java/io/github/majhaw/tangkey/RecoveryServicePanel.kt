// SPDX-License-Identifier: GPL-3.0-only
package io.github.majhaw.tangkey

import android.Manifest
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.os.Build
import android.os.CancellationSignal
import android.os.SystemClock
import androidx.activity.ComponentActivity
import androidx.activity.compose.LocalActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import io.github.majhaw.tangkey.security.AndroidNetworkMonitor
import io.github.majhaw.tangkey.security.AndroidVpnMonitor
import io.github.majhaw.tangkey.security.AndroidSettingsStore
import io.github.majhaw.tangkey.security.ServerSettings
import io.github.majhaw.tangkey.security.SettingsState
import io.github.majhaw.tangkey.security.VpnSessionGate
import io.github.majhaw.tangkey.security.WifiLink
import io.github.majhaw.tangkey.security.IdentityPanelActions
import io.github.majhaw.tangkey.security.IdentityState
import io.github.majhaw.tangkey.security.RecoveryMode
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

internal fun requestRecoveryStop(context: Context) {
    val stop = Intent(context, TangRecoveryService::class.java).setAction(TangRecoveryService.STOP)
    try { context.startService(stop) }
    catch (_: Exception) { context.stopService(stop) }
}

internal object RecoveryOptions {
    fun duration(context: Context): Long = try {
        context.getSharedPreferences("recovery_options", Context.MODE_PRIVATE)
            .getLong("duration_ms", 300_000L).takeIf { it in 1000L..900_000L } ?: 300_000L
    } catch (_: Exception) { 300_000L }

    fun saveDuration(context: Context, seconds: Long): Boolean {
        if (seconds !in 1L..900L) return false
        return try {
            context.getSharedPreferences("recovery_options", Context.MODE_PRIVATE)
                .edit().putLong("duration_ms", seconds * 1000).commit() &&
                duration(context) == seconds * 1000
        } catch (_: Exception) { false }
    }
}

@Composable
internal fun RecoveryNotificationButton(state: RecoveryNotificationState, onClick: () -> Unit) {
    // Primary Material color is green in both TangKey themes.
    Button(onClick = onClick) { PrivacyText(RecoveryNotifications.actionLabel(state)) }
}

@Composable
internal fun RecoveryOptionsPanel(onInitialReadComplete: (Boolean) -> Unit = {}) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val state by TangRecoveryService.state.collectAsState()
    val editable = state == TangRecoveryService.State.STOPPED || state == TangRecoveryService.State.FAILED
    var duration by remember { mutableStateOf("") }
    var boot by remember { mutableStateOf(false) }
    var busy by remember { mutableStateOf(true) }
    var message by remember { mutableStateOf<String?>(null) }
    val activity = LocalActivity.current as? ComponentActivity
    var notificationState by remember(context) { mutableStateOf(RecoveryNotificationState.UNAVAILABLE) }
    // A persisted navigation hint, never permission or authorization evidence.
    var permissionRequested by rememberSaveable { mutableStateOf(RecoveryNotifications.requestAttempted(context)) }
    var notificationMessage by remember { mutableStateOf<String?>(null) }
    fun rememberRequest(attempted: Boolean) {
        permissionRequested = attempted
        RecoveryNotifications.rememberRequest(context, attempted)
    }
    fun refreshNotifications() {
        notificationState = RecoveryNotifications.state(context, prepareChannel = true)
        if (notificationState == RecoveryNotificationState.AVAILABLE) {
            if (permissionRequested) rememberRequest(false)
            notificationMessage = null
        }
    }
    LaunchedEffect(context) { refreshNotifications() }
    val permission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        rememberRequest(!granted)
        refreshNotifications()
        if (!granted && notificationState != RecoveryNotificationState.AVAILABLE)
            notificationMessage = "Notifications not allowed. Tap the button again to open Android settings."
    }
    val notificationSettings = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) {
        notificationMessage = null
        refreshNotifications()
    }
    DisposableEffect(activity, context) {
        val lifecycle = activity?.lifecycle
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) refreshNotifications()
        }
        lifecycle?.addObserver(observer)
        onDispose { lifecycle?.removeObserver(observer) }
    }
    fun manageNotifications() {
        try { notificationSettings.launch(RecoveryNotifications.settingsIntent(context, notificationState)) }
        catch (_: Exception) { notificationMessage = "Notification settings unavailable." }
    }
    LaunchedEffect(context) {
        val values = withContext(Dispatchers.IO) { RecoveryOptions.duration(context) to BootRecoveryOptions.enabled(context) }
        duration = (values.first / 1000).toString()
        boot = values.second
        busy = false
    }
    SideEffect { onInitialReadComplete(!busy) }
    PrivacyText("Recovery options", style = MaterialTheme.typography.titleLarge)
    PrivacyText("Recovery requires trusted Wi-Fi or a confirmed VPN session. Android may limit locked-screen operation; boot recovery applies only to Wi-Fi.")
    OutlinedTextField(duration, { if (it.length <= 3 && it.all(Char::isDigit)) duration = it },
        enabled = editable && !busy, label = { Text("Temporary duration (1–900 seconds)") }, singleLine = true)
    Button(enabled = editable && !busy && duration.toLongOrNull()?.let { it in 1L..900L } == true, onClick = {
        val seconds = duration.toLongOrNull() ?: return@Button
        busy = true
        scope.launch {
            val saved = withContext(Dispatchers.IO) { RecoveryOptions.saveDuration(context, seconds) }
            busy = false
            message = if (saved) "Duration saved for the next explicit grant." else "Duration could not be saved."
        }
    }) { PrivacyText("Save duration") }
    PrivacyText(when (notificationState) {
        RecoveryNotificationState.AVAILABLE -> "Recovery notifications allowed."
        RecoveryNotificationState.PERMISSION_REQUIRED -> "Recovery notifications permission required."
        RecoveryNotificationState.APP_BLOCKED -> "App notifications disabled."
        RecoveryNotificationState.CHANNEL_BLOCKED -> "Recovery notification channel disabled."
        RecoveryNotificationState.UNAVAILABLE -> "Recovery notification status unavailable."
    })
    RecoveryNotificationButton(notificationState) {
        refreshNotifications()
        if (RecoveryNotifications.requestPermissionFirst(notificationState, Build.VERSION.SDK_INT,
                permissionRequested)) {
            rememberRequest(true)
            try { permission.launch(Manifest.permission.POST_NOTIFICATIONS) }
            catch (_: Exception) { manageNotifications() }
        } else manageNotifications()
    }
    notificationMessage?.let { PrivacyText(it) }
    Row(verticalAlignment = Alignment.CenterVertically) {
        Checkbox(checked = boot, enabled = editable && !busy, onCheckedChange = { value ->
            busy = true
            scope.launch {
                val saved = withContext(Dispatchers.IO) { BootRecoveryOptions.save(context, value) }
                boot = withContext(Dispatchers.IO) { BootRecoveryOptions.enabled(context) }
                busy = false
                if (!saved) message = "Boot preference could not be saved."
            }
        })
        PrivacyText(if (Build.VERSION.SDK_INT == 29)
            "Attempt automatic recovery after reboot and first unlock (Android restrictions apply)"
            else "Show a restart reminder after reboot")
    }
    message?.let { PrivacyText(it) }
}

/** UI review holds the exact monitored epoch; never a persisted authorization. */
private data class TemporaryReview(val monitor: AndroidNetworkMonitor, val link: WifiLink,
                                   val duration: Long, val discover: Boolean, val biometric: Boolean)

private data class VpnReview(val monitor: AndroidVpnMonitor, val review: VpnSessionGate.Review,
                             val settings: ServerSettings, val mode: RecoveryMode,
                             val duration: Long, val biometric: Boolean)

@Composable
internal fun RecoveryServicePanel(identityRevision: Int, identityReady: Boolean) {
    val context = LocalContext.current
    val activity = LocalActivity.current as? ComponentActivity
    val state by TangRecoveryService.state.collectAsState()
    val outcome by TangRecoveryService.lastOutcome.collectAsState()
    val counts by RecoveryActivity.counts.collectAsState()
    var resumed by remember { mutableStateOf(activity?.lifecycle?.currentState?.isAtLeast(Lifecycle.State.RESUMED) == true) }
    var confirm by remember { mutableStateOf<String?>(null) }
    var message by remember { mutableStateOf<String?>(null) }
    val scope = rememberCoroutineScope()
    val biometricGate = remember { BiometricGrantGate() }
    var preparationJob by remember { mutableStateOf<Job?>(null) }
    var preparingMonitor by remember { mutableStateOf<AndroidNetworkMonitor?>(null) }
    var preparingVpnMonitor by remember { mutableStateOf<AndroidVpnMonitor?>(null) }
    var vpnPreparation by remember { mutableStateOf<Any?>(null) }
    var vpnReview by remember { mutableStateOf<VpnReview?>(null) }
    var preparing by remember { mutableStateOf(false) }
    var review by remember { mutableStateOf<TemporaryReview?>(null) }
    var biometricSignal by remember { mutableStateOf<CancellationSignal?>(null) }
    var discover by remember { mutableStateOf(false) }
    var duration by remember { mutableStateOf<Long?>(null) }
    var identity by remember { mutableStateOf<IdentityState?>(null) }
    var now by remember { mutableStateOf(SystemClock.elapsedRealtime()) }
    LaunchedEffect(resumed, state, identityRevision) {
        if (resumed) {
            identity = null
            duration = withContext(Dispatchers.IO) { RecoveryOptions.duration(context) }
            if (state !is TangRecoveryService.State.LISTENING) {
                identity = withContext(Dispatchers.IO) { IdentityPanelActions.forContext(context.applicationContext).refresh() }
            }
        }
    }
    LaunchedEffect(resumed, state) {
        if (resumed && state is TangRecoveryService.State.LISTENING) while (true) {
            now = SystemClock.elapsedRealtime()
            delay(200)
        }
    }
    fun cancelBiometric() {
        confirm = null
        review = null
        vpnReview = null
        vpnPreparation = null
        biometricGate.cancel()
        biometricSignal?.cancel()
        biometricSignal = null
        preparationJob?.cancel()
        preparationJob = null
        preparingMonitor?.close()
        preparingMonitor = null
        preparingVpnMonitor?.close()
        preparingVpnMonitor = null
        preparing = false
    }

    fun idleService(): Boolean = TangRecoveryService.state.value.let {
        it == TangRecoveryService.State.STOPPED || it == TangRecoveryService.State.FAILED
    }
    fun startService(action: String, millis: Long, useDiscovery: Boolean, ticket: Long = 0L) {
        fun cancelTicket() {
            if (ticket == 0L) return
            if (action == TangRecoveryService.VPN_AUTOMATIC || action == TangRecoveryService.VPN_TEMPORARY)
                VpnStartHandoff.cancel(ticket)
            else TemporaryStartHandoff.cancel(ticket)
        }
        if (!idleService() || activity?.lifecycle?.currentState?.isAtLeast(Lifecycle.State.RESUMED) != true) {
            cancelTicket()
            return
        }
        try {
            checkNotNull(context.startService(Intent(context, TangRecoveryService::class.java)
                .setAction(action).putExtra(TangRecoveryService.DURATION, millis)
                .putExtra(TangRecoveryService.DISCOVERY, useDiscovery)
                .putExtra(TangRecoveryService.START_TICKET, ticket)))
        } catch (_: Exception) {
            cancelTicket()
            message = "Android denied foreground service startup."
        }
    }

    fun dispatchTemporary(approved: TemporaryReview) {
        val monitor = approved.monitor
        if (preparingMonitor !== monitor) return
        if (!resumed || !idleService() ||
            activity?.lifecycle?.currentState?.isAtLeast(Lifecycle.State.RESUMED) != true) {
            cancelBiometric()
            return
        }
        // Authorization time is the foreground approval event, not worker start.
        val authorizedAt = SystemClock.elapsedRealtime()
        preparingMonitor = null
        preparing = false
        review = null
        try {
            val ticket = TemporaryStartHandoff.offer(PreparedTemporaryStart(monitor, approved.link,
                approved.duration, approved.discover, approved.biometric, authorizedAt))
            startService(TangRecoveryService.TEMPORARY, approved.duration, approved.discover, ticket)
        } catch (_: Exception) {
            monitor.close()
            message = "Recovery authorization could not be transferred."
        }
    }

    fun approveTemporary(approved: TemporaryReview) {
        val visible = activity ?: return
        if (review !== approved || preparingMonitor !== approved.monitor) return
        if (!resumed || !idleService() || !visible.lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED)) {
            cancelBiometric()
            return
        }
        confirm = null
        review = null
        if (!approved.biometric) {
            dispatchTemporary(approved)
            return
        }
        if (Build.VERSION.SDK_INT < 30) {
            cancelBiometric()
            return
        }
        val token = biometricGate.begin()
        val signal = CancellationSignal()
        biometricSignal = signal
        try {
            StrongBiometricPrompt.authenticate(visible, signal, {
                if (biometricGate.consume(token, visible.lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED))) {
                    biometricSignal = null
                    dispatchTemporary(approved)
                }
            }, {
                if (biometricGate.consume(token, resumed)) {
                    cancelBiometric()
                    message = "Biometric authorization cancelled or unavailable."
                }
            })
        } catch (_: Exception) {
            cancelBiometric()
            message = "Strong biometric authorization unavailable."
        }
    }

    fun prepareTemporary(millis: Long, useDiscovery: Boolean, biometric: Boolean) {
        if (activity == null || !resumed || !idleService() ||
            (biometric && Build.VERSION.SDK_INT < 30)) return
        cancelBiometric()
        val monitor = try { AndroidNetworkMonitor(context.applicationContext) }
        catch (_: Exception) { message = "Wi-Fi observation unavailable."; return }
        preparingMonitor = monitor
        preparing = true
        preparationJob = scope.launch {
            try {
                check(monitor.start())
                var link: WifiLink? = null
                for (attempt in 0 until 20) {
                    link = withContext(Dispatchers.IO) { monitor.inspectLink() }
                    if (link != null) break
                    delay(100)
                }
                val original = requireNotNull(link)
                if (preparingMonitor !== monitor) return@launch
                if (!resumed || !idleService()) {
                    cancelBiometric()
                    return@launch
                }
                review = TemporaryReview(monitor, original, millis, useDiscovery, biometric)
                confirm = if (biometric) "BIOMETRIC" else TangRecoveryService.TEMPORARY
            } catch (e: CancellationException) { throw e }
            catch (_: Exception) {
                if (preparingMonitor === monitor) {
                    cancelBiometric()
                    message = "Verified Wi-Fi unavailable. Review Settings."
                }
            } finally {
                // A cancelled predecessor cannot clear or cancel a replacement job.
                if (preparingMonitor === monitor) preparationJob = null
            }
        }
    }
    fun dispatchVpn(approved: VpnReview) {
        val monitor = approved.monitor
        if (preparingVpnMonitor !== monitor) return
        if (!resumed || !idleService() ||
            activity?.lifecycle?.currentState?.isAtLeast(Lifecycle.State.RESUMED) != true) {
            cancelBiometric()
            return
        }
        val authorizedAt = SystemClock.elapsedRealtime()
        vpnReview = null
        val token = vpnPreparation ?: return
        preparationJob = scope.launch {
            try {
                val session = withContext(Dispatchers.IO) { monitor.confirm(approved.review) }
                if (vpnPreparation !== token || preparingVpnMonitor !== monitor) return@launch
                if (session == null || !resumed || !idleService() ||
                    activity?.lifecycle?.currentState?.isAtLeast(Lifecycle.State.RESUMED) != true) {
                    cancelBiometric()
                    message = "VPN session changed or unavailable. Review it again."
                    return@launch
                }
                // Transfer the same monitor exactly once; no close/re-register gap.
                val ticket = VpnStartHandoff.offer(PreparedVpnStart(monitor, session, approved.settings,
                    approved.mode, approved.duration, approved.biometric, authorizedAt))
                preparingVpnMonitor = null
                vpnPreparation = null
                preparing = false
                preparationJob = null
                val action = if (approved.mode == RecoveryMode.AUTOMATIC)
                    TangRecoveryService.VPN_AUTOMATIC else TangRecoveryService.VPN_TEMPORARY
                startService(action, approved.duration, false, ticket)
            } catch (e: CancellationException) { throw e }
            catch (_: Exception) {
                if (vpnPreparation === token) {
                    cancelBiometric()
                    message = "VPN authorization could not be transferred."
                }
            } finally {
                if (vpnPreparation === token) preparationJob = null
            }
        }
    }

    fun approveVpn(approved: VpnReview) {
        val visible = activity ?: return
        if (vpnReview !== approved || preparingVpnMonitor !== approved.monitor) return
        if (!resumed || !idleService() || !visible.lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED)) {
            cancelBiometric()
            return
        }
        vpnReview = null
        if (!approved.biometric) {
            dispatchVpn(approved)
            return
        }
        val token = biometricGate.begin()
        val signal = CancellationSignal()
        biometricSignal = signal
        try {
            StrongBiometricPrompt.authenticate(visible, signal, {
                if (biometricGate.consume(token, visible.lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED))) {
                    biometricSignal = null
                    dispatchVpn(approved)
                }
            }, {
                if (biometricGate.consume(token, resumed)) {
                    cancelBiometric()
                    message = "Biometric authorization cancelled or unavailable."
                }
            }, vpn = true)
        } catch (_: Exception) {
            cancelBiometric()
            message = "Strong biometric authorization unavailable."
        }
    }

    fun prepareVpn(mode: RecoveryMode, millis: Long, biometric: Boolean) {
        if (Build.VERSION.SDK_INT < 33 || activity == null || !resumed || !idleService()) return
        cancelBiometric()
        val token = Any()
        vpnPreparation = token
        preparing = true
        preparationJob = scope.launch {
            try {
                val settings = withContext(Dispatchers.IO) {
                    (AndroidSettingsStore(context.applicationContext).load() as? SettingsState.Ready)?.settings
                }
                if (vpnPreparation !== token) return@launch
                val profile = settings?.vpnProfile
                if (profile == null || !AndroidVpnMonitor.permissions(context.applicationContext)) {
                    cancelBiometric()
                    message = "Configure a VPN profile and grant required network permissions in Settings."
                    return@launch
                }
                val monitor = AndroidVpnMonitor(context.applicationContext, profile)
                preparingVpnMonitor = monitor
                check(monitor.start())
                var observed: VpnSessionGate.Review? = null
                for (attempt in 0 until 20) {
                    observed = withContext(Dispatchers.IO) { monitor.review() }
                    if (observed != null) break
                    delay(100)
                }
                val original = requireNotNull(observed)
                if (vpnPreparation !== token || preparingVpnMonitor !== monitor) return@launch
                if (!resumed || !idleService()) {
                    cancelBiometric()
                    return@launch
                }
                vpnReview = VpnReview(monitor, original, requireNotNull(settings), mode, millis, biometric)
            } catch (e: CancellationException) { throw e }
            catch (_: Exception) {
                if (vpnPreparation === token) {
                    cancelBiometric()
                    message = "Verified VPN unavailable. Check the tunnel address and client routes."
                }
            } finally {
                if (vpnPreparation === token) preparationJob = null
            }
        }
    }

    DisposableEffect(activity) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) resumed = true
            if (event == Lifecycle.Event.ON_PAUSE) { resumed = false; confirm = null; cancelBiometric() }
        }
        activity?.lifecycle?.addObserver(observer)
        onDispose { cancelBiometric(); activity?.lifecycle?.removeObserver(observer) }
    }
    val listening = state as? TangRecoveryService.State.LISTENING
    val canStart = resumed && identityReady && identity is IdentityState.Ready && duration != null && !preparing && biometricSignal == null &&
        (state == TangRecoveryService.State.STOPPED || state == TangRecoveryService.State.FAILED)
    val startBlockedReason = when {
        !resumed -> "Return to the foreground to enable Recovery."
        !identityReady || identity !is IdentityState.Ready -> "Create or import a readable identity before enabling Recovery."
        duration == null -> "Save a valid temporary duration in Settings."
        preparing || biometricSignal != null -> "Wait for or cancel the current authorization."
        else -> "Stop the current Recovery operation before starting another."
    }
    val remaining = listening?.deadlineMillis?.let { ((it - now).coerceAtLeast(0) + 999) / 1000 }
    val available = listening != null &&
        (listening.mode == RecoveryMode.AUTOMATIC || (remaining != null && remaining > 0L))
    DashboardCard {
        PrivacyText(when (state) {
            TangRecoveryService.State.STOPPED -> "Server disabled"
            TangRecoveryService.State.STARTING -> "Starting server"
            TangRecoveryService.State.WAITING -> "Waiting for authorized network"
            TangRecoveryService.State.STOPPING -> "Stopping server"
            TangRecoveryService.State.FAILED -> "Recovery unavailable"
            is TangRecoveryService.State.LISTENING -> if (available) "Server active" else "Authorization ended"
        }, style = MaterialTheme.typography.titleLarge,
            color = if (available) MaterialTheme.colorScheme.primary else if (state == TangRecoveryService.State.FAILED)
                MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurface)
        if (available && listening != null) {
            PrivacyText(listening.url, style = MaterialTheme.typography.headlineSmall, color = MaterialTheme.colorScheme.primary)
            PrivacyText(if (listening.vpn) "Confirmed VPN session · exact interface" else "Verified trusted Wi-Fi · exact interface")
            listening.ssid?.let { PrivacyText("SSID: $it") }
            PrivacyText(if (listening.biometric) "Biometric" else if (listening.mode == RecoveryMode.TEMPORARY) "Temporary" else "Automatic")
            remaining?.let { PrivacyText("${it / 60}:${(it % 60).toString().padStart(2, '0')} remaining") }
        } else if (state == TangRecoveryService.State.STOPPED || state == TangRecoveryService.State.FAILED) {
            outcome?.let { PrivacyText(it.detail) }
        }
        HorizontalDivider()
        PrivacyText("Cryptographic identity: " + when {
            available -> "Available"
            identity is IdentityState.Ready -> "Available (last local check)"
            identity == IdentityState.Uninitialized -> "Not initialized"
            identity == IdentityState.Unavailable -> "Unavailable"
            else -> "Not checked"
        })
        if (!canStart) PrivacyText(startBlockedReason)
        PrivacyText("Disposable test data only. Never expose to the Internet or bind a real disk.",
            style = MaterialTheme.typography.bodySmall)
    }
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        Card(Modifier.weight(1f)) {
            Column(Modifier.padding(16.dp)) {
                PrivacyText("Accepted requests", style = MaterialTheme.typography.labelMedium)
                PrivacyText(counts.accepted.toString(), style = MaterialTheme.typography.headlineMedium,
                    color = MaterialTheme.colorScheme.primary)
            }
        }
        Card(Modifier.weight(1f)) {
            Column(Modifier.padding(16.dp)) {
                PrivacyText("Rejected requests", style = MaterialTheme.typography.labelMedium)
                PrivacyText(counts.rejected.toString(), style = MaterialTheme.typography.headlineMedium)
            }
        }
    }
    PrivacyText("Framed HTTP requests since app process start; accepted means a complete 2xx write to the socket, not client receipt. Pre-framing denials are excluded.",
        style = MaterialTheme.typography.bodySmall)
    PrivacyText("RECOVERY MODE", style = MaterialTheme.typography.labelLarge)
    DashboardCard {
        PrivacyText("Wi-Fi", style = MaterialTheme.typography.titleMedium)
        Button(enabled = canStart, onClick = { confirm = TangRecoveryService.AUTOMATIC }, modifier = Modifier.fillMaxWidth()) {
            PrivacyText("Automatic")
        }
        OutlinedButton(enabled = canStart, onClick = {
            duration?.let { prepareTemporary(it, discover, false) }
        }, modifier = Modifier.fillMaxWidth()) {
            PrivacyText("Temporary · ${(duration ?: 0L) / 1000}s")
        }
        if (Build.VERSION.SDK_INT >= 30) OutlinedButton(enabled = canStart, onClick = {
            duration?.let { prepareTemporary(it, discover, true) }
        }, modifier = Modifier.fillMaxWidth()) {
            PrivacyText("Biometric · ${(duration ?: 0L) / 1000}s")
        }
        if (Build.VERSION.SDK_INT >= 33) Row(verticalAlignment = Alignment.CenterVertically) {
            Checkbox(checked = discover, enabled = canStart, onCheckedChange = { discover = it })
            PrivacyText("Advertise via local DNS-SD on this verified Wi-Fi (optional)")
        }
    }
    if (Build.VERSION.SDK_INT >= 33) DashboardCard {
        PrivacyText("VPN", style = MaterialTheme.typography.titleMedium)
        PrivacyText("Connect your VPN first. Configure its local address and allowed clients in Settings. Every observed VPN session requires confirmation.")
        Button(enabled = canStart, onClick = { prepareVpn(RecoveryMode.AUTOMATIC, 0L, false) },
            modifier = Modifier.fillMaxWidth()) { PrivacyText("VPN automatic") }
        OutlinedButton(enabled = canStart, onClick = {
            duration?.let { prepareVpn(RecoveryMode.TEMPORARY, it, false) }
        }, modifier = Modifier.fillMaxWidth()) { PrivacyText("VPN temporary") }
        OutlinedButton(enabled = canStart, onClick = {
            duration?.let { prepareVpn(RecoveryMode.TEMPORARY, it, true) }
        }, modifier = Modifier.fillMaxWidth()) { PrivacyText("VPN biometric") }
    }
    if (preparing && review == null && vpnReview == null && biometricSignal == null)
        PrivacyText(if (vpnPreparation != null) "Checking current VPN…" else "Checking current Wi-Fi…")
    if (preparing) OutlinedButton(onClick = { cancelBiometric() }) { PrivacyText("Cancel authorization") }
    Button(enabled = preparing || (state != TangRecoveryService.State.STOPPED && state != TangRecoveryService.State.FAILED),
        onClick = { cancelBiometric(); requestRecoveryStop(context) }, modifier = Modifier.fillMaxWidth(),
        colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.error,
            contentColor = MaterialTheme.colorScheme.onError)) { PrivacyText("Stop server immediately") }
    if (available && listening != null) DashboardCard {
        PrivacyText("Pinned Clevis configuration", style = MaterialTheme.typography.titleMedium)
        val commands = PinnedClevisCommands.from(listening.url, listening.signingKid)
        if (commands == null) {
            PrivacyText("Pinned Clevis configuration unavailable. Check the service status.")
        } else {
            fun copyCommand(command: String, bindingTemplate: Boolean) {
                // The published snapshot is advisory, not permission to recover.
                if (TangRecoveryService.state.value != listening ||
                    listening.deadlineMillis?.let { SystemClock.elapsedRealtime() >= it } == true) {
                    message = "Server state changed. Review the current endpoint."
                    return
                }
                try {
                    checkNotNull(context.getSystemService(ClipboardManager::class.java))
                        .setPrimaryClip(ClipData.newPlainText("TangKey pinned Clevis command", command))
                    message = if (bindingTemplate) "Template copied. Replace the placeholder only with a verified disposable test device."
                        else "Command copied. Keep a tested fallback passphrase."
                } catch (_: Exception) { message = "Clipboard unavailable." }
            }
            Text(commands.encrypt)
            OutlinedButton(onClick = { copyCommand(commands.encrypt, false) }) { PrivacyText("Copy Clevis command") }
            HorizontalDivider()
            PrivacyText("LUKS2 binding template", style = MaterialTheme.typography.titleMedium)
            PrivacyText("Not ready to execute. Binding changes a LUKS header. Replace the device placeholder only after independently identifying disposable test storage and verifying a separate fallback passphrase.")
            Text(commands.luksBindTemplate)
            OutlinedButton(onClick = { copyCommand(commands.luksBindTemplate, true) }) {
                PrivacyText("Copy LUKS2 binding template")
            }
        }
        PrivacyText("Use disposable data and a separately verified fallback. No real disk use.")
    }
    vpnReview?.let { approved ->
        PrivacyDialogBoundary { AlertDialog(onDismissRequest = { cancelBiometric() },
            title = { PrivacyText("Confirm current VPN session") },
            text = {
                PrivacySelectionScope {
                Column(Modifier.heightIn(max = 320.dp).verticalScroll(rememberScrollState())) {
                    PrivacyText("Confirm that this is the VPN you intend to trust. Android does not disclose its remote peer identity to TangKey.")
                    PrivacyText("Tunnel: ${approved.review.evidence.endpoint.interfaceName}")
                    PrivacyText("Address: ${approved.review.evidence.endpoint.localAddress.hostAddress}/${approved.review.evidence.endpoint.prefixLength}")
                    PrivacyText("Allowed clients:")
                    approved.review.profile.clients.sortedBy { it.hostAddress }.forEach {
                        PrivacyText(it.hostAddress.orEmpty())
                    }
                    PrivacyText(if (approved.mode == RecoveryMode.AUTOMATIC)
                        "Automatic recovery until stopped or the observed VPN session changes."
                        else "Recovery for at most ${approved.duration / 1000} seconds; network changes revoke authorization.")
                    PrivacyText("Observed bandwidth or signal changes may be tolerated while the selected VPN remains eligible. Other observed security changes revoke authorization. Android cannot disclose every internal VPN property.")
                    PrivacyText("Tang does not authenticate individual clients. Use disposable test data and a verified fallback.")
                }
                }
            },
            confirmButton = { TextButton(enabled = resumed && idleService() && preparingVpnMonitor === approved.monitor,
                onClick = { approveVpn(approved) }) { PrivacyText("Enable VPN test recovery") } },
            dismissButton = { TextButton(onClick = { cancelBiometric() }) { PrivacyText("Cancel") } }) }
    }
    confirm?.let { action ->
        val approved = review
        val automatic = action == TangRecoveryService.AUTOMATIC
        val millis = if (automatic) duration ?: return@let else approved?.duration ?: return@let
        PrivacyDialogBoundary { AlertDialog(onDismissRequest = { cancelBiometric() },
            title = { PrivacyText("Enable test recovery?") },
            text = { PrivacyText(if (automatic)
                "Allow recovery on trusted Wi-Fi until stopped, including while locked if Android permits it. Tang does not authenticate individual clients."
                else "Authorize recovery for at most ${millis / 1000} seconds on this observed Wi-Fi access point:\n\nSSID: ${approved?.link?.profile?.ssid}\nBSSID: ${approved?.link?.profile?.bssid}\n\nThe service must verify that this exact network is trusted and unchanged. Network changes and restart revoke the grant.") },
            confirmButton = { TextButton(enabled = resumed && idleService() &&
                (if (automatic) canStart else approved != null && preparingMonitor === approved.monitor),
                onClick = {
                    if (automatic) {
                        confirm = null
                        startService(action, millis, discover)
                    } else if (approved != null) approveTemporary(approved)
                }) { PrivacyText("Enable test recovery") } },
            dismissButton = { TextButton(onClick = { cancelBiometric() }) { PrivacyText("Cancel") } }) }
    }
    message?.let { PrivacyText(it) }
}
