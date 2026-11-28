// SPDX-License-Identifier: GPL-3.0-only
package io.github.majhaw.tangkey

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class ServerDefaultsTest {
    @Test fun defaultPortIs9090() {
        assertEquals(9090, ServerDefaults.PORT)
        assertTrue(ServerDefaults.isValidPort(ServerDefaults.PORT))
    }

    @Test fun portBoundaries() {
        assertFalse(ServerDefaults.isValidPort(1023))
        assertTrue(ServerDefaults.isValidPort(1024))
        assertTrue(ServerDefaults.isValidPort(65535))
        assertFalse(ServerDefaults.isValidPort(65536))
    }
}
