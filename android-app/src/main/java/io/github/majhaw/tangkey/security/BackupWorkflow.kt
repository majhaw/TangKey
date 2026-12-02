// SPDX-License-Identifier: GPL-3.0-only
package io.github.majhaw.tangkey.security

import android.content.Context
import android.os.SystemClock
import io.github.majhaw.tangkey.core.IdentityKeyring
import io.github.majhaw.tangkey.core.IdentityMaterial
import io.github.majhaw.tangkey.core.PublicIdentity
import java.security.MessageDigest

/** Exact hexadecimal encoding of the independently random 256-bit credential.
 * Caller owns mutable arrays. No String, clipboard, logs or persistent storage here.
 */
internal object BackupCredential {
    private const val DIGITS = "0123456789abcdef"
    fun encode(bytes: ByteArray): CharArray {
        require(bytes.size == IdentityBackup.CREDENTIAL_SIZE)
        return CharArray(bytes.size * 2) { index ->
            val value = bytes[index / 2].toInt() and 255
            DIGITS[if (index % 2 == 0) value ushr 4 else value and 15]
        }
    }

    fun decode(chars: CharArray): ByteArray {
        require(chars.size == IdentityBackup.CREDENTIAL_SIZE * 2)
        val bytes = ByteArray(IdentityBackup.CREDENTIAL_SIZE)
        try {
            for (i in bytes.indices) {
                val hi = DIGITS.indexOf(chars[2 * i])
                val lo = DIGITS.indexOf(chars[2 * i + 1])
                require(hi >= 0 && lo >= 0)
                bytes[i] = ((hi shl 4) or lo).toByte()
            }
            return bytes
        } catch (e: Throwable) {
            bytes.fill(0)
            throw e
        }
    }
}

/**
 * Single-use, in-memory export session. File writer gets ciphertext only.
 * Completion means archive readback succeeded and the supplied credential
 * matches exactly (operator entry or verified explicit transfer readback);
 * not a guarantee that either item is safely stored or recoverable.
 * UI must close on cancellation/disposal and must not retain credential copies.
 * Expiry checked at each call, not a timer. Close can clear credentials while a
 * provider is blocked; an already-started ciphertext write may still finish.
 */
internal class BackupExportSession(
    private val backup: EncryptedIdentityBackup,
    private val clock: () -> Long = SystemClock::elapsedRealtime
) : AutoCloseable {
    enum class State { PREPARED, WRITING, ARCHIVE_VERIFIED, CREDENTIAL_PRESENTED, COMPLETED, ABORTED }
    private val started = clock()
    private var phase = State.PREPARED

    private fun alive(): Boolean {
        if (phase == State.COMPLETED || phase == State.ABORTED) return false
        val now = clock()
        if (now < started || now - started >= 300_000L) {
            close()
            return false
        }
        return true
    }

    @Synchronized fun state(): State { alive(); return phase }

    /** No retry in this session after failure; an incomplete file may remain. */
    fun writeArchive(writeVerified: (ByteArray) -> Boolean): Boolean {
        val ciphertext = synchronized(this) {
            if (!alive() || phase != State.PREPARED) return false
            phase = State.WRITING
            backup.envelope.copyOf()
        }
        // Never hold the credential lock across an untrusted provider call.
        // Closing the session can wipe the credential immediately; this writer
        // may finish but can never publish a successful session afterward.
        var success = false
        try {
            success = writeVerified(ciphertext)
        } catch (_: Exception) {
            success = false
        } catch (_: LinkageError) {
            success = false
        } finally {
            if (!success) close()
        }
        return synchronized(this) {
            if (!success || !alive() || phase != State.WRITING) {
                close()
                false
            } else {
                phase = State.ARCHIVE_VERIFIED
                true
            }
        }
    }

    /** Caller must wipe returned characters immediately after display/use.
     * No credential is returned before the encrypted file has been verified.
     */
    @Synchronized fun credentialForDisplay(): CharArray? {
        if (!alive() || phase != State.ARCHIVE_VERIFIED) return null
        val chars = BackupCredential.encode(backup.credential)
        phase = State.CREDENTIAL_PRESENTED
        return chars
    }

    /** Consumes and clears the provided mutable input on every outcome.
     * A wrong input leaves the session pending. A UI transfer failure must close
     * the session rather than report success or silently retry.
     */
    @Synchronized fun confirmCredential(input: CharArray): Boolean {
        try {
            if (!alive() || phase != State.CREDENTIAL_PRESENTED) return false
            val bytes = try { BackupCredential.decode(input) } catch (_: IllegalArgumentException) { return false }
            try {
                if (!MessageDigest.isEqual(backup.credential, bytes)) return false
                backup.close()
                phase = State.COMPLETED
                return true
            } finally { bytes.fill(0) }
        } finally { input.fill('\u0000') }
    }

    @Synchronized override fun close() {
        backup.close()
        if (phase != State.COMPLETED) phase = State.ABORTED
    }
}

/** Read-only public preview, bound to exact archive digest. No credential retained. */
internal class BackupRestorePreview internal constructor(
    val generations: List<PublicIdentity>,
    private val digest: ByteArray
) {
    internal fun matches(envelope: ByteArray): Boolean =
        MessageDigest.isEqual(digest, MessageDigest.getInstance("SHA-256").digest(envelope))
}

