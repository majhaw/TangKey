// SPDX-License-Identifier: GPL-3.0-only
package io.github.majhaw.tangkey.security

import android.content.Context

/** Debug rotation action boundary; no saved authorization or network activation. */
internal class RotationActions(
    private val read: () -> IdentityState,
    private val rotate: (IdentityState.Ready, ByteArray, ByteArray) -> IdentityState.Ready
) {
    fun rotateReviewed(confirmed: Boolean, recoveryAcknowledged: Boolean,
                       review: BackupRotationReview, envelope: ByteArray,
                       input: CharArray): IdentityState.Ready? {
        try {
            if (!confirmed || !recoveryAcknowledged ||
                !IdentityBackup.hasSupportedEnvelopeShape(envelope)) return null
            val snapshot = envelope.copyOf()
            if (!review.matches(snapshot)) return null
            return rotateConfirmed(true, true, review.expected, snapshot, input)
        } catch (_: Exception) { return null }
        catch (_: LinkageError) { return null }
        finally { input.fill('\u0000') }
    }

    fun rotateConfirmed(confirmed: Boolean, recoveryAcknowledged: Boolean,
                        expected: IdentityState.Ready, envelope: ByteArray,
                        input: CharArray): IdentityState.Ready? {
        try {
            if (!confirmed || !recoveryAcknowledged || read() != expected ||
                !IdentityBackup.hasSupportedEnvelopeShape(envelope)) return null
            val snapshot = envelope.copyOf()
            val credential = BackupCredential.decode(input)
            try {
                val ready = rotate(expected, snapshot, credential)
                check(ready.retained == listOf(expected.identity) + expected.retained)
                check(ready.identity != expected.identity)
                return ready
            } finally { credential.fill(0) }
        } catch (_: Exception) { return null }
        catch (_: LinkageError) { return null }
        finally { input.fill('\u0000') }
    }

    companion object {
        fun forContext(context: Context): RotationActions {
            val store = AndroidIdentityStore(context.applicationContext)
            return RotationActions(store::state) { expected, archive, credential ->
                store.rotateWithVerifiedBackup(true, true, expected, archive, credential)
            }
        }
    }
}
