// SPDX-License-Identifier: GPL-3.0-only
package io.github.majhaw.tangkey

import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp

/** No release runtime until reviewed product source promotion. */
@Composable
internal fun VariantDiagnostics() {
    Scaffold { padding ->
        Column(Modifier.fillMaxSize().padding(padding).padding(24.dp)) {
            Text("TangKey", style = MaterialTheme.typography.headlineLarge)
            Text("Release runtime not yet enabled. Recovery is unavailable.")
        }
    }
}
