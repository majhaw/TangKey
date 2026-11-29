// SPDX-License-Identifier: GPL-3.0-only
package io.github.majhaw.tangkey.security

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.location.LocationManager
import android.net.ConnectivityManager
import android.net.LinkProperties
import android.net.Network
import android.net.NetworkCapabilities
import android.net.wifi.SupplicantState
import android.net.wifi.WifiInfo
import android.net.wifi.WifiManager
import android.os.Build
import java.net.Inet4Address
import java.net.InetAddress

/**
 * Experimental, single-use default Wi-Fi observer. Caller owns start/close and runtime
 * permission UI; no network is requested, bound or listened to here.
 * A live read corroborates callback evidence; uncertainty invalidates the gate.
 */
@Suppress("DEPRECATION")
internal class AndroidNetworkMonitor(context: Context) : AutoCloseable {
    private val app = context.applicationContext
    private val connectivity = requireNotNull(app.getSystemService(ConnectivityManager::class.java))
    private val wifi = requireNotNull(app.getSystemService(WifiManager::class.java))
    private val location = requireNotNull(app.getSystemService(LocationManager::class.java))
    private val modern = Build.VERSION.SDK_INT >= 31
    private val gate = WifiObservationGate(modern)
    val policy = androidRecoveryPolicy(::probe)
    private var callback: ConnectivityManager.NetworkCallback? = null
    private var closed = false

    @Synchronized fun start(): Boolean {
        if (closed) return false
        if (safe { permissions() } != true) {
            if (callback != null) close()
            return false
        }
        if (callback != null) return true
        val cb = if (Build.VERSION.SDK_INT >= 31) ModernCallback(this) else LegacyCallback(this)
        return try {
            connectivity.registerDefaultNetworkCallback(cb)
            callback = cb
            true
        } catch (_: Exception) {
            close()
            false
        }
    }

    @Synchronized override fun close() {
        if (closed) return
        closed = true
        gate.close()
        policy.stop()
        val cb = callback
        callback = null
        if (cb != null) safe { connectivity.unregisterNetworkCallback(cb) }
    }

    private fun has(permission: String) =
        app.checkSelfPermission(permission) == PackageManager.PERMISSION_GRANTED

    private fun permissions() = has(Manifest.permission.ACCESS_NETWORK_STATE) &&
        has(Manifest.permission.ACCESS_WIFI_STATE) &&
        has(Manifest.permission.ACCESS_FINE_LOCATION) && location.isLocationEnabled &&
        (Build.VERSION.SDK_INT < 37 || has(Manifest.permission.ACCESS_LOCAL_NETWORK))

