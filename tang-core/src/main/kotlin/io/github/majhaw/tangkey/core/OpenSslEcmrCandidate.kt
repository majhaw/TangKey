// SPDX-License-Identifier: GPL-3.0-only
package io.github.majhaw.tangkey.core

/**
 * Experimental host and Android debug qualification only. Not a production provider.
 * Caller owns and must clear the private scalar buffer. No Java fallback.
 */
object OpenSslEcmrCandidate {
    init {
        System.loadLibrary("tangkey_ecmr")
    }

    fun recover(privateScalar: ByteArray, request: PublicJwk): PublicJwk {
        require(privateScalar.size == P521.SIZE) { "Invalid scalar length" }
        return consumeRecoveredPoint(multiplyNative(privateScalar, request.uncompressed()))
    }

    fun providerVersion(): String = versionNative()

    private external fun versionNative(): String
    private external fun multiplyNative(scalar: ByteArray, point: ByteArray): ByteArray
}

/** Takes ownership of the raw JNI result, not the caller's private scalar. */
internal fun consumeRecoveredPoint(bytes: ByteArray): PublicJwk {
    try { return PublicJwk.fromUncompressed(bytes) }
    finally { bytes.fill(0) }
}
