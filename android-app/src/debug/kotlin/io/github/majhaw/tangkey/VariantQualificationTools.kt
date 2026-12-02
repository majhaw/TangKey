// SPDX-License-Identifier: GPL-3.0-only
package io.github.majhaw.tangkey

import androidx.compose.runtime.*
import androidx.compose.material3.*

@Composable
internal fun VariantQualificationTools() {
    var tools by remember { mutableStateOf(false) }
    OutlinedButton(onClick = { tools = !tools }) { PrivacyText(if (tools) "Hide qualification tools" else "Show qualification tools") }
    if (tools) DashboardCard { QualificationDiagnostics() }
}
