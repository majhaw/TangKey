// SPDX-License-Identifier: GPL-3.0-only
package io.github.majhaw.tangkey.security

import android.os.SystemClock

/** Suspend-aware clock adapter; the caller supplies a corroborated network probe. */
internal fun androidRecoveryPolicy(probe: () -> WifiLink?): RecoveryAuthorization =
    RecoveryAuthorization(SystemClock::elapsedRealtime, probe)
