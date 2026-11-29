// SPDX-License-Identifier: GPL-3.0-only
package io.github.majhaw.tangkey

import android.content.Intent
import android.os.SystemClock
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.*
import org.junit.Test
import java.net.InetSocketAddress
import java.net.Socket

class LoopbackServiceTest {
    @Test fun explicitStartAndStopClosesLocalListener() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val intent = Intent(context, LoopbackQualificationService::class.java)
        fun await(predicate: () -> Boolean) {
            val deadline = SystemClock.elapsedRealtime() + 10_000L
            while (!predicate() && SystemClock.elapsedRealtime() < deadline) Thread.sleep(50)
            assertTrue("Service did not reach expected state", predicate())
        }
        try {
            context.startForegroundService(intent.setAction(LoopbackQualificationService.ACTION_START))
            await { LoopbackQualificationService.state.value is LoopbackQualificationService.State.LISTENING }
            val port = (LoopbackQualificationService.state.value as LoopbackQualificationService.State.LISTENING).port
            Socket().use { socket ->
                socket.connect(InetSocketAddress("127.0.0.1", port), 2000)
                socket.soTimeout = 5000
                socket.getOutputStream().write("GET /adv HTTP/1.1\r\nHost: localhost\r\n\r\n".toByteArray())
                assertTrue(socket.getInputStream().bufferedReader().readLine().startsWith("HTTP/1.1 200"))
            }
            context.stopService(intent)
            await { LoopbackQualificationService.state.value == LoopbackQualificationService.State.STOPPED }
            assertThrows(java.io.IOException::class.java) {
                Socket().use { it.connect(InetSocketAddress("127.0.0.1", port), 1000) }
            }
        } finally { context.stopService(intent) }
    }
}
