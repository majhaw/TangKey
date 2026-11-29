// SPDX-License-Identifier: GPL-3.0-only
package io.github.majhaw.tangkey.security

import android.annotation.TargetApi
import android.content.Context
import android.net.Network
import android.net.nsd.NsdManager
import android.net.nsd.NsdServiceInfo
import java.util.concurrent.atomic.AtomicBoolean

/** Opt-in network-specific DNS-SD. No fallback to all interfaces, no identity
 * thumbprints in TXT metadata. Discovery is not authentication or Clevis proof.
 * Registration/unregistration are asynchronous; cached records may remain.
 */
@TargetApi(33)
internal class NetworkDiscovery private constructor(
    private val manager: NsdManager,
    network: Network,
    port: Int
) : AutoCloseable {
    private val closed = AtomicBoolean()
    private val unregisterStarted = AtomicBoolean()
    private val listener = object : NsdManager.RegistrationListener {
        override fun onServiceRegistered(serviceInfo: NsdServiceInfo) {
            if (closed.get()) unregister()
        }
        override fun onRegistrationFailed(serviceInfo: NsdServiceInfo, errorCode: Int) {
            closed.set(true)
        }
        override fun onServiceUnregistered(serviceInfo: NsdServiceInfo) { }
        override fun onUnregistrationFailed(serviceInfo: NsdServiceInfo, errorCode: Int) {
            // No fallback or re-registration by this instance.
            closed.set(true)
        }
    }
    init {
        val info = NsdServiceInfo().apply {
            serviceName = "TangKey"
            serviceType = "_http._tcp."
            setPort(port)
            setNetwork(network)
            setAttribute("path", "/adv")
            setAttribute("protocol", "tang")
        }
        manager.registerService(info, NsdManager.PROTOCOL_DNS_SD, listener)
    }

    private fun unregister() {
        if (unregisterStarted.compareAndSet(false, true)) {
            try { manager.unregisterService(listener) }
            catch (_: Exception) { unregisterStarted.set(false) }
        }
    }

    override fun close() {
        closed.set(true)
        unregister()
    }

    companion object {
        fun open(context: Context, network: Network, port: Int): NetworkDiscovery =
            NetworkDiscovery(requireNotNull(context.getSystemService(NsdManager::class.java)), network, port)
    }
}
