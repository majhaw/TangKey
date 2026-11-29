// SPDX-License-Identifier: GPL-3.0-only
package io.github.majhaw.tangkey.security

import android.system.OsConstants

/** Diagnostic only; neither loopback success nor failure authorizes LAN recovery. */
internal object IngressCapabilityProbe {
    init { System.loadLibrary("tangkey_ingress_probe") }

    enum class Status { LOOPBACK_INHERITED, UNAVAILABLE, FAILED }
    data class Result(val status: Status, val stage: Int, val errno: Int)

    fun probeLoopback(): Result {
        val code = probeLoopbackNative()
        if (code == 0) return Result(Status.LOOPBACK_INHERITED, 0, 0)
        val stage = code / 1000
        val errno = code % 1000
        val optionStage = stage == 2 || stage == 3 || stage == 8
        val unsupported = errno in setOf(OsConstants.EPERM, OsConstants.EACCES,
            OsConstants.ENOPROTOOPT, OsConstants.EOPNOTSUPP)
        val mismatch = (stage == 3 || stage == 8) && errno == 0
        return Result(
            if (optionStage && (unsupported || mismatch)) Status.UNAVAILABLE else Status.FAILED,
            stage, errno
        )
    }

    internal fun probeWifiBind(device: ByteArray, ipv4: ByteArray): Int =
        probeWifiBindNative(device, ipv4)

    internal interface ListenerCallbacks {
        fun current(): Boolean
        fun ready(port: Int): Boolean
    }

    internal fun probeWifiListener(device: ByteArray, ipv4: ByteArray, prefix: Int,
                                   callbacks: ListenerCallbacks): Int =
        probeWifiListenerNative(device, ipv4, prefix, callbacks)

    private external fun probeWifiListenerNative(device: ByteArray, ipv4: ByteArray,
                                                prefix: Int, callbacks: ListenerCallbacks): Int
    private external fun probeWifiBindNative(device: ByteArray, ipv4: ByteArray): Int
    private external fun probeLoopbackNative(): Int
}
