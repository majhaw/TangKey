// SPDX-License-Identifier: GPL-3.0-only
package io.github.majhaw.tangkey.security

import android.content.Context
import android.os.UserManager
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyInfo
import android.security.keystore.KeyProperties
import android.util.AtomicFile
import io.github.majhaw.tangkey.core.IdentityMaterial
import io.github.majhaw.tangkey.core.PublicIdentity
import io.github.majhaw.tangkey.core.PublicJwk
import io.github.majhaw.tangkey.server.TangKeyOperations
import java.io.DataInputStream
import java.io.File
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.SecretKeyFactory
import javax.crypto.spec.GCMParameterSpec

sealed interface IdentityState {
    data object Uninitialized : IdentityState
    data object Unavailable : IdentityState
    data class Ready(val identity: PublicIdentity, val hardwareBacked: Boolean) : IdentityState
}

class IdentityUnavailableException : IllegalStateException("Identity unavailable")

/**
 * Debug-only repository. All access is serialized in the app's single process.
 * Never initializes on read or replaces a damaged identity.
 * Call off the UI thread; no network listener or automatic provisioning is wired.
 */
internal class AndroidIdentityStore(
    context: Context,
    private val namespace: String = "primary"
) : TangKeyOperations {
    init { require(namespace.matches(Regex("[a-z0-9-]{1,64}"))) }
    // The normal application context uses credential-encrypted storage.
    // Reject a Direct Boot context rather than silently relocate the identity.
    private val app = context.applicationContext.also {
        require(!context.isDeviceProtectedStorage && !it.isDeviceProtectedStorage) {
            "Credential-protected storage required"
        }
    }
    private val directory = File(app.noBackupFilesDir, "tangkey-identity-$namespace")
    private val marker = AtomicFile(File(directory, "initialized"))
    private val record = AtomicFile(File(directory, "identity.enc"))
    private val alias = "io.github.majhaw.tangkey.identity.v1.$namespace"
    private val aad = ("TangKey identity v1:" + app.packageName + ":" + namespace).toByteArray(Charsets.UTF_8)

    private fun unlocked() = app.getSystemService(UserManager::class.java)?.isUserUnlocked == true
    private fun keyStore() = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
    private fun existingKey(): SecretKey = keyStore().getKey(alias, null) as? SecretKey
        ?: throw IdentityUnavailableException()
    private fun empty(): Boolean = !directory.exists() && !keyStore().containsAlias(alias)

    @Suppress("DEPRECATION")
    private fun hardwareBacked(key: SecretKey): Boolean {
        val info = SecretKeyFactory.getInstance("AES", "AndroidKeyStore")
            .getKeySpec(key, KeyInfo::class.java) as KeyInfo
        check(info.keySize == 256 && key.encoded == null)
        return info.isInsideSecureHardware
    }

    fun state(): IdentityState = synchronized(lock) {
        try {
            if (!unlocked()) IdentityState.Unavailable
            else if (empty()) IdentityState.Uninitialized
            else withPayload { payload, key -> IdentityState.Ready(IdentityMaterial.metadata(payload), hardwareBacked(key)) }
        } catch (_: Exception) { IdentityState.Unavailable }
    }

    /** Explicit, single-use provisioning. A failed attempt leaves durable evidence. */
    fun initialize(): IdentityState.Ready = synchronized(lock) {
        try {
            check(unlocked() && empty())
            reserve()
            val payload = IdentityMaterial.generate()
            try { persistReserved(payload) } finally { payload.fill(0) }
        } catch (_: Exception) { throw IdentityUnavailableException() }
    }

    /** Debug-only explicit export; no file or credential is persisted here. */
    fun exportBackup(confirmed: Boolean): EncryptedIdentityBackup = synchronized(lock) {
        check(confirmed)
        safe { withPayload { payload, _ -> IdentityBackup.seal(payload) } }
    }

    /** Only a completely pristine store can be restored. Authenticate and validate
     * before creating the marker or alias. Never overwrite or repair an identity.
     */
    fun restoreBackup(confirmed: Boolean, envelope: ByteArray, credential: ByteArray): IdentityState.Ready =
        synchronized(lock) {
            check(confirmed)
            try {
                check(unlocked() && empty())
                val payload = IdentityBackup.open(envelope, credential)
                try {
                    reserve()
                    persistReserved(payload)
                } finally { payload.fill(0) }
            } catch (_: Exception) { throw IdentityUnavailableException() }
        }

    private fun reserve() {
        check(unlocked() && empty())
        check(directory.mkdir())
        write(marker, MAGIC)
        check(read(marker, MAGIC.size).contentEquals(MAGIC))
    }

    private fun persistReserved(payload: ByteArray): IdentityState.Ready {
        val expected = IdentityMaterial.metadata(payload)
        check(unlocked() && !keyStore().containsAlias(alias))
        val generator = KeyGenerator.getInstance("AES", "AndroidKeyStore")
        generator.init(KeyGenParameterSpec.Builder(alias,
            KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
            .setKeySize(256)
            .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
            .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
            .setRandomizedEncryptionRequired(true)
            .setUserAuthenticationRequired(false)
            .build())
        val key = generator.generateKey()
        hardwareBacked(key)
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.ENCRYPT_MODE, key)
        cipher.updateAAD(MAGIC)
        cipher.updateAAD(aad)
        val iv = cipher.iv
        check(iv.size == IV_SIZE)
        val ciphertext = cipher.doFinal(payload)
        check(ciphertext.size == IdentityMaterial.SIZE + TAG_SIZE)
        write(record, MAGIC + iv + ciphertext)
        val ready = state() as? IdentityState.Ready ?: throw IdentityUnavailableException()
        check(ready.identity == expected)
        return ready
    }

    override fun advertisement(signingKid: String?): String? = synchronized(lock) {
        safe { withPayload { payload, _ -> IdentityMaterial.advertisement(payload, signingKid) } }
    }

    override fun recover(exchangeKid: String, request: PublicJwk): PublicJwk? = synchronized(lock) {
        safe { withPayload { payload, _ -> IdentityMaterial.recover(payload, exchangeKid, request) } }
    }

    private fun <T> safe(action: () -> T): T =
        try { action() } catch (_: Exception) { throw IdentityUnavailableException() }

    private fun <T> withPayload(action: (ByteArray, SecretKey) -> T): T {
        check(unlocked())
        check(read(marker, MAGIC.size).contentEquals(MAGIC))
        val key = existingKey()
        val blob = read(record, MAGIC.size + IV_SIZE + IdentityMaterial.SIZE + TAG_SIZE)
        check(blob.copyOfRange(0, MAGIC.size).contentEquals(MAGIC))
        val iv = blob.copyOfRange(MAGIC.size, MAGIC.size + IV_SIZE)
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.DECRYPT_MODE, key, GCMParameterSpec(TAG_SIZE * 8, iv))
        cipher.updateAAD(MAGIC)
        cipher.updateAAD(aad)
        val payload = cipher.doFinal(blob, MAGIC.size + IV_SIZE, blob.size - MAGIC.size - IV_SIZE)
        try {
            check(payload.size == IdentityMaterial.SIZE)
            return action(payload, key)
        } finally { payload.fill(0) }
    }

    private fun read(file: AtomicFile, size: Int): ByteArray =
        DataInputStream(file.openRead()).use { input ->
            ByteArray(size).also { input.readFully(it); check(input.read() == -1) }
        }

    private fun write(file: AtomicFile, bytes: ByteArray) {
        val stream = file.startWrite()
        try {
            stream.write(bytes)
            file.finishWrite(stream)
        } catch (e: Exception) {
            file.failWrite(stream)
            throw e
        }
    }

    private companion object {
        val lock = Any()
        val MAGIC = byteArrayOf(0x54, 0x4b, 0x49, 1)
        const val IV_SIZE = 12
        const val TAG_SIZE = 16
    }
}
