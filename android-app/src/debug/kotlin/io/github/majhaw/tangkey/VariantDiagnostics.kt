// SPDX-License-Identifier: GPL-3.0-only
package io.github.majhaw.tangkey

import android.os.Build
import androidx.activity.ComponentActivity
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.compose.runtime.DisposableEffect
import io.github.majhaw.tangkey.security.DebugActivityJournal
import io.github.majhaw.tangkey.security.tcp
import io.github.majhaw.tangkey.security.WifiListenerDiagnostic
import java.util.concurrent.atomic.AtomicBoolean
import kotlinx.coroutines.flow.MutableStateFlow
import android.content.Intent
import androidx.compose.ui.platform.LocalContext
import androidx.compose.runtime.collectAsState
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import io.github.majhaw.tangkey.security.IngressCapabilityProbe
import io.github.majhaw.tangkey.security.WifiBindDiagnostic
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** Debug-only local identity panel and diagnostics. No network recovery. */
@Composable
internal fun QualificationDiagnostics() {
    val context = LocalContext.current
    val serviceState by LoopbackQualificationService.state.collectAsState()
    val scope = rememberCoroutineScope()
    var running by remember { mutableStateOf(false) }
    var tcpRunning by remember { mutableStateOf(false) }
    var stopRequested by remember { mutableStateOf(false) }
    var report by remember { mutableStateOf<String?>(null) }
    val activity = context as? ComponentActivity
    val cancellation = remember { AtomicBoolean(true) }
    val endpoint = remember { MutableStateFlow<String?>(null) }
    val listeningEndpoint by endpoint.collectAsState()
    DisposableEffect(activity) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_PAUSE || event == Lifecycle.Event.ON_STOP)
                cancellation.set(true)
        }
        activity?.lifecycle?.addObserver(observer)
        onDispose {
            cancellation.set(true)
            activity?.lifecycle?.removeObserver(observer)
        }
    }

    Text("Cryptographic provider qualification", style = MaterialTheme.typography.titleLarge)
    Text("Offline synthetic keys only. Stop Recovery first. No stored identity or disk access.")
    Button(enabled = !running && activity != null, onClick = {
        if (activity?.lifecycle?.currentState?.isAtLeast(Lifecycle.State.RESUMED) == true) {
            running = true
            report = null
            cancellation.set(false)
            scope.launch {
                try {
                    report = withContext(Dispatchers.Default) { CryptoQualification.run(cancellation) }
                } finally {
                    cancellation.set(true)
                    running = false
                }
            }
        }
    }) { Text("Run crypto qualification") }
    Text("Network capability diagnostics", style = MaterialTheme.typography.titleLarge)
    Text("These diagnostics do not serve recovery requests. Use the separate recovery service controls.")
    Button(enabled = !running, onClick = {
        running = true
        report = null
        scope.launch {
            try {
                report = withContext(Dispatchers.IO) {
                    val result = try {
                        IngressCapabilityProbe.probeLoopback()
                    } catch (_: Exception) {
                        null
                    } catch (_: LinkageError) {
                        null
                    }
                    probeReport(result, Build.VERSION.SDK_INT,
                        Build.SUPPORTED_ABIS.joinToString(","),
                        System.getProperty("os.version") ?: "unknown")
                }
            } finally {
                running = false
            }
        }
    }) {
        Text(if (running) "Running local test..." else "Run local interface test")
    }
    Text("Wi-Fi bind test (no listener)")
    Button(enabled = !running, onClick = {
        running = true
        report = null
        scope.launch {
            try {
                report = withContext(Dispatchers.IO) {
                    val result = try { WifiBindDiagnostic.forContext(context).run() }
                    catch (_: Exception) { WifiBindDiagnostic.Result(WifiBindDiagnostic.Status.FAILED) }
                    catch (_: LinkageError) { WifiBindDiagnostic.Result(WifiBindDiagnostic.Status.FAILED) }
                    "Wi-Fi bind status: ${result.status}\nStage: ${result.stage}; errno: ${result.errno}\nDiagnostic only: no listening socket"
                }
            } finally { running = false }
        }
    }) { Text("Run Wi-Fi bind test") }
    Text("Wi-Fi TCP handshake test (30 seconds, no data or keys)")
    Button(enabled = !running && activity != null, onClick = {
        if (activity?.lifecycle?.currentState?.isAtLeast(Lifecycle.State.RESUMED) == true) {
            running = true
            report = null
            cancellation.set(false)
            tcpRunning = true
            stopRequested = false
            endpoint.value = null
            scope.launch {
                try {
                    val result = withContext(Dispatchers.IO) {
                        WifiListenerDiagnostic.forContext(context).run(cancellation) { ip, port ->
                            endpoint.value = "$ip:$port"
                        }
                    }
                    DebugActivityJournal.tcp(result.status)
                    report = buildString {
                        appendLine("Wi-Fi TCP status: ${result.status}")
                        appendLine("Stage: ${result.stage}; errno: ${result.errno}")
                        if (result.status == WifiListenerDiagnostic.Status.FAILED) {
                            appendLine("Failure origin: ${result.failureOrigin ?: "UNKNOWN"}")
                            if (result.failureOrigin == WifiListenerDiagnostic.FailureOrigin.NATIVE)
                                appendLine("Native operation: ${wifiFailureOperation(result.stage)}")
                            appendLine("Revocation observed: ${result.revocationObserved}")
                        }
                        append("Diagnostic only: no recovery requests served")
                    }
                } catch (e: CancellationException) {
                    throw e
                } catch (_: Exception) {
                    DebugActivityJournal.tcp(WifiListenerDiagnostic.Status.FAILED)
                    report = "Wi-Fi TCP diagnostic failed."
                } catch (_: LinkageError) {
                    DebugActivityJournal.tcp(WifiListenerDiagnostic.Status.FAILED)
                    report = "Wi-Fi TCP diagnostic unavailable."
                } finally {
                    cancellation.set(true)
                    tcpRunning = false
                    endpoint.value = null
                    running = false
                }
            }
        }
    }) { Text("Start Wi-Fi TCP test") }
    Button(enabled = tcpRunning && !stopRequested, onClick = { stopRequested = true; cancellation.set(true) }) {
        Text("Stop Wi-Fi TCP test")
    }
    listeningEndpoint?.let { value ->
        SelectionContainer { Text("Test endpoint: $value") }
    }
    report?.let { value ->
        SelectionContainer { Text(value) }
        if (value.startsWith("Crypto qualification:")) {
            Button(onClick = {
                try {
                    context.getSystemService(android.content.ClipboardManager::class.java)?.setPrimaryClip(
                        android.content.ClipData.newPlainText("TangKey crypto qualification", value))
                } catch (_: Exception) { }
            }) { Text("Copy crypto report") }
        }
    }
    Text("Foreground service test", style = MaterialTheme.typography.titleLarge)
    Text("Local dummy server only. No real keys or recovery.")
    Text(when (val state = serviceState) {
        is LoopbackQualificationService.State.LISTENING -> "Listening on 127.0.0.1:${state.port}"
        else -> state.toString()
    })
    Button(enabled = serviceState == LoopbackQualificationService.State.STOPPED, onClick = {
        try {
            context.startForegroundService(Intent(context, LoopbackQualificationService::class.java).setAction(LoopbackQualificationService.ACTION_START))
        } catch (_: Exception) { report = "Foreground service could not start." }
    }) { Text("Start local service test") }
    Button(enabled = serviceState != LoopbackQualificationService.State.STOPPED, onClick = {
        context.stopService(Intent(context, LoopbackQualificationService::class.java))
    }) { Text("Stop local service") }
}

internal fun probeReport(
    result: IngressCapabilityProbe.Result?, sdk: Int, abis: String, kernel: String
): String = buildString {
    appendLine("Android API: $sdk")
    appendLine("Supported ABIs: $abis")
    appendLine("Kernel: $kernel")
    if (result == null) {
        appendLine("Status: FAILED (diagnostic could not run)")
    } else {
        appendLine("Status: ${result.status}")
        appendLine("Stage: ${result.stage}; errno: ${result.errno}")
    }
    append("Diagnostic only: no recovery requests served")
}

internal fun wifiFailureOperation(stage: Int): String = when (stage) {
    1 -> "socket/listen"
    2 -> "setsockopt"
    3 -> "getsockopt"
    4 -> "bind/local endpoint"
    7 -> "legacy poll/accept"
    8 -> "accepted child verification"
    9 -> "input validation"
    10 -> "close"
    13 -> "clock"
    14 -> "poll"
    15 -> "accept4"
    16 -> "peer validation"
    17 -> "poll events"
    else -> "unknown"
}
