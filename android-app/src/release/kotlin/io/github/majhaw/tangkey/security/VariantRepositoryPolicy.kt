// SPDX-License-Identifier: GPL-3.0-only
package io.github.majhaw.tangkey.security

internal object VariantRepositoryPolicy {
    fun accepts(namespace: String): Boolean = namespace == "primary"
}
