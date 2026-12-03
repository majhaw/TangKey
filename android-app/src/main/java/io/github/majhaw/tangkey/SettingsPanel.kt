// SPDX-License-Identifier: GPL-3.0-only
package io.github.majhaw.tangkey

import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Box
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import io.github.majhaw.tangkey.security.DebugActivityJournal
import io.github.majhaw.tangkey.security.CurrentWifiProfile
import io.github.majhaw.tangkey.security.WifiProfile
import io.github.majhaw.tangkey.security.ServerSettings
import io.github.majhaw.tangkey.security.SettingsDraft
import io.github.majhaw.tangkey.security.SettingsPanelActions
import io.github.majhaw.tangkey.security.SettingsState
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** Persistent preferences only; never starts a listener or authorizes recovery. */
@Composable
internal fun SettingsPanel(headingModifier: Modifier = Modifier, onInitialReadComplete: (Boolean) -> Unit = {}) {
    val app = LocalContext.current.applicationContext
    val recovery by TangRecoveryService.state.collectAsState()
    val mutationAllowed = recovery == TangRecoveryService.State.STOPPED || recovery == TangRecoveryService.State.FAILED
    val actions = remember(app) { SettingsPanelActions.forContext(app) }
    val scope = rememberCoroutineScope()
    var observed by remember { mutableStateOf<SettingsState?>(null) }
    var draft by remember { mutableStateOf(SettingsDraft.from(ServerSettings())) }
    var busy by remember { mutableStateOf(true) }
    var confirm by remember { mutableStateOf(false) }
    var message by remember { mutableStateOf<String?>(null) }
    var detected by remember { mutableStateOf<WifiProfile?>(null) }
    var detectionMessage by remember { mutableStateOf<String?>(null) }

    fun adopt(state: SettingsState) {
        observed = state
        detected = null
        detectionMessage = null
        draft = SettingsDraft.from((state as? SettingsState.Ready)?.settings ?: ServerSettings())
    }
    LaunchedEffect(actions) {
        try { adopt(withContext(Dispatchers.IO) { actions.refresh() }) }
        finally { busy = false }
    }
    fun refresh() {
        if (busy) return
        busy = true
        scope.launch {
            try {
                adopt(withContext(Dispatchers.IO) { actions.refresh() })
                message = null
            } finally { busy = false }
        }
    }
    fun save() {
        val expected = observed ?: return
        val value = draft
        if (busy || expected == SettingsState.Unavailable) return
        busy = true
        scope.launch {
            try {
                val (result, latest) = withContext(Dispatchers.IO) {
                    val result = actions.save(expected, value)
                    result to if (result == SettingsPanelActions.Outcome.SAVED) actions.refresh() else null
                }
                DebugActivityJournal.settings(result)
                message = when (result) {
                    SettingsPanelActions.Outcome.SAVED -> "Preferences saved. Recovery remains disabled."
                    SettingsPanelActions.Outcome.INVALID -> "Invalid settings. No preferences saved."
                    SettingsPanelActions.Outcome.UNAVAILABLE_OR_CHANGED -> "Settings changed or unavailable. Refresh before editing again."
                }
                if (latest != null) adopt(latest)
                else if (result == SettingsPanelActions.Outcome.UNAVAILABLE_OR_CHANGED) observed = SettingsState.Unavailable
            } finally { busy = false }
        }
    }

    SideEffect { onInitialReadComplete(observed != null || !busy) }
    Box(headingModifier) { PrivacyText("Network settings", style = MaterialTheme.typography.titleLarge) }
    PrivacyText("Preferences only. Saving does not start a server or enable recovery.")
    PrivacyText(when (observed) {
        null -> "Checking settings..."
        SettingsState.Missing -> "No saved settings. Showing defaults."
        SettingsState.Unavailable -> "Settings unavailable or changed. Refresh; no automatic reset."
        is SettingsState.Ready -> "Saved preferences loaded."
    })
    val editable = mutationAllowed && !busy && !confirm && (observed == SettingsState.Missing || observed is SettingsState.Ready)
    if (!editable) PrivacyText(when {
        !mutationAllowed -> "Stop Recovery before changing settings."
        busy -> "Wait for the current settings operation to finish."
        confirm -> "Confirm or cancel the proposed settings."
        else -> "Settings must be available before editing."
    })
    if (observed == SettingsState.Missing || observed is SettingsState.Ready) {
        OutlinedTextField(draft.port, { if (it.length <= 5) draft = draft.copy(port = it) },
            enabled = editable, label = { Text("TCP port (1024–65535)") }, singleLine = true)
        PrivacyText("Current Wi-Fi access point", style = MaterialTheme.typography.titleMedium)
        Button(enabled = editable, onClick = {
            busy = true
            detected = null
            detectionMessage = null
            scope.launch {
                try {
                    detected = withContext(Dispatchers.IO) { CurrentWifiProfile.detect(app) }
                    detectionMessage = if (detected == null)
                        "No verified Wi-Fi. Check permissions and location services." else
                        "Last verified observation. Network labels are not cryptographic identity."
                } finally { busy = false }
            }
        }) { PrivacyText("Detect current Wi-Fi") }
        detected?.let { profile ->
            PrivacyText("SSID: ${profile.ssid}")
            PrivacyText("BSSID: ${profile.bssid}")
            Button(enabled = editable, onClick = {
                busy = true
                scope.launch {
                    try {
                        val fresh = withContext(Dispatchers.IO) { CurrentWifiProfile.detect(app) }
                        val next = draft.addDetectedProfile(profile, fresh)
                        if (next == null) {
                            detected = null
                            detectionMessage = "Network changed, unavailable, or draft invalid. Check settings and detect again."
                        } else {
                            draft = next
                            detectionMessage = "Profile in draft only. Use Save settings and confirm."
                        }
                    } finally { busy = false }
                }
            }) { PrivacyText("Add current Wi-Fi to trusted profiles") }
        }
        detectionMessage?.let { PrivacyText(it) }
        PrivacyText("Trusted Wi-Fi profiles: one BSSID, a space, then exact SSID per line. Empty denies all profiles.")
        OutlinedTextField(draft.profiles, { if (it.length <= 4096) draft = draft.copy(profiles = it) },
            enabled = editable, label = { Text("Trusted Wi-Fi profiles") }, minLines = 2, maxLines = 6)
        Row(verticalAlignment = Alignment.CenterVertically) {
            Checkbox(checked = draft.restrictClients, enabled = editable, onCheckedChange = {
                draft = draft.copy(restrictClients = it, clients = if (it) draft.clients else "")
            })
            PrivacyText("Restrict client IPv4 addresses")
        }
        if (draft.restrictClients) {
            PrivacyText("One private IPv4 address per line. Empty denies all clients.")
            OutlinedTextField(draft.clients, { if (it.length <= 1024) draft = draft.copy(clients = it) },
                enabled = editable, label = { Text("Allowed client IPv4 addresses") }, minLines = 2, maxLines = 6)
        } else {
            PrivacyText("No additional client filter; trusted network checks still required.")
        }
        PrivacyText("Trusted VPN profile", style = MaterialTheme.typography.titleMedium)
        PrivacyText("Optional. Enter the phone's private tunnel IPv4 address and the exact client IPv4 addresses. Leave both empty to disable VPN configuration. A saved profile does not authorize a VPN session.")
        OutlinedTextField(draft.vpnLocal, { if (it.length <= 15) draft = draft.copy(vpnLocal = it) },
            enabled = editable, label = { Text("VPN local IPv4 address") }, singleLine = true)
        OutlinedTextField(draft.vpnClients, { if (it.length <= 1024) draft = draft.copy(vpnClients = it) },
            enabled = editable, label = { Text("Allowed VPN client IPv4 addresses") }, minLines = 2, maxLines = 6)
        PrivacyText("One client address per line. At least one is required when a VPN address is configured.")
        Button(enabled = editable, onClick = { confirm = true }) { PrivacyText("Save settings") }
    }
    Button(enabled = !busy && !confirm, onClick = { refresh() }) { PrivacyText("Refresh settings (discard edits)") }
    message?.let { PrivacyText(it) }
    if (confirm) {
        PrivacyDialogBoundary { AlertDialog(onDismissRequest = { confirm = false },
            title = { PrivacyText("Save server preferences?") },
            text = { PrivacyText("Network profiles and client IPs are not cryptographic identity. Changing the port can invalidate existing Clevis URLs. Recovery remains disabled.") },
            confirmButton = { TextButton(enabled = mutationAllowed, onClick = { confirm = false; save() }) { PrivacyText("Save") } },
            dismissButton = { TextButton(onClick = { confirm = false }) { PrivacyText("Cancel") } }) }
    }
}
