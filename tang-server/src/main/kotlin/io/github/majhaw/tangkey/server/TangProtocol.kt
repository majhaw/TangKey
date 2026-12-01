// SPDX-License-Identifier: GPL-3.0-only
package io.github.majhaw.tangkey.server

import io.github.majhaw.tangkey.core.PublicJwk
import java.net.InetAddress
import java.util.concurrent.Semaphore

/** Key operations only. Implementations must not expose private keys to the transport. */
interface TangKeyOperations {
    fun advertisement(signingKid: String?): String?
    fun recover(exchangeKid: String, request: PublicJwk): PublicJwk?
}

/** A permit is bound to the actual socket peer and policy generation, never a forwarded header. */
interface RecoveryPolicy {
    fun authorize(peer: InetAddress): Long?
    fun isCurrent(peer: InetAddress, permit: Long): Boolean
}

object DenyRecovery : RecoveryPolicy {
    override fun authorize(peer: InetAddress): Long? = null
    override fun isCurrent(peer: InetAddress, permit: Long) = false
}

class TangRequest(
    val method: String,
    val rawPath: String,
    val contentType: String?,
    val body: ByteArray,
    val peer: InetAddress
)

class TangResponse internal constructor(
    val status: Int,
    val contentType: String? = null,
    val body: ByteArray = byteArrayOf(),
    val allow: String? = null
)

/** Fixed-window budget and bounded concurrent private-key operations per route class. */
class RecoveryBudget(
    private val maxPerSecond: Int = 8,
    concurrency: Int = 2,
    private val nanoTime: () -> Long = System::nanoTime
) {
    init { require(maxPerSecond in 1..100 && concurrency in 1..16) }
    private val slots = Semaphore(concurrency)
    private var start = nanoTime()
    private var used = 0

    @Synchronized private fun takeToken(): Boolean {
        val now = nanoTime()
        if (now - start >= 1_000_000_000L) { start = now; used = 0 }
        if (used >= maxPerSecond) return false
        used++
        return true
    }

    internal fun tryAcquire(): Boolean {
        if (!takeToken()) return false
        return slots.tryAcquire()
    }
    internal fun release() = slots.release()
}

/**
 * Transport-neutral Tang HTTP semantics. Default policy denies all recoveries.
 * Synchronous dispatch emits immediately. Asynchronous transports must use
 * dispatchGuarded and recheck its delivery guard just before writing.
 */
class TangProtocol(
    private val keys: TangKeyOperations,
    private val policy: RecoveryPolicy = DenyRecovery,
    private val budget: RecoveryBudget = RecoveryBudget(),
    private val advertisementBudget: RecoveryBudget = RecoveryBudget()
) {
    private val kidPattern = Regex("[A-Za-z0-9_-]{43}")
    private val recoveryType = Regex("application/jwk\\+json(?:\\s*;\\s*charset\\s*=\\s*utf-8)?", RegexOption.IGNORE_CASE)

    fun dispatch(request: TangRequest, emit: (TangResponse) -> Unit) =
        dispatchGuarded(request) { response, current ->
            if (current()) emit(response) else {
                response.body.fill(0)
                emit(TangResponse(403))
            }
        }

    /**
     * The delivery guard for a successful recovery captures the original policy
     * permit. A transport crossing execution contexts MUST invoke the guard
     * immediately before writing; false means discard the response entirely.
     * The guard is not a credential and must not be serialized or cached.
     */
    fun dispatchGuarded(request: TangRequest, deliver: (TangResponse, () -> Boolean) -> Unit) {
        val emit: (TangResponse) -> Unit = { response -> deliver(response) { true } }
        val path = request.rawPath
        if (path.length > 128 || '?' in path || '#' in path || '%' in path) {
            emit(TangResponse(400)); return
        }
        val adv = path == "/adv" || path == "/adv/" ||
            (path.startsWith("/adv/") && kidPattern.matches(path.removePrefix("/adv/")))
        val rec = path.startsWith("/rec/") && kidPattern.matches(path.removePrefix("/rec/"))
        if (!adv && !rec) { emit(TangResponse(404)); return }
        val expectedMethod = if (adv) "GET" else "POST"
        if (request.method != expectedMethod) {
            emit(TangResponse(405, allow = expectedMethod)); return
        }
        if (adv) {
            if (request.body.isNotEmpty()) { emit(TangResponse(400)); return }
            val kid = if (path == "/adv" || path == "/adv/") null else path.removePrefix("/adv/")
            // Advertisements also validate private pairs and create signatures.
            // Independent quotas prevent advertisement traffic consuming the
            // recovery budget. The repository still serializes key access.
            if (!advertisementBudget.tryAcquire()) { emit(TangResponse(429)); return }
            try {
                val advertisement = try {
                    keys.advertisement(kid)
                } catch (_: Exception) { emit(TangResponse(503)); return }
                if (advertisement == null) emit(TangResponse(404))
                else {
                    val body = advertisement.toByteArray(Charsets.UTF_8)
                    if (body.size > 65536) emit(TangResponse(503))
                    else emit(TangResponse(200, "application/jose+json", body))
                }
            } finally { advertisementBudget.release() }
            return
        }

        if (request.body.size > PublicJwk.MAX_RECOVERY_BYTES) { emit(TangResponse(413)); return }
        if (request.contentType == null || !recoveryType.matches(request.contentType)) {
            emit(TangResponse(415)); return
        }
        if (!budget.tryAcquire()) { emit(TangResponse(429)); return }
        try {
            val permit = try { policy.authorize(request.peer) } catch (_: Exception) { null }
            if (permit == null) { emit(TangResponse(403)); return }
            val peerKey = try { PublicJwk.parseRecovery(request.body) } catch (_: IllegalArgumentException) {
                emit(TangResponse(400)); return
            }
            // Check again before accessing private-key operations.
            if (!current(request.peer, permit)) { emit(TangResponse(403)); return }
            val recovered = try {
                keys.recover(path.removePrefix("/rec/"), peerKey)
            } catch (_: Exception) { emit(TangResponse(503)); return }
            if (recovered == null) { emit(TangResponse(404)); return }
            val body = recovered.exchangeJson().toByteArray(Charsets.UTF_8)
            // Revocation after crypto must discard the result, never disclose it.
            if (!current(request.peer, permit)) {
                body.fill(0)
                emit(TangResponse(403))
                return
            }
            deliver(TangResponse(200, "application/jwk+json", body)) { current(request.peer, permit) }
        } finally {
            budget.release()
        }
    }

    private fun current(peer: InetAddress, permit: Long): Boolean =
        try { policy.isCurrent(peer, permit) } catch (_: Exception) { false }

    companion object {
        const val DEFAULT_PORT = 9090
        fun validPort(port: Int) = port in 1024..65535
    }
}
