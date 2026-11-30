// SPDX-License-Identifier: GPL-3.0-only
package io.github.majhaw.tangkey

import android.content.ClipData
import android.content.ClipboardManager
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.platform.LocalContext
import io.github.majhaw.tangkey.security.DebugActivityJournal

@Composable
internal fun ActivityJournalPanel() {
    val context = LocalContext.current
    val events by RecoveryActivity.events.collectAsState()
    val counts by RecoveryActivity.counts.collectAsState()
    val journal = DebugActivityJournal.journal
    val actions by journal.events.collectAsState()
    var expanded by remember { mutableStateOf(false) }
    var message by remember { mutableStateOf<String?>(null) }
    Text("Recovery activity", style = MaterialTheme.typography.titleLarge)
    Text("Local volatile history. No network identifiers or credentials. Not a security audit log.")
    if (events.isEmpty()) Text("No completed recovery sessions.")
    for (entry in if (expanded) events else events.take(12))
        Text("+${entry.elapsedSeconds}s · ${entry.reason.name}" +
            (entry.nativeCode?.let { " · native=$it" } ?: "") +
            (entry.vpnObservation?.let { " · VPN: ${it.name}" } ?: "") +
            (entry.vpnContinuity?.let { " · witness: ${it.name}" } ?: ""), style = MaterialTheme.typography.bodySmall)
    if (events.size > 12) TextButton(onClick = { expanded = !expanded }) {
        Text(if (expanded) "Show latest 12" else "Show all recovery activity")
    }
    Text("Local actions", style = MaterialTheme.typography.titleMedium)
    for (event in actions.take(12))
        Text("+${event.elapsedSeconds}s · ${event.kind.name}: ${event.outcome.name}", style = MaterialTheme.typography.bodySmall)
    OutlinedButton(enabled = events.isNotEmpty() || actions.isNotEmpty(), onClick = {
        val report = buildString {
            appendLine("TangKey sanitized local diagnostic")
            appendLine("Framed HTTP requests: accepted=${counts.accepted} rejected=${counts.rejected}")
            events.forEach { appendLine("+${it.elapsedSeconds}s ${it.reason.name} native=${it.nativeCode ?: "none"} vpn=${it.vpnObservation?.name ?: "none"} witness=${it.vpnContinuity?.name ?: "none"}") }
            actions.forEach { appendLine("+${it.elapsedSeconds}s ${it.kind.name} ${it.outcome.name}") }
        }
        try {
            context.getSystemService(ClipboardManager::class.java)?.setPrimaryClip(
                ClipData.newPlainText("TangKey diagnostic", report))
            message = "Sanitized report copied."
        } catch (_: Exception) { message = "Clipboard unavailable." }
    }) { Text("Copy diagnostic report") }
    TextButton(enabled = events.isNotEmpty() || actions.isNotEmpty(), onClick = {
        RecoveryActivity.clear(); journal.clear(); expanded = false; message = null
    }) { Text("Clear local activity") }
    message?.let { Text(it) }
}
