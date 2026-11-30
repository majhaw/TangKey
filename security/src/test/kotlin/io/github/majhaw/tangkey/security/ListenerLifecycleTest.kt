// SPDX-License-Identifier: GPL-3.0-only
package io.github.majhaw.tangkey.security

import java.net.Inet4Address
import java.net.InetAddress
import org.junit.jupiter.api.Assertions.*
import org.junit.jupiter.api.Test

class ListenerLifecycleTest {
    private fun ip(last: Int) = InetAddress.getByAddress(
        byteArrayOf(192.toByte(), 168.toByte(), 7, last.toByte())
    ) as Inet4Address
    private val profile = WifiProfile.of("Home", "10:22:33:44:55:66")
    private val link = WifiLink(1, profile, PrivateIpv4Subnet(ip(10), 24))
    private var network: WifiLink? = link
    private var time = 100L
    private val policy = RecoveryAuthorization({ time }, { network })
    private val events = mutableListOf<String>()
    private var duringOpen: () -> Unit = {}
    private var wrongEndpoint = false
    private var failOpen = false
    private var failClose = false
    private var healthy = true
    private var lastBinding: RecoveryBinding? = null
    private val lifecycle = ListenerLifecycle(policy) { binding, port ->
        events += "open:$port"
        if (failOpen) error("bind failed")
        lastBinding = binding
        duringOpen()
        object : ManagedRecoveryListener {
            override val localAddress = if (wrongEndpoint) ip(11) else binding.localAddress
            override val localPort = port
            override fun healthy() = healthy
            override fun close() {
                events += "close:$port"
                if (failClose) error("close failed")
            }
        }
    }
    private fun auto() {
        policy.configure(TrustConfiguration(setOf(profile)))
        policy.selectMode(RecoveryMode.AUTOMATIC)
    }

    @Test fun waitsForAuthorizationAndStartsOnlyOnce() {
        assertEquals(ListenerState.WAITING_FOR_AUTHORIZATION, lifecycle.start(9090))
        assertTrue(events.isEmpty())
        auto()
        assertEquals(ListenerState.LISTENING, lifecycle.reconcile())
        assertEquals(ListenerState.LISTENING, lifecycle.reconcile())
        assertEquals(listOf("open:9090"), events)
    }

    @Test fun networkEpochChangeClosesBeforeReopeningSameAddress() {
        auto()
        lifecycle.start(9090)
        val old = requireNotNull(lastBinding)
        network = link.copy(sessionId = 2)
        assertEquals(ListenerState.LISTENING, lifecycle.reconcile())
        assertEquals(listOf("open:9090", "close:9090", "open:9090"), events)
        assertFalse(policy.bindingCurrent(old))
        assertTrue(policy.bindingCurrent(requireNotNull(lastBinding)))
    }

    @Test fun networkLossAndTemporaryExpiryCloseListener() {
        policy.configure(TrustConfiguration(setOf(profile)))
        policy.selectMode(RecoveryMode.TEMPORARY)
        assertTrue(policy.grantTemporary(1000))
        lifecycle.start(9090)
        time += 1000
        assertEquals(ListenerState.WAITING_FOR_AUTHORIZATION, lifecycle.reconcile())
        assertEquals(listOf("open:9090", "close:9090"), events)
        auto()
        lifecycle.reconcile()
        network = null
        assertEquals(ListenerState.WAITING_FOR_AUTHORIZATION, lifecycle.reconcile())
        assertEquals(listOf("open:9090", "close:9090", "open:9090", "close:9090"), events)
    }

    @Test fun changeDuringBindDiscardsListener() {
        auto()
        duringOpen = { network = null }
        assertEquals(ListenerState.WAITING_FOR_AUTHORIZATION, lifecycle.start(9090))
        assertEquals(listOf("open:9090", "close:9090"), events)
        assertFalse(policy.bindingCurrent(requireNotNull(lastBinding)))
    }

    @Test fun wrongEndpointIsTerminalAndRevokesPolicy() {
        auto()
        wrongEndpoint = true
        assertEquals(ListenerState.FAILED, lifecycle.start(9090))
        assertEquals(listOf("open:9090", "close:9090"), events)
        assertNull(policy.openBinding())
        auto()
        assertEquals(ListenerState.FAILED, lifecycle.start(9090))
        assertEquals(2, events.size)
    }

    @Test fun nativeTerminationWithUnchangedBindingFailsAndRevokes() {
        auto()
        assertEquals(ListenerState.LISTENING, lifecycle.start(9090))
        healthy = false
        assertEquals(ListenerState.FAILED, lifecycle.reconcile())
        assertNull(policy.openBinding())
        assertEquals(listOf("open:9090", "close:9090"), events)
    }

