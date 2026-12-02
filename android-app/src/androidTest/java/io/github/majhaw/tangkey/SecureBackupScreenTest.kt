// SPDX-License-Identifier: GPL-3.0-only
package io.github.majhaw.tangkey

import io.github.majhaw.tangkey.core.IdentityMaterial
import io.github.majhaw.tangkey.security.BackupExportSession
import io.github.majhaw.tangkey.security.IdentityBackup
import org.junit.Assert.*
import org.junit.Test

class SecureBackupScreenTest {
    @Test fun secureContentPaddingUsesMaximumRatherThanAddingInsets() {
        val bars = android.graphics.Insets.of(0, 40, 0, 24)
        val cutout = android.graphics.Insets.of(12, 48, 8, 0)
        val ime = android.graphics.Insets.of(0, 0, 0, 280)
        assertEquals(android.graphics.Insets.of(12, 48, 8, 280), secureContentPadding(bars, cutout, ime))
        assertEquals(android.graphics.Insets.of(12, 48, 8, 24),
            secureContentPadding(bars, cutout, android.graphics.Insets.NONE))
        assertEquals(android.graphics.Insets.NONE,
            secureContentPadding(android.graphics.Insets.NONE, android.graphics.Insets.NONE, android.graphics.Insets.NONE))
    }


    @Test fun clipboardCredentialRequiresExactCanonicalText() {
        val sample = "0123456789abcdef".repeat(4)
        val parsed = requireNotNull(CredentialTransfer.parse(sample))
        try {
            assertArrayEquals(sample.toCharArray(), parsed)
            for (bad in listOf(sample.dropLast(1), sample + "a", sample.uppercase(), " " + sample, "g" + sample.drop(1))) {
                assertNull(CredentialTransfer.parse(bad))
            }
        } finally { parsed.fill('\u0000') }
    }

    @Test fun copiedCredentialIsPlainTextAndMarkedSensitive() {
        val sample = "0123456789abcdef".repeat(4)
        val chars = sample.toCharArray()
        try {
            val clip = CredentialTransfer.sensitiveClip(chars)
            assertEquals(1, clip.itemCount)
            assertEquals(sample, clip.getItemAt(0).text.toString())
            assertTrue(clip.description.hasMimeType("text/plain"))
            assertTrue(clip.description.extras?.getBoolean("android.content.extra.IS_SENSITIVE") == true)
        } finally { chars.fill('\u0000') }
    }

    @Test fun credentialFileAcceptsExactAsciiAndOptionalLineEnding() {
        val sample = "0123456789abcdef".repeat(4)
        for (suffix in listOf("", "\n", "\r\n")) {
            val chars = CredentialTransfer.read { java.io.ByteArrayInputStream((sample + suffix).toByteArray()) }
            try { assertArrayEquals(sample.toCharArray(), chars) }
            finally { chars.fill('\u0000') }
        }
    }

    @Test fun credentialFileRejectsMalformedAndOversizedContent() {
        val sample = "0123456789abcdef".repeat(4)
        for (bad in listOf("", sample.dropLast(1), sample + "a", sample + "\n\n",
            sample + "\r", sample.uppercase(), " " + sample, sample.repeat(100))) {
            assertThrows(IllegalArgumentException::class.java) {
                CredentialTransfer.read { java.io.ByteArrayInputStream(bad.toByteArray()) }
            }
        }
    }

    @Test fun staleWorkerCannotPublishAfterForegroundCancellation() {
        val gate = ExportScreenGate()
        val token = gate.restart()
        gate.restart()
        val payload = IdentityMaterial.generate()
        try {
            val backup = IdentityBackup.seal(payload)
            val session = BackupExportSession(backup, { 0L })
            assertFalse(gate.attach(token, session))
            assertNull(gate.session())
            assertEquals(BackupExportSession.State.ABORTED, session.state())
            assertTrue(backup.credential.all { it == 0.toByte() })
        } finally { payload.fill(0) }
    }

