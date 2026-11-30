// SPDX-License-Identifier: GPL-3.0-only
package io.github.majhaw.tangkey.security

internal fun DebugActivityJournal.tcp(status: WifiListenerDiagnostic.Status) {
        journal.record(LocalActivityJournal.Kind.WIFI_TCP, when (status) {
            WifiListenerDiagnostic.Status.ACCEPTED_BOUND -> LocalActivityJournal.Outcome.ACCEPTED_BOUND
            WifiListenerDiagnostic.Status.TIMEOUT -> LocalActivityJournal.Outcome.TIMEOUT
            WifiListenerDiagnostic.Status.CANCELLED_OR_CHANGED -> LocalActivityJournal.Outcome.CANCELLED
            WifiListenerDiagnostic.Status.NO_ELIGIBLE_WIFI -> LocalActivityJournal.Outcome.NO_ELIGIBLE_WIFI
            WifiListenerDiagnostic.Status.BUSY -> LocalActivityJournal.Outcome.BUSY
            WifiListenerDiagnostic.Status.FAILED -> LocalActivityJournal.Outcome.FAILED
        })
    }
