// SPDX-License-Identifier: GPL-3.0-only
package io.github.majhaw.tangkey

import io.github.majhaw.tangkey.security.IngressCapabilityProbe
import org.junit.Assert.*
import org.junit.Test

class ProbeReportTest {
    @Test fun allProbeOutcomesKeepLanDisabled() {
        for (status in IngressCapabilityProbe.Status.entries) {
            val result = IngressCapabilityProbe.Result(status, 2, 1)
            val report = probeReport(result, 29, "x86_64", "test-kernel")
            assertTrue(report.contains("Android API: 29"))
            assertTrue(report.contains("Status: $status"))
            assertTrue(report.contains("Stage: 2; errno: 1"))
            assertTrue(report.endsWith("LAN recovery: disabled (diagnostic only)"))
        }
        val failed = probeReport(null, 29, "x86_64", "test-kernel")
        assertTrue(failed.contains("Status: FAILED"))
        assertTrue(failed.endsWith("LAN recovery: disabled (diagnostic only)"))
    }
}
