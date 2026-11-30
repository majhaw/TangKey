// SPDX-License-Identifier: GPL-3.0-only
package io.github.majhaw.tangkey.transport

import io.github.majhaw.tangkey.core.PublicJwk
import io.github.majhaw.tangkey.server.TangRequest
import io.netty.handler.codec.http.*
import java.net.InetAddress

/** Decoder configuration shared with the debug/reference loopback adapter. */
fun strictHttpConfig() = HttpDecoderConfig()
    .setMaxInitialLineLength(256)
    .setMaxHeaderSize(8192)
    .setMaxChunkSize(2048)
    .setChunkedSupported(false)
    .setAllowDuplicateContentLengths(false)
    .setStrictLineParsing(true)
    .setValidateHeaders(true)
    .setUseRfc9112TransferEncoding(true)

sealed interface RequestRead {
    data object Pending : RequestRead
    data class Rejected(val status: Int) : RequestRead
    data class Complete(val request: TangRequest) : RequestRead
}

/** Shared one-request framing only. Owns no socket, key or authorization permit. */
class HttpRequestAssembler {
    private var method: String? = null
    private var path = ""
    private var contentType: String? = null
    private var body = ByteArray(0)
    private var received = 0
    private var finished = false

    fun accept(message: HttpObject, peer: InetAddress): RequestRead {
        if (finished) return RequestRead.Rejected(400)
        val result = decode(message, peer)
        if (result !is RequestRead.Pending) finished = true
        return result
    }

    private fun decode(message: HttpObject, peer: InetAddress): RequestRead {
        if (!message.decoderResult().isSuccess) {
            return RequestRead.Rejected(400)
        }
        if (message is HttpRequest) {
            if (method != null) { return RequestRead.Rejected(400) }
            val headers = message.headers()
            val version = message.protocolVersion()
            val host = headers.getAll(HttpHeaderNames.HOST)
            val lengths = headers.getAll(HttpHeaderNames.CONTENT_LENGTH)
            val types = headers.getAll(HttpHeaderNames.CONTENT_TYPE)
            if ((version != HttpVersion.HTTP_1_1 && version != HttpVersion.HTTP_1_0) ||
                (version == HttpVersion.HTTP_1_1 && (host.size != 1 || host.single().isBlank())) ||
                host.size > 1 || headers.size() > 32 || lengths.size > 1 || types.size > 1 ||
                headers.contains(HttpHeaderNames.TRANSFER_ENCODING) ||
                headers.contains(HttpHeaderNames.EXPECT) ||
                headers.contains(HttpHeaderNames.UPGRADE) ||
                headers.contains(HttpHeaderNames.TRAILER) ||
                headers.contains(HttpHeaderNames.CONTENT_ENCODING) ||
                !message.uri().startsWith("/") || message.uri().startsWith("//")) {
                return RequestRead.Rejected(400)
            }
            val lengthText = lengths.singleOrNull()
            if (lengthText != null && (lengthText.isEmpty() || lengthText.any { it !in '0'..'9' })) {
                return RequestRead.Rejected(400)
            }
            val length = if (lengthText == null) 0L else lengthText.toLongOrNull()
            if (length == null || length > PublicJwk.MAX_RECOVERY_BYTES) {
                return RequestRead.Rejected(413)
            }
            if (message.method() == HttpMethod.POST && lengthText == null) {
                return RequestRead.Rejected(411)
            }
            method = message.method().name()
            path = message.uri()
            contentType = types.singleOrNull()
            body = ByteArray(length.toInt())
        }
        if (message is HttpContent) {
            val verb = method
            val chunk = message.content()
            val size = chunk.readableBytes()
            if (verb == null || size > body.size - received) {
                return RequestRead.Rejected(400)
            }
            chunk.readBytes(body, received, size)
            received += size
            if (message is LastHttpContent) {
                if (received != body.size || !message.trailingHeaders().isEmpty) {
                    return RequestRead.Rejected(400)
                }

                return RequestRead.Complete(TangRequest(verb, path, contentType, body, peer))
            }
        }
        return RequestRead.Pending
    }
}
