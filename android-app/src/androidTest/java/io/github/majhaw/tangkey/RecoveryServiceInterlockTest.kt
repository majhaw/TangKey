// SPDX-License-Identifier: GPL-3.0-only
package io.github.majhaw.tangkey

import io.github.majhaw.tangkey.security.RecoveryServiceInterlock
import org.junit.Assert.*
import org.junit.Test

class RecoveryServiceInterlockTest {
    @Test fun exclusiveLeaseRejectsPrimaryMutationButAllowsIsolatedTest() {
        val lease = requireNotNull(RecoveryServiceInterlock.reserve())
        try {
            assertTrue(RecoveryServiceInterlock.reserved.value)
            assertNull(RecoveryServiceInterlock.reserve())
            assertThrows(IllegalStateException::class.java) {
                RecoveryServiceInterlock.mutate("primary") { error("must not mutate") }
            }
            assertEquals(7, RecoveryServiceInterlock.mutate("test-namespace") { 7 })
        } finally { lease.close() }
        assertFalse(RecoveryServiceInterlock.reserved.value)
        assertEquals(9, RecoveryServiceInterlock.mutate("primary") { 9 })
    }

    @Test fun staleLeaseCannotReleaseNewOwner() {
        val old = requireNotNull(RecoveryServiceInterlock.reserve())
        old.close()
        val next = requireNotNull(RecoveryServiceInterlock.reserve())
        try {
            old.close()
            assertNull(RecoveryServiceInterlock.reserve())
        } finally { next.close() }
    }
}
