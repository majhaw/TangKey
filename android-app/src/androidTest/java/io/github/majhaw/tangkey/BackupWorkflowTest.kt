// SPDX-License-Identifier: GPL-3.0-only
package io.github.majhaw.tangkey

import androidx.test.platform.app.InstrumentationRegistry
import io.github.majhaw.tangkey.core.IdentityMaterial
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicReference
import java.util.UUID
import java.io.File
import java.security.KeyStore
import io.github.majhaw.tangkey.security.*
import org.junit.Assert.*
import org.junit.Test

class BackupWorkflowTest {
    private fun withBackup(block: (IdentityState.Ready, EncryptedIdentityBackup) -> Unit) {
        val payload = IdentityMaterial.generate()
        try {
            val state = IdentityState.Ready(IdentityMaterial.metadata(payload), false)
            IdentityBackup.seal(payload).use { block(state, it) }
        } finally { payload.fill(0) }
    }

    @Test fun credentialEncodingIsExactAndRejectsNonCanonicalInput() {
        val bytes = ByteArray(32) { it.toByte() }
        val chars = BackupCredential.encode(bytes)
        try {
            assertEquals(64, chars.size)
            assertArrayEquals(bytes, BackupCredential.decode(chars))
            assertThrows(IllegalArgumentException::class.java) { BackupCredential.decode(chars.copyOf(63)) }
            assertThrows(IllegalArgumentException::class.java) {
                BackupCredential.decode(chars.copyOf().also { it[0] = 'G' })
            }
        } finally { chars.fill('\u0000'); bytes.fill(0) }
    }

    @Test fun noCredentialBeforeReadbackAndReentryRequired() = withBackup { _, backup ->
        BackupExportSession(backup, { 0L }).use { session ->
            assertNull(session.credentialForDisplay())
            assertTrue(session.writeArchive { it.contentEquals(backup.envelope) })
            assertEquals(BackupExportSession.State.ARCHIVE_VERIFIED, session.state())
            val correct = requireNotNull(session.credentialForDisplay())
            assertNull(session.credentialForDisplay())
            val wrong = correct.copyOf().also { it[0] = if (it[0] == '0') '1' else '0' }
            assertFalse(session.confirmCredential(wrong))
            assertTrue(wrong.all { it == '\u0000' })
            assertEquals(BackupExportSession.State.CREDENTIAL_PRESENTED, session.state())
            assertTrue(session.confirmCredential(correct))
            assertTrue(correct.all { it == '\u0000' })
            assertTrue(backup.credential.all { it == 0.toByte() })
            assertEquals(BackupExportSession.State.COMPLETED, session.state())
            assertFalse(session.writeArchive { error("must not write again") })
        }
    }

    @Test fun failedWriteAbortsAndClearsCredentialWithoutRetry() = withBackup { _, backup ->
        BackupExportSession(backup, { 0L }).use { session ->
            assertFalse(session.writeArchive { false })
            assertEquals(BackupExportSession.State.ABORTED, session.state())
            assertTrue(backup.credential.all { it == 0.toByte() })
            assertNull(session.credentialForDisplay())
            assertFalse(session.writeArchive { error("must not retry") })
        }
    }

    @Test fun expiryAndCloseClearCredential() = withBackup { _, backup ->
        var now = 0L
        BackupExportSession(backup, { now }).use { session ->
            assertTrue(session.writeArchive { true })
            now = 300_000L
            assertNull(session.credentialForDisplay())
            assertEquals(BackupExportSession.State.ABORTED, session.state())
            assertTrue(backup.credential.all { it == 0.toByte() })
        }
    }

