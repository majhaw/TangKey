// SPDX-License-Identifier: GPL-3.0-only
package io.github.majhaw.tangkey.security

import android.content.Context
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.system.OsConstants
import java.net.Inet4Address

/** Bind-only diagnostic; not authorization evidence. */
internal class WifiBindDiagnostic(
    private val snapshot: () -> Candidate?,
    private val bind: (ByteArray, ByteArray) -> Int
) {
    data class Candidate(val handle: Long, val device: String, val subnet: PrivateIpv4Subnet) {
        init { require(device.matches(Regex("[A-Za-z0-9_.-]{1,15}")) && device !in setOf("lo", ".", "..")) }
    }
    enum class Status { BOUND_NOT_LISTENING, NO_ELIGIBLE_WIFI, NETWORK_CHANGED, UNAVAILABLE, FAILED }
    data class Result(val status: Status, val stage: Int = 0, val errno: Int = 0)

    fun run(): Result = try {
        val before = snapshot()
        if (before == null) Result(Status.NO_ELIGIBLE_WIFI)
        else {
            val code = bind(before.device.toByteArray(Charsets.US_ASCII), before.subnet.localAddress.address)
            if (snapshot() != before) Result(Status.NETWORK_CHANGED)
            else if (code == 0) Result(Status.BOUND_NOT_LISTENING)
            else {
                val stage = code / 1000
                val errno = code % 1000
                val unavailable = stage in 2..3 && errno in setOf(0, OsConstants.EPERM,
                    OsConstants.EACCES, OsConstants.ENOPROTOOPT, OsConstants.EOPNOTSUPP)
                Result(if (unavailable) Status.UNAVAILABLE else Status.FAILED, stage, errno)
            }
        }
    } catch (_: Exception) { Result(Status.FAILED) }
      catch (_: LinkageError) { Result(Status.FAILED) }

    companion object {
        fun forContext(context: Context): WifiBindDiagnostic {
            val manager = requireNotNull(context.getSystemService(ConnectivityManager::class.java))
            return WifiBindDiagnostic({ readCandidate(manager) }) { device, ip ->
                IngressCapabilityProbe.probeWifiBind(device, ip)
            }
        }

        internal fun readCandidate(manager: ConnectivityManager): Candidate? {
            if (manager.boundNetworkForProcess != null) return null
            val active = manager.activeNetwork ?: return null
            val caps = manager.getNetworkCapabilities(active) ?: return null
            if (!caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) ||
                !caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_NOT_VPN) ||
                !caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_NOT_SUSPENDED) ||
                listOf(NetworkCapabilities.TRANSPORT_VPN, NetworkCapabilities.TRANSPORT_CELLULAR,
                    NetworkCapabilities.TRANSPORT_ETHERNET, NetworkCapabilities.TRANSPORT_BLUETOOTH,
                    NetworkCapabilities.TRANSPORT_WIFI_AWARE).any(caps::hasTransport)) return null
            val properties = manager.getLinkProperties(active) ?: return null
            val device = properties.interfaceName ?: return null
            val address = properties.linkAddresses.filter { it.address is Inet4Address }.singleOrNull() ?: return null
            val ip = address.address as Inet4Address
            val subnet = try { PrivateIpv4Subnet(ip, address.prefixLength) }
                         catch (_: IllegalArgumentException) { return null }
            if (properties.routes.none {
                !it.hasGateway() && it.`interface` == device &&
                    it.destination.prefixLength == address.prefixLength && it.destination.contains(ip)
            }) return null
            if (manager.activeNetwork != active || manager.boundNetworkForProcess != null) return null
            return Candidate(active.networkHandle, device, subnet)
        }
    }
}
