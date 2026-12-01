// SPDX-License-Identifier: GPL-3.0-only
package io.github.majhaw.tangkey

import android.content.ClipData
import android.content.ClipboardManager
import androidx.activity.ComponentActivity
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import java.util.concurrent.atomic.AtomicBoolean
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** Deliberate, foreground-only synthetic diagnostic. No production key access,
 * network service, automatic upload, test mutation hook or security bypass. */
@Composable
internal fun ProviderSelfCheckPanel() {
    val context = LocalContext.current
    val activity = context as? ComponentActivity
    val scope = rememberCoroutineScope()
    val cancel = remember { AtomicBoolean(true) }
    var running by remember { mutableStateOf(false) }
    var report by remember { mutableStateOf<String?>(null) }
    var message by remember { mutableStateOf<String?>(null) }
    DisposableEffect(activity) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_PAUSE || event == Lifecycle.Event.ON_STOP)
                cancel.set(true)
        }
        activity?.lifecycle?.addObserver(observer)
        onDispose {
            cancel.set(true)
            activity?.lifecycle?.removeObserver(observer)
        }
    }

    Text("Cryptographic provider self-check", style = MaterialTheme.typography.titleLarge)
    Text("Stop Recovery first. This offline check uses synthetic keys only and never reads your saved identity or sends data. Timing results are exploratory, not proof of constant time.")
    OutlinedButton(enabled = !running && activity != null, onClick = {
        if (activity?.lifecycle?.currentState?.isAtLeast(Lifecycle.State.RESUMED) == true) {
            running = true
            report = null
            message = null
            cancel.set(false)
            scope.launch {
                try {
                    report = withContext(Dispatchers.Default) {
                        val result = ProviderSelfCheck.run(cancel)
                        val provenance = try { aboutReport(context) }
                            catch (_: Exception) { "Build information unavailable." }
                        result + "\n\n" + provenance
                    }
                } finally {
                    cancel.set(true)
                    running = false
                }
            }
        }
    }) { Text("Run provider self-check") }
    if (running) {
        Text("Running synthetic provider checks…")
        OutlinedButton(onClick = { cancel.set(true) }) { Text("Cancel provider self-check") }
    }
    report?.let { value ->
        SelectionContainer { Text(value) }
        OutlinedButton(onClick = {
            try {
                requireNotNull(context.getSystemService(ClipboardManager::class.java))
                    .setPrimaryClip(ClipData.newPlainText("TangKey provider self-check", value))
                message = "Provider report copied."
            } catch (_: Exception) { message = "Provider report could not be copied." }
        }) { Text("Copy provider report") }
    }
    message?.let { Text(it) }
}
