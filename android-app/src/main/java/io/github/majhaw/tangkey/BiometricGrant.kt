// SPDX-License-Identifier: GPL-3.0-only
package io.github.majhaw.tangkey

import android.annotation.TargetApi
import android.app.Activity
import android.hardware.biometrics.BiometricManager
import android.hardware.biometrics.BiometricPrompt
import android.os.CancellationSignal

/** One foreground request may consume one success. No persisted authentication. */
internal class BiometricGrantGate {
    private var epoch = 0L
    private var pending = false
    @Synchronized fun begin(): Long {
        pending = true
        return ++epoch
    }
    @Synchronized fun cancel() { pending = false; epoch++ }
    @Synchronized fun consume(token: Long, foreground: Boolean): Boolean {
        if (token != epoch || !pending) return false
        pending = false
        return foreground
    }
}

/** API 29 remains supported for non-biometric modes; strong authenticator
 * selection uses the explicit API 30 contract, never a weaker fallback. */
@TargetApi(30)
internal object StrongBiometricPrompt {
    fun authenticate(activity: Activity, signal: CancellationSignal,
                     success: () -> Unit, failure: () -> Unit, vpn: Boolean = false) {
        val manager = requireNotNull(activity.getSystemService(BiometricManager::class.java))
        check(manager.canAuthenticate(BiometricManager.Authenticators.BIOMETRIC_STRONG) ==
            BiometricManager.BIOMETRIC_SUCCESS)
        BiometricPrompt.Builder(activity)
            .setTitle("Authorize temporary Tang recovery")
            .setSubtitle(if (vpn) "Bounded recovery on the confirmed VPN session" else "Bounded recovery on the verified trusted Wi-Fi")
            .setAllowedAuthenticators(BiometricManager.Authenticators.BIOMETRIC_STRONG)
            .setConfirmationRequired(true)
            .setNegativeButton("Cancel", activity.mainExecutor) { _, _ -> failure() }
            .build()
            .authenticate(signal, activity.mainExecutor, object : BiometricPrompt.AuthenticationCallback() {
                override fun onAuthenticationSucceeded(result: BiometricPrompt.AuthenticationResult) = success()
                override fun onAuthenticationError(errorCode: Int, errString: CharSequence) = failure()
            })
    }
}
