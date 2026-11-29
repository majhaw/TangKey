// SPDX-License-Identifier: GPL-3.0-only
package io.github.majhaw.tangkey.security

import io.github.majhaw.tangkey.core.IdentityMaterial
import java.security.SecureRandom
import javax.crypto.Cipher
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.SecretKeySpec

/**
 * Experimental single-identity backup envelope, not the Keystore record format.
 * A fresh random 256-bit recovery credential is generated for every export.
 * Caller owns credential and envelope; keep them separately and clear credential
 * after use. No passphrase or caller-selected weak key accepted for export.
 */
internal class EncryptedIdentityBackup(
    val envelope: ByteArray,
    val credential: ByteArray
) : AutoCloseable {
    override fun close() { credential.fill(0) }
}

internal object IdentityBackup {
    private val MAGIC = byteArrayOf(0x54, 0x4b, 0x42, 1)
    private val DOMAIN = "TangKey identity backup v1".toByteArray(Charsets.US_ASCII)
    private const val IV_SIZE = 12
    private const val TAG_SIZE = 16
    const val CREDENTIAL_SIZE = 32
    const val ENVELOPE_SIZE = 4 + IV_SIZE + IdentityMaterial.SIZE + TAG_SIZE

    fun seal(payload: ByteArray): EncryptedIdentityBackup {
        IdentityMaterial.metadata(payload)
        val random = SecureRandom()
        val credential = ByteArray(CREDENTIAL_SIZE)
        try {
            random.nextBytes(credential)
            val iv = ByteArray(IV_SIZE).also { random.nextBytes(it) }
            val cipher = Cipher.getInstance("AES/GCM/NoPadding")
            cipher.init(Cipher.ENCRYPT_MODE, SecretKeySpec(credential, "AES"), GCMParameterSpec(128, iv))
            cipher.updateAAD(DOMAIN)
            cipher.updateAAD(MAGIC)
            val envelope = MAGIC + iv + cipher.doFinal(payload)
            check(envelope.size == ENVELOPE_SIZE)
            return EncryptedIdentityBackup(envelope, credential)
        } catch (e: Throwable) {
            credential.fill(0)
            throw e
        }
    }

    /** Authenticates and validates complete key pairs before returning plaintext.
     * Caller owns the returned array and must clear it in finally.
     */
    fun open(envelope: ByteArray, credential: ByteArray): ByteArray {
        require(credential.size == CREDENTIAL_SIZE && envelope.size == ENVELOPE_SIZE)
        require(envelope.copyOfRange(0, MAGIC.size).contentEquals(MAGIC))
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.DECRYPT_MODE, SecretKeySpec(credential, "AES"),
            GCMParameterSpec(128, envelope.copyOfRange(MAGIC.size, MAGIC.size + IV_SIZE)))
        cipher.updateAAD(DOMAIN)
        cipher.updateAAD(MAGIC)
        val payload = cipher.doFinal(envelope, MAGIC.size + IV_SIZE, envelope.size - MAGIC.size - IV_SIZE)
        try {
            IdentityMaterial.metadata(payload)
            return payload
        } catch (e: Throwable) {
            payload.fill(0)
            throw e
        }
    }
}
