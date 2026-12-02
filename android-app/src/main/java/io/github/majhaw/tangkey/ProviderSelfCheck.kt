// SPDX-License-Identifier: GPL-3.0-only
package io.github.majhaw.tangkey

import android.os.Build
import android.os.Process
import io.github.majhaw.tangkey.core.Es512
import io.github.majhaw.tangkey.core.OpenSslEcmrCandidate
import io.github.majhaw.tangkey.core.PublicJwk
import io.github.majhaw.tangkey.security.RecoveryServiceInterlock
import java.math.BigInteger
import java.security.KeyFactory
import java.security.KeyPairGenerator
import java.security.SecureRandom
import java.security.Signature
import java.security.interfaces.ECPrivateKey
import java.security.interfaces.ECPublicKey
import java.security.spec.ECGenParameterSpec
import java.security.spec.ECPrivateKeySpec
import java.security.spec.ECFieldFp
import java.util.Base64
import java.util.concurrent.atomic.AtomicBoolean

/** Product offline provider self-check. No repository, files, real keys, or network access.
 * Holds the normal recovery reservation until the worker actually exits. */
internal object ProviderSelfCheck {
    private const val WIDTH = 66
    private const val MAX_NANOS = 60_000_000_000L
    private val one = BigInteger.ONE
    private val generator by lazy { PublicJwk.fromCoordinates(
        "AMaFjga3BATpzZ4-y2YjlbRCnGSBOQU_tSH4KK9ga009uqFLXnfv51ko_h3BJ6L_qN4zSLPBhWpCm_l-fjHC5b1m",
        "ARg5KWp4mjvABFyKX7QsfRvZmPVESVebRGgXr70XJz5mLJfucple9CZAxVC5AT-tB2E1PHCGonLCQIi-lHaf0WZQ") }
    private val doubled by lazy { PublicJwk.fromCoordinates(
        "AEM8IZAkJ35-aC_LKIFIwoJ0dAMnmxzMBjUsblUF12m-l7OyBNpu9VUHqhBKOjXFr0HPL6Nk1g_ZZ_Q-OTO6bXg9",
        "APS7jMf4bbJnAKfz7O7u0_C1xrUQfE2pd0CrIaKZBsQtu7Pjd96fJR9rk5N_qZoySPTq_L6V7cD09xvjVtZh9BsC") }

    private fun fixed(n: BigInteger): ByteArray {
        require(n.signum() >= 0 && n.bitLength() <= WIDTH * 8)
        val raw = n.toByteArray()
        try {
            val skip = if (raw.size > WIDTH) 1 else 0
            return ByteArray(WIDTH).also { raw.copyInto(it, WIDTH - raw.size + skip, skip) }
        } finally { raw.fill(0) }
    }

    private fun randomScalar(random: SecureRandom, order: BigInteger): ByteArray {
        // Bounded rejection sampling of synthetic valid scalars only.
        repeat(128) {
            val bytes = ByteArray(WIDTH)
            random.nextBytes(bytes)
            bytes[0] = (bytes[0].toInt() and 1).toByte()
            val n = BigInteger(1, bytes)
            if (n.signum() > 0 && n < order) return bytes
            bytes.fill(0)
        }
        error("Synthetic scalar sampling failed")
    }

    private fun rejectScalar(bytes: ByteArray) {
        try {
            var rejected = false
            try { OpenSslEcmrCandidate.recover(bytes, generator) }
            catch (_: IllegalArgumentException) { rejected = true }
            check(rejected)
        } finally { bytes.fill(0) }
    }

    private fun summary(values: LongArray): String {
        val sorted = values.sortedArray()
        fun q(p: Int) = sorted[(sorted.size - 1) * p / 100]
        return "n=${values.size} p10_ns=${q(10)} p50_ns=${q(50)} p90_ns=${q(90)} p99_ns=${q(99)}"
    }

