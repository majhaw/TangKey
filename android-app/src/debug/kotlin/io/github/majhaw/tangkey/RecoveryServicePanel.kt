// SPDX-License-Identifier: GPL-3.0-only
package io.github.majhaw.tangkey

import android.Manifest
import android.content.Intent
import android.os.Build
import android.os.CancellationSignal
import androidx.compose.foundation.layout.Row
import androidx.compose.material3.Checkbox
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.*
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver

@Composable
internal fun RecoveryServicePanel() {
    val context = LocalContext.current
    val activity = context as? ComponentActivity
    val state by TangRecoveryService.state.collectAsState()
    val outcome by TangRecoveryService.lastOutcome.collectAsState()
    var resumed by remember { mutableStateOf(false) }
    var confirm by remember { mutableStateOf<String?>(null) }
    var message by remember { mutableStateOf<String?>(null) }
    val scope = rememberCoroutineScope()
    val biometricGate = remember { BiometricGrantGate() }
    var biometricSignal by remember { mutableStateOf<CancellationSignal?>(null) }
    var discover by remember { mutableStateOf(false) }
    var bootEnabled by remember { mutableStateOf(false) }
    var bootBusy by remember { mutableStateOf(true) }
    LaunchedEffect(context) {
        bootEnabled = withContext(Dispatchers.IO) { BootRecoveryOptions.enabled(context) }
        bootBusy = false
    }
    fun cancelBiometric() {
        biometricGate.cancel()
        biometricSignal?.cancel()
        biometricSignal = null
    }
    fun startService(action: String) {
        if (activity?.lifecycle?.currentState?.isAtLeast(Lifecycle.State.RESUMED) != true) return
        try {
            // A visible activity can start a regular service; the service must promote
            // successfully before dispatching the recovery worker. A refused start
            // must not leave Android waiting for a mandatory foreground promotion.
            context.startService(Intent(context, TangRecoveryService::class.java)
                .setAction(action).putExtra(TangRecoveryService.DURATION, 300_000L)
                .putExtra(TangRecoveryService.DISCOVERY, discover))
        } catch (_: Exception) { message = "Android denied foreground service startup." }
    }
    fun biometricStart() {
        if (Build.VERSION.SDK_INT < 30 || activity == null || !resumed) return
        cancelBiometric()
        val token = biometricGate.begin()
        val signal = CancellationSignal()
        biometricSignal = signal
        try {
            StrongBiometricPrompt.authenticate(activity, signal, {
                if (biometricGate.consume(token, activity.lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED))) {
                    biometricSignal = null
                    startService(TangRecoveryService.TEMPORARY)
                }
            }, {
                if (biometricGate.consume(token, resumed)) {
                    biometricSignal = null
                    message = "Biometric authorization cancelled or unavailable."
                }
            })
        } catch (_: Exception) {
            cancelBiometric()
            message = "Strong biometric authentication is unavailable."
        }
    }
    val permissions = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        message = if (granted) "Notifications allowed." else "Notification permission is required to start recovery."
    }
    DisposableEffect(activity) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) resumed = true
            if (event == Lifecycle.Event.ON_PAUSE) { resumed = false; confirm = null; cancelBiometric() }
        }
        activity?.lifecycle?.addObserver(observer)
        onDispose { cancelBiometric(); activity?.lifecycle?.removeObserver(observer) }
    }
    val canStart = resumed && biometricSignal == null && (state == TangRecoveryService.State.STOPPED || state == TangRecoveryService.State.FAILED)
    Text("Tang recovery service", style = MaterialTheme.typography.titleLarge)
    Text("Experimental LAN recovery for disposable test data only. Never expose to the Internet or bind a real disk. Stop the service before changing identity or network settings.")
    Text(when (val current = state) {
        TangRecoveryService.State.STOPPED -> outcome?.detail ?: "Recovery disabled"
        TangRecoveryService.State.STARTING -> "Starting and checking prerequisites"
        TangRecoveryService.State.WAITING -> "Waiting for an authorized Wi-Fi network — no listener"
        TangRecoveryService.State.STOPPING -> "Revoking and closing connections"
        TangRecoveryService.State.FAILED -> outcome?.detail ?: "Recovery failed"
        is TangRecoveryService.State.LISTENING -> "Listening on " + current.url + " (" + current.mode + ")"
    })
    if (Build.VERSION.SDK_INT >= 33) {
        Button(enabled = resumed, onClick = {
            permissions.launch(Manifest.permission.POST_NOTIFICATIONS)
        }) { Text("Allow recovery notifications") }
    }
    if (Build.VERSION.SDK_INT >= 33) Row {
        Checkbox(checked = discover, enabled = canStart, onCheckedChange = { discover = it })
        Text("Advertise via local DNS-SD on this verified Wi-Fi (optional)")
    }
    Row {
        Checkbox(checked = bootEnabled, enabled = resumed && !bootBusy, onCheckedChange = { enabled ->
            bootBusy = true
            scope.launch {
                val saved = withContext(Dispatchers.IO) { BootRecoveryOptions.save(context, enabled) }
                bootEnabled = withContext(Dispatchers.IO) { BootRecoveryOptions.enabled(context) }
                bootBusy = false
                if (!saved) message = "Boot preference could not be saved."
            }
        })
        Text(if (Build.VERSION.SDK_INT == 29)
            "Automatically start trusted-Wi-Fi automatic mode after reboot and first unlock"
            else "Show a restart reminder after reboot (Android requires a visible start)")
    }
    Button(enabled = canStart, onClick = { confirm = TangRecoveryService.AUTOMATIC }) {
        Text("Start automatic recovery")
    }
    Button(enabled = canStart, onClick = { confirm = TangRecoveryService.TEMPORARY }) {
        Text("Start temporary recovery (5 minutes)")
    }
    if (Build.VERSION.SDK_INT >= 30) Button(enabled = canStart && biometricSignal == null,
        onClick = { confirm = "BIOMETRIC" }) { Text("Start biometric recovery (5 minutes)") }
    Button(enabled = state != TangRecoveryService.State.STOPPED, onClick = {
        val stop = Intent(context, TangRecoveryService::class.java).setAction(TangRecoveryService.STOP)
        try { context.startService(stop) }
        catch (_: Exception) { context.stopService(stop) }
    }) { Text("Stop recovery immediately") }
    (state as? TangRecoveryService.State.LISTENING)?.let { current ->
        val configuration = "{\"url\":\"" + current.url + "\",\"thp\":\"" + current.signingKid + "\"}"
        Text("Pinned Clevis configuration (disposable test only)")
        SelectionContainer { Text("clevis encrypt tang '" + configuration + "'") }
        Text("LUKS binding requires a separately verified fallback passphrase and a disposable test device. No real disk use.")
        SelectionContainer { Text("clevis luks bind -d <TEST_DEVICE> tang '" + configuration + "'") }
    }
    confirm?.let { action ->
        AlertDialog(
            onDismissRequest = { confirm = null },
            title = { Text("Enable experimental network recovery?") },
            text = { Text(if (action == TangRecoveryService.AUTOMATIC)
                "Recovery will be available on trusted Wi-Fi until stopped, including while the screen is locked if Android permits it. Standard Tang does not authenticate individual clients."
                else "Authorize recovery for at most five minutes on the current verified trusted Wi-Fi. Network changes and restart revoke the grant.") },
            confirmButton = {
                TextButton(onClick = {
                    confirm = null
                    if (action == "BIOMETRIC") biometricStart() else startService(action)
                }) { Text("Enable test recovery") }
            },
            dismissButton = { TextButton(onClick = { confirm = null }) { Text("Cancel") } }
        )
    }
    message?.let { Text(it) }
}
