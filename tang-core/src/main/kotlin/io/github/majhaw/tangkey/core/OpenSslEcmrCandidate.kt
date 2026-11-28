// SPDX-License-Identifier: GPL-3.0-only
package io.github.majhaw.tangkey.core

/**
 * Host qualification only. No native library is shipped in the Android APK.
 * Caller owns and must clear the private scalar buffer. No Java fallback.
 */
object OpenSslEcmrCandidate {
    init {
        System.loadLibrary("tangkey_ecmr")
    }

    fun recover(privateScalar: ByteArray, request: PublicJwk): PublicJwk {
        require(privateScalar.size == P521.SIZE) { "Invalid scalar length" }
        return PublicJwk.fromUncompressed(multiplyNative(privateScalar, request.uncompressed()))
    }

    private external fun multiplyNative(scalar: ByteArray, point: ByteArray): ByteArray
}