    fun run(cancel: AtomicBoolean, rounds: Int = 2, samples: Int = 128): String {
        require(rounds in 1..3 && samples in 8..128)
        if (cancel.get()) return "Provider self-check: CANCELLED"
        val lease = RecoveryServiceInterlock.reserve()
            ?: return "Provider self-check: BUSY — stop Recovery first."
        val start = System.nanoTime()
        fun checkpoint() {
            if (cancel.get() || System.nanoTime() - start >= MAX_NANOS)
                throw InterruptedException()
        }
        try {
            checkpoint()
            val random = SecureRandom()
            val generation = KeyPairGenerator.getInstance("EC").apply {
                initialize(ECGenParameterSpec("secp521r1"), random)
            }
            val key = generation.generateKeyPair()
            val pub = key.public as ECPublicKey
            val order = pub.params.order
            val prime = (pub.params.curve.field as ECFieldFp).p
            val public = PublicJwk.fromJava(pub)
            val factory = KeyFactory.getInstance("EC")
            val imported = factory.generatePrivate(ECPrivateKeySpec((key.private as ECPrivateKey).s, pub.params)) as ECPrivateKey
            val message = "TangKey synthetic provider check".toByteArray()
            val signature = Signature.getInstance("SHA512withECDSA").apply {
                initSign(imported, random)
                update(message)
            }
            val signProvider = signature.provider.name
            val der = signature.sign()
            val verifier = Signature.getInstance("SHA512withECDSA").apply {
                initVerify(pub)
                update(message)
            }
            val verifyProvider = verifier.provider.name
            check(verifier.verify(der))
            val raw = Es512.sign(imported, message)
            check(raw.size == 132 && Es512.verify(public, message, raw))
            check(!Es512.verify(public, byteArrayOf(0), raw))
            check(PublicJwk.parseRecovery(public.exchangeJson().toByteArray()) == public)
            val scalarOne = fixed(one)
            val scalarTwo = fixed(BigInteger.valueOf(2))
            val last = fixed(order.subtract(one))
            try {
                check(OpenSslEcmrCandidate.recover(scalarOne, generator) == generator)
                check(OpenSslEcmrCandidate.recover(scalarTwo, generator) == doubled)
                val negY = fixed(prime.subtract(BigInteger(1, Base64.getUrlDecoder().decode(generator.y))))
                val negative = PublicJwk.fromCoordinates(generator.x, Base64.getUrlEncoder().withoutPadding().encodeToString(negY))
                check(OpenSslEcmrCandidate.recover(last, generator) == negative)
            } finally { scalarOne.fill(0); scalarTwo.fill(0); last.fill(0) }
            rejectScalar(ByteArray(WIDTH))
            rejectScalar(ByteArray(WIDTH - 1))
            rejectScalar(fixed(order))
            rejectScalar(fixed(order.add(one)))
            rejectScalar(ByteArray(WIDTH) { 0xff.toByte() })
            checkpoint()
            val result = buildString {
                appendLine("Provider self-check: PASS (functional)")
                appendLine("Android API: ${Build.VERSION.SDK_INT}")
                appendLine("Process architecture: ${System.getProperty("os.arch") ?: "unknown"}; 64bit=${Process.is64Bit()}")
                appendLine("OpenSSL: ${OpenSslEcmrCandidate.providerVersion()}")
                appendLine("JCA probe: keygen=${generation.provider.name} keyfactory=${factory.provider.name} sign=$signProvider verify=$verifyProvider")
                appendLine("P-521 full-point vectors, scalar boundaries, ES512 and JWK: PASS")
                appendLine("Timing: complete Kotlin/JNI recovery wrapper; fixed vs random and 256/520-bit synthetic valid scalars; exploratory only.")
                val fixedScalar = randomScalar(random, order)
                try {
                    repeat(16) {
                        checkpoint()
                        OpenSslEcmrCandidate.recover(fixedScalar, generator)
                    }
                    repeat(rounds) { round ->
                        checkpoint()
                        val inputs = ArrayList<ByteArray>(samples)
                        try {
                            repeat(samples) { inputs.add(randomScalar(random, order)) }
                            val fixedTimes = LongArray(samples)
                            val randomTimes = LongArray(samples)
                            fun measure(scalar: ByteArray): Long {
                                checkpoint()
                                val begin = System.nanoTime()
                                OpenSslEcmrCandidate.recover(scalar, generator)
                                return (System.nanoTime() - begin).coerceAtLeast(0)
                            }
                            for (i in 0 until samples) {
                                if (random.nextBoolean()) {
                                    fixedTimes[i] = measure(fixedScalar)
                                    randomTimes[i] = measure(inputs[i])
                                } else {
                                    randomTimes[i] = measure(inputs[i])
                                    fixedTimes[i] = measure(fixedScalar)
                                }
                            }
                            appendLine("Round ${round + 1} fixed: ${summary(fixedTimes)}")
                            appendLine("Round ${round + 1} random: ${summary(randomTimes)}")
                            // Public-width input is always 66 bytes. These deliberately
                            // extreme synthetic scalar widths probe surrounding import and
                            // comparison work, not the distribution of deployed keys.
                            val widthSamples = minOf(samples, 64)
                            val shortTimes = LongArray(widthSamples)
                            val wideTimes = LongArray(widthSamples)
                            val paired = LongArray(widthSamples)
                            repeat(widthSamples) { i ->
                                checkpoint()
                                val short = fixed(BigInteger(256, random).setBit(255))
                                val wide = fixed(BigInteger(520, random).setBit(519))
                                try {
                                    if (random.nextBoolean()) {
                                        shortTimes[i] = measure(short)
                                        wideTimes[i] = measure(wide)
                                    } else {
                                        wideTimes[i] = measure(wide)
                                        shortTimes[i] = measure(short)
                                    }
                                    paired[i] = wideTimes[i] - shortTimes[i]
                                } finally { short.fill(0); wide.fill(0) }
                            }
                            appendLine("Round ${round + 1} 256-bit: ${summary(shortTimes)}")
                            appendLine("Round ${round + 1} 520-bit: ${summary(wideTimes)}")
                            appendLine("Round ${round + 1} paired wide-minus-short: ${summary(paired)}")
                        } finally { inputs.forEach { it.fill(0) } }
                    }
                } finally { fixedScalar.fill(0) }
                append("Not proof of constant time. No identity data used.")
            }
            checkpoint()
            return result
        } catch (_: InterruptedException) {
            return if (cancel.get()) "Provider self-check: CANCELLED" else "Provider self-check: INCONCLUSIVE — time limit"
        } catch (_: Exception) {
            return "Provider self-check: FAIL — provider or functional check"
        } catch (_: LinkageError) {
            return "Provider self-check: FAIL — native provider unavailable"
        } finally { lease.close() }
    }
}
