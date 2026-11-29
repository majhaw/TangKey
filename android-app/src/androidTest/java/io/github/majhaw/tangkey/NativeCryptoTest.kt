// SPDX-License-Identifier: GPL-3.0-only
package io.github.majhaw.tangkey

import io.github.majhaw.tangkey.core.Es512
import io.github.majhaw.tangkey.core.OpenSslEcmrCandidate
import io.github.majhaw.tangkey.core.PublicJwk
import java.security.interfaces.ECPrivateKey
import java.security.interfaces.ECPublicKey
import org.junit.Assert.*
import org.junit.Test

/** Debug-only runtime smoke tests. All generated keys and scalars are test-only. */
class NativeCryptoTest {
    @Test fun bundledProviderVersion() {
        assertTrue(OpenSslEcmrCandidate.providerVersion().startsWith("OpenSSL 4.1.0 "))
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
