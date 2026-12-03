// SPDX-License-Identifier: GPL-3.0-only
package io.github.majhaw.tangkey.security

import android.os.SystemClock
import io.github.majhaw.tangkey.core.IdentityKeyring
import io.github.majhaw.tangkey.core.IdentityMaterial
import io.github.majhaw.tangkey.core.PublicIdentity
import java.util.Collections
import javax.crypto.BadPaddingException

/** No plaintext retained after inspection. Distinguish invalid shape from
 * failed authentication; a wrong credential and tampered tag are indistinguishable.
 */
internal fun authenticateImport(envelope: ByteArray, credential: ByteArray): ByteArray {
    if (!IdentityBackup.hasSupportedEnvelopeShape(envelope))
        throw IdentityUnavailableException(IdentityFailure.ARCHIVE_FORMAT)
    if (credential.size != IdentityBackup.CREDENTIAL_SIZE)
        throw IdentityUnavailableException(IdentityFailure.CREDENTIAL_FORMAT)
    return try {
        if (IdentityBackup.isKeyringEnvelope(envelope)) IdentityBackup.openKeyring(envelope, credential)
        else IdentityBackup.open(envelope, credential)
    } catch (_: BadPaddingException) {
        throw IdentityUnavailableException(IdentityFailure.ARCHIVE_AUTHENTICATION)
    } catch (_: IllegalArgumentException) {
        throw IdentityUnavailableException(IdentityFailure.ARCHIVE_FORMAT)
    } catch (_: Exception) {
        throw IdentityUnavailableException(IdentityFailure.STORAGE)
    }
}

/** Foreground-only single-use review. Owns an exact bounded ciphertext snapshot
 * and its credential for at most five minutes of observed elapsed time.
 * No plaintext private payload is retained. Close on pause/cancel/expiry.
 * An explicitly dispatched transaction owns the taken credential until finally.
 */
internal class IdentityImportSession private constructor(
    val expected: IdentityState,
    generations: List<PublicIdentity>,
    private val envelope: ByteArray,
    private var credential: ByteArray?,
    private val clock: () -> Long,
    private val started: Long
) : AutoCloseable {
    val generations: List<PublicIdentity> = Collections.unmodifiableList(generations.toList())

    @Synchronized fun expired(): Boolean {
        val now = clock()
        if (now < started || now - started >= 300_000L) close()
        return credential == null
    }

    fun commit(confirmed: Boolean, store: AndroidIdentityStore): IdentityState.Ready {
        val key = synchronized(this) {
            if (!confirmed || expired()) {
                close()
                throw IdentityUnavailableException(IdentityFailure.EXPIRED)
            }
            requireNotNull(credential).also { credential = null }
        }
        try {
            val result = store.importBackup(true, expected, envelope, key)
            check(listOf(result.identity) + result.retained == generations)
            return result
        } finally { key.fill(0) }
    }

    @Synchronized override fun close() {
        credential?.fill(0)
        credential = null
    }

    companion object {
        fun prepare(expected: IdentityState, envelope: ByteArray, input: CharArray,
                    clock: () -> Long = SystemClock::elapsedRealtime,
                    forVerification: Boolean = false): IdentityImportSession {
            var key: ByteArray? = null
            try {
                if (expected == IdentityState.Unavailable)
                    throw IdentityUnavailableException(IdentityFailure.UNAVAILABLE)
                if (!IdentityBackup.hasSupportedEnvelopeShape(envelope))
                    throw IdentityUnavailableException(IdentityFailure.ARCHIVE_FORMAT)
                val snapshot = envelope.copyOf()
                val decoded = try { BackupCredential.decode(input) }
                catch (_: IllegalArgumentException) {
                    throw IdentityUnavailableException(IdentityFailure.CREDENTIAL_FORMAT)
                }
                key = decoded
                val payload = authenticateImport(snapshot, decoded)
                val identities = try {
                    if (IdentityBackup.isKeyringEnvelope(snapshot)) IdentityKeyring.metadata(payload).generations
                    else listOf(IdentityMaterial.metadata(payload))
                } finally { payload.fill(0) }
                if (!forVerification && expected is IdentityState.Ready &&
                    identities == listOf(expected.identity) + expected.retained)
                    throw IdentityUnavailableException(IdentityFailure.IDENTICAL_IDENTITY)
                return IdentityImportSession(expected, identities, snapshot, decoded, clock, clock()).also { key = null }
            } finally {
                key?.fill(0)
                input.fill('\u0000')
            }
        }
    }
}

/** Point-in-time verification only. No status is stored or mutation authorized. */
internal fun verifyCurrentArchive(envelope: ByteArray, input: CharArray, readState: () -> IdentityState): List<PublicIdentity> {
    try {
        val expected = readState() as? IdentityState.Ready
            ?: throw IdentityUnavailableException(IdentityFailure.UNAVAILABLE)
        return IdentityImportSession.prepare(expected, envelope, input, forVerification = true).use { review ->
            if (review.generations != listOf(expected.identity) + expected.retained)
                throw IdentityUnavailableException(IdentityFailure.ARCHIVE_MISMATCH)
            if (readState() != expected)
                throw IdentityUnavailableException(IdentityFailure.STALE)
            review.generations
        }
    } finally { input.fill('\u0000') }
}

internal fun identityFailureMessage(error: Throwable): String = when {
    error is RecoveryIdentityBusyException -> "Stop Recovery before modifying the identity."
    error is IdentityUnavailableException -> when (error.reason) {
        IdentityFailure.STALE -> "The identity changed. Refresh and review it again."
        IdentityFailure.CAPACITY -> "Maximum number of key generations reached. Delete an existing generation before creating a new one."
        IdentityFailure.UNAVAILABLE -> "Identity unavailable. Use explicit identity deletion only if the keys are no longer needed or a recoverable backup exists."
        IdentityFailure.ARCHIVE_FORMAT -> "Unsupported, malformed or invalid identity archive."
        IdentityFailure.ARCHIVE_AUTHENTICATION -> "Archive authentication failed: incorrect recovery credential or damaged archive."
        IdentityFailure.ARCHIVE_MISMATCH -> "The authenticated archive does not match all current identity generations."
        IdentityFailure.IDENTICAL_IDENTITY -> "The authenticated archive is identical to the current identity. Import refused; no keys changed."
        IdentityFailure.CREDENTIAL_FORMAT -> "Enter exactly 64 lowercase hexadecimal characters."
        IdentityFailure.EXPIRED -> "Confirmation expired or was cancelled. Authenticate the archive again."
        IdentityFailure.STORAGE -> "Identity storage or cryptographic operation failed. Refresh identity status before retrying."
    }
    else -> "Operation failed. Refresh identity status before retrying."
}
