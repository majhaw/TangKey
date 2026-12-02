// SPDX-License-Identifier: GPL-3.0-only
package io.github.majhaw.tangkey

import androidx.activity.ComponentActivity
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

    PrivacyText("Cryptographic provider self-check", style = MaterialTheme.typography.titleLarge)
    PrivacyText("Stop Recovery first. This offline check uses synthetic keys only and never reads your saved identity or sends data. Timing results are exploratory, not proof of constant time.")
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
    }) { PrivacyText("Run provider self-check") }
    if (running) {
        PrivacyText("Running synthetic provider checks…")
        OutlinedButton(onClick = { cancel.set(true) }) { PrivacyText("Cancel provider self-check") }
    }
    report?.let { value ->
        PrivacyText(value)
        val copyAllowed by ScreenshotPolicy.allowed.collectAsState()
        OutlinedButton(enabled = copyAllowed, onClick = {
            message = if (copyInterfaceText(context, value, "TangKey provider self-check"))
                "Provider report copied." else "Provider report could not be copied."
        }) { PrivacyText("Copy provider report") }
        if (!copyAllowed) PrivacyText("Enable screenshots and text copying in Settings to copy the provider report.")
    }
    message?.let { PrivacyText(it) }
}
