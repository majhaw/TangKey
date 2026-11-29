// SPDX-License-Identifier: GPL-3.0-only
package io.github.majhaw.tangkey

import androidx.activity.ComponentActivity
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.ui.Modifier
import androidx.compose.material3.Checkbox
import androidx.compose.runtime.DisposableEffect
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import io.github.majhaw.tangkey.security.DebugActivityJournal
import io.github.majhaw.tangkey.security.IdentityPanelActions
import io.github.majhaw.tangkey.security.IdentityState
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** Experimental local identity management. No network or recovery activation. */
@Composable
internal fun IdentityPanel() {
    val context = LocalContext.current
    val app = context.applicationContext
    val activity = context as? ComponentActivity
    val recovery by TangRecoveryService.state.collectAsState()
    val mutationAllowed = recovery == TangRecoveryService.State.STOPPED || recovery == TangRecoveryService.State.FAILED
    val actions = remember(app) { IdentityPanelActions.forContext(app) }
    val scope = rememberCoroutineScope()
    var state by remember { mutableStateOf<IdentityState?>(null) }
    var busy by remember { mutableStateOf(false) }
    var refreshPending by remember { mutableStateOf(true) }
    var confirm by remember { mutableStateOf(false) }
    var resetExpected by remember { mutableStateOf<IdentityState.Ready?>(null) }
    var resetAcknowledged by remember { mutableStateOf(false) }

    DisposableEffect(activity) {
        val observer = LifecycleEventObserver { _, event ->
            when (event) {
                Lifecycle.Event.ON_RESUME -> {
                    refreshPending = true
                    if (!busy) state = null
                }
                Lifecycle.Event.ON_PAUSE -> {
                    confirm = false
                    resetExpected = null
                    resetAcknowledged = false
                }
                else -> Unit
            }
        }
        activity?.lifecycle?.addObserver(observer)
        onDispose { activity?.lifecycle?.removeObserver(observer) }
    }

    fun run(provision: Boolean = false, reset: IdentityState.Ready? = null) {
        if (busy) return
        busy = true
        state = null
        scope.launch {
            try {
                state = withContext(Dispatchers.IO) {
                    when {
                        reset != null -> actions.resetExperimental(true, reset)
                        provision -> actions.provision(confirmed = true)
                        else -> actions.refresh()
                    }
                }
                if (reset == null) DebugActivityJournal.identity(provision, state)
            } finally {
                busy = false
            }
        }
    }

    // Queue a refresh if an operation is already running. Never let an older
    // foreground read override an explicit mutation; all UI actions serialize.
    LaunchedEffect(refreshPending, busy) {
        if (refreshPending && !busy) {
            refreshPending = false
            run()
        }
    }

    Text("Experimental identity", style = MaterialTheme.typography.titleLarge)
    Text("Local debug keys only. Stop recovery before changing identity. Do not bind a real disk to this identity.")
    when (val observed = state) {
        null -> Text(if (busy || refreshPending) "Checking identity..." else "Identity not checked.")
        IdentityState.Uninitialized -> Text("Identity not initialized. No keys have been generated.")
        IdentityState.Unavailable -> Text("Identity unavailable. Existing keys will not be replaced. Do not clear app data to repair an identity.",
            color = MaterialTheme.colorScheme.error)
        is IdentityState.Ready -> {
            Text("Identity available (last local check).")
            Text("Android Keystore protection", style = MaterialTheme.typography.titleMedium)
            Text(if (observed.hardwareBacked) "AES wrapping key: hardware-backed"
                else "AES wrapping key: hardware backing not reported")
            Text("This describes the AES storage wrapping key, not hardware isolation of the Tang private keys.")
            SelectionContainer { Text("Signing key SHA-256 thumbprint:\n${observed.identity.signingKid}") }
            SelectionContainer { Text("Exchange key SHA-256 thumbprint:\n${observed.identity.exchangeKid}") }
            Text("Retained key generations: ${observed.retained.size}")
            observed.retained.forEachIndexed { index, retained ->
                Text("Retained generation ${index + 1} (not advertised by default)")
                SelectionContainer { Text("Signing SHA-256:\n${retained.signingKid}") }
                SelectionContainer { Text("Exchange SHA-256:\n${retained.exchangeKid}") }
            }
            Text("Experimental export and pristine-target restore are available in the separate secure backup screen. Rotation and retained-key retirement are experimental and require a complete verified backup.")
        }
    }
    Button(enabled = !busy && !refreshPending && !confirm && resetExpected == null, onClick = { run(false) }) { Text("Refresh identity status") }
    Button(enabled = !busy && !refreshPending && !confirm && resetExpected == null && mutationAllowed && state == IdentityState.Uninitialized,
        onClick = { confirm = true }) { Text("Initialize experimental identity") }

    val ready = state as? IdentityState.Ready
    Button(enabled = !busy && !refreshPending && !confirm && resetExpected == null && mutationAllowed && ready != null,
        onClick = {
            resetAcknowledged = false
            resetExpected = ready
        }) { Text("Reset experimental identity") }

    resetExpected?.let { expected ->
        AlertDialog(
            onDismissRequest = { resetExpected = null; resetAcknowledged = false },
            title = { Text("Delete experimental identity?") },
            text = {
                Column(modifier = Modifier.verticalScroll(rememberScrollState())) {
                    Text("This permanently removes the local active and all retained private keys. An old archive is not deleted. No new identity will be created automatically. Any disk relying on these keys may become inaccessible. Only use with disposable debug identities.")
                    Text("Active signing: ${expected.identity.signingKid}")
                    Text("Active exchange: ${expected.identity.exchangeKid}")
                    Text("Retained generations to delete: ${expected.retained.size}")
                    expected.retained.forEachIndexed { index, generation ->
                        Text("Retained ${index + 1} signing: ${generation.signingKid}")
                        Text("Retained ${index + 1} exchange: ${generation.exchangeKid}")
                    }
                    Row {
                        Checkbox(checked = resetAcknowledged, onCheckedChange = { resetAcknowledged = it })
                        Text("I have a verified recoverable backup or do not need these experimental keys.")
                    }
                }
            },
            confirmButton = {
                TextButton(enabled = resetAcknowledged && mutationAllowed && !busy && !refreshPending, onClick = {
                    resetExpected = null
                    resetAcknowledged = false
                    run(reset = expected)
                }) { Text("Delete identity permanently") }
            },
            dismissButton = {
                TextButton(onClick = { resetExpected = null; resetAcknowledged = false }) { Text("Cancel") }
            }
        )
    }

    if (confirm) {
        AlertDialog(
            onDismissRequest = { confirm = false },
            title = { Text("Create experimental identity?") },
            text = { Text("This creates persistent signing and exchange keys protected by Android Keystore. Backup and restore remain experimental; recovery is disabled until explicitly enabled. Do not use this identity with real disk encryption.") },
            confirmButton = {
                TextButton(enabled = mutationAllowed, onClick = {
                    confirm = false
                    run(true)
                }) { Text("Create identity") }
            },
            dismissButton = {
                TextButton(onClick = { confirm = false }) { Text("Cancel") }
            }
        )
    }
}
