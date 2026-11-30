// SPDX-License-Identifier: GPL-3.0-only
package io.github.majhaw.tangkey

import android.app.Activity
import android.content.Context
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.layout.Column
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role

internal enum class AppearanceMode(val label: String) {
    SYSTEM("System"), LIGHT("Light"), DARK("Dark");

    fun isDark(systemDark: Boolean): Boolean = when (this) {
        SYSTEM -> systemDark
        LIGHT -> false
        DARK -> true
    }
}

internal object AppearancePreferences {
    private fun preferences(context: Context) =
        context.getSharedPreferences("appearance", Context.MODE_PRIVATE)

    fun read(context: Context): AppearanceMode = try {
        val stored = preferences(context).getString("mode", null)
        AppearanceMode.entries.firstOrNull { it.name == stored } ?: AppearanceMode.SYSTEM
    } catch (_: Exception) { AppearanceMode.SYSTEM }

    fun save(context: Context, mode: AppearanceMode): Boolean = try {
        preferences(context).edit().putString("mode", mode.name).commit() && read(context) == mode
    } catch (_: Exception) { false }

    // Explicit platform themes also cover the native secure identity screens.
    // No activity-global night mode, permission or recovery preference changes.
    fun applyPlatformTheme(activity: Activity) {
        when (read(activity)) {
            AppearanceMode.SYSTEM -> Unit
            AppearanceMode.LIGHT -> activity.setTheme(R.style.TangKeyPlatformLight)
            AppearanceMode.DARK -> activity.setTheme(R.style.TangKeyPlatformDark)
        }
    }
}

@Composable
internal fun AppearancePanel(mode: AppearanceMode, onChanged: (AppearanceMode) -> Unit) {
    Text("Appearance", style = MaterialTheme.typography.titleLarge)
    Column(Modifier.selectableGroup()) {
        AppearanceMode.entries.forEach { item ->
            Row(
                Modifier.fillMaxWidth().selectable(selected = mode == item,
                    onClick = { onChanged(item) }, role = Role.RadioButton),
                verticalAlignment = Alignment.CenterVertically
            ) {
                RadioButton(selected = mode == item, onClick = null)
                Text(item.label)
            }
        }
    }
}
