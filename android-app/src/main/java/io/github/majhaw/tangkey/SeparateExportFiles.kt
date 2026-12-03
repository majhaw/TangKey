// SPDX-License-Identifier: GPL-3.0-only
package io.github.majhaw.tangkey

import android.os.ParcelFileDescriptor
import android.system.Os
import android.system.OsConstants
import io.github.majhaw.tangkey.security.EncryptedArchiveIo
import java.io.InputStream
import java.io.OutputStream

/**
 * Both descriptors must be opened in non-truncating "rw" mode and held by the
 * caller for the entire write. URI equality alone is not physical identity.
 * Refuse non-regular/non-seekable objects and inode collisions before writing.
 * Provider-backed proxies may still alias: check actual archive visibility and
 * the second descriptor/URI again before any credential truncation.
 * This is not a transaction or a guarantee against dishonest providers.
 */
internal class SeparateExportFiles(
    private val archive: ParcelFileDescriptor,
    private val credential: ParcelFileDescriptor
) {
    fun distinct(): Boolean = try {
        val a = Os.fstat(archive.fileDescriptor)
        val b = Os.fstat(credential.fileDescriptor)
        OsConstants.S_ISREG(a.st_mode) && OsConstants.S_ISREG(b.st_mode) &&
            a.st_ino != 0L && b.st_ino != 0L &&
            (a.st_dev != b.st_dev || a.st_ino != b.st_ino) &&
            readWrite(archive) && readWrite(credential) &&
            Os.lseek(archive.fileDescriptor, 0L, OsConstants.SEEK_SET) == 0L &&
            Os.lseek(credential.fileDescriptor, 0L, OsConstants.SEEK_SET) == 0L
    } catch (_: Exception) { false }

    private fun readWrite(file: ParcelFileDescriptor): Boolean {
        val flags = Os.fcntlInt(file.fileDescriptor, OsConstants.F_GETFL, 0)
        return (flags and OsConstants.O_ACCMODE) == OsConstants.O_RDWR &&
            (flags and OsConstants.O_APPEND) == 0
    }

    private fun input(file: ParcelFileDescriptor): InputStream {
        Os.lseek(file.fileDescriptor, 0L, OsConstants.SEEK_SET)
        return ParcelFileDescriptor.AutoCloseInputStream(ParcelFileDescriptor.dup(file.fileDescriptor))
    }

    private fun output(file: ParcelFileDescriptor, allowed: () -> Boolean): OutputStream {
        // Never open a second URI in "wt" after the identity check. Write only
        // through the exact descriptor checked, not through a re-resolved name.
        check(distinct() && allowed())
        Os.lseek(file.fileDescriptor, 0L, OsConstants.SEEK_SET)
        val stream = ParcelFileDescriptor.AutoCloseOutputStream(ParcelFileDescriptor.dup(file.fileDescriptor))
        try {
            check(allowed())
            Os.ftruncate(file.fileDescriptor, 0L)
            return stream
        } catch (e: Exception) {
            stream.close()
            throw e
        }
    }

    fun writeArchive(envelope: ByteArray, allowed: () -> Boolean): Boolean =
        distinct() && allowed() && EncryptedArchiveIo.writeVerified(envelope,
            { output(archive, allowed) }, { input(archive) })

    fun writeCredential(chars: CharArray, envelope: ByteArray,
                        readArchive: () -> ByteArray, readCredential: () -> InputStream,
                        allowed: () -> Boolean): CharArray? {
        // No credential write if the provider cannot demonstrate coherent
        // readback of the newly written archive, or the second path exposes it.
        if (!distinct() || !allowed() || !readArchive().contentEquals(envelope)) return null
        if (containsArchivePrefix(envelope) { input(credential) } ||
            containsArchivePrefix(envelope, readCredential)) throw ExportFileCollisionException()
        if (!allowed()) return null
        return CredentialTransfer.writeVerified(chars, { output(credential, allowed) }, { input(credential) })
    }

    companion object {
        /** Compare bounded ciphertext bytes; any IO failure propagates and
         * refuses export. Wipe the buffer, which may contain a prior secret.
         */
        internal fun containsArchivePrefix(envelope: ByteArray, open: () -> InputStream): Boolean {
            require(envelope.isNotEmpty())
            val bytes = ByteArray(minOf(256, envelope.size))
            try {
                return open().use { stream ->
                    var count = 0
                    while (count < bytes.size) {
                        val n = stream.read(bytes, count, bytes.size - count)
                        if (n < 0) break
                        check(n > 0)
                        count += n
                    }
                    count == bytes.size && bytes.indices.all { bytes[it] == envelope[it] }
                }
            } finally { bytes.fill(0) }
        }
    }
}

/** Do not include filenames, paths or document identifiers in the exception. */
internal class ExportFileCollisionException : IllegalStateException("Export destinations alias")
