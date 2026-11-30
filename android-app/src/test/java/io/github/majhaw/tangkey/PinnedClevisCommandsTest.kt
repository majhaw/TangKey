// SPDX-License-Identifier: GPL-3.0-only
package io.github.majhaw.tangkey

import org.junit.jupiter.api.Assertions.*
import org.junit.jupiter.api.Test

class PinnedClevisCommandsTest {
    private val thp = "A".repeat(43)
    private val url = "http://192.168.1.42:9090"

    @Test fun commandsUseExactPinnedConfigurationAndNoRealDevice() {
        val commands = requireNotNull(PinnedClevisCommands.from(url, thp))
        val cfg = """{"url":"$url","thp":"$thp"}"""
        assertEquals(cfg, commands.configuration)
        assertEquals("clevis encrypt tang '$cfg'", commands.encrypt)
        assertEquals("clevis luks bind -d '/REPLACE_WITH_VERIFIED_DISPOSABLE_LUKS2_DEVICE' tang '$cfg'",
            commands.luksBindTemplate)
    }

    @Test fun privateEndpointAndPortBoundaries() {
        assertNotNull(PinnedClevisCommands.from("http://10.0.0.2:1024", thp))
        assertNotNull(PinnedClevisCommands.from("http://172.31.0.2:65535", thp))
        for (bad in listOf("http://192.168.1.42:1023", "http://192.168.1.42:65536",
            "http://192.168.1.42:09090")) assertNull(PinnedClevisCommands.from(bad, thp), bad)
    }

    @Test fun ambiguousOrNonPrivateEndpointsRejected() {
        for (bad in listOf("http://192.168.001.42:9090", "http://192.168.1.256:9090",
            "http://172.32.1.2:9090", "http://127.0.0.1:9090", "http://example.invalid:9090",
            "$url/", "$url'", "https://192.168.1.42:9090", "$url?x=1"))
            assertNull(PinnedClevisCommands.from(bad, thp), bad)
    }

    @Test fun thumbprintMustBeCanonicalSha256Base64Url() {
        for (bad in listOf("A".repeat(42), thp + "=", "A".repeat(42) + "B", "A".repeat(42) + "'", ""))
            assertNull(PinnedClevisCommands.from(url, bad), bad)
    }
}
