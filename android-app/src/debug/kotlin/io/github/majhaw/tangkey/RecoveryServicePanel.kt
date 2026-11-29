// SPDX-License-Identifier: GPL-3.0-only
package io.github.majhaw.tangkey

import android.Manifest
import android.content.Intent
import android.os.Build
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
    var resumed by remember { mutableStateOf(false) }
    var confirm by remember { mutableStateOf<String?>(null) }
    var message by remember { mutableStateOf<String?>(null) }
    val permissions = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        message = if (granted) "Notifications allowed." else "Notification permission is required to start recovery."
    }
    DisposableEffect(activity) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) resumed = true
            if (event == Lifecycle.Event.ON_PAUSE) { resumed = false; confirm = null }
        }
        activity?.lifecycle?.addObserver(observer)
        onDispose { activity?.lifecycle?.removeObserver(observer) }
    }
    val canStart = resumed && (state == TangRecoveryService.State.STOPPED || state == TangRecoveryService.State.FAILED)
    Text("Tang recovery service", style = MaterialTheme.typography.titleLarge)
    Text("Experimental LAN recovery for disposable test data only. Never expose to the Internet or bind a real disk. Stop the service before changing identity or network settings.")
    Text(when (val current = state) {
        TangRecoveryService.State.STOPPED -> "Recovery disabled"
        TangRecoveryService.State.STARTING -> "Starting and checking prerequisites"
        TangRecoveryService.State.WAITING -> "Waiting for an authorized Wi-Fi network — no listener"
        TangRecoveryService.State.STOPPING -> "Revoking and closing connections"
        TangRecoveryService.State.FAILED -> "Recovery stopped or closure uncertain. Check permissions, keys, port and Wi-Fi before retry."
        is TangRecoveryService.State.LISTENING -> "Listening on " + current.url + " (" + current.mode + ")"
    })
    if (Build.VERSION.SDK_INT >= 33) {
        Button(enabled = resumed, onClick = {
            permissions.launch(Manifest.permission.POST_NOTIFICATIONS)
        }) { Text("Allow recovery notifications") }
    }
    Button(enabled = canStart, onClick = { confirm = TangRecoveryService.AUTOMATIC }) {
        Text("Start automatic recovery")
    }
    Button(enabled = canStart, onClick = { confirm = TangRecoveryService.TEMPORARY }) {
        Text("Start temporary recovery (5 minutes)")
    }
    Button(enabled = state != TangRecoveryService.State.STOPPED, onClick = {
        context.stopService(Intent(context, TangRecoveryService::class.java))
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
                    if (activity?.lifecycle?.currentState?.isAtLeast(Lifecycle.State.RESUMED) == true) {
                        try {
                            context.startForegroundService(Intent(context, TangRecoveryService::class.java)
                                .setAction(action).putExtra(TangRecoveryService.DURATION, 300_000L))
                        } catch (_: Exception) { message = "Android denied foreground service startup." }
                    }
                }) { Text("Enable test recovery") }
            },
            dismissButton = { TextButton(onClick = { confirm = null }) { Text("Cancel") } }
        )
    }
    message?.let { Text(it) }
}
