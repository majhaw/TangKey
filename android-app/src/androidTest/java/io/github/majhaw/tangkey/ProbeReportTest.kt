// SPDX-License-Identifier: GPL-3.0-only
package io.github.majhaw.tangkey

import io.github.majhaw.tangkey.security.IngressCapabilityProbe
import org.junit.Assert.*
import org.junit.Test

class ProbeReportTest {
    @Test fun allProbeOutcomesAreExplicitlyDiagnosticOnly() {
        val before = TangRecoveryService.state.value
        for (status in IngressCapabilityProbe.Status.entries) {
            val result = IngressCapabilityProbe.Result(status, 2, 1)
            val report = probeReport(result, 29, "x86_64", "test-kernel")
            assertTrue(report.contains("Android API: 29"))
            assertTrue(report.contains("Status: $status"))
            assertTrue(report.contains("Stage: 2; errno: 1"))
            assertTrue(report.endsWith("Diagnostic only: no recovery requests served"))
        }
        val failed = probeReport(null, 29, "x86_64", "test-kernel")
        assertTrue(failed.contains("Status: FAILED"))
        assertTrue(failed.endsWith("Diagnostic only: no recovery requests served"))
        assertEquals(before, TangRecoveryService.state.value)
    }
}
