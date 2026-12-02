// SPDX-License-Identifier: GPL-3.0-only
package io.github.majhaw.tangkey

import android.content.Intent
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.compose.LocalActivity
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.relocation.BringIntoViewRequester
import androidx.compose.foundation.relocation.bringIntoViewRequester
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.ui.layout.onGloballyPositioned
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
import io.github.majhaw.tangkey.security.IdentityStartup
import io.github.majhaw.tangkey.security.DebugActivityJournal
import kotlinx.coroutines.launch
import io.github.majhaw.tangkey.security.RecoveryServiceInterlock
import io.github.majhaw.tangkey.security.SettingsPanelActions
import io.github.majhaw.tangkey.security.SettingsState
import io.github.majhaw.tangkey.security.NetworkPrerequisites
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

private enum class Destination(val label: String) {
    HOME("Home"), SETTINGS("Settings"), ACTIVITY("Activity")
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

private enum class SettingsAnchor { IDENTITY, KEY_ACTIONS, BACKUP, PERMISSIONS, NETWORK }

/** Retain each tab's scroll state outside the conditional menu composition. */
@OptIn(ExperimentalFoundationApi::class)
@Composable
internal fun VariantDiagnostics(appearance: AppearanceMode, onAppearanceChanged: (AppearanceMode) -> Unit) {
    var destination by rememberSaveable { mutableStateOf(Destination.HOME.name) }
    var returnToGuide by rememberSaveable { mutableStateOf(false) }
    var guideOpen by remember { mutableStateOf(false) }
    var keyMenuOpen by rememberSaveable { mutableStateOf(false) }
    var backupOnly by rememberSaveable { mutableStateOf(true) }
    var returnToBackupMenu by rememberSaveable { mutableStateOf(false) }
    var pendingAnchor by rememberSaveable { mutableStateOf<String?>(null) }
    val homeScroll = rememberScrollState()
    val settingsScroll = rememberScrollState()
    val activityScroll = rememberScrollState()
    var advancedOpen by rememberSaveable { mutableStateOf(false) }
    // A saved navigation state from RC1 may still refer to the removed Keys tab.
    val selected = Destination.entries.firstOrNull { it.name == destination } ?: Destination.SETTINGS
    val context = LocalContext.current
    val app = context.applicationContext
    val activity = LocalActivity.current as? ComponentActivity
    val scope = rememberCoroutineScope()
    var resumed by remember(activity) {
        mutableStateOf(activity?.lifecycle?.currentState?.isAtLeast(Lifecycle.State.RESUMED) == true)
    }
    var startup by remember { mutableStateOf<IdentityStartup?>(null) }
    var identityRevision by remember { mutableStateOf(0) }
    var initializing by remember { mutableStateOf(false) }
    var initializationMessage by remember { mutableStateOf<String?>(null) }
    DisposableEffect(activity) {
        val observer = LifecycleEventObserver { _, event ->
            when (event) {
                Lifecycle.Event.ON_RESUME -> { resumed = true; identityRevision++ }
                Lifecycle.Event.ON_PAUSE -> { resumed = false; startup = null }
                else -> Unit
            }
        }
        activity?.lifecycle?.addObserver(observer)
        onDispose { activity?.lifecycle?.removeObserver(observer) }
    }
    LaunchedEffect(app, resumed, identityRevision, initializing) {
        if (resumed && !initializing) {
            startup = null
            startup = withContext(Dispatchers.IO) { IdentityPanelActions.startup(app) }
            if (startup == IdentityStartup.READY) initializationMessage = null
        }
    }
    fun openBackupMenu() {
        backupOnly = true
        keyMenuOpen = true
    }
    fun showSettings(anchor: SettingsAnchor, fromGuide: Boolean = false) {
        if (anchor == SettingsAnchor.IDENTITY) advancedOpen = true
        guideOpen = false
        returnToGuide = fromGuide
        pendingAnchor = anchor.name
        destination = Destination.SETTINGS.name
    }
    val state by TangRecoveryService.state.collectAsState()
    val reserved by RecoveryServiceInterlock.reserved.collectAsState()
    val recoveryActive = reserved || (state != TangRecoveryService.State.STOPPED && state != TangRecoveryService.State.FAILED)
    fun reopenGuide() {
        destination = Destination.HOME.name
        returnToGuide = false
        keyMenuOpen = false
        guideOpen = true
    }
    val backupLauncher = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) {
        identityRevision++
        if (returnToBackupMenu) {
            returnToBackupMenu = false
            backupOnly = true
            keyMenuOpen = true
        } else if (selected == Destination.SETTINGS) {
            pendingAnchor = SettingsAnchor.KEY_ACTIONS.name
        }
    }
    fun continueSetup() {
        if (!resumed || initializing || keyMenuOpen || recoveryActive || startup != IdentityStartup.FRESH) return
        initializing = true
        initializationMessage = null
        scope.launch {
            try {
                val result = withContext(Dispatchers.IO) { IdentityPanelActions.continueFirstUse(app) }
                DebugActivityJournal.identity(true, result)
                initializationMessage = if (result is IdentityState.Ready) null
                    else "Identity initialization did not complete. Review identity status before retrying."
            } finally {
                initializing = false
                identityRevision++
            }
        }
    }
    fun closeKeyMenu() {
        keyMenuOpen = false
        if (selected == Destination.SETTINGS) pendingAnchor =
            (if (backupOnly) SettingsAnchor.BACKUP else SettingsAnchor.KEY_ACTIONS).name
    }
    BackHandler(enabled = keyMenuOpen || (returnToGuide && selected != Destination.HOME)) {
        if (keyMenuOpen) closeKeyMenu() else reopenGuide()
    }
    var menuGenerations by remember { mutableStateOf<Int?>(null) }
    LaunchedEffect(app, keyMenuOpen, backupOnly, resumed, identityRevision) {
        menuGenerations = null
        if (keyMenuOpen && !backupOnly && resumed) {
            menuGenerations = withContext(Dispatchers.IO) {
                (IdentityPanelActions.forContext(app).refresh() as? IdentityState.Ready)?.let { it.retained.size + 1 }
            }
        }
    }
    if (keyMenuOpen) {
        PublicKeyManagementMenu(close = { closeKeyMenu() },
            backupOnly = backupOnly,
            generations = menuGenerations,
            recoveryActive = recoveryActive,
            stop = { requestRecoveryStop(context) }, open = { action ->
            keyMenuOpen = false
            returnToBackupMenu = backupOnly
            val intent = when (action) {
                KeyManagementAction.EXPORT -> Intent(context, SecureBackupActivity::class.java)
                    .putExtra(SecureBackupActivity.EXPORT_REVIEW, true)
                KeyManagementAction.VERIFY -> Intent(context, SecureRestoreActivity::class.java)
                    .putExtra(SecureRestoreActivity.VERIFY_ONLY, true)
                KeyManagementAction.RESTORE -> Intent(context, SecureRestoreActivity::class.java)
                KeyManagementAction.ROTATE, KeyManagementAction.RETIRE,
                KeyManagementAction.PROMOTE, KeyManagementAction.DELETE_IDENTITY ->
                    Intent(context, SecureIdentityActivity::class.java)
                        .putExtra(SecureIdentityActivity.ACTION, action.name)
            }
            try { backupLauncher.launch(intent) }
            catch (_: Exception) {
                returnToBackupMenu = false
                keyMenuOpen = true
                android.widget.Toast.makeText(context, "Secure key management unavailable.", android.widget.Toast.LENGTH_SHORT).show()
            }
        })
        return
    }
    Scaffold(
        containerColor = MaterialTheme.colorScheme.background,
        bottomBar = {
            NavigationBar {
                Destination.entries.forEach { tab ->
                    NavigationBarItem(selected = selected == tab, onClick = { returnToGuide = false; guideOpen = false; pendingAnchor = null; destination = tab.name },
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
                if (recoveryActive)
                    TextButton(onClick = { requestRecoveryStop(context) }) { Text("Stop") }
            }
            key(selected) {
                val scroll = when (selected) {
                    Destination.HOME -> homeScroll
                    Destination.SETTINGS -> settingsScroll
                    Destination.ACTIVITY -> activityScroll
                }
                Column(Modifier.weight(1f).fillMaxWidth().verticalScroll(scroll).padding(bottom = 20.dp),
                    verticalArrangement = Arrangement.spacedBy(14.dp)) {
                    when (selected) {
                        Destination.HOME -> {
                            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                                Text("Recovery overview", style = MaterialTheme.typography.titleMedium,
                                    modifier = Modifier.weight(1f))
                                TextButton(onClick = { guideOpen = true }) { Text("Setup guide") }
                            }
                            if (startup == IdentityStartup.FRESH || initializing || initializationMessage != null ||
                                startup == IdentityStartup.DELETED || startup == IdentityStartup.UNAVAILABLE) {
                                DashboardCard {
                                    when (startup) {
                                        IdentityStartup.FRESH -> {
                                            Text("First-time setup", style = MaterialTheme.typography.titleMedium)
                                            Text("Create a new identity, or import an existing encrypted identity first.")
                                            Button(enabled = resumed && !initializing && !recoveryActive, onClick = { continueSetup() }) {
                                                Text("Create new identity")
                                            }
                                            OutlinedButton(enabled = !initializing && !recoveryActive, onClick = {
                                                returnToBackupMenu = false
                                                try { backupLauncher.launch(Intent(context, SecureRestoreActivity::class.java)) }
                                                catch (_: Exception) {
                                                    android.widget.Toast.makeText(context, "Identity import unavailable.", android.widget.Toast.LENGTH_SHORT).show()
                                                }
                                            }) { Text("Import or restore an identity") }
                                        }
                                        IdentityStartup.DELETED -> {
                                            Text("Identity intentionally deleted. No keys will be generated automatically.")
                                            OutlinedButton(onClick = {
                                                showSettings(SettingsAnchor.IDENTITY)
                                            }) { Text("Advanced key management") }
                                        }
                                        IdentityStartup.UNAVAILABLE -> {
                                            Text("Identity unavailable. Recovery is blocked; no automatic replacement.",
                                                color = MaterialTheme.colorScheme.error)
                                            OutlinedButton(onClick = {
                                                showSettings(SettingsAnchor.IDENTITY)
                                            }) { Text("Advanced key management") }
                                        }
                                        else -> Unit
                                    }
                                    if (initializing) Text("Preparing identity...")
                                    initializationMessage?.let { Text(it) }
                                }
                            }
                            RecoveryServicePanel(identityRevision = identityRevision, identityReady = startup == IdentityStartup.READY)
                        }
                        Destination.SETTINGS -> {
                            SettingsTarget(SettingsAnchor.PERMISSIONS, pendingAnchor, { pendingAnchor = null }) { NetworkReadinessPanel() }
                            DashboardCard { AppearancePanel(appearance, onAppearanceChanged) }
                            DashboardCard { ScreenshotPrivacyPanel() }
                            SettingsTarget(SettingsAnchor.NETWORK, pendingAnchor, { pendingAnchor = null }) { SettingsPanel() }
                            DashboardCard { RecoveryOptionsPanel() }
                            SettingsTarget(SettingsAnchor.BACKUP, pendingAnchor, { pendingAnchor = null }) {
                                Button(enabled = !initializing, onClick = { openBackupMenu() }) { Text("Backup & restore") }
                            }
                            DashboardCard {
                                val requester = remember { BringIntoViewRequester() }
                                var placed by remember { mutableStateOf(false) }
                                LaunchedEffect(pendingAnchor, placed) {
                                    if (placed && pendingAnchor == SettingsAnchor.IDENTITY.name) {
                                        requester.bringIntoView()
                                        pendingAnchor = null
                                    }
                                }
                                OutlinedButton(modifier = Modifier.bringIntoViewRequester(requester).onGloballyPositioned { placed = true }, enabled = !initializing, onClick = { advancedOpen = !advancedOpen }) {
                                    Text("Advanced key management")
                                }
                                if (advancedOpen) {
                                    IdentityPanel(allowExplicitInitialization = startup == IdentityStartup.DELETED,
                                        onIdentityChanged = { identityRevision++ })
                                    val actionsRequester = remember { BringIntoViewRequester() }
                                    var actionsPlaced by remember { mutableStateOf(false) }
                                    LaunchedEffect(pendingAnchor, actionsPlaced) {
                                        if (actionsPlaced && pendingAnchor == SettingsAnchor.KEY_ACTIONS.name) {
                                            actionsRequester.bringIntoView()
                                            pendingAnchor = null
                                        }
                                    }
                                    Button(modifier = Modifier.bringIntoViewRequester(actionsRequester).onGloballyPositioned { actionsPlaced = true }, enabled = !initializing, onClick = { backupOnly = false; keyMenuOpen = true }) {
                                        Text("Open secure key management")
                                    }
                                }
                            }
                            DashboardCard { AboutPanel() }
                            DashboardCard { ProviderSelfCheckPanel() }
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
    if (guideOpen && selected == Destination.HOME) {
        SetupGuide(
            dismiss = { guideOpen = false },
            openKeys = { showSettings(SettingsAnchor.IDENTITY, true) },
            startup = startup,
            continueSetup = { guideOpen = false; continueSetup() },
            openSettings = { showSettings(SettingsAnchor.NETWORK, true) },
            openPermissions = { showSettings(SettingsAnchor.PERMISSIONS, true) },
            openBackup = { showSettings(SettingsAnchor.BACKUP, true) }
        )
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun SettingsTarget(anchor: SettingsAnchor, pending: String?, arrived: () -> Unit,
                           content: @Composable ColumnScope.() -> Unit) {
    val requester = remember { BringIntoViewRequester() }
    var placed by remember { mutableStateOf(false) }
    LaunchedEffect(pending, placed) {
        if (placed && pending == anchor.name) {
            requester.bringIntoView(androidx.compose.ui.geometry.Rect(0f, 0f, 1f, 1f))
            arrived()
        }
    }
    Box(Modifier.bringIntoViewRequester(requester).onGloballyPositioned { placed = true }) {
        DashboardCard(content = content)
    }
}

internal enum class KeyManagementAction(val label: String, val mutation: Boolean = true) {
    EXPORT("Review identity for export", false),
    VERIFY("Verify current identity backup", false),
    RESTORE("Import encrypted identity"),
    ROTATE("Rotate identity"),
    PROMOTE("Choose active generation"),
    RETIRE("Delete a generation"),
    DELETE_IDENTITY("Delete entire identity")
}

/** Static public action menu, no repository/URI/credential/session inputs.
 * Replaces the dashboard composition rather than drawing over identity details.
 * Every operation starts a dedicated activity governed by the global screenshot policy.
 */
@Composable
internal fun PublicKeyManagementMenu(close: () -> Unit, recoveryActive: Boolean,
                                     backupOnly: Boolean, generations: Int? = null, stop: () -> Unit, open: (KeyManagementAction) -> Unit) {
    Scaffold(containerColor = MaterialTheme.colorScheme.background) { padding ->
        Column(Modifier.fillMaxSize().padding(padding).verticalScroll(rememberScrollState()).padding(20.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(if (backupOnly) "Backup & restore" else "Advanced key management", style = MaterialTheme.typography.headlineSmall, modifier = Modifier.weight(1f))
                if (recoveryActive) TextButton(onClick = stop) { Text("Stop Recovery") }
            }
            Text("Keep the encrypted archive and recovery credential separately. Together they can clone the identity. Keep a separate tested LUKS passphrase. Use disposable test data only.")
            Text("Identity details and credentials open in dedicated windows. Screenshot permission is controlled in Settings.")
            if (recoveryActive) Text("Stop Recovery before modifying the identity.",
                color = MaterialTheme.colorScheme.error)
            val full = !backupOnly && generations != null && generations >= io.github.majhaw.tangkey.core.IdentityKeyring.MAX_GENERATIONS
            if (!backupOnly && generations != null) Text("Key generations: $generations/${io.github.majhaw.tangkey.core.IdentityKeyring.MAX_GENERATIONS}")
            if (full) Text("Maximum number of key generations reached. Delete an existing generation before creating a new one.", color = MaterialTheme.colorScheme.error)
            val backupActions = setOf(KeyManagementAction.EXPORT, KeyManagementAction.VERIFY, KeyManagementAction.RESTORE)
            KeyManagementAction.entries.filter { (it in backupActions) == backupOnly }.forEach { action ->
                Button(enabled = (!recoveryActive || !action.mutation) && !(full && action == KeyManagementAction.ROTATE), onClick = { open(action) },
                    modifier = Modifier.fillMaxWidth()) { Text(action.label) }
            }
            OutlinedButton(onClick = close, modifier = Modifier.fillMaxWidth()) { Text("Close") }
        }
    }
}

/** Guided setup. No setup action can create a Recovery grant or start a listener. */
@Composable
private fun SetupGuide(dismiss: () -> Unit, openKeys: () -> Unit, openSettings: () -> Unit, openPermissions: () -> Unit, openBackup: () -> Unit,
                       startup: IdentityStartup?, continueSetup: () -> Unit) {
    val app = LocalContext.current.applicationContext
    val activity = LocalActivity.current as? ComponentActivity
    var resumed by remember(activity) {
        mutableStateOf(activity?.lifecycle?.currentState?.isAtLeast(Lifecycle.State.RESUMED) == true)
    }
    var refresh by remember { mutableStateOf(0) }
    var identity by remember { mutableStateOf<IdentityState?>(null) }
    var settings by remember { mutableStateOf<SettingsState?>(null) }
    var permissions by remember { mutableStateOf<Boolean?>(null) }
    DisposableEffect(activity) {
        val observer = LifecycleEventObserver { _, event ->
            when (event) {
                Lifecycle.Event.ON_RESUME -> resumed = true
                Lifecycle.Event.ON_PAUSE -> { resumed = false; dismiss() }
                else -> Unit
            }
        }
        activity?.lifecycle?.addObserver(observer)
        onDispose { activity?.lifecycle?.removeObserver(observer) }
    }
    LaunchedEffect(app, resumed, refresh) {
        identity = null
        settings = null
        permissions = null
        if (resumed) {
            val snapshot = withContext(Dispatchers.IO) {
                Triple(IdentityPanelActions.forContext(app).refresh(),
                    SettingsPanelActions.forContext(app).refresh(),
                    NetworkPrerequisites.read(app).complete)
            }
            identity = snapshot.first
            settings = snapshot.second
            permissions = snapshot.third
        }
    }
    if (resumed) AlertDialog(
        onDismissRequest = dismiss,
        title = { Text("Set up TangKey") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Text("Setup does not start or authorize recovery. Use Home to explicitly control the service.")
                Text("1. Cryptographic identity", style = MaterialTheme.typography.titleMedium)
                Text(when (identity) {
                    is IdentityState.Ready -> "Available at last check."
                    IdentityState.Uninitialized -> if (startup == IdentityStartup.DELETED) "Identity intentionally deleted. Create explicitly or import." else "Create a new identity, or import first."
                    IdentityState.Unavailable -> "Unavailable. No automatic repair. Review advanced key management."
                    null -> "Checking identity…"
                })
                if (startup == IdentityStartup.FRESH) {
                    OutlinedButton(onClick = continueSetup) { Text("Create new identity") }
                }
                OutlinedButton(onClick = openKeys) { Text("Advanced key management") }
                HorizontalDivider()
                Text("2. Encrypted backup", style = MaterialTheme.typography.titleMedium)
                Text("Export the complete identity, keep its credential separately and verify an independent restore. Backup recoverability is never inferred by this guide.")
                OutlinedButton(onClick = openBackup) { Text("Open backup settings") }
                HorizontalDivider()
                Text("3. Android permissions", style = MaterialTheme.typography.titleMedium)
                Text(when (permissions) {
                    true -> "Wi-Fi prerequisites available at last check."
                    false -> "Review Wi-Fi location and local network access. VPN does not require Wi-Fi location."
                    null -> "Checking permissions…"
                })
                Text("Allow recovery notifications as well; the service checks them before starting.")
                OutlinedButton(onClick = openPermissions) { Text("Review Android permissions") }
                HorizontalDivider()
                Text("4. Trusted network", style = MaterialTheme.typography.titleMedium)
                Text(when (val value = settings) {
                    is SettingsState.Ready -> when {
                        value.settings.vpnProfile != null -> "VPN profile saved; confirm its current session on Home. Wi-Fi profiles: ${value.settings.profiles.size}."
                        value.settings.profiles.isEmpty() -> "No trusted access point or VPN profile."
                        value.settings.allowedClients?.isEmpty() == true -> "Client filter denies every client."
                        else -> "Profiles saved; current network still needs verification."
                    }
                    SettingsState.Missing -> "Save a trusted Wi-Fi profile or a VPN profile and server settings."
                    SettingsState.Unavailable -> "Settings unavailable. Review without replacing identity."
                    null -> "Checking settings…"
                })
                OutlinedButton(onClick = openSettings) { Text("Configure network") }
                HorizontalDivider()
                Text("5. Recovery readiness", style = MaterialTheme.typography.titleMedium)
                Text("For Wi-Fi, use Check server readiness in Settings. For VPN, connect the tunnel and choose a VPN mode on Home to review the live session. Keep a separately tested fallback passphrase and use disposable test data only.")
                TextButton(onClick = { refresh++ }) { Text("Refresh setup status") }
            }
        },
        confirmButton = { TextButton(onClick = dismiss) { Text("Close") } }
    )
}