    @Test fun closeClearsCredentialDuringBlockedWriteAndPreventsLateSuccess() = withBackup { _, backup ->
        val session = BackupExportSession(backup, { 0L })
        val entered = CountDownLatch(1)
        val release = CountDownLatch(1)
        val finished = CountDownLatch(1)
        val result = AtomicReference<Boolean?>(null)
        val writer = Thread {
            try {
                result.set(session.writeArchive {
                    entered.countDown()
                    release.await(5, TimeUnit.SECONDS)
                })
            } finally { finished.countDown() }
        }
        val closer = Thread { session.close() }
        try {
            writer.start()
            assertTrue(entered.await(3, TimeUnit.SECONDS))
            assertEquals(BackupExportSession.State.WRITING, session.state())
            assertNull(session.credentialForDisplay())
            assertFalse(session.writeArchive { error("must not write twice") })
            closer.start()
            closer.join(1000)
            assertFalse("Close must not wait for provider", closer.isAlive)
            assertTrue(backup.credential.all { it == 0.toByte() })
            assertEquals(BackupExportSession.State.ABORTED, session.state())
        } finally {
            release.countDown()
            writer.join(6000)
            closer.join(1000)
            session.close()
        }
        assertTrue(finished.await(1, TimeUnit.SECONDS))
        assertEquals(false, result.get())
    }

    @Test fun expiryDuringProviderWriteCannotExposeCredential() = withBackup { _, backup ->
        var now = 0L
        BackupExportSession(backup, { now }).use { session ->
            assertFalse(session.writeArchive { now = 300_000L; true })
            assertNull(session.credentialForDisplay())
            assertEquals(BackupExportSession.State.ABORTED, session.state())
            assertTrue(backup.credential.all { it == 0.toByte() })
        }
    }

    @Test fun actualRepositoryExportRejectsStaleSnapshotAndPreviewRestoresFullRing() {
        val app = InstrumentationRegistry.getInstrumentation().targetContext
        val from = "flow-" + UUID.randomUUID().toString()
        val to = "flow-" + UUID.randomUUID().toString()
        try {
            val source = AndroidIdentityStore(app, from)
            val target = AndroidIdentityStore(app, to)
            val before = source.initialize()
            val after = source.rotate(true, before)
            assertThrows(IdentityUnavailableException::class.java) { source.exportBackup(true, before) }
            source.exportBackup(true, after).use { backup ->
                val actions = BackupWorkflow(target::state,
                    { error("must not export from target") },
                    { envelope, credential -> target.restoreBackup(true, envelope, credential) })
                val preview = requireNotNull(actions.preview(backup.envelope, BackupCredential.encode(backup.credential)))
                assertEquals(listOf(after.identity) + after.retained, preview.generations)
                assertEquals(IdentityState.Uninitialized, target.state())
                val restored = requireNotNull(actions.restoreConfirmed(true, preview, backup.envelope,
                    BackupCredential.encode(backup.credential)))
                assertEquals(after.identity, restored.identity)
                assertEquals(after.retained, restored.retained)
                assertEquals(restored, target.state())
            }
        } finally {
            val ks = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
            for (name in listOf(from, to)) {
                ks.deleteEntry("io.github.majhaw.tangkey.identity.v1.$name")
                File(app.noBackupFilesDir, "tangkey-identity-$name").deleteRecursively()
                android.util.AtomicFile(AndroidIdentityStore(app, name).historyFile).delete()
            }
        }
    }

    @Test fun exportNeedsConfirmationAndMatchingSnapshot() = withBackup { ready, backup ->
        var calls = 0
        var state: IdentityState = IdentityState.Uninitialized
        val actions = BackupWorkflow({ state }, { calls++; backup }, { _, _ -> error("restore") })
        assertNull(actions.beginExport(true, ready))
        state = ready
        assertNull(actions.beginExport(false, ready))
        assertEquals(0, calls)
        requireNotNull(actions.beginExport(true, ready)).close()
        assertEquals(1, calls)
        assertTrue(backup.credential.all { it == 0.toByte() })
    }

