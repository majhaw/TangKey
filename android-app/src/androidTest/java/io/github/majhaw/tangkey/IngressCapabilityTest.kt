// SPDX-License-Identifier: GPL-3.0-only
package io.github.majhaw.tangkey

import android.util.Log
import io.github.majhaw.tangkey.security.IngressCapabilityProbe
import org.junit.Assert.*
import org.junit.Test

class IngressCapabilityTest {
    @Test fun loopbackDeviceBindingCapabilityIsMeasuredWithoutRoot() {
        val result = IngressCapabilityProbe.probeLoopback()
        Log.i("TangKeyIngress", "status=${result.status} stage=${result.stage} errno=${result.errno}")
        assertNotEquals(IngressCapabilityProbe.Status.FAILED, result.status)
        // A kernel or sandbox refusal is a valid diagnostic result, not a LAN
        // qualification. Even successful loopback inheritance is not sufficient.
    }
}
