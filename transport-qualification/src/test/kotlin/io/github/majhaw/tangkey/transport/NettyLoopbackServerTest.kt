// SPDX-License-Identifier: GPL-3.0-only
package io.github.majhaw.tangkey.transport

import io.github.majhaw.tangkey.core.PublicJwk
import io.github.majhaw.tangkey.server.TangKeyOperations
import io.github.majhaw.tangkey.server.TangProtocol
import java.net.Socket
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.Executors
import org.junit.jupiter.api.Assertions.*
import org.junit.jupiter.api.Test

class NettyLoopbackServerTest {
    private val calls = AtomicInteger()
    private val protocol = TangProtocol(object : TangKeyOperations {
        override fun advertisement(signingKid: String?): String {
            calls.incrementAndGet()
            return "{}"
        }
        override fun recover(exchangeKid: String, request: PublicJwk): PublicJwk? =
            error("Default policy must deny recovery")
    })
    private fun request(server: NettyLoopbackServer, wire: String): String =
        Socket().use { socket ->
            socket.connect(server.localAddress, 2000)
            socket.soTimeout = 5000
            socket.getOutputStream().write(wire.toByteArray(Charsets.US_ASCII))
            socket.getOutputStream().flush()
            socket.getInputStream().readBytes().toString(Charsets.US_ASCII)
        }
    private val get = "GET /adv HTTP/1.1\r\nHost: localhost\r\n\r\n"
    private val rec = "POST /rec/" + "A".repeat(43) + " HTTP/1.1\r\nHost: localhost\r\n"
    private fun status(response: String, code: Int) = assertTrue(response.startsWith("HTTP/1.1 $code "), response.take(80))

    @Test fun bindsOnlyIpv4LoopbackAndServesAdvertisement() {
        NettyLoopbackServer.start(protocol).use { server ->
            assertEquals("127.0.0.1", server.localAddress.address.hostAddress)
            val response = request(server, get)
            status(response, 200)
            assertTrue(response.endsWith("{}"))
            assertEquals(1, calls.get())
        }
    }

    @Test fun recoveryRemainsDeniedByDefault() {
        NettyLoopbackServer.start(protocol).use { server ->
            status(request(server, rec + "Content-Length: 2\r\nContent-Type: application/jwk+json\r\n\r\n{}"), 403)
            assertEquals(0, calls.get())
        }
    }

    @Test fun missingLengthAndOversizedBodyRejected() {
        NettyLoopbackServer.start(protocol).use { server ->
            status(request(server, rec + "\r\n"), 411)
            status(request(server, rec + "Content-Length: 999999\r\n\r\n"), 413)
        }
    }

    @Test fun invalidFramingNeverReachesProtocol() {
        NettyLoopbackServer.start(protocol).use { server ->
            status(request(server, rec + "Content-Length: 2\r\nContent-Length: 2\r\n\r\n{}"), 400)
            status(request(server, rec + "Transfer-Encoding: chunked\r\n\r\n0\r\n\r\n"), 400)
            status(request(server, rec + "Transfer-Encoding: chunked\r\nContent-Length: 2\r\n\r\n{}"), 400)
            assertEquals(0, calls.get())
        }
    }

    @Test fun unsupportedExpectUpgradeAndContentEncodingRejected() {
        NettyLoopbackServer.start(protocol).use { server ->
            for (header in listOf("Expect: 100-continue", "Upgrade: websocket", "Content-Encoding: gzip")) {
                status(request(server, "GET /adv HTTP/1.1\r\nHost: localhost\r\n$header\r\n\r\n"), 400)
            }
            assertEquals(0, calls.get())
        }
    }

    @Test fun absoluteTargetAndAmbiguousHostRejected() {
        NettyLoopbackServer.start(protocol).use { server ->
            status(request(server, "GET http://localhost/adv HTTP/1.1\r\nHost: localhost\r\n\r\n"), 400)
            status(request(server, "GET /adv HTTP/1.1\r\n\r\n"), 400)
            status(request(server, "GET /adv HTTP/1.1\r\nHost: localhost\r\nHost: other\r\n\r\n"), 400)
            assertEquals(0, calls.get())
        }
    }

    @Test fun oversizedHeadersAndInitialLineRejected() {
        NettyLoopbackServer.start(protocol).use { server ->
            status(request(server, "GET /" + "x".repeat(300) + " HTTP/1.1\r\nHost: localhost\r\n\r\n"), 400)
            status(request(server, "GET /adv HTTP/1.1\r\nHost: localhost\r\nX-Long: " + "x".repeat(8300) + "\r\n\r\n"), 400)
            assertEquals(0, calls.get())
        }
    }

    @Test fun saturatedWorkersRejectWithoutBlockingIoLoop() {
        val entered = CountDownLatch(2)
        val release = CountDownLatch(1)
        val slow = TangProtocol(object : TangKeyOperations {
            override fun advertisement(signingKid: String?): String {
                entered.countDown()
                check(release.await(4, TimeUnit.SECONDS))
                return "{}"
            }
            override fun recover(exchangeKid: String, request: PublicJwk): PublicJwk? = null
        })
        val clients = Executors.newFixedThreadPool(2)
        try {
            NettyLoopbackServer.start(slow).use { server ->
                val first = clients.submit<String> { request(server, get) }
                val second = clients.submit<String> { request(server, get) }
                try {
                    assertTrue(entered.await(2, TimeUnit.SECONDS))
                    status(request(server, get), 503)
                } finally { release.countDown() }
                status(first.get(5, TimeUnit.SECONDS), 200)
                status(second.get(5, TimeUnit.SECONDS), 200)
            }
        } finally { clients.shutdownNow() }
    }

    @Test fun deadlineClosesSocketWhileBackendIsBlocked() {
        val entered = CountDownLatch(1)
        val release = CountDownLatch(1)
        val slow = TangProtocol(object : TangKeyOperations {
            override fun advertisement(signingKid: String?): String {
                entered.countDown()
                check(release.await(12, TimeUnit.SECONDS))
                return "{}"
            }
            override fun recover(exchangeKid: String, request: PublicJwk): PublicJwk? = null
        })
        NettyLoopbackServer.start(slow).use { server ->
            try {
                Socket().use { socket ->
                    socket.connect(server.localAddress, 2000)
                    socket.soTimeout = 8000
                    socket.getOutputStream().write(get.toByteArray(Charsets.US_ASCII))
                    socket.getOutputStream().flush()
                    assertTrue(entered.await(2, TimeUnit.SECONDS))
                    assertEquals(-1, socket.getInputStream().read())
                }
            } finally { release.countDown() }
        }
    }

    @Test fun onlyOneRequestPerConnection() {
        NettyLoopbackServer.start(protocol).use { server ->
            val response = request(server, get + get)
            status(response, 200)
            assertEquals(1, calls.get())
            assertEquals(1, Regex("HTTP/1.1 200").findAll(response).count())
        }
    }
}
