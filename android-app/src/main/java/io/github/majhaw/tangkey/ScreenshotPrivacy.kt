// SPDX-License-Identifier: GPL-3.0-only
package io.github.majhaw.tangkey

import android.app.Activity
import android.hardware.biometrics.BiometricManager
import android.hardware.biometrics.BiometricPrompt
import android.os.Build
import android.os.CancellationSignal
import android.view.WindowManager
import android.view.MotionEvent
import android.widget.TextView
import androidx.activity.ComponentActivity
import androidx.activity.compose.LocalActivity
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Switch
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.util.WeakHashMap

/** UI-thread-only application screenshot authorization. Never persisted, never a
 * Recovery grant. Every activity registers before installing content. Compose
 * dialogs/popups inherit the hosting window's secure flag; the only activation
 * switch is on the unobscured Settings page.
 */
internal object ScreenshotPolicy {
    private val activities = WeakHashMap<Activity, Unit>()
    private val textViews = WeakHashMap<NativePrivacyText, Unit>()
    private val controlLabels = WeakHashMap<TextView, Unit>()
    private val gate = BiometricGrantGate()
    private var configurationTransfer = false
    private val state = MutableStateFlow(false)
    val allowed = state.asStateFlow()

    fun attach(activity: Activity, newSession: Boolean = false) {
        if (newSession) disable()
        activities[activity] = Unit
        apply(activity, state.value)
    }

    fun attachMain(activity: MainActivity, restored: Boolean) {
        val transfer = restored && configurationTransfer
        configurationTransfer = false
        attach(activity, newSession = !transfer)
    }

    fun detach(activity: Activity) {
        activities.remove(activity)
        if (activity is MainActivity) {
            configurationTransfer = activity.isChangingConfigurations && !activity.isFinishing
            if (!configurationTransfer) disable()
        }
    }

    private fun apply(activity: Activity, allow: Boolean) {
        if (allow) activity.window.clearFlags(WindowManager.LayoutParams.FLAG_SECURE)
        else activity.window.addFlags(WindowManager.LayoutParams.FLAG_SECURE)
    }

    fun registerText(view: NativePrivacyText) {
        textViews[view] = Unit
        view.applyPrivacy(state.value)
    }

    fun dismissNativeSelectionOutside(activity: Activity, event: MotionEvent) {
        if (event.actionMasked != MotionEvent.ACTION_DOWN) return
        textViews.keys.toList().filter { it.context === activity }.forEach { it.dismissSelectionOutside(event) }
    }

    fun registerControlLabel(view: TextView) {
        controlLabels[view] = Unit
        applyControlCopy(view, state.value)
    }

    private fun publish(allow: Boolean) {
        state.value = allow
        activities.keys.toList().forEach { apply(it, allow) }
        textViews.keys.toList().forEach { it.applyPrivacy(allow) }
        controlLabels.keys.toList().forEach { applyControlCopy(it, allow) }
    }

    fun begin(): Long = gate.begin()
    fun approve(token: Long, foreground: Boolean): Boolean {
        if (!gate.consume(token, foreground)) return false
        publish(true)
        return true
    }
    fun reject(token: Long) { gate.consume(token, false) }
    fun cancelPending() { gate.cancel() }
    fun disable() {
        gate.cancel()
        publish(false)
    }
}

/** API 29 retains default protection. The explicit strong-only platform
 * authenticator contract starts at API 30, as with biometric Recovery.
 */
@Composable
internal fun ScreenshotPrivacyPanel() {
    val activity = LocalActivity.current as? ComponentActivity
    val allowed by ScreenshotPolicy.allowed.collectAsState()
    var pending by remember { mutableStateOf<CancellationSignal?>(null) }
    var message by remember { mutableStateOf<String?>(null) }

    fun cancel() {
        ScreenshotPolicy.cancelPending()
        val signal = pending
        pending = null
        signal?.cancel()
    }

    DisposableEffect(activity) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_PAUSE) cancel()
        }
        activity?.lifecycle?.addObserver(observer)
        onDispose {
            cancel()
            activity?.lifecycle?.removeObserver(observer)
        }
    }

    fun request() {
        val visible = activity ?: return
        if (Build.VERSION.SDK_INT < 30 ||
            !visible.lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED)) {
            message = "Strong biometric authentication is unavailable. Screenshots and text copying remain blocked."
            return
        }
        if (pending != null) return
        val signal = CancellationSignal()
        val token = ScreenshotPolicy.begin()
        pending = signal
        message = null
        fun rejected() {
            if (pending === signal) {
                ScreenshotPolicy.reject(token)
                pending = null
                message = "Biometric authorization failed or was cancelled. Screenshots and text copying remain blocked."
                signal.cancel()
            }
        }
        try {
            val manager = requireNotNull(visible.getSystemService(BiometricManager::class.java))
            check(manager.canAuthenticate(BiometricManager.Authenticators.BIOMETRIC_STRONG) ==
                BiometricManager.BIOMETRIC_SUCCESS)
            BiometricPrompt.Builder(visible)
                .setTitle("Allow screenshots and text copying")
                .setSubtitle("Captures and copied text can expose sensitive information.")
                .setAllowedAuthenticators(BiometricManager.Authenticators.BIOMETRIC_STRONG)
                .setConfirmationRequired(true)
                .setNegativeButton("Cancel", visible.mainExecutor) { _, _ -> rejected() }
                .build()
                .authenticate(signal, visible.mainExecutor, object : BiometricPrompt.AuthenticationCallback() {
                    override fun onAuthenticationSucceeded(result: BiometricPrompt.AuthenticationResult) {
                        if (pending === signal) {
                            pending = null
                            if (!ScreenshotPolicy.approve(token,
                                    visible.lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED)))
                                message = "Authorization expired. Screenshots and text copying remain blocked."
                        }
                    }
                    override fun onAuthenticationError(errorCode: Int, errString: CharSequence) = rejected()
                    override fun onAuthenticationFailed() = rejected()
                })
        } catch (_: Exception) { rejected() }
    }

    PrivacyText("Privacy & security", style = MaterialTheme.typography.titleLarge)
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f).padding(end = 12.dp)) {
            PrivacyText("Allow screenshots and text copying")
            PrivacyText("Biometric authentication required. Automatically disabled when the application restarts.")
        }
        Switch(modifier = Modifier.semantics { contentDescription = "Allow screenshots and text copying" }, checked = allowed, enabled = pending == null, onCheckedChange = { enable ->
            if (enable) request()
            else {
                cancel()
                ScreenshotPolicy.disable()
                message = null
            }
        })
    }
    PrivacyText(if (allowed) "Screenshots and interface text copying are allowed. Keep sensitive information private."
        else "Screenshot and interface text-copy protection enabled.")
    if (pending != null) PrivacyText("Waiting for biometric authentication.")
    message?.let { PrivacyText(it, color = MaterialTheme.colorScheme.error) }
}
