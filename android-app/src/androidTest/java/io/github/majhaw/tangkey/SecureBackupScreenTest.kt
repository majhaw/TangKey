// SPDX-License-Identifier: GPL-3.0-only
package io.github.majhaw.tangkey

import io.github.majhaw.tangkey.core.IdentityMaterial
import io.github.majhaw.tangkey.security.BackupExportSession
import io.github.majhaw.tangkey.security.IdentityBackup
import org.junit.Assert.*
import org.junit.Test
import androidx.test.platform.app.InstrumentationRegistry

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

    @Test fun credentialFileWriteChecksExactReadbackAndNeverOpensForInvalidInput() {
        val chars = "0123456789abcdef".repeat(4).toCharArray()
        val output = java.io.ByteArrayOutputStream()
        var checked: CharArray? = null
        try {
            checked = CredentialTransfer.writeVerified(chars, { output },
                { java.io.ByteArrayInputStream(output.toByteArray()) })
            assertArrayEquals(chars, checked)
            assertEquals(64, output.size())
            assertNull(CredentialTransfer.writeVerified(chars, { java.io.ByteArrayOutputStream() },
                { java.io.ByteArrayInputStream("a".repeat(64).toByteArray()) }))
            assertNull(CredentialTransfer.writeVerified(chars, { throw java.io.IOException() },
                { error("must not read") }))
            var opened = false
            assertNull(CredentialTransfer.writeVerified(charArrayOf('g'), { opened = true; output },
                { error("must not read") }))
            assertFalse(opened)
        } finally { chars.fill('\u0000'); checked?.fill('\u0000') }
    }

    @Test fun credentialAndArchiveMustBeDistinctDocuments() {
        val a = android.net.Uri.parse("content://test/document/archive")
        val alias = android.net.Uri.parse("content://test/document/%61rchive")
        val b = android.net.Uri.parse("content://test/document/credential")
        assertFalse(CredentialTransfer.distinctDocuments(a, a))
        assertFalse(CredentialTransfer.distinctDocuments(a, alias))
        assertFalse(CredentialTransfer.distinctDocuments(a, android.net.Uri.parse("file:///tmp/credential")))
        assertTrue(CredentialTransfer.distinctDocuments(a, b))
    }

    @Test fun fileExportReadbackAuthenticatesArchiveAndCompletesSingleUseSession() {
        val payload = IdentityMaterial.generate()
        var initial: ByteArray? = null
        var ring: ByteArray? = null
        try {
            val first = io.github.majhaw.tangkey.core.IdentityKeyring.fromIdentity(payload)
            initial = first
            val rotated = io.github.majhaw.tangkey.core.IdentityKeyring.rotate(first)
            ring = rotated
            val metadata = io.github.majhaw.tangkey.core.IdentityKeyring.metadata(rotated)
            val identity = io.github.majhaw.tangkey.security.IdentityState.Ready(metadata.active, false, metadata.retained)
            BackupExportSession(IdentityBackup.sealKeyring(rotated), { 0L }).use { session ->
                var envelope = byteArrayOf()
                assertTrue(session.writeArchive { envelope = it.copyOf(); true })
                val chars = requireNotNull(session.credentialForDisplay())
                var checked: CharArray? = null
                try {
                    val out = java.io.ByteArrayOutputStream()
                    val readback = requireNotNull(CredentialTransfer.writeVerified(chars, { out },
                        { java.io.ByteArrayInputStream(out.toByteArray()) }))
                    checked = readback
                    assertThrows(io.github.majhaw.tangkey.security.IdentityUnavailableException::class.java) {
                        io.github.majhaw.tangkey.security.verifyCurrentArchive(envelope, readback.copyOf()) {
                            identity.copy(retained = emptyList())
                        }
                    }
                    io.github.majhaw.tangkey.security.verifyCurrentArchive(envelope, readback.copyOf()) { identity }
                    assertTrue(session.confirmCredential(readback))
                    assertEquals(BackupExportSession.State.COMPLETED, session.state())
                    assertNull(session.credentialForDisplay())
                } finally { chars.fill('\u0000'); checked?.fill('\u0000'); envelope.fill(0) }
            }
        } finally { payload.fill(0); initial?.fill(0); ring?.fill(0) }
    }

    @Test fun exportDestinationsRequireFinalSeparateFilesBeforeWriting() {
        val archive = android.net.Uri.parse("content://test/document/archive")
        val credential = android.net.Uri.parse("content://test/document/credential")
        for (isArchive in listOf(true, false)) {
            val create = exportDocumentIntent(isArchive)
            assertEquals(android.content.Intent.ACTION_CREATE_DOCUMENT, create.action)
            assertTrue(create.hasCategory(android.content.Intent.CATEGORY_OPENABLE))
            assertEquals(if (isArchive) "application/octet-stream" else "text/plain", create.type)
            assertEquals(if (isArchive) "TangKey-identity.tkb" else "TangKey-recovery-credential.txt",
                create.getStringExtra(android.content.Intent.EXTRA_TITLE))
        }
        assertTrue(resolveExportDestinations(null, archive) is ExportDestinations.Rejected)
        assertTrue(resolveExportDestinations(BackupExportMethod.CLIPBOARD, null) is ExportDestinations.Rejected)
        assertEquals(ExportDestinations.Ready(archive, null),
            resolveExportDestinations(BackupExportMethod.CLIPBOARD, archive))
        assertEquals(ExportDestinations.NeedCredential(archive),
            resolveExportDestinations(BackupExportMethod.FILE, archive))
        assertTrue(resolveExportDestinations(BackupExportMethod.FILE, archive, null, true) is ExportDestinations.Rejected)
        val same = resolveExportDestinations(BackupExportMethod.FILE, archive, archive, true)
        assertTrue(same is ExportDestinations.Rejected)
        assertTrue((same as ExportDestinations.Rejected).message.contains("must be different"))
        assertEquals(ExportDestinations.Ready(archive, credential),
            resolveExportDestinations(BackupExportMethod.FILE, archive, credential, true))
    }

    @Test fun clipboardExportPublishesOnceAndChecksExactReadback() {
        val chars = CharArray(64) { 'a' }
        var writes = 0
        var clip: android.content.ClipData? = null
        var readback: CharArray? = null
        try {
            readback = CredentialTransfer.copyVerified(chars, { writes++; clip = it },
                { CredentialTransfer.parse(requireNotNull(clip).getItemAt(0).text) })
            assertEquals(1, writes)
            assertArrayEquals(chars, readback)
            val wrong = CharArray(64) { 'b' }
            assertNull(CredentialTransfer.copyVerified(chars, { writes++ }, { wrong }))
            assertEquals(2, writes)
            assertTrue(wrong.all { it == '\u0000' })
            assertNull(CredentialTransfer.copyVerified(chars, { throw IllegalStateException() }, { error("must not read") }))
        } finally { chars.fill('\u0000'); readback?.fill('\u0000') }
    }

    @Test fun authenticatedQueuedClipboardCredentialIsSingleUseAndClearedOnCancellation() {
        val payload = IdentityMaterial.generate()
        try {
            val gate = ExportScreenGate()
            val old = gate.restart()
            val first = BackupExportSession(IdentityBackup.seal(payload), { 0L })
            assertTrue(gate.attach(old, first))
            assertTrue(first.writeArchive { true })
            val queued = requireNotNull(first.credentialForDisplay())
            assertTrue(gate.queueCredential(old, queued))
            val token = gate.restart()
            assertTrue(queued.all { it == '\u0000' })
            assertNull(gate.takeCredential(old))
            val stale = CharArray(64) { 'a' }
            assertFalse(gate.queueCredential(old, stale))
            assertTrue(stale.all { it == '\u0000' })
            val second = BackupExportSession(IdentityBackup.seal(payload), { 0L })
            assertTrue(gate.attach(token, second))
            assertTrue(second.writeArchive { true })
            val current = requireNotNull(second.credentialForDisplay())
            assertTrue(gate.queueCredential(token, current))
            assertNull(gate.takeCredential(old))
            val taken = requireNotNull(gate.takeCredential(token))
            try {
                assertSame(current, taken)
                assertNull(gate.takeCredential(token))
                assertTrue(second.confirmCredential(taken))
                assertEquals(BackupExportSession.State.COMPLETED, second.state())
                assertTrue(taken.all { it == '\u0000' })
            } finally { taken.fill('\u0000'); gate.restart() }
        } finally { payload.fill(0) }
    }

    @Test fun generationLabelsCapacityAndActiveDeletionSelectionAreConsistent() {
        val generations = (0..3).map {
            val payload = IdentityMaterial.generate()
            try { IdentityMaterial.metadata(payload) } finally { payload.fill(0) }
        }
        val state = io.github.majhaw.tangkey.security.IdentityState.Ready(generations[0], false, generations.drop(1))
        assertEquals("Active generation", generationLabel(state, generations[0]))
        assertEquals("Retained generation 2", generationLabel(state, generations[2]))
        assertEquals("Retained generation 3", generationLabel(state, generations[3]))
        assertTrue(rotationAtCapacity(generations.size))
        assertFalse(rotationAtCapacity(3))
        assertFalse(rotationAtCapacity(null))
        assertEquals("Select the replacement active generation.", deletionSelectionReason(state, generations[0], null))
        assertEquals("Select the replacement active generation.", deletionSelectionReason(state, generations[0], generations[0]))
        assertNull(deletionSelectionReason(state, generations[0], generations[1]))
        assertNull(deletionSelectionReason(state, generations[1], null))
        assertNull(deletionSelectionReason(state.copy(retained = emptyList()), generations[0], null))
        assertNotNull(deletionSelectionReason(state, null, null))
    }

    @Test fun exportExtensionsRequireActualTerminalSuffix() {
        for (valid in listOf("toto.tkb", "backup.TKB", "name.txt.tkb"))
            assertTrue(CredentialTransfer.hasExportExtension(valid, ".tkb"))
        for (bad in listOf(null, "", ".tkb", " .tkb", "toto.txt", "toto.tkb.txt", "toto.tkb ", "toto"))
            assertFalse(CredentialTransfer.hasExportExtension(bad, ".tkb"))
        for (valid in listOf("toto.txt", "credential.TXT", "name.tkb.txt"))
            assertTrue(CredentialTransfer.hasExportExtension(valid, ".txt"))
        for (bad in listOf(null, "", ".txt", "toto.tkb", "toto.txt.tkb", "toto.txt "))
            assertFalse(CredentialTransfer.hasExportExtension(bad, ".txt"))
    }

    @Test fun exportDestinationsRejectWrongOrUnavailableNamesBeforeWriting() {
        val archive = android.net.Uri.parse("content://test/document/archive")
        val credential = android.net.Uri.parse("content://test/document/credential")
        fun error(a: String?, c: String?, file: Boolean = true) =
            exportDestinationError(archive, if (file) credential else null) { if (it == archive) a else c }
        assertNull(error("toto.tkb", "toto.txt"))
        assertNull(error("toto.TKB", "toto.TXT"))
        assertNull(error("toto.tkb", null, false))
        assertTrue(requireNotNull(error("toto.txt", "toto.txt")).contains(".tkb"))
        assertTrue(requireNotNull(error("toto.tkb", "toto.tkb")).contains(".txt"))
        assertTrue(requireNotNull(error(null, "toto.txt")).contains(".tkb"))
        assertTrue(requireNotNull(error("toto.tkb", null)).contains(".txt"))
        assertTrue(requireNotNull(error("toto.txt", null, false)).contains(".tkb"))
    }

    @Test fun correctExtensionCannotOverrideIdenticalDocumentRejection() {
        val archive = android.net.Uri.parse("content://test/document/archive")
        val alias = android.net.Uri.parse("content://test/document/%61rchive")
        assertTrue(requireNotNull(exportDestinationError(archive, archive) { error("must reject before query") }).contains("must be different"))
        assertTrue(requireNotNull(exportDestinationError(archive, alias) { error("must reject before query") }).contains("must be different"))
        val other = android.net.Uri.parse("content://test/document/credential")
        // Suggested URI path is irrelevant; the query result is authoritative.
        assertNull(exportDestinationError(archive, other) { if (it == archive) "toto.tkb" else "toto.txt" })
    }

    @Test fun recoveryCredentialDisplayOwnsAndWipesMutableCharacters() {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val chars = CharArray(64) { 'a' }
        instrumentation.runOnMainSync {
            val view = RecoveryCredentialView(instrumentation.targetContext, chars)
            assertFalse(view.isSaveEnabled)
            assertEquals(android.view.View.IMPORTANT_FOR_ACCESSIBILITY_NO, view.importantForAccessibility)
            assertEquals(android.view.View.IMPORTANT_FOR_AUTOFILL_NO, view.importantForAutofill)
            view.wipe()
            assertEquals(android.view.View.INVISIBLE, view.visibility)
            assertTrue(chars.all { it == '\u0000' })
        }
    }

    @Test fun credentialDisplayExpiryAndCancellationAreDeterministic() {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        instrumentation.runOnMainSync {
            val tasks = mutableListOf<Runnable>()
            val cancelled = mutableListOf<Runnable>()
            var accept = true
            val display = RecoveryCredentialDisplay(
                { task, delay ->
                    assertEquals(300_000L, delay)
                    tasks.add(task)
                    accept
                },
                { task -> cancelled.add(task) }
            )
            val first = CharArray(64) { 'a' }
            val second = CharArray(64) { 'b' }
            val third = CharArray(64) { 'c' }
            val fourth = CharArray(64) { 'd' }
            try {
                val one = RecoveryCredentialView(instrumentation.targetContext, first)
                display.show(one)
                assertEquals(1, tasks.size)
                assertEquals(android.view.View.VISIBLE, one.visibility)
                assertTrue(first.all { it == 'a' })
                tasks.single().run()
                assertEquals(android.view.View.INVISIBLE, one.visibility)
                assertTrue(first.all { it == '\u0000' })
                assertTrue(cancelled.contains(tasks[0]))

                val two = RecoveryCredentialView(instrumentation.targetContext, second)
                display.show(two)
                tasks[0].run()
                assertEquals(android.view.View.VISIBLE, two.visibility)
                assertTrue(second.all { it == 'b' })
                display.clear()
                assertTrue(second.all { it == '\u0000' })
                assertTrue(cancelled.contains(tasks[1]))

                val three = RecoveryCredentialView(instrumentation.targetContext, third)
                display.show(three)
                tasks[1].run()
                assertTrue(third.all { it == 'c' })
                accept = false
                val four = RecoveryCredentialView(instrumentation.targetContext, fourth)
                display.show(four)
                assertTrue(third.all { it == '\u0000' })
                assertTrue(fourth.all { it == '\u0000' })
                assertEquals(android.view.View.INVISIBLE, four.visibility)
                assertTrue(cancelled.containsAll(tasks))
            } finally { display.clear(); first.fill('\u0000'); second.fill('\u0000'); third.fill('\u0000'); fourth.fill('\u0000') }
        }
    }

    @Test fun identicalImportReviewRefusedButVerificationReturnsAllPublicGenerations() {
        val payload = IdentityMaterial.generate()
        val first = io.github.majhaw.tangkey.core.IdentityKeyring.fromIdentity(payload)
        val rotated = io.github.majhaw.tangkey.core.IdentityKeyring.rotate(first)
        try {
            val meta = io.github.majhaw.tangkey.core.IdentityKeyring.metadata(rotated)
            val state = io.github.majhaw.tangkey.security.IdentityState.Ready(meta.active, false, meta.retained)
            IdentityBackup.sealKeyring(rotated).use { backup ->
                fun input() = io.github.majhaw.tangkey.security.BackupCredential.encode(backup.credential)
                val deniedInput = input()
                val error = assertThrows(io.github.majhaw.tangkey.security.IdentityUnavailableException::class.java) {
                    io.github.majhaw.tangkey.security.IdentityImportSession.prepare(state, backup.envelope, deniedInput)
                }
                assertEquals(io.github.majhaw.tangkey.security.IdentityFailure.IDENTICAL_IDENTITY, error.reason)
                assertTrue(deniedInput.all { it == '\u0000' })
                val verifyInput = input()
                val verified = io.github.majhaw.tangkey.security.verifyCurrentArchive(backup.envelope, verifyInput) { state }
                assertEquals(listOf(state.identity) + state.retained, verified)
                assertTrue(verifyInput.all { it == '\u0000' })
                val lines = verificationResultLines(verified)
                assertEquals(3, lines.size)
                assertTrue(lines[1].contains("Active generation"))
                assertTrue(lines[2].contains("Retained generation 1"))
                verified.forEachIndexed { i, id ->
                    assertTrue(lines[i + 1].contains(id.signingKid))
                    assertTrue(lines[i + 1].contains(id.exchangeKid))
                    assertTrue(lines[i + 1].contains("Matches current identity"))
                }
                // Same active key but a different retained set is not identical.
                io.github.majhaw.tangkey.security.IdentityImportSession.prepare(
                    state.copy(retained = emptyList()), backup.envelope, input()).use {
                    assertEquals(verified, it.generations)
                }
            }
        } finally { payload.fill(0); first.fill(0); rotated.fill(0) }
    }

}
