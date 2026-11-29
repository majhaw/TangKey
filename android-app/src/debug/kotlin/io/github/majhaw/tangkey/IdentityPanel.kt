// SPDX-License-Identifier: GPL-3.0-only
package io.github.majhaw.tangkey

import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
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
    val app = LocalContext.current.applicationContext
    val actions = remember(app) { IdentityPanelActions.forContext(app) }
    val scope = rememberCoroutineScope()
    var state by remember { mutableStateOf<IdentityState?>(null) }
    var busy by remember { mutableStateOf(true) }
    var confirm by remember { mutableStateOf(false) }

    LaunchedEffect(actions) {
        try {
            state = withContext(Dispatchers.IO) { actions.refresh() }
        } finally {
            busy = false
        }
    }

    fun run(provision: Boolean) {
        if (busy) return
        busy = true
        state = null
        scope.launch {
            try {
                state = withContext(Dispatchers.IO) {
                    if (provision) actions.provision(confirmed = true) else actions.refresh()
                }
                DebugActivityJournal.identity(provision, state)
            } finally {
                busy = false
            }
        }
    }

    Text("Experimental identity", style = MaterialTheme.typography.titleLarge)
    Text("Local debug keys only. Network recovery is disabled. Do not bind a real disk to this identity.")
    when (val observed = state) {
        null -> Text(if (busy) "Checking identity..." else "Identity not checked.")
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
            Text("Experimental export and pristine-target restore are available in the separate secure backup screen. Rotation and retirement are not enabled.")
        }
    }
    Button(enabled = !busy && !confirm, onClick = { run(false) }) { Text("Refresh identity status") }
    Button(enabled = !busy && !confirm && state == IdentityState.Uninitialized,
        onClick = { confirm = true }) { Text("Initialize experimental identity") }

    if (confirm) {
        AlertDialog(
            onDismissRequest = { confirm = false },
            title = { Text("Create experimental identity?") },
            text = { Text("This creates persistent signing and exchange keys protected by Android Keystore. No backup, rotation or recovery procedure is qualified. Do not use this identity with real disk encryption.") },
            confirmButton = {
                TextButton(onClick = {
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
