// SPDX-License-Identifier: GPL-3.0-only
package io.github.majhaw.tangkey.transport

import io.github.majhaw.tangkey.server.TangProtocol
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
import java.util.concurrent.ThreadPoolExecutor
import java.util.concurrent.SynchronousQueue
import java.util.concurrent.RejectedExecutionException
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean

/**
 * Disposable IPv4-loopback-only HTTP runtime experiment.
 * Never starts automatically; deliberately has no LAN bind option. Not a production listener.
 */
class NettyLoopbackServer private constructor(
    private val group: EventLoopGroup,
    private val children: ChannelGroup,
    private val server: Channel,
    private val workers: ThreadPoolExecutor
) : AutoCloseable {
    private val closed = AtomicBoolean()
    val localAddress: InetSocketAddress get() = server.localAddress() as InetSocketAddress

    @Synchronized override fun close() {
        if (closed.compareAndSet(false, true)) {
            try {
                server.close().syncUninterruptibly()
                children.close().syncUninterruptibly()
            } finally {
                workers.shutdownNow()
                group.shutdownGracefully(0, 2, TimeUnit.SECONDS).syncUninterruptibly()
            }
        }
        // Do not claim shutdown succeeded while provider work remains in flight.
        check(workers.awaitTermination(2, TimeUnit.SECONDS)) { "HTTP worker did not terminate" }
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
            // Two shared workers, zero queued operations. Admission never blocks an I/O loop.
            val workers = ThreadPoolExecutor(2, 2, 0, TimeUnit.SECONDS,
                SynchronousQueue<Runnable>(), { task -> Thread(task, "TangKey-http").apply { isDaemon = true } },
                ThreadPoolExecutor.AbortPolicy())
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
                            val config = strictHttpConfig()
                            channel.pipeline().addLast(HttpServerCodec(config), RequestHandler(protocol, workers))
                        }
                    })
                    .bind(InetSocketAddress(loopback, port)).syncUninterruptibly().channel()
                check((server.localAddress() as InetSocketAddress).address == loopback)
                return NettyLoopbackServer(group, children, server, workers)
            } catch (failure: Throwable) {
                workers.shutdownNow()
                children.close().syncUninterruptibly()
                group.shutdownGracefully(0, 2, TimeUnit.SECONDS).syncUninterruptibly()
                throw failure
            }
        }

        private class RequestHandler(
            private val protocol: TangProtocol,
            private val workers: ThreadPoolExecutor
        ) : SimpleChannelInboundHandler<HttpObject>() {
            private var deadline: java.util.concurrent.ScheduledFuture<*>? = null
            private val assembler = HttpRequestAssembler()
            private var done = false
            private var submitted = false
            private var startedNanos = 0L

            override fun channelActive(ctx: ChannelHandlerContext) {
                startedNanos = System.nanoTime()
                deadline = ctx.executor().schedule(Runnable { ctx.close() }, DEADLINE_SECONDS, TimeUnit.SECONDS)
                super.channelActive(ctx)
            }

            override fun channelInactive(ctx: ChannelHandlerContext) {
                deadline?.cancel(false)
                super.channelInactive(ctx)
            }

            override fun channelRead0(ctx: ChannelHandlerContext, message: HttpObject) {
                if (done || submitted) return
                val peer = (ctx.channel().remoteAddress() as InetSocketAddress).address
                if (!peer.isLoopbackAddress) { ctx.close(); return }
                when (val result = assembler.accept(message, peer)) {
                    RequestRead.Pending -> return
                    is RequestRead.Rejected -> { send(ctx, result.status); return }
                    is RequestRead.Complete -> {
                        val request = result.request
                        submitted = true
                        ctx.channel().config().setAutoRead(false)
                        try {
                            workers.execute {
                                if (!ctx.channel().isActive || expired()) return@execute
                                try {
                                    protocol.dispatchGuarded(request) { response, current ->
                                        // The worker's response is provisional until the I/O
                                        // loop rechecks the original permit and deadline.
                                        try {
                                            ctx.executor().execute {
                                                if (!ctx.channel().isActive || expired() || !current()) {
                                                    ctx.close()
                                                } else {
                                                    send(ctx, response.status, response.contentType,
                                                        response.body, response.allow)
                                                }
                                            }
                                        } catch (_: RejectedExecutionException) { ctx.close() }
                                    }
                                } catch (_: Exception) { ctx.close() }
                            }
                        } catch (_: RejectedExecutionException) {
                            send(ctx, 503)
                        }
                    }
                }
            }

            private fun expired() =
                System.nanoTime() - startedNanos >= TimeUnit.SECONDS.toNanos(DEADLINE_SECONDS)

            private fun send(ctx: ChannelHandlerContext, status: Int, type: String? = null,
                             bytes: ByteArray = byteArrayOf(), allow: String? = null) {
                if (done || !ctx.channel().isActive) return
                if (expired()) { ctx.close(); return }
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
