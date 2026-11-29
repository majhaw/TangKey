// SPDX-License-Identifier: GPL-3.0-only
package io.github.majhaw.tangkey.security

import android.content.Context
import android.os.UserManager
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyInfo
import android.security.keystore.KeyProperties
import android.util.AtomicFile
import io.github.majhaw.tangkey.core.IdentityKeyring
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
    data class Ready(
        val identity: PublicIdentity,
        val hardwareBacked: Boolean,
        val retained: List<PublicIdentity> = emptyList()
    ) : IdentityState
}

class IdentityUnavailableException : IllegalStateException("Identity unavailable")

/**
 * Debug-only, single-process repository. V1 identity remains readable unchanged.
 * Explicit rotation upgrades the same authenticated AtomicFile to V2, retaining
 * all old pairs. No runtime server, auto-migration, retirement or automatic repair.
 * Call off the UI thread.
 */
internal class AndroidIdentityStore(
    context: Context,
    private val namespace: String = "primary"
) : TangKeyOperations {
    init { require(namespace.matches(Regex("[a-z0-9-]{1,64}"))) }
    private val app = context.applicationContext.also {
        require(!context.isDeviceProtectedStorage && !it.isDeviceProtectedStorage) {
            "Credential-protected storage required"
        }
    }
    private val directory = File(app.noBackupFilesDir, "tangkey-identity-$namespace")
    private val marker = AtomicFile(File(directory, "initialized"))
    private val record = AtomicFile(File(directory, "identity.enc"))
    private val alias = "io.github.majhaw.tangkey.identity.v1.$namespace"
    // Preserve V1 AAD; the independently authenticated record header separates formats.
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

    private fun publicState(payload: ByteArray, ring: Boolean, key: SecretKey): IdentityState.Ready =
        if (ring) {
            val meta = IdentityKeyring.metadata(payload)
            IdentityState.Ready(meta.active, hardwareBacked(key), meta.retained)
        } else IdentityState.Ready(IdentityMaterial.metadata(payload), hardwareBacked(key))

    fun state(): IdentityState = synchronized(lock) {
        try {
            if (!unlocked()) IdentityState.Unavailable
            else if (empty()) IdentityState.Uninitialized
            else withRecord(::publicState)
        } catch (_: Exception) { IdentityState.Unavailable }
    }

    /** Explicit provisioning, always V1; interrupted attempts leave evidence. */
    fun initialize(): IdentityState.Ready = RecoveryServiceInterlock.mutate(namespace) { synchronized(lock) {
        safe {
            check(unlocked() && empty())
            reserve()
            val payload = IdentityMaterial.generate()
            try { persistReserved(payload, false) } finally { payload.fill(0) }
        }
    } }

    /** Repository-only experiment. No UI or live service may call this yet.
     * Exact expected public snapshot prevents a stale operator from rotating.
     * Existing wrapping key and marker are retained; all generations are written
     * as one authenticated record. Never delete a generation to make room.
     */
    fun rotate(confirmed: Boolean, expected: IdentityState.Ready): IdentityState.Ready = RecoveryServiceInterlock.mutate(namespace) { synchronized(lock) {
        check(confirmed)
        safe {
            withRecord { payload, ring, key ->
                check(publicState(payload, ring, key) == expected)
                val prior = if (ring) payload.copyOf() else IdentityKeyring.fromIdentity(payload)
                try {
                    val next = IdentityKeyring.rotate(prior)
                    try {
                        val wanted = publicState(next, true, key)
                        check(wanted.retained == listOf(expected.identity) + expected.retained)
                        persist(next, true, key, wanted)
                    } finally { next.fill(0) }
                } finally { prior.fill(0) }
            }
        }
    } }

    /**
     * Future rotation action boundary; not connected to the UI or server.
     * Authenticate a freshly selected archive inside the same process lock as
     * the exact-snapshot rotation. The acknowledgement is an operator statement
     * of independent restore/fallback, not a cryptographic proof of that test.
     * A previous read-only verification result cannot authorize rotation.
     */
    fun rotateWithVerifiedBackup(confirmed: Boolean, recoveryAcknowledged: Boolean,
                                 expected: IdentityState.Ready, envelope: ByteArray,
                                 credential: ByteArray): IdentityState.Ready = RecoveryServiceInterlock.mutate(namespace) { synchronized(lock) {
        check(confirmed && recoveryAcknowledged)
        safe {
            check(unlocked())
            check(IdentityBackup.hasSupportedEnvelopeShape(envelope))
            val snapshot = envelope.copyOf()
            val backupRing = IdentityBackup.isKeyringEnvelope(snapshot)
            val backup = if (backupRing) IdentityBackup.openKeyring(snapshot, credential)
                else IdentityBackup.open(snapshot, credential)
            try {
                val archiveGenerations = if (backupRing) IdentityKeyring.metadata(backup).generations
                    else listOf(IdentityMaterial.metadata(backup))
                check(archiveGenerations == listOf(expected.identity) + expected.retained)
                // rotate() independently checks the complete current snapshot
                // and capacity; Java monitors are reentrant.
                rotate(true, expected)
            } finally { backup.fill(0) }
        }
    } }

    /** Explicit retained-only retirement, guarded by a complete current archive,
     * exact snapshot, separately acknowledged recovery and client migration.
     * No inference from inactivity and no retirement while the service is live.
     */
    fun retireWithVerifiedBackup(confirmed: Boolean, recoveryAcknowledged: Boolean,
                                 expected: IdentityState.Ready, selected: PublicIdentity,
                                 envelope: ByteArray, credential: ByteArray): IdentityState.Ready =
        RecoveryServiceInterlock.mutate(namespace) { synchronized(lock) {
            check(confirmed && recoveryAcknowledged)
            safe {
                check(unlocked() && selected in expected.retained)
                val snapshot = envelope.copyOf()
                check(IdentityBackup.isKeyringEnvelope(snapshot))
                val backup = IdentityBackup.openKeyring(snapshot, credential)
                try {
                    check(IdentityKeyring.metadata(backup).generations == listOf(expected.identity) + expected.retained)
                    withRecord { payload, ring, key ->
                        check(ring && publicState(payload, true, key) == expected)
                        val next = IdentityKeyring.retire(payload, selected)
                        try {
                            val wanted = publicState(next, true, key)
                            check(wanted.identity == expected.identity &&
                                wanted.retained == expected.retained.filter { it != selected })
                            persist(next, true, key, wanted)
                        } finally { next.fill(0) }
                    }
                } finally { backup.fill(0) }
            }
        } }

    /**
     * Explicit debug-only deletion of the entire reviewed, readable identity.
     * No replacement key is generated. A damaged store is not repairable here.
     * Destroy wrapping key first; until directory removal, interrupted deletion
     * leaves evidence and denies provisioning. No recursive deletion of unknown files.
     */
    fun resetExperimental(confirmed: Boolean, expected: IdentityState.Ready): IdentityState =
        RecoveryServiceInterlock.mutate(namespace) { synchronized(lock) {
            check(confirmed)
            safe {
                check(unlocked())
                withRecord { payload, ring, key ->
                    check(publicState(payload, ring, key) == expected)
                }
                val known = setOf("initialized", "initialized.bak", "initialized.new",
                    "identity.enc", "identity.enc.bak", "identity.enc.new")
                check(directory.list()?.all { it in known } == true)
                val ks = keyStore()
                ks.deleteEntry(alias)
                check(!keyStore().containsAlias(alias))
                record.delete()
                check(directory.list()?.none { it.startsWith("identity.enc") } == true)
                marker.delete()
                check(directory.delete())
                check(empty())
                IdentityState.Uninitialized
            }
        } }

    /** Export all generations, never a lossy active-only backup. */
    fun exportBackup(confirmed: Boolean): EncryptedIdentityBackup =
        exportBackupChecked(confirmed, null)

    /** UI-bound export must match every generation of the confirmed snapshot. */
    fun exportBackup(confirmed: Boolean, expected: IdentityState.Ready): EncryptedIdentityBackup =
        exportBackupChecked(confirmed, expected)

    private fun exportBackupChecked(confirmed: Boolean, expected: IdentityState.Ready?): EncryptedIdentityBackup =
        synchronized(lock) {
            check(confirmed)
            safe { withRecord { payload, ring, key ->
                if (expected != null) check(publicState(payload, ring, key) == expected)
                if (ring) IdentityBackup.sealKeyring(payload) else IdentityBackup.seal(payload)
            } }
        }

    /** Authenticate and validate before reserving a completely pristine store. */
    fun restoreBackup(confirmed: Boolean, envelope: ByteArray, credential: ByteArray): IdentityState.Ready =
        RecoveryServiceInterlock.mutate(namespace) { synchronized(lock) {
            check(confirmed)
            safe {
                check(unlocked() && empty())
                val ring = IdentityBackup.isKeyringEnvelope(envelope)
                val payload = if (ring) IdentityBackup.openKeyring(envelope, credential)
                    else IdentityBackup.open(envelope, credential)
                try {
                    reserve()
                    persistReserved(payload, ring)
                } finally { payload.fill(0) }
            }
        } }

    private fun reserve() {
        check(unlocked() && empty())
        check(directory.mkdir())
        write(marker, MAGIC_V1)
        check(read(marker, MAGIC_V1.size).contentEquals(MAGIC_V1))
    }

    private fun persistReserved(payload: ByteArray, ring: Boolean): IdentityState.Ready {
        check(unlocked() && !keyStore().containsAlias(alias))
        if (ring) IdentityKeyring.metadata(payload) else IdentityMaterial.metadata(payload)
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
        return persist(payload, ring, key, publicState(payload, ring, key))
    }

    private fun persist(payload: ByteArray, ring: Boolean, key: SecretKey,
                        expected: IdentityState.Ready): IdentityState.Ready {
        check(unlocked())
        check(publicState(payload, ring, key) == expected)
        val magic = if (ring) MAGIC_V2 else MAGIC_V1
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.ENCRYPT_MODE, key)
        cipher.updateAAD(magic)
        cipher.updateAAD(aad)
        val iv = cipher.iv
        check(iv.size == IV_SIZE)
        val ciphertext = cipher.doFinal(payload)
        check(ciphertext.size == payload.size + TAG_SIZE)
        val encoded = magic + iv + ciphertext
        write(record, encoded)
        // AtomicFile's finishWrite does not by itself prove a successful write.
        check(readBoundedRecord().contentEquals(encoded))
        val ready = state() as? IdentityState.Ready ?: throw IdentityUnavailableException()
        check(ready == expected)
        return ready
    }

    override fun advertisement(signingKid: String?): String? = synchronized(lock) {
        safe { withRecord { payload, ring, _ ->
            if (ring) IdentityKeyring.advertisement(payload, signingKid)
            else IdentityMaterial.advertisement(payload, signingKid)
        } }
    }

    override fun recover(exchangeKid: String, request: PublicJwk): PublicJwk? = synchronized(lock) {
        safe { withRecord { payload, ring, _ ->
            if (ring) IdentityKeyring.recover(payload, exchangeKid, request)
            else IdentityMaterial.recover(payload, exchangeKid, request)
        } }
    }

    private fun <T> safe(action: () -> T): T =
        try { action() } catch (_: Exception) { throw IdentityUnavailableException() }

    private fun <T> withRecord(action: (ByteArray, Boolean, SecretKey) -> T): T {
        check(unlocked())
        check(read(marker, MAGIC_V1.size).contentEquals(MAGIC_V1))
        val key = existingKey()
        val blob = readBoundedRecord()
        val magic = blob.copyOfRange(0, MAGIC_V1.size)
        val ring = when {
            magic.contentEquals(MAGIC_V1) -> false
            magic.contentEquals(MAGIC_V2) -> true
            else -> throw IdentityUnavailableException()
        }
        val size = blob.size - OVERHEAD
        if (ring) require(size in IdentityKeyring.MIN_SIZE..IdentityKeyring.MAX_SIZE &&
            (size - IdentityKeyring.MIN_SIZE) % IdentityMaterial.SIZE == 0)
        else require(size == IdentityMaterial.SIZE)
        val iv = blob.copyOfRange(magic.size, magic.size + IV_SIZE)
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.DECRYPT_MODE, key, GCMParameterSpec(TAG_SIZE * 8, iv))
        cipher.updateAAD(magic)
        cipher.updateAAD(aad)
        val payload = cipher.doFinal(blob, magic.size + IV_SIZE, blob.size - magic.size - IV_SIZE)
        try {
            check(payload.size == size)
            // Even callers that only export must validate every generation.
            if (ring) IdentityKeyring.metadata(payload) else IdentityMaterial.metadata(payload)
            return action(payload, ring, key)
        } finally { payload.fill(0) }
    }

    private fun readBoundedRecord(): ByteArray = record.openRead().use { input ->
        val buffer = ByteArray(OVERHEAD + IdentityKeyring.MAX_SIZE + 1)
        var size = 0
        while (size < buffer.size) {
            val n = input.read(buffer, size, buffer.size - size)
            if (n < 0) break
            check(n > 0)
            size += n
        }
        check(size in (OVERHEAD + IdentityMaterial.SIZE)..(buffer.size - 1))
        buffer.copyOf(size)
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
        val MAGIC_V1 = byteArrayOf(0x54, 0x4b, 0x49, 1)
        val MAGIC_V2 = byteArrayOf(0x54, 0x4b, 0x49, 2)
        const val IV_SIZE = 12
        const val TAG_SIZE = 16
        const val OVERHEAD = 4 + IV_SIZE + TAG_SIZE
    }
}
