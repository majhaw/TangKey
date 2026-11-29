// SPDX-License-Identifier: GPL-3.0-only
package io.github.majhaw.tangkey.core

import java.util.Collections

/** Public-only ordered snapshot. Index zero is active; all others are retained. */
class KeyringMetadata internal constructor(generations: List<PublicIdentity>) {
    val generations: List<PublicIdentity> = Collections.unmodifiableList(generations.toList())
    val active: PublicIdentity get() = generations.first()
    val retained: List<PublicIdentity> get() = Collections.unmodifiableList(generations.drop(1))
}

/**
 * Experimental, bounded private payload for a future authenticated repository.
 * Not itself encrypted/authenticated. All returned byte arrays belong to caller
 * and must be cleared in finally. Never persist or log this plaintext format.
 * No automatic retirement, in-place mutation, IO, authorization or LAN service.
 */
object IdentityKeyring {
    private val MAGIC = byteArrayOf(0x54, 0x4b, 0x52, 1)
    private const val HEADER = 5
    const val MAX_GENERATIONS = 4
    const val MIN_SIZE = HEADER + IdentityMaterial.SIZE
    const val MAX_SIZE = HEADER + MAX_GENERATIONS * IdentityMaterial.SIZE

    private fun count(payload: ByteArray): Int {
        require(payload.size in MIN_SIZE..MAX_SIZE)
        require(payload.copyOfRange(0, MAGIC.size).contentEquals(MAGIC))
        val count = payload[4].toInt() and 255
        require(count in 1..MAX_GENERATIONS && payload.size == HEADER + count * IdentityMaterial.SIZE)
        return count
    }

    private inline fun <T> withGeneration(payload: ByteArray, index: Int, use: (ByteArray) -> T): T {
        val start = HEADER + index * IdentityMaterial.SIZE
        val generation = payload.copyOfRange(start, start + IdentityMaterial.SIZE)
        try { return use(generation) } finally { generation.fill(0) }
    }

    fun metadata(payload: ByteArray): KeyringMetadata {
        val count = count(payload)
        val identities = (0 until count).map { index ->
            withGeneration(payload, index, IdentityMaterial::metadata)
        }
        val kids = identities.flatMap { listOf(it.signingKid, it.exchangeKid) }
        require(kids.distinct().size == kids.size) { "Duplicate key across generations" }
        return KeyringMetadata(identities)
    }

    /** Lossless conversion; the source v1 identity remains unchanged. */
    fun fromIdentity(identity: ByteArray): ByteArray {
        IdentityMaterial.metadata(identity)
        return MAGIC + byteArrayOf(1) + identity
    }

    /** Fresh active generation, retaining every prior generation verbatim.
     * Capacity exhaustion is a hard refusal before generating keys.
     */
    fun rotate(payload: ByteArray): ByteArray {
        val before = metadata(payload)
        require(before.generations.size < MAX_GENERATIONS) { "Keyring capacity reached" }
        val fresh = IdentityMaterial.generate()
        try {
            val next = ByteArray(payload.size + IdentityMaterial.SIZE)
            try {
                MAGIC.copyInto(next)
                next[4] = (before.generations.size + 1).toByte()
                fresh.copyInto(next, HEADER)
                payload.copyInto(next, HEADER + IdentityMaterial.SIZE, HEADER)
                metadata(next)
                return next
            } catch (e: Throwable) {
                next.fill(0)
                throw e
            }
        } finally { fresh.fill(0) }
    }

    /** Remove one explicitly selected retained pair, never the active pair.
     * The source is unchanged and every other generation is copied verbatim.
     * Authorization, backup and migration evidence are repository/UI concerns.
     */
    fun retire(payload: ByteArray, selected: PublicIdentity): ByteArray {
        val before = metadata(payload)
        val index = before.generations.indexOf(selected)
        require(index > 0) { "Only a retained generation can be retired" }
        val result = ByteArray(payload.size - IdentityMaterial.SIZE)
        try {
            MAGIC.copyInto(result)
            result[4] = (before.generations.size - 1).toByte()
            val start = HEADER + index * IdentityMaterial.SIZE
            payload.copyInto(result, HEADER, HEADER, start)
            payload.copyInto(result, start, start + IdentityMaterial.SIZE)
            check(metadata(result).generations == before.generations.filterIndexed { i, _ -> i != index })
            return result
        } catch (e: Throwable) {
            result.fill(0)
            throw e
        }
    }

    /** SHA-256 kid subset consistent with the existing protocol route.
     * Hidden signing keys sign the current advertised keys, not old exchange keys.
     */
    fun advertisement(payload: ByteArray, signingKid: String?): String? {
        val public = metadata(payload)
        val index = if (signingKid == null) 0 else public.generations.indexOfFirst { it.signingKid == signingKid }
        if (index < 0) return null
        return withGeneration(payload, 0) { active ->
            val signer = IdentityMaterial.signingKey(active)
            if (index == 0) Advertisement.create(signer, listOf(public.active.exchange))
            else withGeneration(payload, index) { retained ->
                Advertisement.create(signer, listOf(public.active.exchange), IdentityMaterial.signingKey(retained))
            }
        }
    }

    /** Route only exact exchange-role thumbprints, including retained generations. */
    fun recover(payload: ByteArray, exchangeKid: String, request: PublicJwk): PublicJwk? {
        val public = metadata(payload)
        val index = public.generations.indexOfFirst { it.exchangeKid == exchangeKid }
        if (index < 0) return null
        return withGeneration(payload, index) { IdentityMaterial.recover(it, exchangeKid, request) }
    }
}
