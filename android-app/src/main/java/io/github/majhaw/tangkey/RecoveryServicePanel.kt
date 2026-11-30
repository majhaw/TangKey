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
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import io.github.majhaw.tangkey.security.AndroidNetworkMonitor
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
internal fun RecoveryOptionsPanel() {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val state by TangRecoveryService.state.collectAsState()
    val editable = state == TangRecoveryService.State.STOPPED || state == TangRecoveryService.State.FAILED
    var duration by remember { mutableStateOf("") }
    var boot by remember { mutableStateOf(false) }
    var busy by remember { mutableStateOf(true) }
    var message by remember { mutableStateOf<String?>(null) }
    val permission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) {
        message = if (it) "Notifications allowed." else "Recovery requires notifications."
    }
    LaunchedEffect(context) {
        val values = withContext(Dispatchers.IO) { RecoveryOptions.duration(context) to BootRecoveryOptions.enabled(context) }
        duration = (values.first / 1000).toString()
        boot = values.second
        busy = false
    }
    Text("Recovery options", style = MaterialTheme.typography.titleLarge)
    Text("Trusted Wi-Fi is mandatory. Android may limit operation while locked or after reboot.")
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
    }) { Text("Save duration") }
    if (Build.VERSION.SDK_INT >= 33) OutlinedButton(onClick = {
        try { permission.launch(Manifest.permission.POST_NOTIFICATIONS) }
        catch (_: Exception) { message = "Notification permission request unavailable." }
    }) { Text("Allow recovery notifications") }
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
        Text(if (Build.VERSION.SDK_INT == 29)
            "Attempt automatic recovery after reboot and first unlock (Android restrictions apply)"
            else "Show a restart reminder after reboot")
    }
    message?.let { Text(it) }
}

/** UI review holds the exact monitored epoch; never a persisted authorization. */
private data class TemporaryReview(val monitor: AndroidNetworkMonitor, val link: WifiLink,
                                   val duration: Long, val discover: Boolean, val biometric: Boolean)

