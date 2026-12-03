// SPDX-License-Identifier: GPL-3.0-only
package io.github.majhaw.tangkey

import androidx.activity.ComponentActivity
import androidx.activity.compose.LocalActivity
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.ui.Modifier
import androidx.compose.material3.Checkbox
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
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
import io.github.majhaw.tangkey.core.IdentityKeyring
import io.github.majhaw.tangkey.security.DebugActivityJournal
import io.github.majhaw.tangkey.security.IdentityPanelActions
import io.github.majhaw.tangkey.security.IdentityState
import io.github.majhaw.tangkey.security.RecoveryServiceInterlock
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** Advanced identity metadata and explicit re-creation after intentional deletion. */
@Composable
internal fun IdentityPanel(allowExplicitInitialization: Boolean, onIdentityChanged: () -> Unit,
                           onInitialReadComplete: (Boolean) -> Unit = {}) {
    val context = LocalContext.current
    val app = context.applicationContext
    val activity = LocalActivity.current as? ComponentActivity
    val recovery by TangRecoveryService.state.collectAsState()
    val reserved by RecoveryServiceInterlock.reserved.collectAsState()
    val mutationAllowed = !reserved && (recovery == TangRecoveryService.State.STOPPED || recovery == TangRecoveryService.State.FAILED)
    val actions = remember(app) { IdentityPanelActions.forContext(app) }
    val scope = rememberCoroutineScope()
    var state by remember { mutableStateOf<IdentityState?>(null) }
    var busy by remember { mutableStateOf(false) }
    var refreshPending by remember { mutableStateOf(true) }
    var confirm by remember { mutableStateOf(false) }

    DisposableEffect(activity) {
        val observer = LifecycleEventObserver { _, event ->
            when (event) {
                Lifecycle.Event.ON_RESUME -> {
                    refreshPending = true
                    if (!busy) state = null
                }
                Lifecycle.Event.ON_PAUSE -> {
                    confirm = false
                }
                else -> Unit
            }
        }
        activity?.lifecycle?.addObserver(observer)
        onDispose { activity?.lifecycle?.removeObserver(observer) }
    }

    fun run(provision: Boolean = false, operation: (() -> IdentityState)? = null) {
        if (busy) return
        busy = true
        state = null
        scope.launch {
            try {
                state = withContext(Dispatchers.IO) {
                    when {
                        operation != null -> operation()
                        provision -> actions.provision(confirmed = true)
                        else -> actions.refresh()
                    }
                }
                if (operation == null) DebugActivityJournal.identity(provision, state)
                if (provision || operation != null) onIdentityChanged()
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

    SideEffect { onInitialReadComplete(state != null && !refreshPending && !busy) }
    PrivacyText("Cryptographic identity", style = MaterialTheme.typography.titleLarge)
    PrivacyText("Candidate build: use disposable test data only.")
    if (!mutationAllowed) {
        PrivacyText("Stop Recovery before modifying the identity.", color = MaterialTheme.colorScheme.error)
        TextButton(onClick = { requestRecoveryStop(context) }) { PrivacyText("Stop Recovery") }
    }
    when (val observed = state) {
        null -> PrivacyText(if (busy || refreshPending) "Checking identity..." else "Identity not checked.")
        IdentityState.Uninitialized -> PrivacyText(if (allowExplicitInitialization)
            "Identity intentionally deleted. Create a new identity explicitly or import a backup."
            else "Identity not initialized. Create a new identity or import an identity.")
        IdentityState.Unavailable -> PrivacyText("Identity unavailable. No automatic repair. Explicit deletion is available in secure key management; it permanently removes local keys.",
            color = MaterialTheme.colorScheme.error)
        is IdentityState.Ready -> {
            PrivacyText("Identity available (last local check).")
            PrivacyText("Android Keystore protection", style = MaterialTheme.typography.titleMedium)
            PrivacyText(if (observed.hardwareBacked) "AES wrapping key: hardware-backed"
                else "AES wrapping key: hardware backing not reported")
            PrivacyText("This describes the AES storage wrapping key, not hardware isolation of the Tang private keys.")
            PrivacyText(generationLabel(0))
            PrivacyText("Signing key SHA-256 thumbprint:\n${observed.identity.signingKid}")
            PrivacyText("Exchange key SHA-256 thumbprint:\n${observed.identity.exchangeKid}")
            PrivacyText("Key generations: ${observed.retained.size + 1}/${IdentityKeyring.MAX_GENERATIONS}")
            if (rotationAtCapacity(observed.retained.size + 1))
                PrivacyText(FULL_KEYRING_MESSAGE, color = MaterialTheme.colorScheme.error)
            observed.retained.forEachIndexed { index, retained ->
                PrivacyText(generationLabel(index + 1) + " (not advertised by default)")
                PrivacyText("Signing SHA-256:\n${retained.signingKid}")
                PrivacyText("Exchange SHA-256:\n${retained.exchangeKid}")
            }
            PrivacyText("Export, import, rotation, active-generation selection and deletion are available in secure key management. Keep a verified independent backup; destructive changes require explicit confirmation.")
        }
    }
    if (busy || refreshPending) PrivacyText("Wait for the identity check to complete.")
    Button(enabled = !busy && !refreshPending && !confirm, onClick = { run(false) }) { PrivacyText("Refresh identity status") }
    if (allowExplicitInitialization) {
        Button(enabled = !busy && !refreshPending && !confirm && mutationAllowed && state == IdentityState.Uninitialized,
            onClick = { confirm = true }) { PrivacyText("Create new identity") }
    }

    VariantIdentityReset(state as? IdentityState.Ready,
        !busy && !refreshPending && !confirm && mutationAllowed, actions) { action -> run(operation = action) }

    if (confirm) {
        PrivacyDialogBoundary { AlertDialog(
            onDismissRequest = { confirm = false },
            title = { PrivacyText("Create identity?") },
            text = { PrivacyText("This creates persistent signing and exchange keys protected by Android Keystore. Back up the identity; recovery is disabled until explicitly enabled. Do not use this identity with real disk encryption.") },
            confirmButton = {
                TextButton(enabled = mutationAllowed, onClick = {
                    confirm = false
                    run(true)
                }) { PrivacyText("Create identity") }
            },
            dismissButton = {
                TextButton(onClick = { confirm = false }) { PrivacyText("Cancel") }
            }
        ) }
    }
}
