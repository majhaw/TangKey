// SPDX-License-Identifier: GPL-3.0-only
package io.github.majhaw.tangkey.security

import android.content.Context
import java.net.Inet4Address
import java.net.InetAddress

/** Debug-only editor. Input is bounded, exact, and never resolves DNS. */
internal data class SettingsDraft(
    val port: String,
    val profiles: String,
    val restrictClients: Boolean,
    val clients: String,
    val vpnLocal: String = "",
    val vpnClients: String = ""
) {
    fun parse(): ServerSettings {
        require(port.matches(Regex("[0-9]{1,5}")))
        require(profiles.length <= 4096 && clients.length <= 1024 && vpnLocal.length <= 15 && vpnClients.length <= 1024)
        val trusted = linkedSetOf<WifiProfile>()
        for (line in if (profiles.isEmpty()) emptyList() else profiles.split('\n')) {
            require(line.length >= 19 && line[17] == ' ')
            require(trusted.add(WifiProfile.of(line.substring(18), line.substring(0, 17))))
            require(trusted.size <= 32)
        }
        val allowed = if (!restrictClients) {
            require(clients.isEmpty())
            null
        } else linkedSetOf<Inet4Address>().also { set ->
            for (line in if (clients.isEmpty()) emptyList() else clients.split('\n')) {
                require(set.add(privateIpv4(line)))
                require(set.size <= 64)
            }
        }
        val vpn = if (vpnLocal.isEmpty()) {
            require(vpnClients.isEmpty())
            null
        } else {
            val peers = linkedSetOf<Inet4Address>()
            for (line in vpnClients.split('\n')) {
                require(peers.add(privateIpv4(line)))
                require(peers.size <= 64)
            }
            VpnProfile(privateIpv4(vpnLocal), peers)
        }
        return ServerSettings(port.toInt(), trusted, allowed, vpn)
    }

    /** Add only the explicitly displayed profile if a fresh observation agrees.
     * Returns a draft only; caller must still confirm Save settings.
     */
    fun addDetectedProfile(displayed: WifiProfile, fresh: WifiProfile?): SettingsDraft? {
        if (fresh != displayed) return null
        return try {
            val settings = parse()
            if (displayed in settings.profiles) return this
            val line = "${displayed.bssid} ${displayed.ssid}"
            val next = copy(profiles = if (profiles.isEmpty()) line else "$profiles\n$line")
            next.parse()
            next
        } catch (_: IllegalArgumentException) { null }
    }

    companion object {
        private fun privateIpv4(line: String): Inet4Address {
            val parts = line.split('.')
            require(parts.size == 4 && parts.all { it.matches(Regex("0|[1-9][0-9]{0,2}")) })
            val numbers = parts.map { it.toInt() }
            require(numbers.all { it in 0..255 })
            val address = InetAddress.getByAddress(numbers.map { it.toByte() }.toByteArray()) as Inet4Address
            require(address.isSiteLocalAddress)
            return address
        }

        fun from(settings: ServerSettings) = SettingsDraft(
            settings.port.toString(),
            settings.profiles.sortedWith(compareBy(WifiProfile::bssid, WifiProfile::ssid))
                .joinToString("\n") { "${it.bssid} ${it.ssid}" },
            settings.allowedClients != null,
            settings.allowedClients.orEmpty().map { requireNotNull(it.hostAddress) }.sorted().joinToString("\n"),
            settings.vpnProfile?.localAddress?.hostAddress.orEmpty(),
            settings.vpnProfile?.clients.orEmpty().map { requireNotNull(it.hostAddress) }.sorted().joinToString("\n")
        )
    }
}

internal class SettingsPanelActions(
    private val read: () -> SettingsState,
    private val write: (SettingsState, ServerSettings) -> Boolean
) {
    enum class Outcome { SAVED, INVALID, UNAVAILABLE_OR_CHANGED }
    fun refresh(): SettingsState = try { read() } catch (_: Exception) { SettingsState.Unavailable }

    fun save(expected: SettingsState, draft: SettingsDraft): Outcome {
        if (expected == SettingsState.Unavailable) return Outcome.UNAVAILABLE_OR_CHANGED
        val settings = try { draft.parse() } catch (_: IllegalArgumentException) { return Outcome.INVALID }
        return try {
            if (write(expected, settings)) Outcome.SAVED else Outcome.UNAVAILABLE_OR_CHANGED
        } catch (_: Exception) { Outcome.UNAVAILABLE_OR_CHANGED }
    }

    companion object {
        fun forContext(context: Context): SettingsPanelActions {
            val app = context.applicationContext
            return SettingsPanelActions(
                { AndroidSettingsStore(app).load() },
                { expected, settings -> AndroidSettingsStore(app).saveIfCurrent(expected, settings) }
            )
        }
    }
}
