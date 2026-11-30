// SPDX-License-Identifier: GPL-3.0-only
package io.github.majhaw.tangkey

import android.content.Intent
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import io.github.majhaw.tangkey.security.IdentityPanelActions
import io.github.majhaw.tangkey.security.IdentityState
import io.github.majhaw.tangkey.security.SettingsPanelActions
import io.github.majhaw.tangkey.security.SettingsState
import io.github.majhaw.tangkey.security.NetworkPrerequisites
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

private enum class Destination(val label: String) {
    HOME("Home"), KEYS("Keys"), SETTINGS("Settings"), ACTIVITY("Activity")
}

@Composable
internal fun DashboardCard(content: @Composable ColumnScope.() -> Unit) {
    Card(Modifier.fillMaxWidth(), colors = CardDefaults.cardColors(
        containerColor = MaterialTheme.colorScheme.surface
    )) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp), content = content)
    }
}

@Composable
private fun TabIcon(destination: Destination) {
    val color = LocalContentColor.current
    Canvas(Modifier.size(24.dp)) {
        val u = size.width / 24f
        val stroke = Stroke(1.8f * u)
        fun line(x: Float, y: Float, x2: Float, y2: Float) =
            drawLine(color, Offset(x*u,y*u), Offset(x2*u,y2*u), stroke.width)
        when (destination) {
            Destination.HOME -> {
                val path = Path().apply {
                    moveTo(12*u,2*u); lineTo(21*u,6*u); lineTo(20*u,14*u)
                    quadraticTo(18*u,20*u,12*u,22*u); quadraticTo(6*u,20*u,4*u,14*u)
                    lineTo(3*u,6*u); close()
                }
                drawPath(path,color,style=stroke)
                line(8f,12f,11f,15f); line(11f,15f,16f,9f)
            }
            Destination.KEYS -> {
                drawCircle(color,4.5f*u,Offset(7*u,8*u),style=stroke)
                line(10f,11f,21f,22f); line(16f,17f,19f,14f); line(18f,19f,21f,16f)
            }
            Destination.SETTINGS -> {
                line(3f,6f,21f,6f); line(3f,12f,21f,12f); line(3f,18f,21f,18f)
                for ((x,y) in listOf(8f to 6f,16f to 12f,10f to 18f))
                    drawCircle(color,2.5f*u,Offset(x*u,y*u))
            }
            Destination.ACTIVITY -> {
                line(3f,20f,21f,20f); line(6f,17f,6f,11f)
                line(12f,17f,12f,4f); line(18f,17f,18f,8f)
            }
        }
    }
}

@Composable
internal fun VariantDiagnostics() {
    var destination by rememberSaveable { mutableStateOf(Destination.HOME.name) }
    val selected = Destination.valueOf(destination)
    val context = LocalContext.current
    val state by TangRecoveryService.state.collectAsState()
    Scaffold(
        containerColor = MaterialTheme.colorScheme.background,
        bottomBar = {
            NavigationBar {
                Destination.entries.forEach { tab ->
                    NavigationBarItem(selected = selected == tab, onClick = { destination = tab.name },
                        icon = { TabIcon(tab) }, label = { Text(tab.label) })
                }
            }
        }
    ) { padding ->
        Column(Modifier.fillMaxSize().padding(padding).padding(horizontal = 20.dp)) {
            Row(Modifier.fillMaxWidth().padding(vertical = 14.dp), verticalAlignment = Alignment.CenterVertically) {
                CompositionLocalProvider(LocalContentColor provides MaterialTheme.colorScheme.primary) { TabIcon(Destination.HOME) }
                Spacer(Modifier.width(10.dp))
                Text("TangKey", style = MaterialTheme.typography.headlineSmall, modifier = Modifier.weight(1f))
                if (state != TangRecoveryService.State.STOPPED && state != TangRecoveryService.State.FAILED)
                    TextButton(onClick = { requestRecoveryStop(context) }) { Text("Stop") }
            }
            key(selected) {
                Column(Modifier.weight(1f).fillMaxWidth().verticalScroll(rememberScrollState()).padding(bottom = 20.dp),
                    verticalArrangement = Arrangement.spacedBy(14.dp)) {
                    when (selected) {
                        Destination.HOME -> {
                            Text("Recovery overview", style = MaterialTheme.typography.titleMedium)
                            RecoveryServicePanel()
                            DashboardCard {
                                Text("Setup", style = MaterialTheme.typography.titleMedium)
                                SetupOverview()
                                Text("Recovery never starts during setup.")
                                Button(onClick = { destination = Destination.KEYS.name }) { Text("Manage keys") }
                                OutlinedButton(onClick = { destination = Destination.SETTINGS.name }) { Text("Configure network") }
                            }
                        }
                        Destination.KEYS -> {
                            DashboardCard { IdentityPanel() }
                            DashboardCard {
                                Text("Encrypted backup & recovery", style = MaterialTheme.typography.titleMedium)
                                Text("Export, verify, restore, rotate or retire keys in the protected identity workflow.")
                                Button(onClick = { context.startActivity(Intent(context, SecureBackupActivity::class.java)) }) {
                                    Text("Open secure key management")
                                }
                            }
                        }
                        Destination.SETTINGS -> {
                            DashboardCard { NetworkReadinessPanel() }
                            DashboardCard { SettingsPanel() }
                            DashboardCard { RecoveryOptionsPanel() }
                            DashboardCard { LicensePanel() }
                        }
                        Destination.ACTIVITY -> {
                            DashboardCard { ActivityJournalPanel() }
                            VariantQualificationTools()
                        }
                    }
                }
            }
        }
    }
}

/** A fresh advisory setup snapshot. Never asserts backup durability or enables recovery. */
@Composable
private fun SetupOverview() {
    val app = LocalContext.current.applicationContext
    var identity by remember { mutableStateOf<IdentityState?>(null) }
    var settings by remember { mutableStateOf<SettingsState?>(null) }
    var permissions by remember { mutableStateOf<Boolean?>(null) }
    LaunchedEffect(app) {
        val snapshot = withContext(Dispatchers.IO) {
            Triple(IdentityPanelActions.forContext(app).refresh(),
                SettingsPanelActions.forContext(app).refresh(),
                NetworkPrerequisites.read(app).complete)
        }
        identity = snapshot.first
        settings = snapshot.second
        permissions = snapshot.third
    }
    Text("1. Identity: " + when (identity) {
        is IdentityState.Ready -> "Available"
        IdentityState.Uninitialized -> "Initialize or restore"
        IdentityState.Unavailable -> "Unavailable"
        null -> "Checking..."
    })
    Text("2. Backup: independently restore and verify a complete archive. Not inferred from identity status.")
    Text("3. Trusted Wi-Fi: " + when (val value = settings) {
        is SettingsState.Ready -> if (value.settings.profiles.isEmpty()) "No trusted profile" else "Profiles saved"
        SettingsState.Missing -> "Save settings"
        SettingsState.Unavailable -> "Settings unavailable"
        null -> "Checking..."
    })
    Text("4. Network permissions: " + when (permissions) {
        true -> "Available at last check"
        false -> "Review in Settings"
        null -> "Checking..."
    })
    Text("5. Keep a separately tested fallback. Start only on disposable test data.")
}
