// SPDX-License-Identifier: GPL-3.0-only
package io.github.majhaw.tangkey.security

import io.github.majhaw.tangkey.core.IdentityKeyring
import io.github.majhaw.tangkey.core.IdentityMaterial
import java.security.SecureRandom
import javax.crypto.Cipher
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.SecretKeySpec

/** Caller owns the random recovery credential and clears it after use.
 * Retain the encrypted archive and credential separately. No passwords.
 */
internal class EncryptedIdentityBackup(
    val envelope: ByteArray,
    val credential: ByteArray
) : AutoCloseable {
    override fun close() { credential.fill(0) }
}

internal object IdentityBackup {
    private val MAGIC_V1 = byteArrayOf(0x54, 0x4b, 0x42, 1)
    private val MAGIC_V2 = byteArrayOf(0x54, 0x4b, 0x42, 2)
    private val DOMAIN_V1 = "TangKey identity backup v1".toByteArray(Charsets.US_ASCII)
    private val DOMAIN_V2 = "TangKey keyring backup v2".toByteArray(Charsets.US_ASCII)
    private const val IV_SIZE = 12
    private const val TAG_SIZE = 16
    private const val OVERHEAD = 4 + IV_SIZE + TAG_SIZE
    const val CREDENTIAL_SIZE = 32
    const val ENVELOPE_SIZE = OVERHEAD + IdentityMaterial.SIZE
    const val MAX_ENVELOPE_SIZE = OVERHEAD + IdentityKeyring.MAX_SIZE

    /** Structural check only; authenticity requires the independent credential. */
    fun hasSupportedEnvelopeShape(envelope: ByteArray): Boolean {
        if (envelope.size < MAGIC_V1.size || envelope.size > MAX_ENVELOPE_SIZE) return false
        val header = envelope.copyOfRange(0, MAGIC_V1.size)
        if (header.contentEquals(MAGIC_V1)) return envelope.size == ENVELOPE_SIZE
        if (!header.contentEquals(MAGIC_V2)) return false
        val size = envelope.size - OVERHEAD
        return size in IdentityKeyring.MIN_SIZE..IdentityKeyring.MAX_SIZE &&
            (size - IdentityKeyring.MIN_SIZE) % IdentityMaterial.SIZE == 0
    }

    fun isKeyringEnvelope(envelope: ByteArray): Boolean =
        envelope.size >= MAGIC_V2.size && envelope.copyOfRange(0, MAGIC_V2.size).contentEquals(MAGIC_V2)

    fun seal(payload: ByteArray): EncryptedIdentityBackup {
        IdentityMaterial.metadata(payload)
        return sealValidated(payload, MAGIC_V1, DOMAIN_V1)
    }

    fun sealKeyring(payload: ByteArray): EncryptedIdentityBackup {
        IdentityKeyring.metadata(payload)
        return sealValidated(payload, MAGIC_V2, DOMAIN_V2)
    }

    private fun sealValidated(payload: ByteArray, magic: ByteArray, domain: ByteArray): EncryptedIdentityBackup {
        val random = SecureRandom()
        val credential = ByteArray(CREDENTIAL_SIZE)
        try {
            random.nextBytes(credential)
            val iv = ByteArray(IV_SIZE).also { random.nextBytes(it) }
            val cipher = Cipher.getInstance("AES/GCM/NoPadding")
            cipher.init(Cipher.ENCRYPT_MODE, SecretKeySpec(credential, "AES"), GCMParameterSpec(128, iv))
            cipher.updateAAD(domain)
            cipher.updateAAD(magic)
            val envelope = magic + iv + cipher.doFinal(payload)
            check(envelope.size == OVERHEAD + payload.size)
            return EncryptedIdentityBackup(envelope, credential)
        } catch (e: Throwable) {
            credential.fill(0)
            throw e
        }
    }

    fun open(envelope: ByteArray, credential: ByteArray): ByteArray {
        require(envelope.size == ENVELOPE_SIZE)
        return openValidated(envelope, credential, MAGIC_V1, DOMAIN_V1) { IdentityMaterial.metadata(it) }
    }

    fun openKeyring(envelope: ByteArray, credential: ByteArray): ByteArray {
        val size = envelope.size - OVERHEAD
        require(size in IdentityKeyring.MIN_SIZE..IdentityKeyring.MAX_SIZE &&
            (size - IdentityKeyring.MIN_SIZE) % IdentityMaterial.SIZE == 0)
        return openValidated(envelope, credential, MAGIC_V2, DOMAIN_V2) { IdentityKeyring.metadata(it) }
    }

    /** Authenticates and validates all pairs before returning caller-owned plaintext. */
    private fun openValidated(envelope: ByteArray, credential: ByteArray, magic: ByteArray,
                              domain: ByteArray, validate: (ByteArray) -> Unit): ByteArray {
        require(credential.size == CREDENTIAL_SIZE)
        require(envelope.copyOfRange(0, magic.size).contentEquals(magic))
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.DECRYPT_MODE, SecretKeySpec(credential, "AES"),
            GCMParameterSpec(128, envelope.copyOfRange(magic.size, magic.size + IV_SIZE)))
        cipher.updateAAD(domain)
        cipher.updateAAD(magic)
        val payload = cipher.doFinal(envelope, magic.size + IV_SIZE, envelope.size - magic.size - IV_SIZE)
        try {
            check(payload.size == envelope.size - OVERHEAD)
            validate(payload)
            return payload
        } catch (e: Throwable) {
            payload.fill(0)
            throw e
        }
    }
}
