// SPDX-License-Identifier: GPL-3.0-only
package io.github.majhaw.tangkey

internal object ServerDefaults {
    const val PORT = 9090
    fun isValidPort(port: Int): Boolean = port in 1024..65535
}