    @Test fun foregroundCancellationClosesAttachedSession() {
        val gate = ExportScreenGate()
        val token = gate.restart()
        val payload = IdentityMaterial.generate()
        try {
            val backup = IdentityBackup.seal(payload)
            val session = BackupExportSession(backup, { 0L })
            assertTrue(gate.attach(token, session))
            gate.restart()
            assertFalse(gate.isCurrent(token))
            assertNull(gate.session())
            assertTrue(backup.credential.all { it == 0.toByte() })
            assertFalse(session.writeArchive { error("cancelled") })
        } finally { payload.fill(0) }
    }
    @Test fun credentialFilePresentationIsConsumedAndMustBeSelectedAgain() {
        val selection = CredentialFileSelection()
        val uri = android.net.Uri.parse("content://test/credential")
        selection.select(uri)
        assertEquals(uri, selection.take())
        assertNull(selection.selected)
        assertNull(selection.take())
        selection.select(uri)
        assertEquals(uri, selection.take())
        assertNull(selection.take())
    }

    @Test fun cancelledCredentialFileSelectionCannotBeReused() {
        val selection = CredentialFileSelection()
        selection.select(android.net.Uri.parse("content://test/credential"))
        selection.clear()
        assertNull(selection.take())
        selection.select(android.net.Uri.parse("content://test/credential"))
        selection.select(null)
        assertNull(selection.take())
    }

    @Test fun restoreCancellationClearsQueuedCredentialWithoutWaitingForIo() {
        val gate = RestoreCredentialGate()
        val input = CharArray(64) { 'a' }
        val token = gate.start(input)
        gate.cancel()
        assertTrue(input.all { it == '\u0000' })
        assertFalse(gate.isCurrent(token))
        assertNull(gate.take(token))
    }

    @Test fun staleRestoreWorkerCannotTakeNewCredential() {
        val gate = RestoreCredentialGate()
        val first = CharArray(64) { 'a' }
        val old = gate.start(first)
        val second = CharArray(64) { 'b' }
        val current = gate.start(second)
        assertTrue(first.all { it == '\u0000' })
        assertNull(gate.take(old))
        assertSame(second, gate.take(current))
        second.fill('\u0000')
        assertNull(gate.take(current))
    }

    @Test fun queuedImportReviewIsClosedBeforeUiDeliveryOnCancellation() {
        val gate = RestoreCredentialGate()
        val payload = IdentityMaterial.generate()
        try {
            IdentityBackup.seal(payload).use { backup ->
                fun review() = io.github.majhaw.tangkey.security.IdentityImportSession.prepare(
                    io.github.majhaw.tangkey.security.IdentityState.Uninitialized, backup.envelope,
                    io.github.majhaw.tangkey.security.BackupCredential.encode(backup.credential), { 0L })
                val token = gate.start()
                val pending = review()
                assertTrue(gate.attachReview(token, pending))
                gate.cancel()
                assertTrue(pending.expired())
                assertNull(gate.takeReview(token))
                val late = review()
                assertFalse(gate.attachReview(token, late))
                assertTrue(late.expired())
                val current = gate.start()
                val accepted = review()
                assertTrue(gate.attachReview(current, accepted))
                assertSame(accepted, gate.takeReview(current))
                gate.cancel()
                assertFalse(accepted.expired())
                accepted.close()
                assertTrue(accepted.expired())
            }
        } finally { payload.fill(0) }
    }

    @Test fun restoreWorkerOwnsTakenCredentialUntilFinally() {
        val gate = RestoreCredentialGate()
        val input = CharArray(64) { 'a' }
        val token = gate.start(input)
        val owned = requireNotNull(gate.take(token))
        try {
            gate.cancel()
            assertFalse(gate.isCurrent(token))
            assertTrue(owned.all { it == 'a' })
        } finally { owned.fill('\u0000') }
        assertTrue(input.all { it == '\u0000' })
    }
}
