// SPDX-License-Identifier: GPL-3.0-only
package io.github.majhaw.tangkey.security

import android.os.SystemClock

/** Suspend-aware clock adapter only; no live Wi-Fi probe or listener is connected yet. */
internal fun androidRecoveryPolicy(probe: () -> WifiLink?): RecoveryAuthorization =
    RecoveryAuthorization(SystemClock::elapsedRealtime, probe)
