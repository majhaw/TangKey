// SPDX-License-Identifier: GPL-3.0-only
package io.github.majhaw.tangkey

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
    PrivacyText("Recovery activity", style = MaterialTheme.typography.titleLarge)
    PrivacyText("Local volatile history. No network identifiers or credentials. Not a security audit log.")
    if (events.isEmpty()) PrivacyText("No completed recovery sessions.")
    for (entry in if (expanded) events else events.take(12))
        PrivacyText("+${entry.elapsedSeconds}s · ${entry.reason.name}" +
            (entry.nativeCode?.let { " · native=$it" } ?: "") +
            (entry.vpnObservation?.let { " · VPN: ${it.name}" } ?: "") +
            (entry.vpnContinuity?.let { " · witness: ${it.name}" } ?: ""), style = MaterialTheme.typography.bodySmall)
    if (events.size > 12) TextButton(onClick = { expanded = !expanded }) {
        PrivacyText(if (expanded) "Show latest 12" else "Show all recovery activity")
    }
    PrivacyText("Local actions", style = MaterialTheme.typography.titleMedium)
    for (event in actions.take(12))
        PrivacyText("+${event.elapsedSeconds}s · ${event.kind.name}: ${event.outcome.name}", style = MaterialTheme.typography.bodySmall)
    val copyAllowed by ScreenshotPolicy.allowed.collectAsState()
    OutlinedButton(enabled = copyAllowed && (events.isNotEmpty() || actions.isNotEmpty()), onClick = {
        val report = buildString {
            appendLine("TangKey sanitized local diagnostic")
            appendLine("Framed HTTP requests: accepted=${counts.accepted} rejected=${counts.rejected}")
            events.forEach { appendLine("+${it.elapsedSeconds}s ${it.reason.name} native=${it.nativeCode ?: "none"} vpn=${it.vpnObservation?.name ?: "none"} witness=${it.vpnContinuity?.name ?: "none"}") }
            actions.forEach { appendLine("+${it.elapsedSeconds}s ${it.kind.name} ${it.outcome.name}") }
        }
        message = if (copyInterfaceText(context, report, "TangKey diagnostic"))
            "Sanitized report copied." else "Clipboard unavailable or text copying is blocked."
    }) { PrivacyText("Copy diagnostic report") }
    if (!copyAllowed) PrivacyText("Enable screenshots and text copying in Settings to copy the diagnostic report.")
    TextButton(enabled = events.isNotEmpty() || actions.isNotEmpty(), onClick = {
        RecoveryActivity.clear(); journal.clear(); expanded = false; message = null
    }) { PrivacyText("Clear local activity") }
    message?.let { PrivacyText(it) }
}
