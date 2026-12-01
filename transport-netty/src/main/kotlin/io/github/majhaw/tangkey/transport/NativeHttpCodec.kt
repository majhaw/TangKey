// SPDX-License-Identifier: GPL-3.0-only
package io.github.majhaw.tangkey.transport

import io.github.majhaw.tangkey.core.PublicJwk
import io.github.majhaw.tangkey.server.TangRequest
import io.github.majhaw.tangkey.server.TangResponse
import io.netty.buffer.ByteBuf
import io.netty.buffer.Unpooled
import io.netty.channel.embedded.EmbeddedChannel
import io.netty.handler.codec.http.*
import io.netty.util.ReferenceCountUtil
import java.net.InetAddress

/**
 * One connection, one request. The native socket owner supplies the actual peer
 * and bounded chunks; this class owns no socket or key. Only the I/O owner
 * thread may call it. Netty provides the same strict parser as loopback.
 */
class NativeHttpCodec(private val peer: InetAddress) : AutoCloseable {
    sealed interface Read {
        data object Pending : Read
        data class Rejected(val status: Int) : Read
        data class Complete(val request: TangRequest) : Read
    }

    private val decoder = EmbeddedChannel(HttpRequestDecoder(strictHttpConfig()))
    private val assembler = HttpRequestAssembler()
    private var consumed = 0
    private var finished = false
    private var closed = false

    fun feed(bytes: ByteArray): Read {
        check(!closed && !finished)
        if (bytes.isEmpty() || bytes.size > MAX_CHUNK || bytes.size > MAX_WIRE - consumed) {
            finished = true
            return Read.Rejected(400)
        }
        consumed += bytes.size
        var result: Read = Read.Pending
        try {
            decoder.writeInbound(Unpooled.wrappedBuffer(bytes.copyOf()))
            while (true) {
                val message = decoder.readInbound<Any>() ?: break
                try {
                    if (result == Read.Pending) {
                        result = if (message !is HttpObject) Read.Rejected(400) else
                            when (val read = assembler.accept(message, peer)) {
                                RequestRead.Pending -> Read.Pending
                                is RequestRead.Rejected -> Read.Rejected(read.status)
                                is RequestRead.Complete -> Read.Complete(read.request)
                            }
                    }
                } finally { ReferenceCountUtil.release(message) }
            }
        } catch (_: Exception) {
            result = Read.Rejected(400)
        }
        if (result != Read.Pending) finished = true
        return result
    }

    override fun close() {
        if (!closed) {
            closed = true
            try { decoder.finishAndReleaseAll() } catch (_: Exception) {
                // An incomplete or malformed peer request may fail during channel close.
                // Netty finishAndReleaseAll releases inbound and outbound queues in finally.
            }
        }
    }

    companion object {
        const val MAX_CHUNK = 4096
        private const val MAX_WIRE = 256 + 8192 + PublicJwk.MAX_RECOVERY_BYTES + 1024
        const val MAX_RESPONSE = 65536 + 1024

        fun encode(response: TangResponse): ByteArray =
            encode(response.status, response.contentType, response.body, response.allow)

        fun encodeError(status: Int): ByteArray {
            require(status in setOf(400, 411, 413, 503))
            return encode(status, null, byteArrayOf(), null)
        }

        private fun encode(status: Int, type: String?, body: ByteArray, allow: String?): ByteArray {
            require(body.size <= 65536)
            val encoder = EmbeddedChannel(HttpResponseEncoder())
            var ownedWire: ByteArray? = null
            try {
                val response = DefaultFullHttpResponse(HttpVersion.HTTP_1_1,
                    HttpResponseStatus.valueOf(status), Unpooled.wrappedBuffer(body))
                response.headers().set(HttpHeaderNames.CACHE_CONTROL, "no-store")
                response.headers().set(HttpHeaderNames.CONNECTION, HttpHeaderValues.CLOSE)
                HttpUtil.setContentLength(response, body.size.toLong())
                type?.let { response.headers().set(HttpHeaderNames.CONTENT_TYPE, it) }
                allow?.let { response.headers().set(HttpHeaderNames.ALLOW, it) }
                encoder.writeOutbound(response)
                // The encoder is local to this call; outbound messages cannot
                // change concurrently. Bound the total before allocating one
                // independent wire array. No intermediate body/chunk copies.
                val chunks = encoder.outboundMessages()
                var size = 0
                for (message in chunks) {
                    check(message is ByteBuf)
                    val count = message.readableBytes()
                    check(count <= MAX_RESPONSE - size)
                    size += count
                }
                check(size > 0)
                val wire = ByteArray(size)
                ownedWire = wire
                var offset = 0
                for (message in chunks) {
                    val chunk = message as ByteBuf
                    val count = chunk.readableBytes()
                    chunk.getBytes(chunk.readerIndex(), wire, offset, count)
                    offset += count
                }
                check(offset == size)
                return wire
            } catch (failure: Throwable) {
                ownedWire?.fill(0)
                throw failure
            } finally {
                // Outbound buffers remain owned by the channel until here.
                // Some wrap the caller's body; do not mutate borrowed storage.
                try { encoder.finishAndReleaseAll() }
                catch (failure: Throwable) {
                    ownedWire?.fill(0)
                    throw failure
                }
            }
        }
    }
}
