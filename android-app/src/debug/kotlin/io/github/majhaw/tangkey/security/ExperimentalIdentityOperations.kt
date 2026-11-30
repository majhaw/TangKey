// SPDX-License-Identifier: GPL-3.0-only
package io.github.majhaw.tangkey.security

import android.util.AtomicFile
import java.io.File
import java.security.KeyStore

/** Debug-only destructive operation; exact snapshot, shared mutation lock, no auto repair. */
internal fun AndroidIdentityStore.resetExperimental(confirmed: Boolean, expected: IdentityState.Ready): IdentityState =
    withExclusiveMutation {
        check(confirmed)
        try {
            check(state() == expected)
            val known = setOf("initialized", "initialized.bak", "initialized.new",
                "identity.enc", "identity.enc.bak", "identity.enc.new")
            check(directory.list()?.all { it in known } == true)
            fun keyStore() = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
            keyStore().deleteEntry(alias)
            check(!keyStore().containsAlias(alias))
            AtomicFile(File(directory, "identity.enc")).delete()
            check(directory.list()?.none { it.startsWith("identity.enc") } == true)
            AtomicFile(File(directory, "initialized")).delete()
            check(directory.delete())
            check(state() == IdentityState.Uninitialized)
            IdentityState.Uninitialized
        } catch (_: Exception) { throw IdentityUnavailableException() }
    }