/** Public snapshot and archive digest for a reviewed rotation. Never a saved grant. */
internal class BackupRotationReview internal constructor(
    val expected: IdentityState.Ready,
    private val digest: ByteArray
) {
    fun matches(envelope: ByteArray): Boolean =
        MessageDigest.isEqual(digest, MessageDigest.getInstance("SHA-256").digest(envelope))
}

/**
 * Action boundary for debug UI. No mutation on preview, no restore into
 * initialized/unavailable store. Repository rechecks pristine state under lock.
 * Mutable credential input consumed and cleared; provider/JVM copies may remain.
 */
internal class BackupWorkflow(
    private val readState: () -> IdentityState,
    private val export: (IdentityState.Ready) -> EncryptedIdentityBackup,
    private val restore: (ByteArray, ByteArray) -> IdentityState.Ready
) {
    fun beginExport(confirmed: Boolean, expected: IdentityState.Ready): BackupExportSession? {
        if (!confirmed) return null
        return try {
            if (readState() != expected) null
            else BackupExportSession(export(expected))
        } catch (_: Exception) { null }
        catch (_: LinkageError) { null }
    }

    private fun inspect(envelope: ByteArray, credential: ByteArray): List<PublicIdentity> {
        val ring = IdentityBackup.isKeyringEnvelope(envelope)
        val payload = if (ring) IdentityBackup.openKeyring(envelope, credential)
            else IdentityBackup.open(envelope, credential)
        try {
            return if (ring) IdentityKeyring.metadata(payload).generations
                else listOf(IdentityMaterial.metadata(payload))
        } finally { payload.fill(0) }
    }

    /**
     * Non-mutating check of an external archive against every generation of the
     * current readable identity. Unlike restore preview this requires Ready.
     * Result is a point-in-time observation, not a rotation authorization,
     * independent recovery proof, or assertion of external storage durability.
     */
    fun verifyCurrentBackup(envelope: ByteArray, input: CharArray): Boolean =
        inspectCurrentBackup(envelope, input, forRotation = false) != null

    fun reviewRotation(envelope: ByteArray, input: CharArray): BackupRotationReview? =
        inspectCurrentBackup(envelope, input, forRotation = true)

    fun reviewRetirement(envelope: ByteArray, input: CharArray): BackupRotationReview? =
        inspectCurrentBackup(envelope, input, forRotation = false)?.takeIf { it.expected.retained.isNotEmpty() }

    private fun inspectCurrentBackup(envelope: ByteArray, input: CharArray,
                                     forRotation: Boolean): BackupRotationReview? {
        try {
            val expected = readState() as? IdentityState.Ready ?: return null
            if (forRotation && expected.retained.size + 1 >= IdentityKeyring.MAX_GENERATIONS) return null
            if (!IdentityBackup.hasSupportedEnvelopeShape(envelope)) return null
            val snapshot = envelope.copyOf()
            val credential = BackupCredential.decode(input)
            try {
                if (inspect(snapshot, credential) != listOf(expected.identity) + expected.retained ||
                    readState() != expected) return null
                return BackupRotationReview(expected, MessageDigest.getInstance("SHA-256").digest(snapshot))
            } finally { credential.fill(0) }
        } catch (_: Exception) { return null }
        catch (_: LinkageError) { return null }
        finally { input.fill('\u0000') }
    }

    fun preview(envelope: ByteArray, input: CharArray): BackupRestorePreview? {
        try {
            if (readState() != IdentityState.Uninitialized ||
                !IdentityBackup.hasSupportedEnvelopeShape(envelope)) return null
            val snapshot = envelope.copyOf()
            val credential = BackupCredential.decode(input)
            try {
                val generations = inspect(snapshot, credential)
                return BackupRestorePreview(java.util.Collections.unmodifiableList(generations.toList()),
                    MessageDigest.getInstance("SHA-256").digest(snapshot))
            } finally { credential.fill(0) }
        } catch (_: Exception) { return null }
        catch (_: LinkageError) { return null }
        finally { input.fill('\u0000') }
    }

    fun restoreConfirmed(confirmed: Boolean, preview: BackupRestorePreview,
                         envelope: ByteArray, input: CharArray): IdentityState.Ready? {
        try {
            if (!confirmed || readState() != IdentityState.Uninitialized ||
                !IdentityBackup.hasSupportedEnvelopeShape(envelope)) return null
            val snapshot = envelope.copyOf()
            if (!preview.matches(snapshot)) return null
            val credential = BackupCredential.decode(input)
            try {
                if (inspect(snapshot, credential) != preview.generations) return null
                val ready = restore(snapshot, credential)
                check(listOf(ready.identity) + ready.retained == preview.generations)
                return ready
            } finally { credential.fill(0) }
        } catch (_: Exception) { return null }
        catch (_: LinkageError) { return null }
        finally { input.fill('\u0000') }
    }

    companion object {
        fun forContext(context: Context): BackupWorkflow {
            val store = AndroidIdentityStore(context.applicationContext)
            return BackupWorkflow(store::state, { store.exportBackup(true, it) },
                { envelope, credential -> store.restoreBackup(true, envelope, credential) })
        }
    }
}
