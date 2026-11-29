// SPDX-License-Identifier: GPL-3.0-only
package io.github.majhaw.tangkey

import io.github.majhaw.tangkey.core.IdentityKeyring
import io.github.majhaw.tangkey.security.EncryptedArchiveIo
import io.github.majhaw.tangkey.security.IdentityBackup
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.io.InputStream
import org.junit.Assert.*
import org.junit.Test

class EncryptedArchiveIoTest {
    // Structural test data only: not a real authenticated archive.
    private fun envelope(size: Int = IdentityBackup.ENVELOPE_SIZE, version: Byte = 1): ByteArray =
        ByteArray(size).also { byteArrayOf(0x54, 0x4b, 0x42, version).copyInto(it) }

    @Test fun readsBothSupportedFormatsAndBounds() {
        for (bytes in listOf(envelope(), envelope(IdentityKeyring.MIN_SIZE + 32, 2),
            envelope(IdentityBackup.MAX_ENVELOPE_SIZE, 2))) {
            assertArrayEquals(bytes, EncryptedArchiveIo.read { ByteArrayInputStream(bytes) })
        }
    }

    @Test fun invalidLengthsAndVersionsRejected() {
        for (bad in listOf(envelope().copyOf(3), envelope().copyOf(7), envelope() + byteArrayOf(0),
            envelope(version = 3), envelope(IdentityBackup.MAX_ENVELOPE_SIZE + 1, 2),
            envelope(IdentityKeyring.MIN_SIZE + 33, 2))) {
            assertThrows(IllegalArgumentException::class.java) {
                EncryptedArchiveIo.read { ByteArrayInputStream(bad) }
            }
        }
    }

    @Test fun readClosesStreamOnInvalidOrSuccess() {
        for (bytes in listOf(envelope(), byteArrayOf(1))) {
            var closed = false
            val input = object : ByteArrayInputStream(bytes) {
                override fun close() { closed = true; super.close() }
            }
            if (bytes.size == 1) assertThrows(IllegalArgumentException::class.java) {
                EncryptedArchiveIo.read { input }
            } else EncryptedArchiveIo.read { input }
            assertTrue(closed)
        }
    }

    @Test fun invalidWriteNeverOpensProvider() {
        var opened = 0
        assertFalse(EncryptedArchiveIo.writeVerified(byteArrayOf(0),
            { opened++; ByteArrayOutputStream() }, { opened++; ByteArrayInputStream(byteArrayOf()) }))
        assertEquals(0, opened)
    }

    @Test fun writesAndVerifiesExactBytesWithClose() {
        val bytes = envelope()
        var closed = false
        val output = object : ByteArrayOutputStream() {
            override fun close() { closed = true; super.close() }
        }
        assertTrue(EncryptedArchiveIo.writeVerified(bytes, { output }, {
            assertTrue(closed)
            ByteArrayInputStream(output.toByteArray())
        }))
        assertArrayEquals(bytes, output.toByteArray())
    }

    @Test fun readbackMismatchOrExtraBytesFailsWithoutRetry() {
        val bytes = envelope()
        for (changed in listOf(bytes.copyOf().also { it[it.lastIndex] = 1 }, bytes + byteArrayOf(0))) {
            var writes = 0
            assertFalse(EncryptedArchiveIo.writeVerified(bytes, { writes++; ByteArrayOutputStream() },
                { ByteArrayInputStream(changed) }))
            assertEquals(1, writes)
        }
    }

    @Test fun providerExceptionsAndNonProgressFailClosed() {
        assertFalse(EncryptedArchiveIo.writeVerified(envelope(), { throw IOException("test") },
            { ByteArrayInputStream(envelope()) }))
        assertFalse(EncryptedArchiveIo.writeVerified(envelope(), { ByteArrayOutputStream() },
            { throw IOException("test") }))
        assertThrows(IllegalStateException::class.java) {
            EncryptedArchiveIo.read {
                object : InputStream() {
                    override fun read(): Int = 0
                    override fun read(b: ByteArray, off: Int, len: Int): Int = 0
                }
            }
        }
    }
}
