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

/** Only FRESH permits automatic first-use provisioning. */
internal enum class IdentityStartup { FRESH, DELETED, READY, UNAVAILABLE }

enum class IdentityFailure { STORAGE, STALE, CAPACITY, UNAVAILABLE, ARCHIVE_FORMAT, ARCHIVE_AUTHENTICATION, ARCHIVE_MISMATCH, CREDENTIAL_FORMAT, EXPIRED, IDENTICAL_IDENTITY }

class IdentityUnavailableException(val reason: IdentityFailure = IdentityFailure.STORAGE) :
    IllegalStateException("Identity unavailable")

/**
 * Single-process repository. V1 identity remains readable unchanged.
 * Explicit rotation upgrades the same authenticated AtomicFile to V2, retaining
 * all old pairs. No runtime server, auto-migration, retirement or automatic repair.
 * Call off the UI thread.
 */
internal class AndroidIdentityStore(
    context: Context,
    internal val namespace: String = "primary"
) : TangKeyOperations {
    init { require(VariantRepositoryPolicy.accepts(namespace)) }
    private val app = context.applicationContext.also {
        require(!context.isDeviceProtectedStorage && !it.isDeviceProtectedStorage) {
            "Credential-protected storage required"
        }
    }
    internal val directory = File(app.noBackupFilesDir, "tangkey-identity-$namespace")
    // Nonsecret lifecycle history survives intentional deletion. No backup status.
    internal val historyFile = File(app.noBackupFilesDir, "tangkey-identity-$namespace.history")
    private val history = AtomicFile(historyFile)
    private val marker = AtomicFile(File(directory, "initialized"))
    private val record = AtomicFile(File(directory, "identity.enc"))
    internal val alias = "io.github.majhaw.tangkey.identity.v1.$namespace"
    // Preserve V1 AAD; the independently authenticated record header separates formats.
    private val aad = ("TangKey identity v1:" + app.packageName + ":" + namespace).toByteArray(Charsets.UTF_8)

    private fun unlocked() = app.getSystemService(UserManager::class.java)?.isUserUnlocked == true
    private fun keyStore() = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
    private fun existingKey(): SecretKey = keyStore().getKey(alias, null) as? SecretKey
        ?: throw IdentityUnavailableException()
    private fun empty(): Boolean = !directory.exists() && !keyStore().containsAlias(alias)

    private enum class History { NONE, USED, DELETED }

    private fun historyState(): History {
        if (!historyFile.exists() && !File(historyFile.path + ".bak").exists() &&
            !File(historyFile.path + ".new").exists()) return History.NONE
        val bytes = read(history, HISTORY_USED.size)
        return when {
            bytes.contentEquals(HISTORY_USED) -> History.USED
            bytes.contentEquals(HISTORY_DELETED) -> History.DELETED
            else -> throw IdentityUnavailableException()
        }
    }

    private fun saveHistory(value: ByteArray) {
        write(history, value)
        check(read(history, value.size).contentEquals(value))
    }

    /** Foreground launch check. Register existing RC1 evidence without rewriting
     * the authenticated key record or alias. Never generate from a read.
     */
    fun startupState(): IdentityStartup = synchronized(lock) {
        try {
            if (!unlocked()) return@synchronized IdentityStartup.UNAVAILABLE
            val previous = historyState()
            if (previous == History.NONE && !empty()) saveHistory(HISTORY_USED)
            when (state()) {
                is IdentityState.Ready -> IdentityStartup.READY
                IdentityState.Unavailable -> IdentityStartup.UNAVAILABLE
                IdentityState.Uninitialized -> if (historyState() == History.DELETED)
                    IdentityStartup.DELETED else IdentityStartup.FRESH
            }
        } catch (_: Exception) { IdentityStartup.UNAVAILABLE }
        catch (_: LinkageError) { IdentityStartup.UNAVAILABLE }
    }

    /** Initial setup chooses continue rather than import. Concurrent calls reuse
     * the winner. Never generate for a deleted or damaged store.
     */
    fun initializeFirstUse(): IdentityState = RecoveryServiceInterlock.mutate(namespace) { synchronized(lock) {
        when (startupState()) {
            IdentityStartup.FRESH -> initialize()
            IdentityStartup.READY -> state()
            IdentityStartup.DELETED -> IdentityState.Uninitialized
            IdentityStartup.UNAVAILABLE -> IdentityState.Unavailable
        }
    } }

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
            else if (empty()) {
                if (historyState() == History.USED) IdentityState.Unavailable
                else IdentityState.Uninitialized
            }
            // publicState itself validates every pair and wrapping key.
            else withAuthenticatedRecord(::publicState)
        } catch (_: Exception) { IdentityState.Unavailable }
        catch (_: LinkageError) { IdentityState.Unavailable }
    }

    /** Explicit provisioning, always V1; interrupted attempts leave evidence. */
    fun initialize(): IdentityState.Ready = RecoveryServiceInterlock.mutate(namespace) { synchronized(lock) {
        safe {
            check(unlocked() && state() == IdentityState.Uninitialized)
            reserve()
            val payload = IdentityMaterial.generate()
            try { persistReserved(payload, false) } finally { payload.fill(0) }
        }
    } }

    /** Private rotation transaction; only the authenticated backup boundary invokes it.
     * Exact expected public snapshot prevents a stale operator from rotating.
     * Existing wrapping key and marker are retained; all generations are written
     * as one authenticated record. Never delete a generation to make room.
     */
    private fun rotate(confirmed: Boolean, expected: IdentityState.Ready): IdentityState.Ready = RecoveryServiceInterlock.mutate(namespace) { synchronized(lock) {
        check(confirmed)
        safe {
            withRecord { payload, ring, key ->
                if (publicState(payload, ring, key) != expected) throw IdentityUnavailableException(IdentityFailure.STALE)
                if (expected.retained.size + 1 >= IdentityKeyring.MAX_GENERATIONS)
                    throw IdentityUnavailableException(IdentityFailure.CAPACITY)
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
     * Rotation action boundary.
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

    /** Explicit rotation preserves every old generation. Backup is recommended,
     * not a mandatory prerequisite for the product management action.
     */
    fun rotateConfirmed(confirmed: Boolean, expected: IdentityState.Ready): IdentityState.Ready =
        rotate(confirmed, expected)

    /** Confirmed promotion, no new keys or backup prerequisite. */
    fun makeActive(confirmed: Boolean, expected: IdentityState.Ready, selected: PublicIdentity): IdentityState.Ready =
        changeRing(confirmed, expected) { IdentityKeyring.makeActive(it, selected) }

    /** Confirmed removal; active removal requires an explicit replacement. */
    fun removeGeneration(confirmed: Boolean, expected: IdentityState.Ready, selected: PublicIdentity,
                         replacement: PublicIdentity?): IdentityState.Ready =
        changeRing(confirmed, expected) { IdentityKeyring.remove(it, selected, replacement) }

    private fun changeRing(confirmed: Boolean, expected: IdentityState.Ready,
                           change: (ByteArray) -> ByteArray): IdentityState.Ready =
        RecoveryServiceInterlock.mutate(namespace) { synchronized(lock) {
            check(confirmed)
            safe {
                withRecord { payload, ring, key ->
                    if (!ring || publicState(payload, true, key) != expected)
                        throw IdentityUnavailableException(IdentityFailure.STALE)
                    val next = change(payload)
                    try { persist(next, true, key, publicState(next, true, key)) }
                    finally { next.fill(0) }
                }
            }
        } }

    /** Explicit whole-identity deletion, including an unavailable identity.
     * Never delete settings or unknown files. A checked tombstone prevents
     * protocol use before the irreversible Keystore deletion. An interruption
     * leaves an unavailable namespace until explicitly retried, not auto-repair.
     */
    fun deleteIdentity(confirmed: Boolean, expected: IdentityState): IdentityState =
        RecoveryServiceInterlock.mutate(namespace) { synchronized(lock) {
            check(confirmed)
            safe {
                if (!unlocked()) throw IdentityUnavailableException(IdentityFailure.UNAVAILABLE)
                if (expected == IdentityState.Uninitialized || state() != expected)
                    throw IdentityUnavailableException(IdentityFailure.STALE)
                val known = setOf("initialized", "initialized.bak", "initialized.new",
                    "identity.enc", "identity.enc.bak", "identity.enc.new")
                if (!directory.exists()) check(directory.mkdir())
                check(directory.list()?.all { it in known } == true)
                // Interrupted deletion must not be mistaken for first use.
                saveHistory(HISTORY_USED)
                write(marker, DELETING)
                check(read(marker, DELETING.size).contentEquals(DELETING))
                keyStore().deleteEntry(alias)
                check(!keyStore().containsAlias(alias))
                record.delete()
                check(directory.list()?.none { it.startsWith("identity.enc") } == true)
                marker.delete()
                check(directory.delete() && empty())
                saveHistory(HISTORY_DELETED)
                check(state() == IdentityState.Uninitialized)
                IdentityState.Uninitialized
            }
        } }

    /** Internal serialized mutation boundary, also used by debug-only reset.
     * Never exposes plaintext; the release source set has no reset implementation.
     */
    internal fun <T> withExclusiveMutation(action: () -> T): T =
        RecoveryServiceInterlock.mutate(namespace) { synchronized(lock) { action() } }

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
                check(unlocked() && state() == IdentityState.Uninitialized)
                val ring = IdentityBackup.isKeyringEnvelope(envelope)
                val payload = if (ring) IdentityBackup.openKeyring(envelope, credential)
                    else IdentityBackup.open(envelope, credential)
                try {
                    reserve()
                    persistReserved(payload, ring)
                } finally { payload.fill(0) }
            }
        } }

    /** Authenticate all archive generations before touching the target. An
     * existing readable identity is replaced using its existing wrapping key
     * and a single authenticated AtomicFile record; no delete-before-import.
     * An unavailable store requires a separate explicit deletion operation.
     */
    fun importBackup(confirmed: Boolean, expected: IdentityState, envelope: ByteArray,
                     credential: ByteArray): IdentityState.Ready =
        RecoveryServiceInterlock.mutate(namespace) { synchronized(lock) {
            check(confirmed)
            safe {
                if (!unlocked() || expected == IdentityState.Unavailable)
                    throw IdentityUnavailableException(IdentityFailure.UNAVAILABLE)
                if (state() != expected) throw IdentityUnavailableException(IdentityFailure.STALE)
                val snapshot = envelope.copyOf()
                val ring = IdentityBackup.isKeyringEnvelope(snapshot)
                val payload = authenticateImport(snapshot, credential)
                try {
                    if (expected == IdentityState.Uninitialized) {
                        reserve()
                        persistReserved(payload, ring)
                    } else {
                        withRecord { current, currentRing, key ->
                            if (publicState(current, currentRing, key) != expected)
                                throw IdentityUnavailableException(IdentityFailure.STALE)
                            val candidate = publicState(payload, ring, key)
                            if (expected is IdentityState.Ready && candidate.identity == expected.identity &&
                                candidate.retained == expected.retained)
                                throw IdentityUnavailableException(IdentityFailure.IDENTICAL_IDENTITY)
                            persist(payload, ring, key, candidate)
                        }
                    }
                } finally { payload.fill(0) }
            }
        } }

    private fun reserve() {
        check(unlocked() && empty())
        check(historyState() != History.USED)
        saveHistory(HISTORY_USED)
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

    override fun advertisement(signingKid: String?): String? = advertisementChecked(signingKid, null)

    override fun recover(exchangeKid: String, request: PublicJwk): PublicJwk? =
        recoverChecked(exchangeKid, request, null)

    /** Service entrypoints: compare the full startup identity and actual
     * wrapping-key backing on the same authenticated read used for the operation. */
    fun advertisementFor(expected: IdentityState.Ready, signingKid: String?): String? =
        advertisementChecked(signingKid, expected)

    fun recoverFor(expected: IdentityState.Ready, exchangeKid: String, request: PublicJwk): PublicJwk? =
        recoverChecked(exchangeKid, request, expected)

    private fun expectedGenerations(expected: IdentityState.Ready?, key: SecretKey): List<PublicIdentity>? =
        expected?.let {
            check(hardwareBacked(key) == it.hardwareBacked)
            listOf(it.identity) + it.retained
        }

    private fun advertisementChecked(signingKid: String?, expected: IdentityState.Ready?): String? =
        synchronized(lock) {
            safe { withAuthenticatedRecord { payload, ring, key ->
                val generations = expectedGenerations(expected, key)
                if (ring) IdentityKeyring.advertisement(payload, signingKid, generations)
                else IdentityMaterial.advertisement(payload, signingKid, generations)
            } }
        }

    private fun recoverChecked(exchangeKid: String, request: PublicJwk,
                               expected: IdentityState.Ready?): PublicJwk? = synchronized(lock) {
        safe { withAuthenticatedRecord { payload, ring, key ->
            val generations = expectedGenerations(expected, key)
            if (ring) IdentityKeyring.recover(payload, exchangeKid, request, generations)
            else IdentityMaterial.recover(payload, exchangeKid, request, generations)
        } }
    }

    private fun <T> safe(action: () -> T): T =
        try { action() } catch (e: IdentityUnavailableException) { throw e }
        catch (_: Exception) { throw IdentityUnavailableException() }

    private fun <T> withRecord(action: (ByteArray, Boolean, SecretKey) -> T): T =
        withAuthenticatedRecord { payload, ring, key ->
            if (ring) IdentityKeyring.metadata(payload) else IdentityMaterial.metadata(payload)
            action(payload, ring, key)
        }

    /** Direct consumers (publicState and protocol entrypoints) fully validate
     * every pair. Other callers use withRecord. No plaintext retained between
     * requests. An authenticated record alone is not a valid identity. */
    private fun <T> withAuthenticatedRecord(action: (ByteArray, Boolean, SecretKey) -> T): T {
        check(unlocked())
        check(historyState() != History.DELETED)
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
        val DELETING = byteArrayOf(0x54, 0x4b, 0x44, 1)
        val HISTORY_USED = byteArrayOf(0x54, 0x4b, 0x48, 1)
        val HISTORY_DELETED = byteArrayOf(0x54, 0x4b, 0x48, 2)
        const val IV_SIZE = 12
        const val TAG_SIZE = 16
        const val OVERHEAD = 4 + IV_SIZE + TAG_SIZE
    }
}
