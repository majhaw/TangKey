// SPDX-License-Identifier: GPL-3.0-only
package io.github.majhaw.tangkey.interop

import com.sun.net.httpserver.HttpExchange
import com.sun.net.httpserver.HttpServer
import io.github.majhaw.tangkey.core.Advertisement
import io.github.majhaw.tangkey.core.Es512
import io.github.majhaw.tangkey.core.OpenSslEcmrCandidate
import io.github.majhaw.tangkey.core.PublicJwk
import io.github.majhaw.tangkey.server.*
import io.github.majhaw.tangkey.transport.NettyLoopbackServer
import java.net.InetAddress
import java.net.InetSocketAddress
import java.security.interfaces.ECPrivateKey
import java.security.interfaces.ECPublicKey
import java.util.concurrent.ArrayBlockingQueue
import java.util.concurrent.CountDownLatch
import java.util.concurrent.ThreadPoolExecutor
import java.util.concurrent.TimeUnit

/**
 * Local disposable interoperability fixture, not an Android HTTP engine.
 * Only ephemeral keys and a loopback bind. Never deploy this server.
 */
fun main(args: Array<String>) {
    require(args.isEmpty() || args.contentEquals(arrayOf("--netty")))
    val loopback = InetAddress.getByName("127.0.0.1")
    val signing = Es512.generateSigningKey()
    val exchange = Es512.generateSigningKey()
    val signingKid = PublicJwk.fromJava(signing.public as ECPublicKey).thumbprint()
    val exchangePublic = PublicJwk.fromJava(exchange.public as ECPublicKey)
    val exchangeKid = exchangePublic.thumbprint()
    val adv = Advertisement.create(signing, listOf(exchangePublic))
    val keys = object : TangKeyOperations {
        override fun advertisement(signingKidRequested: String?): String? =
            if (signingKidRequested == null || signingKidRequested == signingKid) adv else null

        override fun recover(exchangeKidRequested: String, request: PublicJwk): PublicJwk? {
            if (exchangeKidRequested != exchangeKid) return null
            val raw = (exchange.private as ECPrivateKey).s.toByteArray()
            val scalar = ByteArray(66)
            try {
                val offset = if (raw.size > 66) raw.size - 66 else 0
                raw.copyInto(scalar, 66 - (raw.size - offset), offset)
                return OpenSslEcmrCandidate.recover(scalar, request)
            } finally { raw.fill(0); scalar.fill(0) }
        }
    }
    val policy = object : RecoveryPolicy {
        override fun authorize(peer: InetAddress): Long? = if (peer.isLoopbackAddress) 1 else null
        override fun isCurrent(peer: InetAddress, permit: Long) = peer.isLoopbackAddress && permit == 1L
    }
    val protocol = TangProtocol(keys, policy)
    if (args.contentEquals(arrayOf("--netty"))) {
        val candidate = NettyLoopbackServer.start(protocol, TangProtocol.DEFAULT_PORT)
        Runtime.getRuntime().addShutdownHook(Thread { candidate.close() })
        println("HTTP_ENGINE=netty")
        println("SIGNING_KID=$signingKid")
        println("EXCHANGE_KID=$exchangeKid")
        System.out.flush()
        CountDownLatch(1).await()
        return
    }
    val pool = ThreadPoolExecutor(2, 4, 15, TimeUnit.SECONDS, ArrayBlockingQueue(16))
    val server = HttpServer.create(InetSocketAddress(loopback, TangProtocol.DEFAULT_PORT), 16)
    server.executor = pool
    server.createContext("/") { exchange ->
        try {
            val uri = exchange.requestURI
            val headers = exchange.requestHeaders
            val lengths = headers["Content-Length"].orEmpty()
            val types = headers["Content-Type"].orEmpty()
            val length = if (lengths.isEmpty()) 0L else lengths.singleOrNull()?.toLongOrNull()
            val bad = when {
                uri.rawQuery != null || uri.rawFragment != null || uri.isAbsolute -> 400
                headers.containsKey("Transfer-Encoding") || lengths.size > 1 || types.size > 1 -> 400
                length == null || length < 0 -> 400
                length > PublicJwk.MAX_RECOVERY_BYTES -> 413
                exchange.requestMethod == "POST" && lengths.isEmpty() -> 411
                else -> null
            }
            if (bad != null) {
                exchange.sendResponseHeaders(bad, -1)
            } else {
                val body = exchange.requestBody.readNBytes(requireNotNull(length).toInt())
                if (body.size != length.toInt()) exchange.sendResponseHeaders(400, -1)
                else protocol.dispatch(TangRequest(exchange.requestMethod, uri.rawPath, types.singleOrNull(), body,
                    exchange.remoteAddress.address)) { response -> send(exchange, response) }
            }
        } catch (_: Exception) {
            // Do not log request or key material. A partially written response is closed.
            try { exchange.sendResponseHeaders(400, -1) } catch (_: Exception) { }
        } finally { exchange.close() }
    }
    Runtime.getRuntime().addShutdownHook(Thread { server.stop(0); pool.shutdownNow() })
    server.start()
    println("SIGNING_KID=$signingKid")
    println("EXCHANGE_KID=$exchangeKid")
    System.out.flush()
    CountDownLatch(1).await()
}

private fun send(exchange: HttpExchange, response: TangResponse) {
    exchange.responseHeaders.set("Cache-Control", "no-store")
    exchange.responseHeaders.set("Connection", "close")
    response.contentType?.let { exchange.responseHeaders.set("Content-Type", it) }
    response.allow?.let { exchange.responseHeaders.set("Allow", it) }
    exchange.sendResponseHeaders(response.status, if (response.body.isEmpty()) -1 else response.body.size.toLong())
    if (response.body.isNotEmpty()) exchange.responseBody.write(response.body)
}
