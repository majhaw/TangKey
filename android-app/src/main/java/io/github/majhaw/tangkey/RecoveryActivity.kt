// SPDX-License-Identifier: GPL-3.0-only
package io.github.majhaw.tangkey

import android.os.SystemClock
import io.github.majhaw.tangkey.security.VpnObservationEnd
import io.github.majhaw.tangkey.security.VpnContinuityObservation
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow

/** Process-local, bounded, non-identifying service history. No endpoint or key data. */
internal object RecoveryActivity {
    data class Entry(val elapsedSeconds: Long, val reason: RecoveryStopReason, val nativeCode: Int?, val vpnObservation: VpnObservationEnd? = null,
                     val vpnContinuity: VpnContinuityObservation? = null)
    data class Counts(val accepted: Long = 0, val rejected: Long = 0)
    private val countState = MutableStateFlow(Counts())
    val counts = countState.asStateFlow()

    @Synchronized fun requestFinished(accepted: Boolean) {
        val old = countState.value
        fun increment(value: Long) = if (value == Long.MAX_VALUE) value else value + 1
        countState.value = if (accepted) old.copy(accepted = increment(old.accepted))
            else old.copy(rejected = increment(old.rejected))
    }

    private val origin = SystemClock.elapsedRealtime()
    private val mutable = MutableStateFlow<List<Entry>>(emptyList())
    val events = mutable.asStateFlow()

    @Synchronized fun record(outcome: RecoveryOutcome) {
        val entry = Entry((SystemClock.elapsedRealtime() - origin).coerceAtLeast(0) / 1000,
            outcome.reason, outcome.nativeCode, outcome.vpnObservation, outcome.vpnContinuity)
        mutable.value = listOf(entry) + mutable.value.take(63)
    }

    @Synchronized fun clear() { mutable.value = emptyList() }
}
