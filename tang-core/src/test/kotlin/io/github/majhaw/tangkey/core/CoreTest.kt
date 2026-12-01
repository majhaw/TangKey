// SPDX-License-Identifier: GPL-3.0-only
package io.github.majhaw.tangkey.core

import java.math.BigInteger
import java.nio.file.Files
import java.nio.file.Path
import java.security.interfaces.ECPrivateKey
import java.security.interfaces.ECPublicKey
import java.util.concurrent.TimeUnit
import org.junit.jupiter.api.Assertions.*
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir

class CoreTest {
    @TempDir lateinit var tmp: Path

    private fun generator(): PublicJwk = PublicJwk.fromCoordinates(
        P521.encode(P521.fixed(P521.domain.g.affineXCoord.toBigInteger())),
        P521.encode(P521.fixed(P521.domain.g.affineYCoord.toBigInteger()))
    )
    private fun fresh() = PublicJwk.fromJava(P521.generate().public as ECPublicKey)
    private fun parse(json: String) = PublicJwk.parseRecovery(json.toByteArray(Charsets.UTF_8))
    private fun write(name: String, content: String): String = Files.writeString(tmp.resolve(name), content).toString()

    private fun jose(vararg args: String): String {
        val out = Files.createTempFile(tmp, "jose-output", ".txt")
        val err = Files.createTempFile(tmp, "jose-error", ".txt")
        val p = ProcessBuilder(listOf("jose") + args).redirectOutput(out.toFile()).redirectError(err.toFile()).start()
        try {
            assertTrue(p.waitFor(15, TimeUnit.SECONDS), "JOSE timed out")
            assertEquals(0, p.exitValue(), "Reference JOSE command failed")
            return Files.readString(out).trim()
        } finally {
            if (p.isAlive) p.destroyForcibly()
        }
    }

    @Test fun canonicalThumbprintMatchesJose() {
        val key = generator()
        assertEquals(43, key.thumbprint().length)
        assertEquals(jose("jwk", "thp", "-i", write("pub.json", key.exchangeJson()), "-a", "S256"), key.thumbprint())
    }

    @Test fun roundTripAndMetadata() {
        val key = fresh()
        assertEquals(key, parse(key.canonicalJson()))
        assertEquals(key, parse(key.exchangeJson()))
        assertEquals(key, PublicJwk.fromUncompressed(key.uncompressed()))
    }

    @Test fun ownedRecoveryOutputClearedOnSuccessAndRefusal() {
        val key = generator()
        val valid = key.uncompressed()
        assertEquals(key, consumeRecoveredPoint(valid))
        assertTrue(valid.all { it == 0.toByte() })
        val invalid = ByteArray(133) { 0xff.toByte() }.also { it[0] = 4 }
        assertThrows(IllegalArgumentException::class.java) { consumeRecoveredPoint(invalid) }
        assertTrue(invalid.all { it == 0.toByte() })
        val short = byteArrayOf(4, 1)
        assertThrows(IllegalArgumentException::class.java) { consumeRecoveredPoint(short) }
        assertTrue(short.all { it == 0.toByte() })
    }

    @Test fun rejectPrivateAndUnknownFields() {
        val json = generator().canonicalJson()
        for (suffix in listOf(""","d":"secret"}""", ""","kid":"anything"}""", ""","use":"enc"}""")) {
            assertThrows(IllegalArgumentException::class.java) { parse(json.dropLast(1) + suffix) }
        }
    }

    @Test fun rejectDuplicatesAndTrailingInput() {
        val json = generator().canonicalJson()
        assertThrows(IllegalArgumentException::class.java) { parse(json.dropLast(1) + ""","kty":"EC"}""") }
        assertThrows(IllegalArgumentException::class.java) { parse("$json {}") }
        assertThrows(IllegalArgumentException::class.java) { parse(json.dropLast(1)) }
    }

    @Test fun rejectWrongCurveAlgorithmAndPermissions() {
        val json = generator().exchangeJson()
        for (bad in listOf(json.replace("P-521","P-256"), json.replace("ECMR","ES512"), json.replace("deriveKey","sign"), json.replace("[\"deriveKey\"]","[\"deriveKey\",\"sign\"]"))) {
            assertThrows(IllegalArgumentException::class.java) { parse(bad) }
        }
    }

