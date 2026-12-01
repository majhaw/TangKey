// SPDX-License-Identifier: GPL-3.0-only
package io.github.majhaw.tangkey.transport

import java.net.InetAddress
import io.github.majhaw.tangkey.core.PublicJwk
import io.github.majhaw.tangkey.server.TangKeyOperations
import io.github.majhaw.tangkey.server.TangProtocol
import io.github.majhaw.tangkey.server.TangRequest
import org.junit.jupiter.api.Assertions.*
import org.junit.jupiter.api.Test

class NativeHttpCodecTest {
    private val peer = InetAddress.getByAddress(byteArrayOf(10, 0, 0, 2))
    private fun wire(s: String) = s.toByteArray(Charsets.US_ASCII)

    @Test fun fragmentedRequestUsesActualPeer() {
        NativeHttpCodec(peer).use { codec ->
            assertEquals(NativeHttpCodec.Read.Pending, codec.feed(wire("GET /adv HTTP/1.1\r\n")))
            val result = codec.feed(wire("Host: tang\r\nX-Forwarded-For: 10.0.0.3\r\n\r\n"))
            val request = (result as NativeHttpCodec.Read.Complete).request
            assertEquals(peer, request.peer)
            assertEquals("/adv", request.rawPath)
            assertThrows(IllegalStateException::class.java) { codec.feed(wire("GET /adv HTTP/1.1\r\n\r\n")) }
        }
    }

    @Test fun strictFramingRejectsAmbiguityAndOversize() {
        for ((header, status) in listOf(
            "Content-Length: 2\r\nContent-Length: 2" to 400,
            "Transfer-Encoding: chunked" to 400,
            "Content-Length: 999999" to 413,
            "Expect: 100-continue" to 400)) {
            NativeHttpCodec(peer).use { codec ->
                val result = codec.feed(wire("POST /rec/" + "A".repeat(43) +
                    " HTTP/1.1\r\nHost: tang\r\n$header\r\n\r\n"))
                assertEquals(NativeHttpCodec.Read.Rejected(status), result)
            }
        }
    }

    @Test fun responseWireIsIndependentAndExactAtBodyLimits() {
        for (size in listOf(0, 1, 132, 4096, 65536)) {
            val text = "a".repeat(size)
            val keys = object : TangKeyOperations {
                override fun advertisement(signingKid: String?) = text
                override fun recover(exchangeKid: String, request: PublicJwk): PublicJwk? =
                    error("unexpected recovery")
            }
            TangProtocol(keys).dispatch(TangRequest("GET", "/adv", null, byteArrayOf(), peer)) { response ->
                val expected = response.body.copyOf()
                val encoded = NativeHttpCodec.encode(response)
                assertArrayEquals(expected, response.body)
                response.body.fill(0)
                val wire = encoded.toString(Charsets.US_ASCII)
                val boundary = wire.indexOf("\r\n\r\n")
                assertTrue(boundary > 0)
                assertTrue(wire.startsWith("HTTP/1.1 200 "))
                assertTrue(wire.substring(0, boundary).lowercase().contains("content-length: $size"))
                assertEquals(text, wire.substring(boundary + 4))
                assertTrue(encoded.size <= NativeHttpCodec.MAX_RESPONSE)
                encoded.fill(0)
            }
        }
    }

    @Test fun oneRequestAndBoundedResponseEncoding() {
        val request = "GET /adv HTTP/1.1\r\nHost: tang\r\n\r\n"
        NativeHttpCodec(peer).use { codec ->
            assertTrue(codec.feed(wire(request + request)) is NativeHttpCodec.Read.Complete)
        }
        val response = NativeHttpCodec.encodeError(503).toString(Charsets.US_ASCII)
        assertTrue(response.startsWith("HTTP/1.1 503 "))
        assertTrue(response.lowercase().contains("connection: close"))
        assertTrue(response.lowercase().contains("content-length: 0"))
    }
}