    @Test fun provenAbandonedOpenWaitsForFreshAutomaticBinding() {
        auto()
        var attempts = 0
        val controller = ListenerLifecycle(policy) { binding, port ->
            if (++attempts == 1) {
                network = null
                throw ListenerOpeningRevoked()
            }
            object : ManagedRecoveryListener {
                override val localAddress = binding.localAddress
                override val localPort = port
                override fun close() {}
            }
        }
        assertEquals(ListenerState.WAITING_FOR_AUTHORIZATION, controller.start(9090))
        network = link.copy(sessionId = 2)
        assertEquals(ListenerState.LISTENING, controller.reconcile())
        assertEquals(2, attempts)
        controller.close()
    }

    @Test fun abandonedOpenCannotResurrectTemporaryGrant() {
        policy.configure(TrustConfiguration(setOf(profile)))
        policy.selectMode(RecoveryMode.TEMPORARY)
        assertTrue(policy.grantTemporary(1000))
        val controller = ListenerLifecycle(policy) { _, _ ->
            network = null
            throw ListenerOpeningRevoked()
        }
        assertEquals(ListenerState.WAITING_FOR_AUTHORIZATION, controller.start(9090))
        network = link.copy(sessionId = 2)
        assertEquals(ListenerState.WAITING_FOR_AUTHORIZATION, controller.reconcile())
        assertNull(policy.openBinding())
        controller.close()
    }

    @Test fun abandonedOpenWithCurrentBindingFailsClosed() {
        auto()
        val controller = ListenerLifecycle(policy) { _, _ -> throw ListenerOpeningRevoked() }
        assertEquals(ListenerState.FAILED, controller.start(9090))
        assertNull(policy.openBinding())
    }

    @Test fun revocationDuringHealthCheckWithCleanClosureWaits() {
        auto()
        val controller = ListenerLifecycle(policy) { binding, port ->
            object : ManagedRecoveryListener {
                override val localAddress = binding.localAddress
                override val localPort = port
                override fun healthy(): Boolean {
                    network = null
                    return false
                }
                override fun close() { events += "close" }
            }
        }
        assertEquals(ListenerState.LISTENING, controller.start(9090))
        assertEquals(ListenerState.WAITING_FOR_AUTHORIZATION, controller.reconcile())
        assertEquals(listOf("close"), events)
    }

    @Test fun hardNativeFailureAfterNetworkLossRemainsTerminal() {
        auto()
        val controller = ListenerLifecycle(policy) { binding, port ->
            object : ManagedRecoveryListener {
                override val localAddress = binding.localAddress
                override val localPort = port
                override fun close() {}
                override fun failedAfterClose() = true
            }
        }
        assertEquals(ListenerState.LISTENING, controller.start(9090))
        network = null
        assertEquals(ListenerState.FAILED, controller.reconcile())
        network = link
        assertEquals(ListenerState.FAILED, controller.reconcile())
        assertNull(policy.openBinding())
    }

    @Test fun bindFailureIsTerminal() {
        auto()
        failOpen = true
        assertEquals(ListenerState.FAILED, lifecycle.start(9090))
        assertNull(policy.openBinding())
        assertEquals(ListenerState.FAILED, lifecycle.reconcile())
        assertEquals(listOf("open:9090"), events)
    }

    @Test fun closeFailurePreventsRebindAndAllowsCleanupRetry() {
        auto()
        lifecycle.start(9090)
        network = link.copy(sessionId = 2)
        failClose = true
        assertEquals(ListenerState.FAILED, lifecycle.reconcile())
        assertNull(policy.openBinding())
        failClose = false
        lifecycle.close()
        assertEquals(ListenerState.FAILED, lifecycle.state())
        assertEquals(listOf("open:9090", "close:9090", "close:9090"), events)
    }

    @Test fun portChangeStopAndPermanentClose() {
        auto()
        assertThrows(IllegalArgumentException::class.java) { lifecycle.start(80) }
        lifecycle.start(9090)
        val old = requireNotNull(lastBinding)
        assertEquals(ListenerState.LISTENING, lifecycle.start(9091))
        assertFalse(policy.bindingCurrent(old))
        assertEquals(ListenerState.STOPPED, lifecycle.stop())
        assertNull(policy.openBinding())
        auto()
        assertEquals(ListenerState.STOPPED, lifecycle.reconcile())
        lifecycle.start(9090)
        lifecycle.close()
        assertEquals(ListenerState.CLOSED, lifecycle.state())
        assertEquals(ListenerState.CLOSED, lifecycle.start(9090))
        assertEquals(listOf("open:9090", "close:9090", "open:9091", "close:9091", "open:9090", "close:9090"), events)
    }
}