    @Test fun rejectOutOfRangeAndOffCurve() {
        val zero = P521.encode(ByteArray(66))
        val outside = P521.encode(ByteArray(66) { 0xff.toByte() })
        assertThrows(IllegalArgumentException::class.java) { PublicJwk.fromCoordinates(zero, zero) }
        assertThrows(IllegalArgumentException::class.java) { PublicJwk.fromCoordinates(outside, generator().y) }
        assertThrows(IllegalArgumentException::class.java) { PublicJwk.fromCoordinates(generator().x + "=", generator().y) }
    }

    @Test fun rejectMalformedUtf8AndOversize() {
        assertThrows(IllegalArgumentException::class.java) { PublicJwk.parseRecovery(ByteArray(4097)) }
        assertThrows(IllegalArgumentException::class.java) { PublicJwk.parseRecovery(byteArrayOf(0xc0.toByte(),0x80.toByte())) }
    }

    @Test fun es512RoundTripAndTamper() {
        val key = Es512.generateSigningKey()
        val public = PublicJwk.fromJava(key.public as ECPublicKey)
        val message = "test advertisement".toByteArray()
        val sig = Es512.sign(key.private as ECPrivateKey, message)
        assertEquals(132, sig.size)
        assertTrue(Es512.verify(public, message, sig))
        assertFalse(Es512.verify(public, "tampered".toByteArray(), sig))
        assertFalse(Es512.verify(public, message, ByteArray(132)))
        assertFalse(Es512.verify(public, message, sig.copyOf(131)))
    }

    @Test fun advertisementVerifiesWithReferenceJose() {
        val signing = Es512.generateSigningKey()
        val signingPublic = PublicJwk.fromJava(signing.public as ECPublicKey)
        val exchange = fresh()
        val jws = Advertisement.create(signing, listOf(exchange))
        jose("jws", "ver", "-i", write("adv.json", jws), "-k", write("sig.json", signingPublic.signingJson()))
        assertFalse(jws.contains("\"d\":"))
        assertThrows(IllegalArgumentException::class.java) { Advertisement.create(signing, listOf(signingPublic)) }
    }

    @Test fun ecmrScalarOneAndInvalidScalars() {
        val key = fresh()
        val one = P521.fixed(BigInteger.ONE)
        try {
            assertEquals(key, OpenSslEcmrCandidate.recover(one, key))
            assertThrows(IllegalArgumentException::class.java) { OpenSslEcmrCandidate.recover(ByteArray(66), key) }
            assertThrows(IllegalArgumentException::class.java) { OpenSslEcmrCandidate.recover(P521.fixed(P521.order), key) }
            assertThrows(IllegalArgumentException::class.java) { OpenSslEcmrCandidate.recover(ByteArray(65), key) }
        } finally { one.fill(0) }
    }

    @Test fun syntheticScalarWidthsMatchIndependentPublicPointReference() {
        val one = BigInteger.ONE
        val values = listOf(one, P521.order.subtract(one)) +
            listOf(7, 8, 31, 32, 63, 64, 127, 128, 255, 256, 511, 512, 519, 520)
                .flatMap { bit ->
                    val value = one.shiftLeft(bit)
                    listOf(value.subtract(one), value, value.add(one))
                }
        for (value in values) {
            // Public, synthetic scalars only. BC multiplication is a test
            // reference, not a production private-scalar implementation.
            val expected = P521.domain.g.multiply(value).normalize()
            val expectedJwk = PublicJwk.fromCoordinates(
                P521.encode(P521.fixed(expected.affineXCoord.toBigInteger())),
                P521.encode(P521.fixed(expected.affineYCoord.toBigInteger())))
            val scalar = P521.fixed(value)
            try { assertEquals(expectedJwk, OpenSslEcmrCandidate.recover(scalar, generator())) }
            finally { scalar.fill(0) }
        }
    }

    @Test fun ecmrMatchesReferenceJoseForGeneratedKeys() {
        repeat(4) { i ->
            val local = P521.generate()
            val localPublic = PublicJwk.fromJava(local.public as ECPublicKey)
            val peer = fresh()
            val scalar = P521.fixed((local.private as ECPrivateKey).s)
            try {
                // Test-only, ephemeral fixture; never a production key.
                val privateJson = localPublic.exchangeJson().dropLast(1) + ""","d":"${P521.encode(scalar)}"}"""
                val expected = jose("jwk", "exc", "-i", """{"alg":"ECMR"}""",
                    "-l", write("ephemeral-$i.json", privateJson), "-r", write("peer-$i.json", peer.exchangeJson()))
                assertEquals(parse(expected), OpenSslEcmrCandidate.recover(scalar, peer))
            } finally { scalar.fill(0) }
        }
    }
}