@Composable
internal fun RecoveryServicePanel() {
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
    var preparing by remember { mutableStateOf(false) }
    var review by remember { mutableStateOf<TemporaryReview?>(null) }
    var biometricSignal by remember { mutableStateOf<CancellationSignal?>(null) }
    var discover by remember { mutableStateOf(false) }
    var duration by remember { mutableStateOf<Long?>(null) }
    var identity by remember { mutableStateOf<IdentityState?>(null) }
    var now by remember { mutableStateOf(SystemClock.elapsedRealtime()) }
    LaunchedEffect(resumed, state) {
        if (resumed) {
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
        biometricGate.cancel()
        biometricSignal?.cancel()
        biometricSignal = null
        preparationJob?.cancel()
        preparationJob = null
        preparingMonitor?.close()
        preparingMonitor = null
        preparing = false
    }

    fun idleService(): Boolean = TangRecoveryService.state.value.let {
        it == TangRecoveryService.State.STOPPED || it == TangRecoveryService.State.FAILED
    }
    fun startService(action: String, millis: Long, useDiscovery: Boolean, ticket: Long = 0L) {
        if (!idleService() || activity?.lifecycle?.currentState?.isAtLeast(Lifecycle.State.RESUMED) != true) {
            if (ticket != 0L) TemporaryStartHandoff.cancel(ticket)
            return
        }
        try {
            checkNotNull(context.startService(Intent(context, TangRecoveryService::class.java)
                .setAction(action).putExtra(TangRecoveryService.DURATION, millis)
                .putExtra(TangRecoveryService.DISCOVERY, useDiscovery)
                .putExtra(TangRecoveryService.START_TICKET, ticket)))
        } catch (_: Exception) {
            if (ticket != 0L) TemporaryStartHandoff.cancel(ticket)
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
    DisposableEffect(activity) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) resumed = true
            if (event == Lifecycle.Event.ON_PAUSE) { resumed = false; confirm = null; cancelBiometric() }
        }
        activity?.lifecycle?.addObserver(observer)
        onDispose { cancelBiometric(); activity?.lifecycle?.removeObserver(observer) }
    }
    val listening = state as? TangRecoveryService.State.LISTENING
    val canStart = resumed && duration != null && !preparing && biometricSignal == null &&
        (state == TangRecoveryService.State.STOPPED || state == TangRecoveryService.State.FAILED)
    val remaining = listening?.deadlineMillis?.let { ((it - now).coerceAtLeast(0) + 999) / 1000 }
    val available = listening != null &&
        (listening.mode == RecoveryMode.AUTOMATIC || (remaining != null && remaining > 0L))
    DashboardCard {
        Text(when (state) {
            TangRecoveryService.State.STOPPED -> "Server disabled"
            TangRecoveryService.State.STARTING -> "Starting server"
            TangRecoveryService.State.WAITING -> "Waiting for trusted Wi-Fi"
            TangRecoveryService.State.STOPPING -> "Stopping server"
            TangRecoveryService.State.FAILED -> "Recovery unavailable"
            is TangRecoveryService.State.LISTENING -> if (available) "Server active" else "Authorization ended"
        }, style = MaterialTheme.typography.titleLarge,
            color = if (available) MaterialTheme.colorScheme.primary else if (state == TangRecoveryService.State.FAILED)
                MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurface)
        if (available && listening != null) {
            Text(listening.url, style = MaterialTheme.typography.headlineSmall, color = MaterialTheme.colorScheme.primary)
            Text("Verified trusted Wi-Fi · exact interface")
            listening.ssid?.let { Text("SSID: $it") }
            Text(if (listening.biometric) "Biometric" else if (listening.mode == RecoveryMode.TEMPORARY) "Temporary" else "Automatic")
            remaining?.let { Text("${it / 60}:${(it % 60).toString().padStart(2, '0')} remaining") }
        } else if (state == TangRecoveryService.State.STOPPED || state == TangRecoveryService.State.FAILED) {
            outcome?.let { Text(it.detail) }
        }
        HorizontalDivider()
        Text("Cryptographic identity: " + when {
            available -> "Available"
            identity is IdentityState.Ready -> "Available (last local check)"
            identity == IdentityState.Uninitialized -> "Not initialized"
            identity == IdentityState.Unavailable -> "Unavailable"
            else -> "Not checked"
        })
        Text("Disposable test data only. Never expose to the Internet or bind a real disk.",
            style = MaterialTheme.typography.bodySmall)
    }
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        Card(Modifier.weight(1f)) {
            Column(Modifier.padding(16.dp)) {
                Text("Accepted requests", style = MaterialTheme.typography.labelMedium)
                Text(counts.accepted.toString(), style = MaterialTheme.typography.headlineMedium,
                    color = MaterialTheme.colorScheme.primary)
            }
        }
        Card(Modifier.weight(1f)) {
            Column(Modifier.padding(16.dp)) {
                Text("Rejected requests", style = MaterialTheme.typography.labelMedium)
                Text(counts.rejected.toString(), style = MaterialTheme.typography.headlineMedium)
            }
        }
    }
    Text("Framed HTTP requests since app process start; accepted means a complete 2xx write to the socket, not client receipt. Pre-framing denials are excluded.",
        style = MaterialTheme.typography.bodySmall)
    Text("RECOVERY MODE", style = MaterialTheme.typography.labelLarge)
    DashboardCard {
        Button(enabled = canStart, onClick = { confirm = TangRecoveryService.AUTOMATIC }, modifier = Modifier.fillMaxWidth()) {
            Text("Automatic")
        }
        OutlinedButton(enabled = canStart, onClick = {
            duration?.let { prepareTemporary(it, discover, false) }
        }, modifier = Modifier.fillMaxWidth()) {
            Text("Temporary · ${(duration ?: 0L) / 1000}s")
        }
        if (Build.VERSION.SDK_INT >= 30) OutlinedButton(enabled = canStart, onClick = {
            duration?.let { prepareTemporary(it, discover, true) }
        }, modifier = Modifier.fillMaxWidth()) {
            Text("Biometric · ${(duration ?: 0L) / 1000}s")
        }
        if (Build.VERSION.SDK_INT >= 33) Row(verticalAlignment = Alignment.CenterVertically) {
            Checkbox(checked = discover, enabled = canStart, onCheckedChange = { discover = it })
            Text("Advertise via local DNS-SD on this verified Wi-Fi (optional)")
        }
    }
    if (preparing && review == null && biometricSignal == null) Text("Checking current Wi-Fi…")
    if (preparing) OutlinedButton(onClick = { cancelBiometric() }) { Text("Cancel authorization") }
    Button(enabled = preparing || (state != TangRecoveryService.State.STOPPED && state != TangRecoveryService.State.FAILED),
        onClick = { cancelBiometric(); requestRecoveryStop(context) }, modifier = Modifier.fillMaxWidth(),
        colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.error,
            contentColor = MaterialTheme.colorScheme.onError)) { Text("Stop server immediately") }
    if (available && listening != null) DashboardCard {
        Text("Pinned Clevis configuration", style = MaterialTheme.typography.titleMedium)
        val commands = PinnedClevisCommands.from(listening.url, listening.signingKid)
        if (commands == null) {
            Text("Pinned Clevis configuration unavailable. Check the service status.")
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
            OutlinedButton(onClick = { copyCommand(commands.encrypt, false) }) { Text("Copy Clevis command") }
            HorizontalDivider()
            Text("LUKS2 binding template", style = MaterialTheme.typography.titleMedium)
            Text("Not ready to execute. Binding changes a LUKS header. Replace the device placeholder only after independently identifying disposable test storage and verifying a separate fallback passphrase.")
            Text(commands.luksBindTemplate)
            OutlinedButton(onClick = { copyCommand(commands.luksBindTemplate, true) }) {
                Text("Copy LUKS2 binding template")
            }
        }
        Text("Use disposable data and a separately verified fallback. No real disk use.")
    }
    confirm?.let { action ->
        val approved = review
        val automatic = action == TangRecoveryService.AUTOMATIC
        val millis = if (automatic) duration ?: return@let else approved?.duration ?: return@let
        AlertDialog(onDismissRequest = { cancelBiometric() },
            title = { Text("Enable test recovery?") },
            text = { Text(if (automatic)
                "Allow recovery on trusted Wi-Fi until stopped, including while locked if Android permits it. Tang does not authenticate individual clients."
                else "Authorize recovery for at most ${millis / 1000} seconds on this observed Wi-Fi access point:\n\nSSID: ${approved?.link?.profile?.ssid}\nBSSID: ${approved?.link?.profile?.bssid}\n\nThe service must verify that this exact network is trusted and unchanged. Network changes and restart revoke the grant.") },
            confirmButton = { TextButton(enabled = resumed && idleService() &&
                (if (automatic) canStart else approved != null && preparingMonitor === approved.monitor),
                onClick = {
                    if (automatic) {
                        confirm = null
                        startService(action, millis, discover)
                    } else if (approved != null) approveTemporary(approved)
                }) { Text("Enable test recovery") } },
            dismissButton = { TextButton(onClick = { cancelBiometric() }) { Text("Cancel") } })
    }
    message?.let { Text(it) }
}
