// SPDX-License-Identifier: GPL-3.0-only
package io.github.majhaw.tangkey.security

import android.content.Context
import io.github.majhaw.tangkey.core.PublicIdentity

internal class RetirementActions(
    private val read: () -> IdentityState,
    private val retire: (IdentityState.Ready, PublicIdentity, ByteArray, ByteArray) -> IdentityState.Ready
) {
    fun retireReviewed(confirmed: Boolean, acknowledged: Boolean, review: BackupRotationReview,
                       selected: PublicIdentity, envelope: ByteArray, input: CharArray): IdentityState.Ready? {
        try {
            if (!confirmed || !acknowledged || selected !in review.expected.retained ||
                read() != review.expected || !IdentityBackup.hasSupportedEnvelopeShape(envelope)) return null
            val snapshot = envelope.copyOf()
            if (!review.matches(snapshot)) return null
            val credential = BackupCredential.decode(input)
            try {
                val result = retire(review.expected, selected, snapshot, credential)
                check(result.identity == review.expected.identity &&
                    result.retained == review.expected.retained.filter { it != selected })
                return result
            } finally { credential.fill(0) }
        } catch (_: Exception) { return null }
        catch (_: LinkageError) { return null }
        finally { input.fill('\u0000') }
    }

    companion object {
        fun forContext(context: Context): RetirementActions {
            val store = AndroidIdentityStore(context.applicationContext)
            return RetirementActions(store::state) { expected, selected, archive, credential ->
                store.retireWithVerifiedBackup(true, true, expected, selected, archive, credential)
            }
        }
    }
}
