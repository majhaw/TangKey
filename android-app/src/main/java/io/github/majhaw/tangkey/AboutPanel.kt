// SPDX-License-Identifier: GPL-3.0-only
package io.github.majhaw.tangkey

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.pm.ApplicationInfo
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.platform.LocalContext
import io.github.majhaw.tangkey.core.OpenSslEcmrCandidate
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject

internal data class BuildProvenance(val checkoutCommit: String, val sourceTree: String,
                                   val sourceState: String, val buildId: String) {
    companion object {
        private val sha = Regex("[0-9a-f]{40}")
        private val build = Regex("github:[1-9][0-9]{0,19}:[1-9][0-9]{0,19}|local:[0-9a-f]{32}")

        fun parse(text: String): BuildProvenance {
            require(text.length <= 1024)
            val json = JSONObject(text)
            require(json.length() == 5 && json.getInt("format") == 1)
            val commit = json.getString("checkoutCommit")
            val tree = json.getString("sourceTree")
            val state = json.getString("sourceState")
            val id = json.getString("buildId")
            require(build.matches(id))
            if (state == "unknown") {
                require(commit == "unknown" && tree == "unknown" && id.startsWith("local:"))
            } else {
                require(state == "tracked-clean" || state == "tracked-dirty")
                require(sha.matches(commit) && sha.matches(tree))
                require(!id.startsWith("github:") || state == "tracked-clean")
            }
            return BuildProvenance(commit, tree, state, id)
        }

        fun read(context: Context): BuildProvenance? = try {
            context.assets.open("tangkey/build-info.json").bufferedReader().use { parse(it.readText()) }
        } catch (_: Exception) { null }
    }
}

@Suppress("DEPRECATION")
internal fun aboutReport(context: Context): String {
    val info = context.packageManager.getPackageInfo(context.packageName, 0)
    val debug = context.applicationInfo.flags and ApplicationInfo.FLAG_DEBUGGABLE != 0
    val build = BuildProvenance.read(context)
    val provider = try { OpenSslEcmrCandidate.providerVersion() }
        catch (_: Exception) { "Unavailable" }
        catch (_: LinkageError) { "Unavailable" }
    return listOf(
        "TangKey ${info.versionName ?: "Unknown"} (version code ${info.longVersionCode})",
        "Build number: ${if (build?.buildId?.startsWith("github:") == true) info.longVersionCode.toString() else "Local (not distributable)"}",
        "Package: ${context.packageName}",
        "Variant: ${if (debug) "Debug" else "Release (non-debuggable)"}",
        "Native provider: $provider",
        "Build ID: ${build?.buildId ?: "Unavailable"}",
        "Checkout commit: ${build?.checkoutCommit ?: "Unavailable"}",
        "Source tree: ${build?.sourceTree ?: "Unavailable"}",
        "Source status: ${build?.sourceState ?: "Unavailable"}",
        "Source: https://github.com/majhaw/TangKey"
    ).joinToString("\n")
}

@Composable
internal fun AboutPanel() {
    val context = LocalContext.current
    val report by produceState<String?>(null, context) {
        value = withContext(Dispatchers.IO) {
            try { aboutReport(context) } catch (_: Exception) { "Build information unavailable." }
        }
    }
    var message by remember { mutableStateOf<String?>(null) }
    Text("About TangKey", style = MaterialTheme.typography.titleLarge)
    SelectionContainer { Text(report ?: "Loading build information…") }
    OutlinedButton(enabled = report != null, onClick = {
        val content = report ?: return@OutlinedButton
        try {
            requireNotNull(context.getSystemService(ClipboardManager::class.java))
                .setPrimaryClip(ClipData.newPlainText("TangKey build information", content))
            message = "Build information copied."
        } catch (_: Exception) { message = "Build information could not be copied." }
    }) { Text("Copy build information") }
    Text("Checkout commit identifies the build checkout, which may be a synthetic PR merge. Source tree identifies its tracked contents. This is not a signature or production qualification.")
    message?.let { Text(it) }
}
