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

/** Debug-only reset dialog; dispatch still serializes with the common identity panel. */
@Composable
internal fun VariantIdentityReset(ready: IdentityState.Ready?, enabled: Boolean,
                                  actions: IdentityPanelActions, dispatch: (() -> IdentityState) -> Unit) {
    val activity = LocalContext.current as? ComponentActivity
    var resetExpected by remember { mutableStateOf<IdentityState.Ready?>(null) }
    var resetAcknowledged by remember { mutableStateOf(false) }
    DisposableEffect(activity) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_PAUSE) {
                resetExpected = null
                resetAcknowledged = false
            }
        }
        activity?.lifecycle?.addObserver(observer)
        onDispose { activity?.lifecycle?.removeObserver(observer) }
    }
    Button(enabled = enabled && resetExpected == null && ready != null,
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
                TextButton(enabled = resetAcknowledged && enabled, onClick = {
                    resetExpected = null
                    resetAcknowledged = false
                    dispatch { actions.resetExperimental(true, expected) }
                }) { Text("Delete identity permanently") }
            },
            dismissButton = {
                TextButton(onClick = { resetExpected = null; resetAcknowledged = false }) { Text("Cancel") }
            }
        )
    }

}
