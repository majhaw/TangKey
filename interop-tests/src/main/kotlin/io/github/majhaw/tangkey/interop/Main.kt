// SPDX-License-Identifier: GPL-3.0-only
package io.github.majhaw.tangkey.interop

import com.sun.net.httpserver.HttpExchange
import com.sun.net.httpserver.HttpServer
import io.github.majhaw.tangkey.core.IdentityKeyring
import io.github.majhaw.tangkey.core.IdentityMaterial
import io.github.majhaw.tangkey.core.PublicIdentity
import io.github.majhaw.tangkey.core.PublicJwk
import io.github.majhaw.tangkey.server.*
import io.github.majhaw.tangkey.transport.NettyLoopbackServer
import java.net.InetAddress
import java.net.InetSocketAddress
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
    val keys = RotatingFixture()
    val initial = keys.active()
    val signingKid = initial.signingKid
    val exchangeKid = initial.exchangeKid
    // Fixed local test commands, never an HTTP administration endpoint.
    fun startRotationControl() {
        Thread({
            val control = System.`in`.bufferedReader()
            var rotated: PublicIdentity? = null
            while (true) {
                val command = control.readLine() ?: break
                val prefix = when (command) {
                    "rotate" -> {
                        check(rotated == null)
                        rotated = keys.rotate()
                        "ROTATED"
                    }
                    "promote-original" -> { keys.promote(initial); "PROMOTED" }
                    "delete-rotated" -> {
                        keys.delete(requireNotNull(rotated))
                        "DELETED"
                    }
                    else -> error("Invalid fixture command")
                }
                val active = keys.active()
                println("${prefix}_SIGNING_KID=${active.signingKid}")
                println("${prefix}_EXCHANGE_KID=${active.exchangeKid}")
                System.out.flush()
            }
        }, "disposable-rotation-control").apply { isDaemon = true; start() }
    }
    val policy = object : RecoveryPolicy {
        override fun authorize(peer: InetAddress): Long? = if (peer.isLoopbackAddress) 1 else null
        override fun isCurrent(peer: InetAddress, permit: Long) = peer.isLoopbackAddress && permit == 1L
    }
    val protocol = TangProtocol(keys, policy)
    if (args.contentEquals(arrayOf("--netty"))) {
        val candidate = NettyLoopbackServer.start(protocol, TangProtocol.DEFAULT_PORT)
        Runtime.getRuntime().addShutdownHook(Thread { try { candidate.close() } finally { keys.close() } })
        println("HTTP_ENGINE=netty")
        println("SIGNING_KID=$signingKid")
        println("EXCHANGE_KID=$exchangeKid")
        System.out.flush()
        startRotationControl()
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
    Runtime.getRuntime().addShutdownHook(Thread { try { server.stop(0); pool.shutdownNow() } finally { keys.close() } })
    server.start()
    println("SIGNING_KID=$signingKid")
    println("EXCHANGE_KID=$exchangeKid")
    System.out.flush()
    startRotationControl()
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

/** In-memory fixture only. Cache advertisements for byte-identical default and
 * active-pinned requests. No private material written to files or logs. */
private class RotatingFixture : TangKeyOperations, AutoCloseable {
    private var ring = IdentityMaterial.generate().let { identity ->
        try { IdentityKeyring.fromIdentity(identity) } finally { identity.fill(0) }
    }
    private var ads = advertisements(ring)

    private fun advertisements(payload: ByteArray): Map<String, String> {
        val metadata = IdentityKeyring.metadata(payload)
        return metadata.generations.associate { identity ->
            identity.signingKid to requireNotNull(IdentityKeyring.advertisement(payload, identity.signingKid))
        }
    }

    @Synchronized fun active(): PublicIdentity = IdentityKeyring.metadata(ring).active

    @Synchronized fun rotate(): PublicIdentity = replace(IdentityKeyring.rotate(ring))

    @Synchronized fun promote(selected: PublicIdentity): PublicIdentity = replace(IdentityKeyring.makeActive(ring, selected))

    @Synchronized fun delete(selected: PublicIdentity): PublicIdentity = replace(IdentityKeyring.remove(ring, selected, null))

    private fun replace(next: ByteArray): PublicIdentity {
        try {
            val cached = advertisements(next)
            val active = IdentityKeyring.metadata(next).active
            ring.fill(0)
            ring = next
            ads = cached
            return active
        } catch (e: Throwable) {
            next.fill(0)
            throw e
        }
    }

    @Synchronized override fun advertisement(signingKid: String?): String? =
        ads[signingKid ?: active().signingKid]

    @Synchronized override fun recover(exchangeKid: String, request: PublicJwk): PublicJwk? =
        IdentityKeyring.recover(ring, exchangeKid, request)

    @Synchronized override fun close() {
        ring.fill(0)
        ads = emptyMap()
    }
}
