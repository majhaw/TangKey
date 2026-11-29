// SPDX-License-Identifier: GPL-3.0-only
package io.github.majhaw.tangkey.transport

import io.github.majhaw.tangkey.core.PublicJwk
import io.github.majhaw.tangkey.server.TangProtocol
import io.github.majhaw.tangkey.server.TangRequest
import io.netty.bootstrap.ServerBootstrap
import io.netty.buffer.Unpooled
import io.netty.buffer.UnpooledByteBufAllocator
import io.netty.channel.*
import io.netty.channel.group.ChannelGroup
import io.netty.channel.group.DefaultChannelGroup
import io.netty.channel.nio.NioIoHandler
import io.netty.channel.socket.SocketChannel
import io.netty.channel.socket.nio.NioServerSocketChannel
import io.netty.handler.codec.http.*
import io.netty.util.concurrent.ImmediateEventExecutor
import java.net.InetAddress
import java.net.InetSocketAddress
import java.util.concurrent.Semaphore
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean

/**
 * Disposable IPv4-loopback-only HTTP runtime experiment.
 * Never starts automatically; deliberately has no LAN bind option. Not a production listener.
 */
class NettyLoopbackServer private constructor(
    private val group: EventLoopGroup,
    private val children: ChannelGroup,
    private val server: Channel
) : AutoCloseable {
    private val closed = AtomicBoolean()
    val localAddress: InetSocketAddress get() = server.localAddress() as InetSocketAddress

    override fun close() {
        if (!closed.compareAndSet(false, true)) return
        try {
            server.close().syncUninterruptibly()
            children.close().syncUninterruptibly()
        } finally {
            group.shutdownGracefully(0, 2, TimeUnit.SECONDS).syncUninterruptibly()
        }
    }

    companion object {
        private val loopback = InetAddress.getByAddress(byteArrayOf(127, 0, 0, 1))
        private const val MAX_CONNECTIONS = 8
        private const val DEADLINE_SECONDS = 5L

        fun start(protocol: TangProtocol, port: Int = 0): NettyLoopbackServer {
            require(port == 0 || TangProtocol.validPort(port))
            val group = MultiThreadIoEventLoopGroup(2, NioIoHandler.newFactory())
            val children = DefaultChannelGroup(ImmediateEventExecutor.INSTANCE, true)
            val slots = Semaphore(MAX_CONNECTIONS)
            try {
                val server = ServerBootstrap()
                    .group(group)
                    .channel(NioServerSocketChannel::class.java)
                    .option(ChannelOption.SO_BACKLOG, 16)
                    .childOption(ChannelOption.TCP_NODELAY, true)
                    .childOption(ChannelOption.ALLOCATOR, UnpooledByteBufAllocator.DEFAULT)
                    .childOption(ChannelOption.RCVBUF_ALLOCATOR, FixedRecvByteBufAllocator(4096))
                    .childOption(ChannelOption.WRITE_BUFFER_WATER_MARK, WriteBufferWaterMark(16 * 1024, 64 * 1024))
                    .childHandler(object : ChannelInitializer<SocketChannel>() {
                        override fun initChannel(channel: SocketChannel) {
                            if (channel.localAddress().address != loopback ||
                                !channel.remoteAddress().address.isLoopbackAddress ||
                                !slots.tryAcquire()) {
                                channel.close()
                                return
                            }
                            channel.closeFuture().addListener { slots.release() }
                            children.add(channel)
                            if (!channel.isOpen) return
                            val config = HttpDecoderConfig()
                                .setMaxInitialLineLength(256)
                                .setMaxHeaderSize(8192)
                                .setMaxChunkSize(2048)
                                .setChunkedSupported(false)
                                .setAllowDuplicateContentLengths(false)
                                .setStrictLineParsing(true)
                                .setValidateHeaders(true)
                                .setUseRfc9112TransferEncoding(true)
                            channel.pipeline().addLast(HttpServerCodec(config), RequestHandler(protocol))
                        }
                    })
                    .bind(InetSocketAddress(loopback, port)).syncUninterruptibly().channel()
                check((server.localAddress() as InetSocketAddress).address == loopback)
                return NettyLoopbackServer(group, children, server)
            } catch (failure: Throwable) {
                children.close().syncUninterruptibly()
                group.shutdownGracefully(0, 2, TimeUnit.SECONDS).syncUninterruptibly()
                throw failure
            }
        }

        private class RequestHandler(private val protocol: TangProtocol) : SimpleChannelInboundHandler<HttpObject>() {
            private var deadline: java.util.concurrent.ScheduledFuture<*>? = null
            private var method: String? = null
            private var path = ""
            private var contentType: String? = null
            private var body = ByteArray(0)
            private var received = 0
            private var done = false

            override fun channelActive(ctx: ChannelHandlerContext) {
                deadline = ctx.executor().schedule(Runnable { ctx.close() }, DEADLINE_SECONDS, TimeUnit.SECONDS)
                super.channelActive(ctx)
            }

            override fun channelInactive(ctx: ChannelHandlerContext) {
                deadline?.cancel(false)
                super.channelInactive(ctx)
            }

            override fun channelRead0(ctx: ChannelHandlerContext, message: HttpObject) {
                if (done) return
                if (!message.decoderResult().isSuccess) {
                    send(ctx, 400)
                    return
                }
                if (message is HttpRequest) {
                    if (method != null) { send(ctx, 400); return }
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
                        send(ctx, 400); return
                    }
                    val lengthText = lengths.singleOrNull()
                    if (lengthText != null && (lengthText.isEmpty() || lengthText.any { it !in '0'..'9' })) {
                        send(ctx, 400); return
                    }
                    val length = if (lengthText == null) 0L else lengthText.toLongOrNull()
                    if (length == null || length > PublicJwk.MAX_RECOVERY_BYTES) {
                        send(ctx, 413); return
                    }
                    if (message.method() == HttpMethod.POST && lengthText == null) {
                        send(ctx, 411); return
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
                        send(ctx, 400); return
                    }
                    chunk.readBytes(body, received, size)
                    received += size
                    if (message is LastHttpContent) {
                        if (received != body.size || !message.trailingHeaders().isEmpty) {
                            send(ctx, 400); return
                        }
                        val peer = (ctx.channel().remoteAddress() as InetSocketAddress).address
                        if (!peer.isLoopbackAddress) { ctx.close(); return }
                        // Dispatch and enqueue the response on this same event loop.
                        // Native/provider work can delay the scheduled deadline; LAN
                        // integration needs separately qualified execution/closure.
                        protocol.dispatch(TangRequest(verb, path, contentType, body, peer)) {
                            send(ctx, it.status, it.contentType, it.body, it.allow)
                        }
                    }
                }
            }

            private fun send(ctx: ChannelHandlerContext, status: Int, type: String? = null,
                             bytes: ByteArray = byteArrayOf(), allow: String? = null) {
                if (done || !ctx.channel().isActive) return
                done = true
                ctx.channel().config().setAutoRead(false)
                val response = DefaultFullHttpResponse(HttpVersion.HTTP_1_1,
                    HttpResponseStatus.valueOf(status), Unpooled.wrappedBuffer(bytes))
                response.headers().set(HttpHeaderNames.CACHE_CONTROL, "no-store")
                response.headers().set(HttpHeaderNames.CONNECTION, HttpHeaderValues.CLOSE)
                HttpUtil.setContentLength(response, bytes.size.toLong())
                type?.let { response.headers().set(HttpHeaderNames.CONTENT_TYPE, it) }
                allow?.let { response.headers().set(HttpHeaderNames.ALLOW, it) }
                ctx.writeAndFlush(response).addListener(ChannelFutureListener.CLOSE)
            }

            override fun exceptionCaught(ctx: ChannelHandlerContext, cause: Throwable) {
                // Never log request bytes, keys or decoder exceptions.
                ctx.close()
            }
        }
    }
}
