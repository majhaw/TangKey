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
import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.interaction.DragInteraction
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import kotlinx.coroutines.flow.collect
import kotlin.math.roundToInt
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.draw.drawWithContent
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

private enum class SettingsAnchor { IDENTITY, BACKUP, PERMISSIONS, NETWORK, ADVANCED_MENU }

internal fun settingsScrollTarget(anchorAtZero: Int, viewportTop: Int, desiredOffset: Int): Int =
    (anchorAtZero - viewportTop - desiredOffset).coerceAtLeast(0)

internal fun settingsScrollTail(target: Int, viewportHeight: Int, baseHeight: Int): Int =
    (target + viewportHeight - baseHeight).coerceAtLeast(0)

/** Retain each tab's scroll state outside the conditional menu composition. */
@Composable
internal fun VariantDiagnostics(appearance: AppearanceMode, onAppearanceChanged: (AppearanceMode) -> Unit) {
    var destination by rememberSaveable { mutableStateOf(Destination.HOME.name) }
    var returnToGuide by rememberSaveable { mutableStateOf(false) }
    var guideOpen by remember { mutableStateOf(false) }
    var guideReturnOffset by rememberSaveable { mutableStateOf<Int?>(null) }
    val guideScroll = rememberScrollState()
    var keyMenuOpen by rememberSaveable { mutableStateOf(false) }
    var backupOnly by rememberSaveable { mutableStateOf(true) }
    var menuChildInFlight by rememberSaveable { mutableStateOf(false) }
    var pendingAnchor by rememberSaveable { mutableStateOf<String?>(null) }
    var pendingOffset by rememberSaveable { mutableStateOf(0) }
    var menuOriginAnchor by rememberSaveable { mutableStateOf<String?>(null) }
    var menuOriginOffset by rememberSaveable { mutableStateOf<Int?>(null) }
    var settingsTail by rememberSaveable { mutableStateOf(0) }
    var settingsViewportHeight by remember { mutableStateOf(0) }
    var settingsContentHeight by remember { mutableStateOf(0) }
    var settingsLoaded by remember { mutableStateOf(false) }
    var recoveryOptionsLoaded by remember { mutableStateOf(false) }
    var identityPanelLoaded by remember { mutableStateOf(false) }
    var settingsContentCoordinates by remember { mutableStateOf<LayoutCoordinates?>(null) }
    val anchorCoordinates = remember { mutableMapOf<String, LayoutCoordinates>() }
    val settingsAnchors = remember { mutableStateMapOf<String, Int>() }
    val density = LocalDensity.current
    val settingsBottomPadding = with(density) { 20.dp.roundToPx() }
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
    fun resetSettingsGeometry() {
        settingsViewportHeight = 0
        settingsContentHeight = 0
        settingsLoaded = false
        recoveryOptionsLoaded = false
        identityPanelLoaded = false
        settingsContentCoordinates = null
        anchorCoordinates.clear()
        settingsAnchors.clear()
    }
    fun measureSettingsAnchors() {
        val content = settingsContentCoordinates ?: return
        if (!content.isAttached) return
        for ((name, coordinates) in anchorCoordinates) {
            if (coordinates.isAttached) {
                // Both nodes share the scrolling ancestor: relative coordinates
                // do not depend on the requested versus actually placed scroll.
                val y = content.localPositionOf(coordinates, Offset.Zero).y
                if (y.isFinite()) settingsAnchors[name] = y.roundToInt()
            } else settingsAnchors.remove(name)
        }
    }
    fun anchorModifier(anchor: SettingsAnchor): Modifier =
        Modifier.testTag("settings-anchor-${anchor.name}").onGloballyPositioned { coordinates ->
            anchorCoordinates[anchor.name] = coordinates
            measureSettingsAnchors()
        }
    fun openKeyMenu(backup: Boolean) {
        val anchor = if (backup) SettingsAnchor.BACKUP else SettingsAnchor.ADVANCED_MENU
        val target = settingsAnchors[anchor.name]
        menuOriginAnchor = anchor.name
        menuOriginOffset = target?.minus(settingsScroll.value)
        pendingAnchor = null
        resetSettingsGeometry()
        backupOnly = backup
        keyMenuOpen = true
    }
    fun showSettings(anchor: SettingsAnchor, fromGuide: Boolean = false) {
        if (anchor == SettingsAnchor.IDENTITY) advancedOpen = true
        if (fromGuide) guideReturnOffset = guideScroll.value
        guideOpen = false
        returnToGuide = fromGuide
        if (selected != Destination.SETTINGS) resetSettingsGeometry()
        pendingOffset = 0
        pendingAnchor = anchor.name
        destination = Destination.SETTINGS.name
    }
    fun openGuideBackup() {
        guideReturnOffset = guideScroll.value
        guideOpen = false
        returnToGuide = true
        pendingAnchor = null
        menuOriginAnchor = null
        menuOriginOffset = null
        backupOnly = true
        keyMenuOpen = true
    }
    LaunchedEffect(settingsScroll) {
        settingsScroll.interactionSource.interactions.collect {
            if (it is DragInteraction.Start) pendingAnchor = null
        }
    }
    val requestedAnchorY = pendingAnchor?.let { settingsAnchors[it] }
    LaunchedEffect(selected, keyMenuOpen, pendingAnchor, pendingOffset, requestedAnchorY,
        settingsViewportHeight, settingsContentHeight, settingsLoaded, recoveryOptionsLoaded,
        identityPanelLoaded, settingsScroll.maxValue, settingsTail) {
        val request = pendingAnchor ?: return@LaunchedEffect
        if (selected != Destination.SETTINGS || keyMenuOpen || !settingsLoaded ||
            !recoveryOptionsLoaded || (request == SettingsAnchor.ADVANCED_MENU.name && !identityPanelLoaded))
            return@LaunchedEffect
        // Wait for the loaded settings composition to be measured; recomposition
        // or a changed anchor restarts this effect, never a fixed delay.
        withFrameNanos { }
        val anchor = settingsAnchors[request] ?: return@LaunchedEffect
        if (settingsViewportHeight <= 0 || settingsContentHeight <= 0) return@LaunchedEffect
        val target = settingsScrollTarget(anchor, 0, pendingOffset)
        val tail = settingsScrollTail(target, settingsViewportHeight, settingsContentHeight + settingsBottomPadding)
        if (settingsTail != tail) {
            settingsTail = tail
            return@LaunchedEffect
        }
        if (settingsScroll.maxValue == Int.MAX_VALUE || settingsScroll.maxValue < target) return@LaunchedEffect
        settingsScroll.scrollTo(target)
        withFrameNanos { }
        if (pendingAnchor == request && settingsAnchors[request] == anchor && settingsScroll.value == target)
            pendingAnchor = null
    }
    val state by TangRecoveryService.state.collectAsState()
    val reserved by RecoveryServiceInterlock.reserved.collectAsState()
    val recoveryActive = reserved || (state != TangRecoveryService.State.STOPPED && state != TangRecoveryService.State.FAILED)
    fun reopenGuide() {
        pendingAnchor = null
        resetSettingsGeometry()
        destination = Destination.HOME.name
        returnToGuide = false
        keyMenuOpen = false
        guideOpen = true
    }
    val backupLauncher = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) {
        identityRevision++
        // The parent menu remains composed behind the child activity.
        // First-use import has no parent menu and returns to Home.
        menuChildInFlight = false
    }
    fun continueSetup() {
        if (!resumed || initializing || keyMenuOpen || menuChildInFlight || recoveryActive || startup != IdentityStartup.FRESH) return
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
        if (menuChildInFlight) return
        if (returnToGuide && selected == Destination.HOME) {
            reopenGuide()
            return
        }
        // Restore the exact previous screen position of the opening control,
        // even if refreshed content above it changed height while the menu was open.
        val offset = menuOriginOffset
        pendingOffset = offset ?: 0
        pendingAnchor = if (selected == Destination.SETTINGS && offset != null) menuOriginAnchor else null
        menuOriginAnchor = null
        menuOriginOffset = null
        keyMenuOpen = false
    }
    BackHandler(enabled = keyMenuOpen || (returnToGuide && selected != Destination.HOME)) {
        if (keyMenuOpen) closeKeyMenu() else reopenGuide()
    }
    var menuGenerations by remember { mutableStateOf<Int?>(null) }
    LaunchedEffect(app, keyMenuOpen, backupOnly, resumed, identityRevision, menuChildInFlight) {
        menuGenerations = null
        if (keyMenuOpen && !backupOnly && resumed && !menuChildInFlight) {
            menuGenerations = withContext(Dispatchers.IO) {
                (IdentityPanelActions.forContext(app).refresh() as? IdentityState.Ready)?.let { it.retained.size + 1 }
            }
        }
    }
    if (keyMenuOpen) {
        PublicKeyManagementMenu(close = { closeKeyMenu() },
            backupOnly = backupOnly,
            generations = menuGenerations,
            childInFlight = menuChildInFlight,
            recoveryActive = recoveryActive,
            stop = { requestRecoveryStop(context) }, open = { action ->
            if (!menuChildInFlight && resumed) {
                menuChildInFlight = true
                menuGenerations = null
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
                menuChildInFlight = false
                android.widget.Toast.makeText(context, "Secure key management unavailable.", android.widget.Toast.LENGTH_SHORT).show()
            }
            }
        })
        return
    }
    Scaffold(
        containerColor = MaterialTheme.colorScheme.background,
        bottomBar = {
            NavigationBar {
                Destination.entries.forEach { tab ->
                    NavigationBarItem(selected = selected == tab, onClick = {
                        returnToGuide = false
                        guideOpen = false
                        guideReturnOffset = null
                        pendingAnchor = null
                        if (selected != tab) resetSettingsGeometry()
                        destination = tab.name
                    },
                        icon = { TabIcon(tab) }, label = { Text(tab.label) })
                }
            }
        }
    ) { padding ->
        PrivacySelectionScope {
        Column(Modifier.fillMaxSize().padding(padding).padding(horizontal = 20.dp)) {
            Row(Modifier.fillMaxWidth().padding(vertical = 14.dp), verticalAlignment = Alignment.CenterVertically) {
                CompositionLocalProvider(LocalContentColor provides MaterialTheme.colorScheme.primary) { TabIcon(Destination.HOME) }
                Spacer(Modifier.width(10.dp))
                PrivacyText("TangKey", style = MaterialTheme.typography.headlineSmall, modifier = Modifier.weight(1f))
                if (recoveryActive)
                    TextButton(onClick = { requestRecoveryStop(context) }) { PrivacyText("Stop") }
            }
            key(selected) {
                val scroll = when (selected) {
                    Destination.HOME -> homeScroll
                    Destination.SETTINGS -> settingsScroll
                    Destination.ACTIVITY -> activityScroll
                }
                val viewportModifier = Modifier.weight(1f).fillMaxWidth().then(
                    if (selected == Destination.SETTINGS)
                        Modifier.testTag("settings-scroll-viewport").onSizeChanged {
                            settingsViewportHeight = it.height
                        }
                    else Modifier)
                // Measure the loaded screen and restore its scroll before showing it.
                // Keep layout and anchor callbacks active, but never paint an intermediate position.
                Box(viewportModifier.then(if (selected == Destination.SETTINGS)
                    Modifier.drawWithContent { if (pendingAnchor == null) drawContent() }
                    else Modifier)) {
                val bottomPadding = if (selected == Destination.SETTINGS)
                    with(density) { (settingsBottomPadding + settingsTail).toDp() } else 20.dp
                Box(Modifier.fillMaxSize().then(if (selected == Destination.SETTINGS && pendingAnchor != null)
                    Modifier.testTag("settings-restoring") else Modifier).verticalScroll(scroll).padding(bottom = bottomPadding)) {
                Column(Modifier.fillMaxWidth().then(if (selected == Destination.SETTINGS)
                    Modifier.onGloballyPositioned { coordinates ->
                        // An inner unpadded content node measures the actual
                        // scrollable content, not the clipped viewport.
                        settingsContentCoordinates = coordinates
                        settingsContentHeight = coordinates.size.height
                        measureSettingsAnchors()
                    } else Modifier),
                    verticalArrangement = Arrangement.spacedBy(14.dp)) {
                    when (selected) {
                        Destination.HOME -> {
                            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                                PrivacyText("Recovery overview", style = MaterialTheme.typography.titleMedium,
                                    modifier = Modifier.weight(1f))
                                TextButton(onClick = { guideReturnOffset = 0; guideOpen = true }) { PrivacyText("Setup guide") }
                            }
                            if (startup == IdentityStartup.FRESH || initializing || initializationMessage != null ||
                                startup == IdentityStartup.DELETED || startup == IdentityStartup.UNAVAILABLE) {
                                DashboardCard {
                                    when (startup) {
                                        IdentityStartup.FRESH -> {
                                            PrivacyText("First-time setup", style = MaterialTheme.typography.titleMedium)
                                            PrivacyText("Create a new identity, or import an existing encrypted identity first.")
                                            Button(enabled = resumed && !initializing && !recoveryActive && !menuChildInFlight, onClick = { continueSetup() }) {
                                                PrivacyText("Create new identity")
                                            }
                                            OutlinedButton(enabled = resumed && !initializing && !recoveryActive && !menuChildInFlight, onClick = {
                                                if (resumed && !menuChildInFlight) {
                                                    menuChildInFlight = true
                                                    try { backupLauncher.launch(Intent(context, SecureRestoreActivity::class.java)) }
                                                    catch (_: Exception) {
                                                        menuChildInFlight = false
                                                        android.widget.Toast.makeText(context, "Identity import unavailable.", android.widget.Toast.LENGTH_SHORT).show()
                                                    }
                                                }
                                            }) { PrivacyText("Import or restore an identity") }
                                        }
                                        IdentityStartup.DELETED -> {
                                            PrivacyText("Identity intentionally deleted. No keys will be generated automatically.")
                                            OutlinedButton(onClick = {
                                                showSettings(SettingsAnchor.IDENTITY)
                                            }) { PrivacyText("Advanced key management") }
                                        }
                                        IdentityStartup.UNAVAILABLE -> {
                                            PrivacyText("Identity unavailable. Recovery is blocked; no automatic replacement.",
                                                color = MaterialTheme.colorScheme.error)
                                            OutlinedButton(onClick = {
                                                showSettings(SettingsAnchor.IDENTITY)
                                            }) { PrivacyText("Advanced key management") }
                                        }
                                        else -> Unit
                                    }
                                    if (initializing) PrivacyText("Preparing identity...")
                                    if (recoveryActive) PrivacyText("Stop Recovery before creating or importing an identity.")
                                    initializationMessage?.let { PrivacyText(it) }
                                }
                            }
                            RecoveryServicePanel(identityRevision = identityRevision, identityReady = startup == IdentityStartup.READY)
                        }
                        Destination.SETTINGS -> {
                            DashboardCard { NetworkReadinessPanel(headingModifier = anchorModifier(SettingsAnchor.PERMISSIONS)) }
                            DashboardCard { AppearancePanel(appearance, onAppearanceChanged) }
                            DashboardCard { ScreenshotPrivacyPanel() }
                            DashboardCard {
                                SettingsPanel(headingModifier = anchorModifier(SettingsAnchor.NETWORK),
                                    onInitialReadComplete = { settingsLoaded = it })
                            }
                            DashboardCard { RecoveryOptionsPanel(onInitialReadComplete = { recoveryOptionsLoaded = it }) }
                            DashboardCard {
                                // The tagged anchor has no Material minimum-touch-size
                                // modifier between its measured and semantic bounds.
                                Box(anchorModifier(SettingsAnchor.BACKUP)) {
                                    Button(enabled = !initializing,
                                        onClick = { openKeyMenu(true) }) { PrivacyText("Backup & restore") }
                                }
                            }
                            DashboardCard {
                                Box(anchorModifier(SettingsAnchor.IDENTITY)) {
                                    OutlinedButton(enabled = !initializing, onClick = {
                                        advancedOpen = !advancedOpen
                                        if (!advancedOpen) identityPanelLoaded = false
                                    }) { PrivacyText("Advanced key management") }
                                }
                                if (advancedOpen) {
                                    IdentityPanel(allowExplicitInitialization = startup == IdentityStartup.DELETED,
                                        onIdentityChanged = { identityRevision++ },
                                        onInitialReadComplete = { identityPanelLoaded = it })
                                    Box(anchorModifier(SettingsAnchor.ADVANCED_MENU)) {
                                        Button(enabled = !initializing, onClick = { openKeyMenu(false) }) {
                                            PrivacyText("Open secure key management")
                                        }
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
        }
        }
    }
    if (guideOpen && selected == Destination.HOME) {
        SetupGuide(
            dismiss = { guideOpen = false; guideReturnOffset = null },
            scroll = guideScroll,
            restoreOffset = guideReturnOffset,
            onRestored = { guideReturnOffset = null },
            openKeys = { showSettings(SettingsAnchor.IDENTITY, true) },
            startup = startup,
            continueSetup = { guideOpen = false; continueSetup() },
            openSettings = { showSettings(SettingsAnchor.NETWORK, true) },
            openPermissions = { showSettings(SettingsAnchor.PERMISSIONS, true) },
            openBackup = { openGuideBackup() }
        )
    }
}

internal enum class KeyManagementAction(val label: String, val mutation: Boolean = true) {
    EXPORT("Export identity", false),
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
                                     backupOnly: Boolean, generations: Int? = null, childInFlight: Boolean = false,
                                     stop: () -> Unit, open: (KeyManagementAction) -> Unit) {
    Scaffold(containerColor = MaterialTheme.colorScheme.background) { padding ->
        PrivacySelectionScope {
        Column(Modifier.fillMaxSize().padding(padding).verticalScroll(rememberScrollState()).padding(20.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                PrivacyText(if (backupOnly) "Backup & restore" else "Advanced key management", style = MaterialTheme.typography.headlineSmall, modifier = Modifier.weight(1f))
                if (recoveryActive) TextButton(onClick = stop) { PrivacyText("Stop Recovery") }
            }
            PrivacyText("Keep the encrypted archive and recovery credential separately. Together they can clone the identity. Keep a separate tested LUKS passphrase. Use disposable test data only.")
            PrivacyText("Identity details and credentials open in dedicated windows. Screenshot and text-copy permission is controlled in Settings.")
            if (recoveryActive) PrivacyText("Stop Recovery before modifying the identity.",
                color = MaterialTheme.colorScheme.error)
            val full = !backupOnly && rotationAtCapacity(generations)
            if (!backupOnly && generations != null) PrivacyText("Key generations: $generations/${io.github.majhaw.tangkey.core.IdentityKeyring.MAX_GENERATIONS}")
            if (full) PrivacyText(FULL_KEYRING_MESSAGE, color = MaterialTheme.colorScheme.error)
            val backupActions = setOf(KeyManagementAction.EXPORT, KeyManagementAction.VERIFY, KeyManagementAction.RESTORE)
            KeyManagementAction.entries.filter { (it in backupActions) == backupOnly }.forEach { action ->
                Button(enabled = !childInFlight && (!recoveryActive || !action.mutation) && !(full && action == KeyManagementAction.ROTATE), onClick = { open(action) },
                    modifier = Modifier.fillMaxWidth()) { PrivacyText(action.label) }
            }
            OutlinedButton(enabled = !childInFlight, onClick = close, modifier = Modifier.fillMaxWidth()) { PrivacyText("Close") }
        }
        }
    }
}

/** Guided setup. No setup action can create a Recovery grant or start a listener. */
@Composable
private fun SetupGuide(dismiss: () -> Unit, openKeys: () -> Unit, openSettings: () -> Unit, openPermissions: () -> Unit, openBackup: () -> Unit,
                       startup: IdentityStartup?, continueSetup: () -> Unit,
                       scroll: ScrollState, restoreOffset: Int?, onRestored: () -> Unit) {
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
    // Keep the offset outside the conditional dialog. Its initial placeholder
    // content may be shorter, so restore only after the actual snapshot is measured.
    val snapshotReady = identity != null && settings != null && permissions != null
    LaunchedEffect(resumed, restoreOffset, snapshotReady, scroll.maxValue) {
        val offset = restoreOffset ?: return@LaunchedEffect
        if (!resumed || !snapshotReady || scroll.maxValue == Int.MAX_VALUE) return@LaunchedEffect
        withFrameNanos { }
        scroll.scrollTo(offset.coerceIn(0, scroll.maxValue))
        withFrameNanos { }
        onRestored()
    }
    if (resumed) AlertDialog(
        onDismissRequest = dismiss,
        title = { PrivacyText("Set up TangKey") },
        text = {
            PrivacySelectionScope {
            Column(Modifier.drawWithContent { if (restoreOffset == null) drawContent() }
                .then(if (restoreOffset != null) Modifier.testTag("guide-restoring") else Modifier)
                .verticalScroll(scroll),
                verticalArrangement = Arrangement.spacedBy(12.dp)) {
                PrivacyText("Setup does not start or authorize recovery. Use Home to explicitly control the service.")
                PrivacyText("1. Cryptographic identity", style = MaterialTheme.typography.titleMedium)
                PrivacyText(when (identity) {
                    is IdentityState.Ready -> "Available at last check."
                    IdentityState.Uninitialized -> if (startup == IdentityStartup.DELETED) "Identity intentionally deleted. Create explicitly or import." else "Create a new identity, or import first."
                    IdentityState.Unavailable -> "Unavailable. No automatic repair. Review advanced key management."
                    null -> "Checking identity…"
                })
                if (startup == IdentityStartup.FRESH) {
                    OutlinedButton(onClick = continueSetup) { PrivacyText("Create new identity") }
                }
                OutlinedButton(onClick = openKeys) { PrivacyText("Advanced key management") }
                HorizontalDivider()
                PrivacyText("2. Encrypted backup", style = MaterialTheme.typography.titleMedium)
                PrivacyText("Export the complete identity, keep its credential separately and verify an independent restore. Backup recoverability is never inferred by this guide.")
                OutlinedButton(onClick = openBackup) { PrivacyText("Open backup settings") }
                HorizontalDivider()
                PrivacyText("3. Android permissions", style = MaterialTheme.typography.titleMedium)
                PrivacyText(when (permissions) {
                    true -> "Wi-Fi prerequisites available at last check."
                    false -> "Review Wi-Fi location and local network access. VPN does not require Wi-Fi location."
                    null -> "Checking permissions…"
                })
                PrivacyText("Allow recovery notifications as well; the service checks them before starting.")
                OutlinedButton(onClick = openPermissions) { PrivacyText("Review Android permissions") }
                HorizontalDivider()
                PrivacyText("4. Trusted network", style = MaterialTheme.typography.titleMedium)
                PrivacyText(when (val value = settings) {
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
                OutlinedButton(onClick = openSettings) { PrivacyText("Network settings") }
                HorizontalDivider()
                PrivacyText("5. Recovery readiness", style = MaterialTheme.typography.titleMedium)
                PrivacyText("For Wi-Fi, use Check server readiness in Settings. For VPN, connect the tunnel and choose a VPN mode on Home to review the live session. Keep a separately tested fallback passphrase and use disposable test data only.")
                TextButton(onClick = { refresh++ }) { PrivacyText("Refresh setup status") }
            }
            }
        },
        confirmButton = { TextButton(onClick = dismiss) { PrivacyText("Close") } }
    )
}
