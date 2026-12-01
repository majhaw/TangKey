// SPDX-License-Identifier: GPL-3.0-only
package io.github.majhaw.tangkey

import io.github.majhaw.tangkey.core.Es512
import io.github.majhaw.tangkey.core.OpenSslEcmrCandidate
import io.github.majhaw.tangkey.core.PublicJwk
import java.math.BigInteger
import java.security.spec.ECFieldFp
import java.util.Base64
import java.security.interfaces.ECPrivateKey
import java.security.interfaces.ECPublicKey
import org.junit.Assert.*
import org.junit.Test

/** Debug-only runtime smoke tests. All generated keys and scalars are test-only. */
class NativeCryptoTest {
    @Test fun bundledProviderVersion() {
        assertTrue(OpenSslEcmrCandidate.providerVersion().startsWith("OpenSSL 4.1.1 "))
    }

    @Test fun signingAndPublicKeyValidation() {
        val pair = Es512.generateSigningKey()
        val public = PublicJwk.fromJava(pair.public as ECPublicKey)
        val message = "Android provider qualification".toByteArray()
        val signature = Es512.sign(pair.private as ECPrivateKey, message)
        assertEquals(132, signature.size)
        assertTrue(Es512.verify(public, message, signature))
        assertFalse(Es512.verify(public, byteArrayOf(0), signature))
        assertEquals(public, PublicJwk.parseRecovery(public.exchangeJson().toByteArray()))
    }

    @Test fun nativeRecoveryAndGroupConsistency() {
        val public = PublicJwk.fromJava(Es512.generateSigningKey().public as ECPublicKey)
        val one = ByteArray(66).also { it[65] = 1 }
        val two = ByteArray(66).also { it[65] = 2 }
        val four = ByteArray(66).also { it[65] = 4 }
        try {
            assertEquals(public, OpenSslEcmrCandidate.recover(one, public))
            val doubled = OpenSslEcmrCandidate.recover(two, public)
            assertNotEquals(public, doubled)
            assertEquals(OpenSslEcmrCandidate.recover(four, public), OpenSslEcmrCandidate.recover(two, doubled))
        } finally {
            one.fill(0); two.fill(0); four.fill(0)
        }
    }

    /** Test-only group boundary: (n-1)P = -P, n and n+1 must be rejected,
     * never reduced modulo n by the wrapper. This is not a timing test. */
    @Test fun exactScalarOrderBoundary() {
        val key = Es512.generateSigningKey().public as ECPublicKey
        val point = PublicJwk.fromJava(key)
        val order = key.params.order
        val prime = (key.params.curve.field as ECFieldFp).p
        fun fixed(value: BigInteger): ByteArray {
            val raw = value.toByteArray()
            val offset = if (raw.size > 66) raw.size - 66 else 0
            return ByteArray(66).also { raw.copyInto(it, 66 - (raw.size - offset), offset) }
        }
        val yNeg = Base64.getUrlEncoder().withoutPadding().encodeToString(
            fixed(prime.subtract(key.w.affineY).mod(prime)))
        val last = fixed(order.subtract(BigInteger.ONE))
        val exact = fixed(order)
        val above = fixed(order.add(BigInteger.ONE))
        val oversized = ByteArray(66) { 0xff.toByte() }
        try {
            assertEquals(PublicJwk.fromCoordinates(point.x, yNeg),
                OpenSslEcmrCandidate.recover(last, point))
            for (invalid in listOf(exact, above, oversized))
                assertThrows(IllegalArgumentException::class.java) {
                    OpenSslEcmrCandidate.recover(invalid, point)
                }
        } finally { last.fill(0); exact.fill(0); above.fill(0); oversized.fill(0) }
    }

    @Test fun syntheticScalarsAcrossWordBoundariesPreserveGroupRelation() {
        val key = Es512.generateSigningKey().public as ECPublicKey
        val point = PublicJwk.fromJava(key)
        val prime = (key.params.curve.field as ECFieldFp).p
        val one = BigInteger.ONE
        fun fixed(value: BigInteger): ByteArray {
            val raw = value.toByteArray()
            val offset = if (raw.size > 66) raw.size - 66 else 0
            return ByteArray(66).also { raw.copyInto(it, 66 - (raw.size - offset), offset) }
        }
        for (bit in listOf(0, 7, 8, 31, 32, 63, 64, 127, 128, 255, 256, 511, 512, 519, 520)) {
            val value = one.shiftLeft(bit)
            val a = fixed(value)
            val b = fixed(key.params.order.subtract(value))
            try {
                val result = OpenSslEcmrCandidate.recover(a, point)
                val inverse = OpenSslEcmrCandidate.recover(b, point)
                assertEquals(result.x, inverse.x)
                val y = BigInteger(1, Base64.getUrlDecoder().decode(result.y))
                val neg = Base64.getUrlEncoder().withoutPadding().encodeToString(fixed(prime.subtract(y).mod(prime)))
                assertEquals(neg, inverse.y)
            } finally { a.fill(0); b.fill(0) }
        }
    }

    @Test fun integratedSyntheticQualification() {
        val report = CryptoQualification.run(java.util.concurrent.atomic.AtomicBoolean(false), 1, 8)
        assertTrue(report, report.startsWith("Crypto qualification: PASS (functional)"))
        assertTrue(report.contains("Round 1 fixed: n=8 "))
        assertTrue(report.contains("Round 1 random: n=8 "))
        assertTrue(report.contains("Not proof of constant time"))
    }

    @Test fun integratedQualificationRefusesBusyOrCancelled() {
        val lease = requireNotNull(io.github.majhaw.tangkey.security.RecoveryServiceInterlock.reserve())
        try {
            assertTrue(CryptoQualification.run(java.util.concurrent.atomic.AtomicBoolean(false), 1, 8).startsWith("Crypto qualification: BUSY"))
            assertEquals("Crypto qualification: CANCELLED",
                CryptoQualification.run(java.util.concurrent.atomic.AtomicBoolean(true), 1, 8))
        } finally { lease.close() }
        val again = requireNotNull(io.github.majhaw.tangkey.security.RecoveryServiceInterlock.reserve())
        again.close()
    }

    @Test fun invalidScalarFailsClosed() {
        val public = PublicJwk.fromJava(Es512.generateSigningKey().public as ECPublicKey)
        assertThrows(IllegalArgumentException::class.java) {
            OpenSslEcmrCandidate.recover(ByteArray(66), public)
        }
        assertThrows(IllegalArgumentException::class.java) {
            OpenSslEcmrCandidate.recover(ByteArray(65), public)
        }
    }
}
