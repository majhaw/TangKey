// SPDX-License-Identifier: GPL-3.0-only
package io.github.majhaw.tangkey

import org.junit.Assert.*
import org.junit.Test

class BiometricGrantGateTest {
    @Test fun consumesOneCurrentForegroundSuccess() {
        val gate = BiometricGrantGate()
        val token = gate.begin()
        assertTrue(gate.consume(token, true))
        assertFalse(gate.consume(token, true))
    }

    @Test fun pauseAndNewRequestRejectOldSuccess() {
        val gate = BiometricGrantGate()
        val first = gate.begin()
        gate.cancel()
        assertFalse(gate.consume(first, true))
        val next = gate.begin()
        assertFalse(gate.consume(first, true))
        assertFalse(gate.consume(next, false))
        assertFalse(gate.consume(next, true))
    }
}
