// SPDX-License-Identifier: GPL-3.0-only
package io.github.majhaw.tangkey.security

import android.content.ContentResolver
import android.net.Uri
import java.io.InputStream
import java.io.OutputStream

/**
 * Encrypted bytes only. No recovery credential or plaintext passes this boundary.
 * Readback verifies bytes, not provider durability, atomicity or authenticity.
 * A failed write may leave an incomplete document; never silently retry/delete it.
 * Invoke only for user-selected documents, off the UI thread.
 */
internal object EncryptedArchiveIo {
    fun read(open: () -> InputStream): ByteArray = open().use { input ->
        val buffer = ByteArray(IdentityBackup.MAX_ENVELOPE_SIZE + 1)
        var used = 0
        while (used < buffer.size) {
            val count = input.read(buffer, used, buffer.size - used)
            if (count < 0) break
            check(count > 0)
            used += count
        }
        require(used <= IdentityBackup.MAX_ENVELOPE_SIZE)
        buffer.copyOf(used).also { require(IdentityBackup.hasSupportedEnvelopeShape(it)) }
    }

    /** Snapshot caller bytes before opening provider; verify exact readback.
     * Invalid input must never open or truncate the destination.
     */
    fun writeVerified(envelope: ByteArray, output: () -> OutputStream, input: () -> InputStream): Boolean {
        val snapshot = envelope.copyOf()
        if (!IdentityBackup.hasSupportedEnvelopeShape(snapshot)) return false
        return try {
            output().use { stream ->
                stream.write(snapshot)
                stream.flush()
            }
            read(input).contentEquals(snapshot)
        } catch (_: Exception) { false }
    }

    fun readDocument(resolver: ContentResolver, uri: Uri): ByteArray {
        require(uri.scheme == ContentResolver.SCHEME_CONTENT)
        return read { requireNotNull(resolver.openInputStream(uri)) }
    }

    fun writeDocument(resolver: ContentResolver, uri: Uri, envelope: ByteArray): Boolean {
        if (uri.scheme != ContentResolver.SCHEME_CONTENT) return false
        return writeVerified(envelope,
            { requireNotNull(resolver.openOutputStream(uri, "wt")) },
            { requireNotNull(resolver.openInputStream(uri)) })
    }
}
