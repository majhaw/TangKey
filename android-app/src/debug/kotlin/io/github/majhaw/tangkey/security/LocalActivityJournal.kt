// SPDX-License-Identifier: GPL-3.0-only
package io.github.majhaw.tangkey.security

import android.os.SystemClock
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.util.Collections

/**
 * Volatile local diagnostic history. Fixed enums only; no endpoint, SSID,
 * fingerprint, request body, arbitrary text or secret can be recorded here.
 * Not a security audit trail or proof of a completed operation.
 */
internal class LocalActivityJournal(
    private val capacity: Int = 64,
    private val clock: () -> Long = SystemClock::elapsedRealtime
) {
    enum class Kind { IDENTITY_REFRESH, IDENTITY_PROVISION, SETTINGS_SAVE, NETWORK_PREFLIGHT, WIFI_TCP }
    enum class Outcome { AVAILABLE, NOT_INITIALIZED, SAVED, INVALID, UNAVAILABLE, PASSED_DISABLED,
        DENIED, ACCEPTED_BOUND, TIMEOUT, CANCELLED, NO_ELIGIBLE_WIFI, BUSY, FAILED }
    data class Event(val elapsedSeconds: Long, val kind: Kind, val outcome: Outcome)

    init { require(capacity in 1..128) }
    private val started = clock().coerceAtLeast(0)
    private val mutable = MutableStateFlow<List<Event>>(emptyList())
    val events = mutable.asStateFlow()

    @Synchronized fun record(kind: Kind, outcome: Outcome) {
        val elapsed = (clock().coerceAtLeast(started) - started) / 1000
        mutable.value = Collections.unmodifiableList(
            (listOf(Event(elapsed, kind, outcome)) + mutable.value.take(capacity - 1))
        )
    }

    @Synchronized fun clear() { mutable.value = emptyList() }
}

internal object DebugActivityJournal {
    val journal = LocalActivityJournal()
    fun identity(provision: Boolean, result: IdentityState?) {
        journal.record(
            if (provision) LocalActivityJournal.Kind.IDENTITY_PROVISION else LocalActivityJournal.Kind.IDENTITY_REFRESH,
            when (result) {
                is IdentityState.Ready -> LocalActivityJournal.Outcome.AVAILABLE
                IdentityState.Uninitialized -> LocalActivityJournal.Outcome.NOT_INITIALIZED
                else -> LocalActivityJournal.Outcome.UNAVAILABLE
            }
        )
    }
    fun settings(result: SettingsPanelActions.Outcome) {
        journal.record(LocalActivityJournal.Kind.SETTINGS_SAVE, when (result) {
            SettingsPanelActions.Outcome.SAVED -> LocalActivityJournal.Outcome.SAVED
            SettingsPanelActions.Outcome.INVALID -> LocalActivityJournal.Outcome.INVALID
            SettingsPanelActions.Outcome.UNAVAILABLE_OR_CHANGED -> LocalActivityJournal.Outcome.UNAVAILABLE
        })
    }
    fun readiness(result: Readiness) {
        journal.record(LocalActivityJournal.Kind.NETWORK_PREFLIGHT, when (result) {
            Readiness.PREFLIGHT_PASSED_DISABLED -> LocalActivityJournal.Outcome.PASSED_DISABLED
            Readiness.FAILED -> LocalActivityJournal.Outcome.FAILED
            else -> LocalActivityJournal.Outcome.DENIED
        })
    }
    fun tcp(status: WifiListenerDiagnostic.Status) {
        journal.record(LocalActivityJournal.Kind.WIFI_TCP, when (status) {
            WifiListenerDiagnostic.Status.ACCEPTED_BOUND -> LocalActivityJournal.Outcome.ACCEPTED_BOUND
            WifiListenerDiagnostic.Status.TIMEOUT -> LocalActivityJournal.Outcome.TIMEOUT
            WifiListenerDiagnostic.Status.CANCELLED_OR_CHANGED -> LocalActivityJournal.Outcome.CANCELLED
            WifiListenerDiagnostic.Status.NO_ELIGIBLE_WIFI -> LocalActivityJournal.Outcome.NO_ELIGIBLE_WIFI
            WifiListenerDiagnostic.Status.BUSY -> LocalActivityJournal.Outcome.BUSY
            WifiListenerDiagnostic.Status.FAILED -> LocalActivityJournal.Outcome.FAILED
        })
    }
}
