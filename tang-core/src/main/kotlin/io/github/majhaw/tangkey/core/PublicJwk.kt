// SPDX-License-Identifier: GPL-3.0-only
package io.github.majhaw.tangkey.core

import com.fasterxml.jackson.core.JsonFactory
import com.fasterxml.jackson.core.JsonToken
import com.fasterxml.jackson.core.StreamReadConstraints
import com.fasterxml.jackson.core.StreamReadFeature
import java.nio.ByteBuffer
import java.nio.charset.CodingErrorAction
import java.security.MessageDigest
import java.security.interfaces.ECPublicKey

/** Validated, immutable P-521 public coordinates; no private fields. */
class PublicJwk private constructor(val x: String, val y: String) {
    init {
        val xBytes = P521.decodeCoordinate(x)
        try {
            val yBytes = P521.decodeCoordinate(y)
            try { P521.validate(xBytes, yBytes) } finally { yBytes.fill(0) }
        } finally { xBytes.fill(0) }
    }

    fun canonicalJson(): String = """{"crv":"P-521","kty":"EC","x":"$x","y":"$y"}"""
    fun thumbprint(): String = P521.encode(MessageDigest.getInstance("SHA-256").digest(canonicalJson().toByteArray(Charsets.UTF_8)))

    fun exchangeJson(): String = canonicalJson().dropLast(1) + ""","alg":"ECMR","key_ops":["deriveKey"]}"""
    fun signingJson(): String = canonicalJson().dropLast(1) + ""","alg":"ES512","key_ops":["verify"]}"""

    internal fun uncompressed(): ByteArray = byteArrayOf(4) + P521.decodeCoordinate(x) + P521.decodeCoordinate(y)
    internal fun toJava(): ECPublicKey = P521.toJava(x, y)

    override fun equals(other: Any?): Boolean = other is PublicJwk && x == other.x && y == other.y
    override fun hashCode(): Int = 31 * x.hashCode() + y.hashCode()

    companion object {
        const val MAX_RECOVERY_BYTES = 4096
        private val parserFactory = JsonFactory.builder()
            .enable(StreamReadFeature.STRICT_DUPLICATE_DETECTION)
            .streamReadConstraints(StreamReadConstraints.builder().maxNestingDepth(4).maxStringLength(256).maxNameLength(32).build())
            .build()

        fun fromCoordinates(x: String, y: String): PublicJwk = PublicJwk(x, y)

        fun fromJava(key: ECPublicKey): PublicJwk {
            require(P521.matches(key.params)) { "Wrong EC curve" }
            return PublicJwk(P521.encode(P521.fixed(key.w.affineX)), P521.encode(P521.fixed(key.w.affineY)))
        }

        internal fun fromUncompressed(bytes: ByteArray): PublicJwk {
            require(bytes.size == 133 && bytes[0] == 4.toByte())
            val xBytes = bytes.copyOfRange(1, 67)
            try {
                val yBytes = bytes.copyOfRange(67, 133)
                try { return PublicJwk(P521.encode(xBytes), P521.encode(yBytes)) }
                finally { yBytes.fill(0) }
            } finally { xBytes.fill(0) }
        }

        /** Strict recovery profile; intentionally rejects unknown fields and private material. */
        fun parseRecovery(bytes: ByteArray): PublicJwk {
            require(bytes.size in 1..MAX_RECOVERY_BYTES) { "Invalid JWK size" }
            try {
                val json = Charsets.UTF_8.newDecoder()
                    .onMalformedInput(CodingErrorAction.REPORT)
                    .onUnmappableCharacter(CodingErrorAction.REPORT)
                    .decode(ByteBuffer.wrap(bytes)).toString()
                val fields = mutableMapOf<String, String>()
                parserFactory.createParser(json).use { p ->
                    require(p.nextToken() == JsonToken.START_OBJECT)
                    while (p.nextToken() != JsonToken.END_OBJECT) {
                        require(p.currentToken() == JsonToken.FIELD_NAME)
                        val name = p.currentName()
                        val token = p.nextToken()
                        when (name) {
                            "kty", "crv", "x", "y", "alg" -> {
                                require(token == JsonToken.VALUE_STRING)
                                fields[name] = p.text
                            }
                            "key_ops" -> {
                                require(token == JsonToken.START_ARRAY)
                                require(p.nextToken() == JsonToken.VALUE_STRING && p.text == "deriveKey")
                                require(p.nextToken() == JsonToken.END_ARRAY)
                            }
                            else -> throw IllegalArgumentException("Unsupported recovery JWK member")
                        }
                    }
                    require(p.nextToken() == null) { "Trailing JSON" }
                }
                require(fields["kty"] == "EC" && fields["crv"] == "P-521") { "Unsupported key type or curve" }
                require(fields["alg"] == null || fields["alg"] == "ECMR") { "Unsupported algorithm" }
                return PublicJwk(requireNotNull(fields["x"]), requireNotNull(fields["y"]))
            } catch (_: java.io.IOException) {
                // Do not propagate parser errors that may contain untrusted input.
                throw IllegalArgumentException("Invalid recovery JWK")
            }
        }
    }
}
