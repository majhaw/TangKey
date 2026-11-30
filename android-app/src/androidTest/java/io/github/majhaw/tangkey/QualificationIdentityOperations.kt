// SPDX-License-Identifier: GPL-3.0-only
package io.github.majhaw.tangkey

import io.github.majhaw.tangkey.security.*

/** Fixtures now exercise the same authenticated mutation boundary as product UI. */
internal fun AndroidIdentityStore.rotate(confirmed: Boolean, expected: IdentityState.Ready): IdentityState.Ready {
    check(confirmed)
    return exportBackup(true, expected).use { archive ->
        rotateWithVerifiedBackup(true, true, expected, archive.envelope, archive.credential)
    }
}

internal fun AndroidIdentityStore.exportBackup(confirmed: Boolean): EncryptedIdentityBackup {
    check(confirmed)
    val expected = state() as? IdentityState.Ready ?: throw IdentityUnavailableException()
    return exportBackup(true, expected)
}
