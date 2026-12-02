// SPDX-License-Identifier: GPL-3.0-only
package io.github.majhaw.tangkey

import android.Manifest
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.activity.ComponentActivity
import androidx.activity.compose.LocalActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Box
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.Modifier
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import io.github.majhaw.tangkey.security.DebugActivityJournal
import io.github.majhaw.tangkey.security.NetworkPrerequisites
import io.github.majhaw.tangkey.security.NetworkReadiness
import io.github.majhaw.tangkey.security.Readiness
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

@Composable
internal fun NetworkReadinessPanel(headingModifier: Modifier = Modifier) {
    val context = LocalContext.current
    val app = context.applicationContext
    val activity = LocalActivity.current as? ComponentActivity
    val scope = rememberCoroutineScope()
    var prerequisites by remember { mutableStateOf(NetworkPrerequisites.read(app)) }
    var result by remember { mutableStateOf<Readiness?>(null) }
    var job by remember { mutableStateOf<Job?>(null) }
    var busy by remember { mutableStateOf(false) }
    var resumed by remember { mutableStateOf(activity?.lifecycle?.currentState?.isAtLeast(Lifecycle.State.RESUMED) == true) }
    var message by remember { mutableStateOf<String?>(null) }

    fun refresh() {
        prerequisites = NetworkPrerequisites.read(app)
        result = null
    }
    val permissions = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { refresh() }
    DisposableEffect(activity) {
        val observer = LifecycleEventObserver { _, event ->
            when (event) {
                Lifecycle.Event.ON_RESUME -> { resumed = true; refresh() }
                Lifecycle.Event.ON_PAUSE, Lifecycle.Event.ON_STOP -> {
                    resumed = false
                    job?.cancel()
                    result = null
                }
                else -> Unit
            }
        }
        activity?.lifecycle?.addObserver(observer)
        onDispose {
            job?.cancel()
            activity?.lifecycle?.removeObserver(observer)
        }
    }

    // Quick settings need not pause the Activity. Display freshness only.
    LaunchedEffect(resumed, app) {
        if (resumed) {
            while (true) {
                val latest = withContext(Dispatchers.IO) { NetworkPrerequisites.read(app) }
                if (latest != prerequisites) {
                    prerequisites = latest
                    result = null
                    job?.cancel()
                }
                delay(500)
            }
        }
    }

    fun launchSettings(intent: Intent) {
        try { context.startActivity(intent) }
        catch (_: Exception) { message = "Android settings could not be opened." }
    }
    val enabled = resumed && !busy
    Box(headingModifier) { PrivacyText("Network readiness", style = MaterialTheme.typography.titleLarge) }
    PrivacyText("Android ${Build.VERSION.RELEASE} (API ${Build.VERSION.SDK_INT})")
    PrivacyText("Foreground checks only. Precise location is required to identify the Wi-Fi access point; no location is stored or transmitted.")
    PrivacyText("Network state: ${if (prerequisites.networkState && prerequisites.wifiState) "Available" else "Unavailable"}")
    PrivacyText("Precise location: ${if (prerequisites.preciseLocation) "Granted" else "Not granted"}")
    PrivacyText("Location services: ${if (prerequisites.locationEnabled) "Enabled" else "Disabled"}")
    PrivacyText("Local network permission: ${if (Build.VERSION.SDK_INT < 37) "Not required by this preflight" else if (prerequisites.localNetwork) "Granted" else "Not granted"}")
    Button(enabled = enabled && !prerequisites.preciseLocation, onClick = {
        try { permissions.launch(arrayOf(Manifest.permission.ACCESS_COARSE_LOCATION, Manifest.permission.ACCESS_FINE_LOCATION)) }
        catch (_: Exception) { message = "Permission request unavailable."; refresh() }
    }) { PrivacyText("Request precise location access") }
    if (Build.VERSION.SDK_INT >= 37) {
        Button(enabled = enabled && !prerequisites.localNetwork, onClick = {
            try { permissions.launch(arrayOf(Manifest.permission.ACCESS_LOCAL_NETWORK)) }
            catch (_: Exception) { message = "Permission request unavailable."; refresh() }
        }) { PrivacyText("Request local network access") }
    }
    Button(enabled = enabled && !prerequisites.locationEnabled, onClick = {
        launchSettings(Intent(Settings.ACTION_LOCATION_SOURCE_SETTINGS))
    }) { PrivacyText("Open location settings") }
    Button(enabled = enabled, onClick = {
        launchSettings(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.fromParts("package", app.packageName, null)))
    }) { PrivacyText("Open app permission settings") }
    Button(enabled = enabled, onClick = {
        refresh()
        busy = true
        job = scope.launch {
            try {
                val checked = withContext(Dispatchers.IO) { NetworkReadiness.inspect(app) }
                val fresh = withContext(Dispatchers.IO) { NetworkPrerequisites.read(app) }
                if (resumed && fresh == prerequisites) {
                    result = if (fresh.complete) checked else Readiness.MISSING_PERMISSIONS
                    result?.let { DebugActivityJournal.readiness(it) }
                }
            } finally {
                busy = false
                prerequisites = NetworkPrerequisites.read(app)
            }
        }
    }) { PrivacyText(if (busy) "Checking..." else "Check server readiness") }
    result?.let { PrivacyText("Last preflight: ${it.name}") }
    message?.let { PrivacyText(it) }
    PrivacyText("This preflight checks Wi-Fi only and never enables recovery or proves ingress isolation. For VPN, save the profile, connect the tunnel, and choose a VPN mode on Home to review the session.")
}