    private fun eligible(caps: NetworkCapabilities): Boolean =
        caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) &&
        !caps.hasTransport(NetworkCapabilities.TRANSPORT_VPN) &&
        !caps.hasTransport(NetworkCapabilities.TRANSPORT_CELLULAR) &&
        !caps.hasTransport(NetworkCapabilities.TRANSPORT_ETHERNET) &&
        !caps.hasTransport(NetworkCapabilities.TRANSPORT_BLUETOOTH) &&
        !caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI_AWARE) &&
        caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_NOT_VPN) &&
        caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_NOT_SUSPENDED)

    private fun profile(info: WifiInfo?): WifiProfile? = safe {
        if (info == null || info.supplicantState != SupplicantState.COMPLETED) return@safe null
        val ssid = info.ssid ?: return@safe null
        // Only Android's quoted UTF-8 representation is qualified, not hex or redacted SSIDs.
        if (ssid.length < 2 || ssid.first() != '"' || ssid.last() != '"') return@safe null
        WifiProfile.of(ssid.substring(1, ssid.lastIndex), info.bssid ?: return@safe null)
    }

    private fun link(properties: LinkProperties): WifiInterface? = safe {
        val name = properties.interfaceName ?: return@safe null
        val address = properties.linkAddresses.filter { it.address is Inet4Address }.singleOrNull()
            ?: return@safe null
        val ip = address.address as Inet4Address
        val subnet = PrivateIpv4Subnet(ip, address.prefixLength)
        // An actual connected route, not a gateway route, must cover this exact prefix.
        if (properties.routes.none { route ->
                !route.hasGateway() && route.`interface` == name &&
                    route.destination.prefixLength == address.prefixLength &&
                    route.destination.contains(ip)
            }) return@safe null
        WifiInterface(name, subnet)
    }

    /** A diagnostic observation, never a permission to open a listener. */
    internal fun inspectLink(): WifiLink? = probe()

    /** For optional network-specific DNS-SD only; the native socket still
     * verifies its own device and endpoints. No all-network fallback.
     */
    internal fun verifiedNetwork(binding: RecoveryBinding): Network? = safe {
        if (!policy.bindingCurrent(binding)) return@safe null
        val network = connectivity.activeNetwork ?: return@safe null
        val observed = inspectLink() ?: return@safe null
        if (observed.interfaceName != binding.interfaceName ||
            observed.subnet.localAddress != binding.localAddress ||
            observed.subnet.prefixLength != binding.prefixLength ||
            connectivity.activeNetwork != network || !policy.bindingCurrent(binding)) null
        else network
    }

    private fun probe(): WifiLink? = gate.probe read@{
        if (!permissions() || connectivity.boundNetworkForProcess != null) return@read null
        val network = connectivity.activeNetwork ?: return@read null
        val caps = connectivity.getNetworkCapabilities(network) ?: return@read null
        if (!eligible(caps)) return@read null
        val properties = connectivity.getLinkProperties(network) ?: return@read null
        val local = link(properties) ?: return@read null
        // The legacy primary connection is independent corroboration, not the source
        // of callback identity on API 31+. Ambiguous/concurrent Wi-Fi is rejected
        // when the primary connection disagrees, including its IPv4 address.
        val info = wifi.connectionInfo ?: return@read null
        val identity = profile(info) ?: return@read null
        val rawIp = info.ipAddress
        val ip = InetAddress.getByAddress(ByteArray(4) { (rawIp ushr (8 * it)).toByte() })
        if (ip != local.subnet.localAddress || connectivity.activeNetwork != network ||
            connectivity.boundNetworkForProcess != null || !permissions()) return@read null
        FreshWifiEvidence(network.networkHandle, identity, local)
    }

    private fun available(network: Network) = gate.available(network.networkHandle)
    private fun lost(network: Network) = gate.lost(network.networkHandle)
    private fun blocked(network: Network, blocked: Boolean) = gate.blocked(network.networkHandle, blocked)
    private fun capabilities(network: Network, caps: NetworkCapabilities) {
        val valid = safe { eligible(caps) } == true
        val identity = if (valid && modern) profile(caps.transportInfo as? WifiInfo) else null
        gate.capabilities(network.networkHandle, valid, identity)
    }
    private fun properties(network: Network, properties: LinkProperties) =
        gate.link(network.networkHandle, link(properties))

    // Separate class prevents using the API 31 constructor on Android 10/11.
    private class LegacyCallback(private val owner: AndroidNetworkMonitor) :
        ConnectivityManager.NetworkCallback() {
        override fun onAvailable(network: Network) = owner.available(network)
        override fun onLost(network: Network) = owner.lost(network)
        override fun onCapabilitiesChanged(network: Network, caps: NetworkCapabilities) =
            owner.capabilities(network, caps)
        override fun onLinkPropertiesChanged(network: Network, properties: LinkProperties) =
            owner.properties(network, properties)
        override fun onBlockedStatusChanged(network: Network, blocked: Boolean) =
            owner.blocked(network, blocked)
    }

    @android.annotation.TargetApi(31)
    private class ModernCallback(private val owner: AndroidNetworkMonitor) :
        ConnectivityManager.NetworkCallback(ConnectivityManager.NetworkCallback.FLAG_INCLUDE_LOCATION_INFO) {
        override fun onAvailable(network: Network) = owner.available(network)
        override fun onLost(network: Network) = owner.lost(network)
        override fun onCapabilitiesChanged(network: Network, caps: NetworkCapabilities) =
            owner.capabilities(network, caps)
        override fun onLinkPropertiesChanged(network: Network, properties: LinkProperties) =
            owner.properties(network, properties)
        override fun onBlockedStatusChanged(network: Network, blocked: Boolean) =
            owner.blocked(network, blocked)
    }

    private inline fun <T> safe(block: () -> T): T? = try { block() } catch (_: Exception) { null }
}
