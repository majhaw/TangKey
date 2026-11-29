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
        val signing = publicAt(payload, 0)
        val exchange = publicAt(payload, PAIR)
        require(signing != exchange) { "Key roles must differ" }
        checkPair(payload, 0, signing)
        checkPair(payload, PAIR, exchange)
        return PublicIdentity(signing, exchange)
    }

    fun advertisement(payload: ByteArray, signingKid: String?): String? {
        val public = metadata(payload)
        if (signingKid != null && signingKid != public.signingKid) return null
        return Advertisement.create(signingKey(payload), listOf(public.exchange))
    }

    /** Internal validated key handle; never expose through repository or UI. */
    internal fun signingKey(payload: ByteArray): KeyPair {
        val public = metadata(payload)
        val scalar = payload.copyOfRange(0, FIELD)
        try {
            val privateKey = KeyFactory.getInstance("EC").generatePrivate(
                ECPrivateKeySpec(P521.unsigned(scalar), P521.javaParams)
            )
            return KeyPair(public.signing.toJava(), privateKey)
        } finally { scalar.fill(0) }
    }

    fun recover(payload: ByteArray, exchangeKid: String, request: PublicJwk): PublicJwk? {
        val public = metadata(payload)
        if (exchangeKid != public.exchangeKid) return null
        val scalar = payload.copyOfRange(PAIR, PAIR + FIELD)
        try {
            return OpenSslEcmrCandidate.recover(scalar, request)
        } finally { scalar.fill(0) }
    }
}
