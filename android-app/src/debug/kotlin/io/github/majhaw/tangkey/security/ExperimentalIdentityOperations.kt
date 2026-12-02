// SPDX-License-Identifier: GPL-3.0-only
package io.github.majhaw.tangkey.security

/** Debug-only entrypoint retains exact readable snapshot requirement. Product
 * deletion records the same durable history, preventing automatic regeneration.
 */
internal fun AndroidIdentityStore.resetExperimental(confirmed: Boolean, expected: IdentityState.Ready): IdentityState =
    deleteIdentity(confirmed, expected)
