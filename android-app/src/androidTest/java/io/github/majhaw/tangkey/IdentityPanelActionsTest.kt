// SPDX-License-Identifier: GPL-3.0-only
package io.github.majhaw.tangkey

import io.github.majhaw.tangkey.core.IdentityMaterial
import io.github.majhaw.tangkey.security.IdentityPanelActions
import io.github.majhaw.tangkey.security.IdentityState
import org.junit.Assert.*
import org.junit.Test

class IdentityPanelActionsTest {
    @Test fun refreshNeverInitializes() {
        val actions = IdentityPanelActions({ IdentityState.Uninitialized }, { error("must not initialize") })
        assertEquals(IdentityState.Uninitialized, actions.refresh())
    }

    @Test fun unconfirmedProvisionNeverInitializes() {
        val actions = IdentityPanelActions({ IdentityState.Uninitialized }, { error("must not initialize") })
        assertEquals(IdentityState.Uninitialized, actions.provision(false))
    }

    @Test fun unavailableIdentityIsNeverReplaced() {
        var attempts = 0
        val actions = IdentityPanelActions({ IdentityState.Unavailable }, {
            attempts++
            error("must not replace")
        })
        assertEquals(IdentityState.Unavailable, actions.provision(true))
        assertEquals(0, attempts)
    }

    @Test fun confirmedProvisionOnceAndPublicIdentityPreserved() {
        val payload = IdentityMaterial.generate()
        val ready = try {
            IdentityState.Ready(IdentityMaterial.metadata(payload), false)
        } finally { payload.fill(0) }
        var current: IdentityState = IdentityState.Uninitialized
        var initialized = 0
        val actions = IdentityPanelActions({ current }, {
            initialized++
            current = ready
            ready
        })
        assertEquals(ready, actions.provision(true))
        assertEquals(ready, actions.provision(true))
        assertEquals(ready, actions.refresh())
        assertEquals(1, initialized)
        assertNotEquals(ready.identity.signingKid, ready.identity.exchangeKid)
    }

    @Test fun readFailureDeniesProvision() {
        var attempts = 0
        val actions = IdentityPanelActions({ throw UnsatisfiedLinkError("test") }, {
            attempts++
            error("must not initialize")
        })
        assertEquals(IdentityState.Unavailable, actions.refresh())
        assertEquals(IdentityState.Unavailable, actions.provision(true))
        assertEquals(0, attempts)
    }

    @Test fun failedInitializationDoesNotRetryOrRepair() {
        var attempts = 0
        val actions = IdentityPanelActions({ IdentityState.Uninitialized }, {
            attempts++
            throw IllegalStateException("test")
        })
        assertEquals(IdentityState.Unavailable, actions.provision(true))
        assertEquals(1, attempts)
    }
}
