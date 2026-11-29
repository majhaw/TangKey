// SPDX-License-Identifier: GPL-3.0-only
package io.github.majhaw.tangkey

import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

@Composable
internal fun LicensePanel() {
    val context = LocalContext.current
    var selected by remember { mutableStateOf<String?>(null) }
    var content by remember { mutableStateOf("") }
    val documents = listOf(
        "TangKey GPL-3.0-only" to "licenses/TangKey-LICENSE.txt",
        "OpenSSL license" to "licenses/OpenSSL-LICENSE.txt",
        "OpenSSL source and checksum" to "licenses/OpenSSL-SOURCE.txt",
        "Netty license" to "licenses/netty/upstream/LICENSE.txt",
        "Netty notice" to "licenses/netty/upstream/NOTICE.txt"
    )
    Text("Licenses and source", style = MaterialTheme.typography.titleLarge)
    SelectionContainer { Text("Source: https://github.com/majhaw/TangKey") }
    for ((label, path) in documents) {
        TextButton(onClick = { content = "Loading…"; selected = path }) { Text(label) }
    }
    LaunchedEffect(selected) {
        val path = selected ?: return@LaunchedEffect
        content = withContext(Dispatchers.IO) {
            try { context.assets.open(path).bufferedReader().use { it.readText() } }
            catch (_: Exception) { "Bundled document unavailable." }
        }
    }
    selected?.let {
        AlertDialog(onDismissRequest = { selected = null },
            title = { Text(documents.first { doc -> doc.second == it }.first) },
            text = { Column(Modifier.verticalScroll(rememberScrollState())) { SelectionContainer { Text(content) } } },
            confirmButton = { TextButton(onClick = { selected = null }) { Text("Close") } })
    }
}
