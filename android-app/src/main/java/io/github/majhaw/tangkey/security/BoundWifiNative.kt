// SPDX-License-Identifier: GPL-3.0-only
package io.github.majhaw.tangkey.security

/** Single native I/O owner. No descriptor crosses the JNI boundary. */
internal object BoundWifiNative {
    init { System.loadLibrary("tangkey_ingress_probe") }

    interface Callbacks {
        fun current(): Boolean
        fun ready(): Boolean
        fun accepted(peer: ByteArray): Boolean
        fun received(bytes: ByteArray): Int
        fun responseStatus(): Int
        fun response(): ByteArray?
        fun deliveryCurrent(): Boolean
        fun childClosed(responseWritten: Boolean = false)
    }

    fun run(binding: RecoveryBinding, port: Int, callbacks: Callbacks): Int {
        val device = requireNotNull(binding.interfaceName)
        require(port in 1024..65535)
        val vpnClients = binding.vpnClients?.let { peers ->
            require(peers.size in 1..64)
            ByteArray(peers.size * 4).also { packed ->
                peers.forEachIndexed { index, address -> address.address.copyInto(packed, index * 4) }
            }
        }
        return runNative(device.toByteArray(Charsets.US_ASCII),
            binding.localAddress.address, binding.prefixLength, port, vpnClients, callbacks)
    }

    private external fun runNative(device: ByteArray, ipv4: ByteArray, prefix: Int,
                                   port: Int, vpnClients: ByteArray?, callbacks: Callbacks): Int
}
