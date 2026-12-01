// SPDX-License-Identifier: GPL-3.0-only
package io.github.majhaw.tangkey.security

import android.content.Context

/**
 * UI boundary: only public identity metadata, no recovery operations,
 * no automatic initialization during reads, no destructive repair.
 * Execute off the main thread.
 */
internal class IdentityPanelActions(
    private val read: () -> IdentityState,
    private val initialize: () -> IdentityState.Ready
) {
    fun refresh(): IdentityState = safe { read() }

    fun provision(confirmed: Boolean): IdentityState {
        val current = refresh()
        if (!confirmed || current != IdentityState.Uninitialized) return current
        // The store also atomically rechecks its durable marker and alias.
        // Failure is not a reason to retry, reset, or replace an identity.
        return safe { initialize() }
    }

    private fun safe(operation: () -> IdentityState): IdentityState = try {
        operation()
    } catch (_: Exception) {
        IdentityState.Unavailable
    } catch (_: LinkageError) {
        IdentityState.Unavailable
    }

    companion object {
        fun startup(context: Context): IdentityStartup = AndroidIdentityStore(context.applicationContext).startupState()

        fun continueFirstUse(context: Context): IdentityState = try {
            AndroidIdentityStore(context.applicationContext).initializeFirstUse()
        } catch (_: Exception) { IdentityState.Unavailable }
        catch (_: LinkageError) { IdentityState.Unavailable }

        fun forContext(context: Context): IdentityPanelActions {
            val app = context.applicationContext
            return IdentityPanelActions(
                { AndroidIdentityStore(app).state() },
                { AndroidIdentityStore(app).initialize() }
            )
        }
    }
}
