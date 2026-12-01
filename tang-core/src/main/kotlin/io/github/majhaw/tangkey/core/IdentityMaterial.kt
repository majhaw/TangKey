// SPDX-License-Identifier: GPL-3.0-only
package io.github.majhaw.tangkey.core

import java.security.KeyFactory
import java.security.KeyPair
import java.security.interfaces.ECPrivateKey
import java.security.interfaces.ECPublicKey
import java.security.spec.ECPrivateKeySpec

/** Only public identity material may escape the repository. */
data class PublicIdentity(val signing: PublicJwk, val exchange: PublicJwk) {
    val signingKid: String get() = signing.thumbprint()
    val exchangeKid: String get() = exchange.thumbprint()
}

/**
 * Fixed-size private payload for AEAD storage. Caller owns and must clear payload.
 * Not a public export format. Only the qualified native candidate validates scalars.
 * JVM key objects and BigInteger internals cannot be reliably zeroized.
 */
object IdentityMaterial {
    private const val FIELD = 66
    private const val PAIR = 3 * FIELD
    const val SIZE = 2 * PAIR

    private val generator: PublicJwk by lazy {
        val point = P521.javaParams.generator
        PublicJwk.fromCoordinates(P521.encode(P521.fixed(point.affineX)), P521.encode(P521.fixed(point.affineY)))
    }

    fun generate(): ByteArray {
        val payload = ByteArray(SIZE)
        try {
            encodePair(P521.generate(), payload, 0)
            encodePair(P521.generate(), payload, PAIR)
            metadata(payload)
            return payload
        } catch (e: Throwable) {
            payload.fill(0)
            throw e
        }
    }

    private fun encodePair(pair: KeyPair, payload: ByteArray, offset: Int) {
        val privateKey = pair.private as ECPrivateKey
        require(P521.matches(privateKey.params) && privateKey.s.signum() > 0 && privateKey.s < P521.order)
        val publicKey = PublicJwk.fromJava(pair.public as ECPublicKey)
        val bytes = privateKey.s.toByteArray()
        try {
            val skip = if (bytes.size > FIELD) 1 else 0
            bytes.copyInto(payload, offset + FIELD - (bytes.size - skip), skip)
            P521.decodeCoordinate(publicKey.x).copyInto(payload, offset + FIELD)
            P521.decodeCoordinate(publicKey.y).copyInto(payload, offset + 2 * FIELD)
        } finally { bytes.fill(0) }
    }

    private fun publicAt(payload: ByteArray, offset: Int) = PublicJwk.fromCoordinates(
        P521.encode(payload.copyOfRange(offset + FIELD, offset + 2 * FIELD)),
        P521.encode(payload.copyOfRange(offset + 2 * FIELD, offset + PAIR))
    )

    private fun checkPair(payload: ByteArray, offset: Int, publicKey: PublicJwk) {
        val scalar = payload.copyOfRange(offset, offset + FIELD)
        try {
            require(OpenSslEcmrCandidate.recover(scalar, generator) == publicKey) { "Inconsistent key pair" }
        } finally { scalar.fill(0) }
    }

    fun metadata(payload: ByteArray): PublicIdentity {
        require(payload.size == SIZE) { "Invalid identity length" }
        return metadataAt(payload, 0)
    }

    /** Validate both pairs at a bounded generation offset without copying the
     * entire private generation. No validated handle or private bytes escape. */
    internal fun metadataAt(payload: ByteArray, offset: Int): PublicIdentity {
        require(offset >= 0 && offset <= payload.size - SIZE) { "Invalid generation offset" }
        val signing = publicAt(payload, offset)
        val exchange = publicAt(payload, offset + PAIR)
        require(signing != exchange) { "Key roles must differ" }
        checkPair(payload, offset, signing)
        checkPair(payload, offset + PAIR, exchange)
        return PublicIdentity(signing, exchange)
    }

    // Each operation owns one bounded snapshot. Validate and operate on the
    // same bytes, never accept caller-supplied "already validated" metadata.
    // The repository serializes access; this also prevents later caller
    // mutations from changing the bytes used after validation.
    private inline fun <T> withSnapshot(
        payload: ByteArray, sizes: IntRange, use: (ByteArray) -> T
    ): T {
        require(payload.size in sizes) { "Invalid identity length" }
        val snapshot = payload.copyOf()
        try { return use(snapshot) } finally { snapshot.fill(0) }
    }

