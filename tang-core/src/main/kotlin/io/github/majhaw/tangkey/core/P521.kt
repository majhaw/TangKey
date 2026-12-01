// SPDX-License-Identifier: GPL-3.0-only
package io.github.majhaw.tangkey.core

import java.math.BigInteger
import java.security.KeyFactory
import java.security.KeyPair
import java.security.KeyPairGenerator
import java.security.SecureRandom
import java.security.interfaces.ECPublicKey
import java.security.spec.ECGenParameterSpec
import java.security.spec.ECParameterSpec
import java.security.spec.ECPoint
import java.security.spec.ECPublicKeySpec
import java.security.AlgorithmParameters
import java.util.Base64
import org.bouncycastle.crypto.ec.CustomNamedCurves

internal object P521 {
    const val SIZE = 66
    val domain = requireNotNull(CustomNamedCurves.getByName("secp521r1"))
    val order: BigInteger = domain.n
    val javaParams: ECParameterSpec by lazy {
        AlgorithmParameters.getInstance("EC").apply {
            init(ECGenParameterSpec("secp521r1"))
        }.getParameterSpec(ECParameterSpec::class.java)
    }

    fun encode(bytes: ByteArray): String = Base64.getUrlEncoder().withoutPadding().encodeToString(bytes)

    fun decodeCoordinate(value: String): ByteArray {
        require(value.length == 88 && value.all { it in 'A'..'Z' || it in 'a'..'z' || it in '0'..'9' || it == '-' || it == '_' }) {
            "Invalid coordinate encoding"
        }
        val bytes = Base64.getUrlDecoder().decode(value)
        require(bytes.size == SIZE && encode(bytes) == value) { "Noncanonical coordinate" }
        return bytes
    }

    fun unsigned(bytes: ByteArray): BigInteger = BigInteger(1, bytes)

    fun fixed(value: BigInteger): ByteArray {
        require(value.signum() >= 0 && value.bitLength() <= 521)
        val bytes = value.toByteArray()
        try {
            val offset = if (bytes.size > SIZE) 1 else 0
            require(bytes.size - offset <= SIZE)
            return ByteArray(SIZE).also {
                bytes.copyInto(it, SIZE - (bytes.size - offset), offset)
            }
        } finally { bytes.fill(0) }
    }

    fun validate(x: ByteArray, y: ByteArray) {
        require(x.size == SIZE && y.size == SIZE)
        val xx = unsigned(x)
        val yy = unsigned(y)
        require(domain.curve.isValidFieldElement(xx) && domain.curve.isValidFieldElement(yy)) { "Coordinate out of range" }
        val point = domain.curve.validatePoint(xx, yy)
        require(!point.isInfinity && point.isValid) { "Invalid P-521 point" }
    }

    fun matches(params: ECParameterSpec): Boolean =
        params.curve == javaParams.curve && params.generator == javaParams.generator &&
            params.order == javaParams.order && params.cofactor == javaParams.cofactor

    fun generate(): KeyPair = KeyPairGenerator.getInstance("EC").apply {
        initialize(ECGenParameterSpec("secp521r1"), SecureRandom())
    }.generateKeyPair()

    fun toJava(x: String, y: String): ECPublicKey =
        KeyFactory.getInstance("EC").generatePublic(
            ECPublicKeySpec(ECPoint(unsigned(decodeCoordinate(x)), unsigned(decodeCoordinate(y))), javaParams)
        ) as ECPublicKey
}
