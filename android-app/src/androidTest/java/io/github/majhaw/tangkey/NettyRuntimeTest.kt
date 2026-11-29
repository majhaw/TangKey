// SPDX-License-Identifier: GPL-3.0-only
package io.github.majhaw.tangkey

import io.github.majhaw.tangkey.core.PublicJwk
import io.github.majhaw.tangkey.server.TangKeyOperations
import io.github.majhaw.tangkey.server.TangProtocol
import io.github.majhaw.tangkey.transport.NettyLoopbackServer
import java.net.Socket
import org.junit.Assert.*
import org.junit.Test

/** Disposable loopback with fake keys: no provisioning or LAN listener. */
class NettyRuntimeTest {
    @Test fun loopbackRuntimeServesAdvertisementAndDeniesRecovery() {
        val protocol = TangProtocol(object : TangKeyOperations {
            override fun advertisement(signingKid: String?) = "{}"
            override fun recover(exchangeKid: String, request: PublicJwk): PublicJwk? =
                error("Default policy must deny recovery")
        })
        NettyLoopbackServer.start(protocol).use { server ->
            assertEquals("127.0.0.1", server.localAddress.address.hostAddress)
            fun request(wire: String): String = Socket().use { socket ->
                socket.connect(server.localAddress, 2000)
                socket.soTimeout = 5000
                socket.getOutputStream().write(wire.toByteArray(Charsets.US_ASCII))
                socket.getOutputStream().flush()
                socket.getInputStream().readBytes().toString(Charsets.US_ASCII)
            }
            val adv = request("GET /adv HTTP/1.1\r\nHost: localhost\r\n\r\n")
            assertTrue(adv.startsWith("HTTP/1.1 200 "))
            assertTrue(adv.endsWith("{}"))
            val rec = request("POST /rec/" + "A".repeat(43) +
                " HTTP/1.1\r\nHost: localhost\r\nContent-Length: 2\r\nContent-Type: application/jwk+json\r\n\r\n{}")
            assertTrue(rec.startsWith("HTTP/1.1 403 "))
        }
    }
}
