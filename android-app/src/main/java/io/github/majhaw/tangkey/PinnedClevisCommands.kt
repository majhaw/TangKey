// SPDX-License-Identifier: GPL-3.0-only
package io.github.majhaw.tangkey

import java.util.Base64

/** Display-only commands derived from a published listener snapshot. No device access. */
internal class PinnedClevisCommands private constructor(val configuration: String) {
    val encrypt = "clevis encrypt tang '$configuration'"
    val luksBindTemplate = "clevis luks bind -d '/REPLACE_WITH_VERIFIED_DISPOSABLE_LUKS2_DEVICE' tang '$configuration'"

    companion object {
        private val endpoint = Regex("http://([0-9]{1,3}(?:\\.[0-9]{1,3}){3}):([0-9]{1,5})")
        private val thumbprint = Regex("[A-Za-z0-9_-]{43}")

        fun from(url: String, signingKid: String): PinnedClevisCommands? {
            val match = endpoint.matchEntire(url) ?: return null
            val host = match.groupValues[1]
            val octets = host.split('.').map { it.toIntOrNull() ?: return null }
            if (octets.any { it !in 0..255 } || octets.joinToString(".") != host) return null
            if (!(octets[0] == 10 || (octets[0] == 172 && octets[1] in 16..31) ||
                    (octets[0] == 192 && octets[1] == 168))) return null
            val port = match.groupValues[2].toIntOrNull() ?: return null
            if (!ServerDefaults.isValidPort(port) || port.toString() != match.groupValues[2]) return null
            if (!thumbprint.matches(signingKid)) return null
            val decoded = try { Base64.getUrlDecoder().decode(signingKid) }
                catch (_: IllegalArgumentException) { return null }
            if (decoded.size != 32 || Base64.getUrlEncoder().withoutPadding().encodeToString(decoded) != signingKid)
                return null
            // Both fields have a strict ASCII grammar; neither can escape JSON or shell quoting.
            return PinnedClevisCommands("""{"url":"$url","thp":"$signingKid"}""")
        }
    }
}
