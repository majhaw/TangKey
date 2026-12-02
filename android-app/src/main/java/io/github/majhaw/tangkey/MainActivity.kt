// SPDX-License-Identifier: GPL-3.0-only
package io.github.majhaw.tangkey

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.SideEffect
import androidx.core.view.WindowCompat
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp

private val Dark = darkColorScheme(
    primary = Color(0xFF79DFB2), onPrimary = Color(0xFF103927),
    primaryContainer = Color(0xFF23553F), onPrimaryContainer = Color(0xFFB3F5D6),
    background = Color(0xFF11171F), onBackground = Color(0xFFE6EDF5),
    surface = Color(0xFF1B2530), onSurface = Color(0xFFE6EDF5),
    surfaceVariant = Color(0xFF253342), onSurfaceVariant = Color(0xFFB8C7D7),
    outline = Color(0xFF718295), error = Color(0xFFFFB4AB)
)
private val Light = lightColorScheme(
    primary = Color(0xFF126B48), onPrimary = Color.White,
    primaryContainer = Color(0xFFB9F3D6), onPrimaryContainer = Color(0xFF082D1D),
    background = Color(0xFFF3F6F8), onBackground = Color(0xFF172431),
    surface = Color.White, onSurface = Color(0xFF172431),
    surfaceVariant = Color(0xFFE4EBF1), onSurfaceVariant = Color(0xFF435463),
    outline = Color(0xFF74828F)
)

@Composable
internal fun TangKeyTheme(dark: Boolean = isSystemInDarkTheme(), content: @Composable () -> Unit) {
    MaterialTheme(
        colorScheme = if (dark) Dark else Light,
        shapes = Shapes(small = RoundedCornerShape(10.dp), medium = RoundedCornerShape(16.dp),
            large = RoundedCornerShape(22.dp)),
        content = content
    )
}

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        AppearancePreferences.applyPlatformTheme(this)
        super.onCreate(savedInstanceState)
        ScreenshotPolicy.attachMain(this, restored = savedInstanceState != null)
        setContent {
            var appearance by remember { mutableStateOf(AppearancePreferences.read(applicationContext)) }
            var saving by remember { mutableStateOf(false) }
            val scope = rememberCoroutineScope()
            val dark = appearance.isDark(isSystemInDarkTheme())
            SideEffect {
                WindowCompat.getInsetsController(window, window.decorView).apply {
                    isAppearanceLightStatusBars = !dark
                    isAppearanceLightNavigationBars = !dark
                }
            }
            TangKeyTheme(dark) {
                VariantDiagnostics(appearance) { next ->
                    if (!saving && next != appearance) {
                        saving = true
                        scope.launch {
                            val saved = withContext(Dispatchers.IO) {
                                AppearancePreferences.save(applicationContext, next)
                            }
                            if (saved) appearance = next
                            else android.widget.Toast.makeText(this@MainActivity,
                                "Appearance could not be saved.", android.widget.Toast.LENGTH_SHORT).show()
                            saving = false
                        }
                    }
                }
            }
        }
    }

    override fun onDestroy() {
        ScreenshotPolicy.detach(this)
        super.onDestroy()
    }
}