    /** If supplied, expected generations are compared with the freshly
     * validated snapshot before any lookup or protocol signing. */
    fun advertisement(payload: ByteArray, signingKid: String?,
                      expectedGenerations: List<PublicIdentity>? = null): String? =
        withSnapshot(payload, SIZE..SIZE) { snapshot ->
            val public = metadata(snapshot)
            checkExpected(listOf(public), expectedGenerations)
            if (signingKid != null && signingKid != public.signingKid) null
            else Advertisement.create(signingKeyAt(snapshot, 0, public), listOf(public.exchange))
        }

    /** Internal validated key handle; never expose through repository or UI. */
    internal fun signingKey(payload: ByteArray): KeyPair =
        withSnapshot(payload, SIZE..SIZE) { snapshot ->
            signingKeyAt(snapshot, 0, metadata(snapshot))
        }

    // Private helpers are reachable only after full validation of the owned
    // snapshot within this object. No persistent validation or key cache.
    private fun signingKeyAt(payload: ByteArray, offset: Int, public: PublicIdentity): KeyPair {
        val scalar = payload.copyOfRange(offset, offset + FIELD)
        try {
            val privateKey = KeyFactory.getInstance("EC").generatePrivate(
                ECPrivateKeySpec(P521.unsigned(scalar), P521.javaParams)
            )
            return KeyPair(public.signing.toJava(), privateKey)
        } finally { scalar.fill(0) }
    }

    private fun recoverAt(payload: ByteArray, offset: Int, request: PublicJwk): PublicJwk {
        val scalar = payload.copyOfRange(offset + PAIR, offset + PAIR + FIELD)
        try { return OpenSslEcmrCandidate.recover(scalar, request) }
        finally { scalar.fill(0) }
    }

    fun recover(payload: ByteArray, exchangeKid: String, request: PublicJwk,
                expectedGenerations: List<PublicIdentity>? = null): PublicJwk? =
        withSnapshot(payload, SIZE..SIZE) { snapshot ->
            val public = metadata(snapshot)
            checkExpected(listOf(public), expectedGenerations)
            if (exchangeKid != public.exchangeKid) null else recoverAt(snapshot, 0, request)
        }

    // These entrypoints validate every generation and cross-generation key
    // uniqueness before lookup, including unknown kids and retained keys.
    // The private operation helpers cannot be invoked by the repository.
    private fun checkExpected(actual: List<PublicIdentity>, expected: List<PublicIdentity>?) {
        require(expected == null || actual == expected) { "Identity changed" }
    }

    internal fun keyringAdvertisement(payload: ByteArray, signingKid: String?,
                                      expectedGenerations: List<PublicIdentity>?): String? =
        withSnapshot(payload, IdentityKeyring.MIN_SIZE..IdentityKeyring.MAX_SIZE) { snapshot ->
            val public = IdentityKeyring.metadata(snapshot)
            checkExpected(public.generations, expectedGenerations)
            val index = if (signingKid == null) 0 else
                public.generations.indexOfFirst { it.signingKid == signingKid }
            if (index < 0) return@withSnapshot null
            val signer = signingKeyAt(snapshot, IdentityKeyring.HEADER, public.active)
            if (index == 0) Advertisement.create(signer, listOf(public.active.exchange))
            else Advertisement.create(signer, listOf(public.active.exchange),
                signingKeyAt(snapshot, IdentityKeyring.HEADER + index * SIZE, public.generations[index]))
        }

    internal fun keyringRecover(payload: ByteArray, exchangeKid: String, request: PublicJwk,
                               expectedGenerations: List<PublicIdentity>?): PublicJwk? =
        withSnapshot(payload, IdentityKeyring.MIN_SIZE..IdentityKeyring.MAX_SIZE) { snapshot ->
            val public = IdentityKeyring.metadata(snapshot)
            checkExpected(public.generations, expectedGenerations)
            val index = public.generations.indexOfFirst { it.exchangeKid == exchangeKid }
            if (index < 0) null
            else recoverAt(snapshot, IdentityKeyring.HEADER + index * SIZE, request)
        }
}
