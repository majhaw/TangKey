// SPDX-License-Identifier: GPL-3.0-only
package io.github.majhaw.tangkey

import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import io.github.majhaw.tangkey.security.DebugActivityJournal

@Composable
internal fun ActivityJournalPanel() {
    val journal = DebugActivityJournal.journal
    val events by journal.events.collectAsState()
    var expanded by remember { mutableStateOf(false) }
    Text("Local activity", style = MaterialTheme.typography.titleLarge)
    Text("Debug history: at most 64 completed UI actions, in memory only. No network identifiers or key material. Not a security audit log.")
    if (events.isEmpty()) Text("No recent activity.")
    for (event in if (expanded) events else events.take(12)) {
        Text("+${event.elapsedSeconds}s  ${event.kind.name}: ${event.outcome.name}",
            style = MaterialTheme.typography.bodySmall)
    }
    if (events.size > 12) Button(onClick = { expanded = !expanded }) {
        Text(if (expanded) "Show latest 12" else "Show all activity")
    }
    Button(enabled = events.isNotEmpty(), onClick = { journal.clear(); expanded = false }) {
        Text("Clear local activity")
    }
}
