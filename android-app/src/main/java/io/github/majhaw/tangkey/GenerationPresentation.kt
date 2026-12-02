// SPDX-License-Identifier: GPL-3.0-only
package io.github.majhaw.tangkey

import io.github.majhaw.tangkey.core.IdentityKeyring
import io.github.majhaw.tangkey.core.PublicIdentity
import io.github.majhaw.tangkey.security.IdentityState

internal const val FULL_KEYRING_MESSAGE =
    "Maximum number of key generations reached. Delete an existing generation before creating a new one."

internal fun generationLabel(index: Int): String {
    require(index in 0 until IdentityKeyring.MAX_GENERATIONS)
    return if (index == 0) "Active generation" else "Retained generation $index"
}

internal fun generationLabel(ready: IdentityState.Ready, identity: PublicIdentity): String {
    val index = (listOf(ready.identity) + ready.retained).indexOf(identity)
    return generationLabel(index)
}

internal fun rotationAtCapacity(generations: Int?): Boolean =
    generations != null && generations >= IdentityKeyring.MAX_GENERATIONS

/** Null means the selection is complete, not authorization to mutate.
 * Acknowledgement, Recovery and exact-snapshot storage checks remain separate.
 */
internal fun deletionSelectionReason(ready: IdentityState.Ready?, selected: PublicIdentity?,
                                     replacement: PublicIdentity?): String? = when {
    ready == null -> "A readable identity is required."
    selected == null || selected !in listOf(ready.identity) + ready.retained -> "Select a generation to delete."
    selected == ready.identity && ready.retained.isNotEmpty() && replacement !in ready.retained ->
        "Select the replacement active generation."
    else -> null
}