    @Test fun previewAuthenticatesWithoutMutatingAndConfirmationConsumesInput() = withBackup { ready, backup ->
        var calls = 0
        val actions = BackupWorkflow({ IdentityState.Uninitialized }, { error("export") },
            { _, _ -> calls++; ready })
        val input = BackupCredential.encode(backup.credential)
        val preview = requireNotNull(actions.preview(backup.envelope, input))
        assertTrue(input.all { it == '\u0000' })
        assertEquals(listOf(ready.identity), preview.generations)
        assertEquals(0, calls)
        val declined = BackupCredential.encode(backup.credential)
        assertNull(actions.restoreConfirmed(false, preview, backup.envelope, declined))
        assertTrue(declined.all { it == '\u0000' })
        assertEquals(0, calls)
        val confirmed = BackupCredential.encode(backup.credential)
        assertEquals(ready, actions.restoreConfirmed(true, preview, backup.envelope, confirmed))
        assertTrue(confirmed.all { it == '\u0000' })
        assertEquals(1, calls)
    }

    @Test fun changedArchiveWrongCredentialOrChangedTargetNeverRestore() = withBackup { ready, backup ->
        var state: IdentityState = IdentityState.Uninitialized
        var calls = 0
        val actions = BackupWorkflow({ state }, { error("export") }, { _, _ -> calls++; ready })
        val preview = requireNotNull(actions.preview(backup.envelope, BackupCredential.encode(backup.credential)))
        val changed = backup.envelope.copyOf().also { it[it.lastIndex] = (it.last().toInt() xor 1).toByte() }
        assertNull(actions.restoreConfirmed(true, preview, changed, BackupCredential.encode(backup.credential)))
        val wrong = BackupCredential.encode(backup.credential).also { it[0] = if (it[0] == '0') '1' else '0' }
        assertNull(actions.restoreConfirmed(true, preview, backup.envelope, wrong))
        assertTrue(wrong.all { it == '\u0000' })
        state = ready
        assertNull(actions.restoreConfirmed(true, preview, backup.envelope, BackupCredential.encode(backup.credential)))
        assertEquals(0, calls)
    }

    @Test fun verifyCurrentBackupAuthenticatesWithoutMutationAndClearsInput() = withBackup { ready, backup ->
        val actions = BackupWorkflow({ ready }, { error("must not export") },
            { _, _ -> error("must not restore") })
        val input = BackupCredential.encode(backup.credential)
        assertTrue(actions.verifyCurrentBackup(backup.envelope, input))
        assertTrue(input.all { it == '\u0000' })
        val wrong = BackupCredential.encode(backup.credential).also { it[0] = if (it[0] == '0') '1' else '0' }
        assertFalse(actions.verifyCurrentBackup(backup.envelope, wrong))
        assertTrue(wrong.all { it == '\u0000' })
        val changed = backup.envelope.copyOf().also { it[it.lastIndex] = (it.last().toInt() xor 1).toByte() }
        assertFalse(actions.verifyCurrentBackup(changed, BackupCredential.encode(backup.credential)))
    }

    @Test fun verifyRejectsIncompleteOrChangingIdentity() = withBackup { ready, backup ->
        val payload = IdentityMaterial.generate()
        val other = try { IdentityMaterial.metadata(payload) } finally { payload.fill(0) }
        for (state in listOf(IdentityState.Uninitialized, IdentityState.Unavailable,
            ready.copy(identity = other), ready.copy(retained = listOf(other)))) {
            val actions = BackupWorkflow({ state }, { error("export") }, { _, _ -> error("restore") })
            val input = BackupCredential.encode(backup.credential)
            assertFalse(actions.verifyCurrentBackup(backup.envelope, input))
            assertTrue(input.all { it == '\u0000' })
        }
        var reads = 0
        val actions = BackupWorkflow({ if (reads++ == 0) ready else IdentityState.Uninitialized },
            { error("export") }, { _, _ -> error("restore") })
        assertFalse(actions.verifyCurrentBackup(backup.envelope, BackupCredential.encode(backup.credential)))
        assertEquals(2, reads)
    }

    @Test fun unavailableTargetDoesNotPreviewOrRestore() = withBackup { _, backup ->
        val actions = BackupWorkflow({ IdentityState.Unavailable }, { error("export") }, { _, _ -> error("restore") })
        val input = BackupCredential.encode(backup.credential)
        assertNull(actions.preview(backup.envelope, input))
        assertTrue(input.all { it == '\u0000' })
    }
}
