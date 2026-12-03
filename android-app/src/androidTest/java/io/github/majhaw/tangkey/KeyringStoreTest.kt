// SPDX-License-Identifier: GPL-3.0-only
package io.github.majhaw.tangkey

import androidx.test.platform.app.InstrumentationRegistry
import io.github.majhaw.tangkey.core.Es512
import io.github.majhaw.tangkey.core.IdentityKeyring
import io.github.majhaw.tangkey.core.PublicJwk
import io.github.majhaw.tangkey.security.resetExperimental
import io.github.majhaw.tangkey.security.AndroidIdentityStore
import io.github.majhaw.tangkey.security.IdentityBackup
import io.github.majhaw.tangkey.security.IdentityState
import io.github.majhaw.tangkey.security.IdentityUnavailableException
import java.io.File
import java.security.KeyStore
import java.security.interfaces.ECPublicKey
import java.util.UUID
import org.junit.After
import org.junit.Assert.*
import org.junit.Test

class KeyringStoreTest {
    private val app = InstrumentationRegistry.getInstrumentation().targetContext
    private val sourceName = "ring-" + UUID.randomUUID().toString()
    private val targetName = "ring-" + UUID.randomUUID().toString()
    private val source get() = AndroidIdentityStore(app, sourceName)
    private val target get() = AndroidIdentityStore(app, targetName)
    private val file get() = File(app.noBackupFilesDir, "tangkey-identity-$sourceName/identity.enc")
    private fun peer() = PublicJwk.fromJava(Es512.generateSigningKey().public as ECPublicKey)

    @After fun cleanup() {
        val ks = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
        for (name in listOf(sourceName, targetName)) {
            ks.deleteEntry("io.github.majhaw.tangkey.identity.v1.$name")
            File(app.noBackupFilesDir, "tangkey-identity-$name").deleteRecursively()
            android.util.AtomicFile(AndroidIdentityStore(app, name).historyFile).delete()
        }
    }

    @Test fun explicitRotationMigratesV1AndRetainsOldRecovery() {
        val before = source.initialize()
        val raw = file.readBytes()
        assertEquals(428, raw.size)
        assertEquals(1.toByte(), raw[3])
        assertEquals(before, source.state())
        assertArrayEquals(raw, file.readBytes())
        val peer = peer()
        val result = source.recover(before.identity.exchangeKid, peer)
        assertNotNull(result)
        val after = source.rotate(true, before)
        assertEquals(2.toByte(), file.readBytes()[3])
        assertEquals(listOf(before.identity), after.retained)
        assertNotEquals(before.identity, after.identity)
        assertEquals(after, source.state())
        assertEquals(result, source.recover(before.identity.exchangeKid, peer))
        assertNotNull(source.advertisement(before.identity.signingKid))
        assertNull(source.advertisement(before.identity.exchangeKid))
    }

    @Test fun serviceSnapshotRejectsChangedRetainedSetAndAuthenticatedRollback() {
        val first = source.initialize()
        val original = file.readBytes()
        val second = source.rotate(true, first)
        val rotated = file.readBytes()
        val peer = peer()
        val old = first.identity
        assertNotNull(source.advertisementFor(second, old.signingKid))
        assertEquals(source.recover(old.exchangeKid, peer), source.recoverFor(second, old.exchangeKid, peer))
        for (stale in listOf(first, second.copy(retained = emptyList()))) {
            assertThrows(IdentityUnavailableException::class.java) { source.advertisementFor(stale, null) }
            assertThrows(IdentityUnavailableException::class.java) { source.advertisementFor(stale, "unknown") }
            assertThrows(IdentityUnavailableException::class.java) { source.recoverFor(stale, old.exchangeKid, peer) }
            assertThrows(IdentityUnavailableException::class.java) { source.recoverFor(stale, "unknown", peer) }
        }
        assertArrayEquals(rotated, file.readBytes())
        // The old record is authentic with the retained wrapping key, but it
        // does not match the service's complete startup identity.
        file.writeBytes(original)
        assertEquals(first, source.state())
        assertThrows(IdentityUnavailableException::class.java) { source.advertisementFor(second, null) }
        assertThrows(IdentityUnavailableException::class.java) { source.recoverFor(second, old.exchangeKid, peer) }
        assertArrayEquals(original, file.readBytes())
        file.writeBytes(rotated)
        assertEquals(second, source.state())
    }

    @Test fun noConfirmationAndStaleSnapshotDoNotWrite() {
        val before = source.initialize()
        val raw = file.readBytes()
        assertThrows(IllegalStateException::class.java) { source.rotate(false, before) }
        assertArrayEquals(raw, file.readBytes())
        val after = source.rotate(true, before)
        val rotated = file.readBytes()
        assertThrows(IdentityUnavailableException::class.java) { source.rotate(true, before) }
        assertArrayEquals(rotated, file.readBytes())
        assertEquals(after, source.state())
    }

    @Test fun capacityRefusalLeavesFullRecordUnchanged() {
        val initial = source.initialize()
        var state = initial
        repeat(IdentityKeyring.MAX_GENERATIONS - 1) { state = source.rotate(true, state) }
        assertEquals(IdentityKeyring.MAX_GENERATIONS - 1, state.retained.size)
        assertEquals(initial.identity, state.retained.last())
        val raw = file.readBytes()
        val full = state
        assertThrows(IdentityUnavailableException::class.java) { source.rotate(true, full) }
        assertArrayEquals(raw, file.readBytes())
        assertEquals(full, source.state())
    }

    @Test fun versionTwoBackupRestoresAllGenerationsAndRecovery() {
        val first = source.initialize()
        val second = source.rotate(true, first)
        val third = source.rotate(true, second)
        source.exportBackup(true).use { backup ->
            assertTrue(IdentityBackup.isKeyringEnvelope(backup.envelope))
            assertThrows(IllegalArgumentException::class.java) { IdentityBackup.open(backup.envelope, backup.credential) }
            val restored = target.restoreBackup(true, backup.envelope, backup.credential)
            assertEquals(third.identity, restored.identity)
            assertEquals(third.retained, restored.retained)
            val peer = peer()
            for (id in listOf(third.identity) + third.retained) {
                val expected = source.recover(id.exchangeKid, peer)
                assertNotNull(expected)
                assertEquals(expected, target.recover(id.exchangeKid, peer))
            }
            assertThrows(IdentityUnavailableException::class.java) {
                target.restoreBackup(true, backup.envelope, backup.credential)
            }
            assertEquals(restored, target.state())
        }
    }

    @Test fun rotationRequiresFreshAuthenticatedCompleteBackup() {
        val before = source.initialize()
        val original = file.readBytes()
        source.exportBackup(true, before).use { archive ->
            assertThrows(IllegalStateException::class.java) {
                source.rotateWithVerifiedBackup(false, true, before, archive.envelope, archive.credential)
            }
            assertThrows(IllegalStateException::class.java) {
                source.rotateWithVerifiedBackup(true, false, before, archive.envelope, archive.credential)
            }
            val wrong = archive.credential.copyOf().also { it[0] = (it[0].toInt() xor 1).toByte() }
            try {
                assertThrows(IdentityUnavailableException::class.java) {
                    source.rotateWithVerifiedBackup(true, true, before, archive.envelope, wrong)
                }
            } finally { wrong.fill(0) }
            assertArrayEquals(original, file.readBytes())
            val after = source.rotateWithVerifiedBackup(true, true, before, archive.envelope, archive.credential)
            assertEquals(listOf(before.identity), after.retained)
            val rotated = file.readBytes()
            assertThrows(IdentityUnavailableException::class.java) {
                source.rotateWithVerifiedBackup(true, true, after, archive.envelope, archive.credential)
            }
            assertThrows(IdentityUnavailableException::class.java) {
                source.rotateWithVerifiedBackup(true, true, before, archive.envelope, archive.credential)
            }
            assertArrayEquals(rotated, file.readBytes())
            assertEquals(after, source.state())
        }
    }

    @Test fun retirementRequiresExactCompleteBackupAndPreservesOtherGenerations() {
        val first = source.initialize()
        val second = source.rotate(true, first)
        val third = source.rotate(true, second)
        val selected = third.retained.first()
        val original = file.readBytes()
        source.exportBackup(true, third).use { backup ->
            assertThrows(IllegalStateException::class.java) {
                source.retireWithVerifiedBackup(true, false, third, selected, backup.envelope, backup.credential)
            }
            assertThrows(IdentityUnavailableException::class.java) {
                source.retireWithVerifiedBackup(true, true, third, third.identity, backup.envelope, backup.credential)
            }
            assertArrayEquals(original, file.readBytes())
            val result = source.retireWithVerifiedBackup(true, true, third, selected, backup.envelope, backup.credential)
            assertEquals(third.identity, result.identity)
            assertEquals(listOf(first.identity), result.retained)
            assertNull(source.recover(selected.exchangeKid, peer()))
            assertNotNull(source.recover(first.identity.exchangeKid, peer()))
            assertEquals(result, source.state())
            assertThrows(IdentityUnavailableException::class.java) {
                source.retireWithVerifiedBackup(true, true, result, first.identity, backup.envelope, backup.credential)
            }
        }
    }

    @Test fun explicitResetAndRestoreRecoversEveryGeneration() {
        val initial = source.initialize()
        val rotated = source.rotate(true, initial)
        val request = peer()
        val identities = listOf(rotated.identity) + rotated.retained
        val recovery = identities.map { requireNotNull(source.recover(it.exchangeKid, request)) }
        source.exportBackup(true, rotated).use { backup ->
            assertEquals(IdentityState.Uninitialized, source.resetExperimental(true, rotated))
            assertEquals(IdentityState.Uninitialized, source.state())
            val restored = source.restoreBackup(true, backup.envelope, backup.credential)
            assertEquals(rotated.identity, restored.identity)
            assertEquals(rotated.retained, restored.retained)
            assertEquals(recovery, identities.map { source.recover(it.exchangeKid, request) })
            assertEquals(restored, source.state())
        }
    }

    @Test fun tamperedV2RecordUnavailableAndNeverFallsBack() {
        val initial = source.initialize()
        val after = source.rotate(true, initial)
        val raw = file.readBytes()
        raw[raw.lastIndex] = (raw.last().toInt() xor 1).toByte()
        file.writeBytes(raw)
        assertEquals(IdentityState.Unavailable, source.state())
        assertThrows(IdentityUnavailableException::class.java) { source.rotate(true, after) }
        assertThrows(IdentityUnavailableException::class.java) { source.exportBackup(true) }
        assertThrows(IdentityUnavailableException::class.java) { source.initialize() }
        assertArrayEquals(raw, file.readBytes())
    }

    @Test fun authenticatedV2InvalidRetainedPairDeniesEvenActiveRequests() {
        val after = source.rotate(true, source.initialize())
        val alias = "io.github.majhaw.tangkey.identity.v1.$sourceName"
        val key = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }.getKey(alias, null) as javax.crypto.SecretKey
        val blob = file.readBytes()
        val magic = blob.copyOfRange(0, 4)
        val aad = ("TangKey identity v1:" + app.packageName + ":" + sourceName).toByteArray(Charsets.UTF_8)
        val decrypt = javax.crypto.Cipher.getInstance("AES/GCM/NoPadding")
        decrypt.init(javax.crypto.Cipher.DECRYPT_MODE, key, javax.crypto.spec.GCMParameterSpec(128, blob.copyOfRange(4, 16)))
        decrypt.updateAAD(magic)
        decrypt.updateAAD(aad)
        val payload = decrypt.doFinal(blob, 16, blob.size - 16)
        try {
            // TKR header 5 bytes, then 396 bytes per generation; corrupt retained signing scalar only.
            assertEquals(2, payload[4].toInt())
            payload.fill(0, 5 + 396, 5 + 396 + 66)
            val encrypt = javax.crypto.Cipher.getInstance("AES/GCM/NoPadding")
            encrypt.init(javax.crypto.Cipher.ENCRYPT_MODE, key)
            encrypt.updateAAD(magic)
            encrypt.updateAAD(aad)
            val invalid = magic + encrypt.iv + encrypt.doFinal(payload)
            file.writeBytes(invalid)
            val request = peer()
            assertThrows(IdentityUnavailableException::class.java) { source.advertisement(null) }
            assertThrows(IdentityUnavailableException::class.java) { source.recover(after.identity.exchangeKid, request) }
            assertThrows(IdentityUnavailableException::class.java) { source.recover(after.retained.single().exchangeKid, request) }
            assertThrows(IdentityUnavailableException::class.java) { source.recover("unknown", request) }
            assertEquals(IdentityState.Unavailable, source.state())
            assertArrayEquals(invalid, file.readBytes())
        } finally { payload.fill(0) }
    }

    @Test fun promoteThenDeleteNewGenerationWithoutBackup() {
        val first = source.initialize()
        val second = source.rotate(true, first)
        val request = peer()
        val oldRecovery = source.recover(first.identity.exchangeKid, request)
        val newRecovery = source.recover(second.identity.exchangeKid, request)
        val raw = file.readBytes()
        assertThrows(IllegalStateException::class.java) { source.makeActive(false, second, first.identity) }
        assertThrows(IdentityUnavailableException::class.java) { source.makeActive(true, first, first.identity) }
        assertArrayEquals(raw, file.readBytes())
        val promoted = source.makeActive(true, second, first.identity)
        assertEquals(first.identity, promoted.identity)
        assertEquals(listOf(second.identity), promoted.retained)
        assertEquals(oldRecovery, source.recover(first.identity.exchangeKid, request))
        assertEquals(newRecovery, source.recover(second.identity.exchangeKid, request))
        assertThrows(IdentityUnavailableException::class.java) { source.advertisementFor(second, null) }
        val promotedRaw = file.readBytes()
        assertThrows(IdentityUnavailableException::class.java) {
            source.removeGeneration(true, promoted, promoted.identity, null)
        }
        assertArrayEquals(promotedRaw, file.readBytes())
        val deleted = source.removeGeneration(true, promoted, second.identity, null)
        assertEquals(first.identity, deleted.identity)
        assertTrue(deleted.retained.isEmpty())
        assertNull(source.recover(second.identity.exchangeKid, request))
        assertEquals(oldRecovery, source.recover(first.identity.exchangeKid, request))
        assertEquals(deleted, source.state())
    }

    @Test fun activeDeletionAndReplacementAreSingleRingMutation() {
        val first = source.initialize()
        val second = source.rotate(true, first)
        val third = source.rotate(true, second)
        val request = peer()
        val expected = source.recover(first.identity.exchangeKid, request)
        val result = source.removeGeneration(true, third, third.identity, first.identity)
        assertEquals(first.identity, result.identity)
        assertEquals(listOf(second.identity), result.retained)
        assertNull(source.advertisement(third.identity.signingKid))
        assertNull(source.recover(third.identity.exchangeKid, request))
        assertEquals(expected, source.recover(first.identity.exchangeKid, request))
        assertEquals(result, source.state())
    }

    @Test fun authenticatedImportReplacesReadableIdentityOnlyAfterConfirmation() {
        val initial = source.initialize()
        val archived = source.rotate(true, initial)
        val existing = target.initialize()
        val targetFile = File(app.noBackupFilesDir, "tangkey-identity-$targetName/identity.enc")
        val before = targetFile.readBytes()
        source.exportBackup(true, archived).use { backup ->
            assertThrows(IllegalStateException::class.java) {
                target.importBackup(false, existing, backup.envelope, backup.credential)
            }
            assertThrows(IdentityUnavailableException::class.java) {
                target.importBackup(true, IdentityState.Uninitialized, backup.envelope, backup.credential)
            }
            val wrong = backup.credential.copyOf().also { it[0] = (it[0].toInt() xor 1).toByte() }
            try {
                assertThrows(IdentityUnavailableException::class.java) {
                    target.importBackup(true, existing, backup.envelope, wrong)
                }
            } finally { wrong.fill(0) }
            assertArrayEquals(before, targetFile.readBytes())
            assertEquals(existing, target.state())
            val replaced = target.importBackup(true, existing, backup.envelope, backup.credential)
            assertEquals(archived.identity, replaced.identity)
            assertEquals(archived.retained, replaced.retained)
            assertEquals(replaced, target.state())
            val request = peer()
            for (id in listOf(archived.identity) + archived.retained)
                assertEquals(source.recover(id.exchangeKid, request), target.recover(id.exchangeKid, request))
            assertNull(target.recover(existing.identity.exchangeKid, request))
        }
    }

    @Test fun importSessionUsesExactSnapshotAndIsSingleUse() {
        val archived = source.initialize()
        val existing = target.initialize()
        source.exportBackup(true, archived).use { backup ->
            val input = io.github.majhaw.tangkey.security.BackupCredential.encode(backup.credential)
            val snapshot = backup.envelope.copyOf()
            val session = io.github.majhaw.tangkey.security.IdentityImportSession.prepare(existing, snapshot, input)
            session.use {
                assertTrue(input.all { it == '\u0000' })
                snapshot.fill(0)
                assertEquals(listOf(archived.identity), it.generations)
                assertEquals(existing, target.state())
                val result = it.commit(true, target)
                assertEquals(archived.identity, result.identity)
                assertThrows(IdentityUnavailableException::class.java) { it.commit(true, target) }
            }
        }
    }

    @Test fun importSessionExpiresAndRejectsChangedTargetWithoutWriting() {
        val archived = source.initialize()
        val existing = target.initialize()
        source.exportBackup(true, archived).use { backup ->
            fun prepare(clock: () -> Long) = io.github.majhaw.tangkey.security.IdentityImportSession.prepare(
                existing, backup.envelope, io.github.majhaw.tangkey.security.BackupCredential.encode(backup.credential), clock)
            var now = 0L
            prepare { now }.use {
                now = 300_000L
                assertTrue(it.expired())
                assertThrows(IdentityUnavailableException::class.java) { it.commit(true, target) }
                assertEquals(existing, target.state())
            }
            prepare { now }.use {
                val rotated = target.rotate(true, existing)
                assertThrows(IdentityUnavailableException::class.java) { it.commit(true, target) }
                assertEquals(rotated, target.state())
            }
        }
    }

    @Test fun firstUseImportPrecedesAutomaticGeneration() {
        val initial = source.initialize()
        val archived = source.rotateConfirmed(true, initial)
        assertEquals(io.github.majhaw.tangkey.security.IdentityStartup.FRESH, target.startupState())
        source.exportBackup(true, archived).use { backup ->
            val restored = target.importBackup(true, IdentityState.Uninitialized, backup.envelope, backup.credential)
            assertEquals(archived.identity, restored.identity)
            assertEquals(archived.retained, restored.retained)
            assertEquals(restored, target.initializeFirstUse())
            assertEquals(io.github.majhaw.tangkey.security.IdentityStartup.READY, target.startupState())
        }
    }

    @Test fun verifiedArchiveMismatchAndWrongCredentialHaveDistinctSanitizedOutcomes() {
        val archived = source.initialize()
        val existing = target.initialize()
        source.exportBackup(true, archived).use { backup ->
            val input = io.github.majhaw.tangkey.security.BackupCredential.encode(backup.credential)
            val mismatch = assertThrows(IdentityUnavailableException::class.java) {
                io.github.majhaw.tangkey.security.verifyCurrentArchive(backup.envelope, input, target::state)
            }
            assertEquals(io.github.majhaw.tangkey.security.IdentityFailure.ARCHIVE_MISMATCH, mismatch.reason)
            assertTrue(input.all { it == '\u0000' })
            val wrong = io.github.majhaw.tangkey.security.BackupCredential.encode(backup.credential)
            wrong[0] = if (wrong[0] == '0') '1' else '0'
            val auth = assertThrows(IdentityUnavailableException::class.java) {
                io.github.majhaw.tangkey.security.verifyCurrentArchive(backup.envelope, wrong, target::state)
            }
            assertEquals(io.github.majhaw.tangkey.security.IdentityFailure.ARCHIVE_AUTHENTICATION, auth.reason)
            assertTrue(wrong.all { it == '\u0000' })
            assertEquals(existing, target.state())
            io.github.majhaw.tangkey.security.verifyCurrentArchive(backup.envelope,
                io.github.majhaw.tangkey.security.BackupCredential.encode(backup.credential), source::state)
            assertEquals(archived, source.state())
        }
    }

    @Test fun corruptV2BackupRejectedBeforeReservation() {
        val rotated = source.rotate(true, source.initialize())
        source.exportBackup(true).use { backup ->
            val wrong = backup.credential.copyOf()
            wrong[0] = (wrong[0].toInt() xor 1).toByte()
            try {
                assertThrows(IdentityUnavailableException::class.java) {
                    target.restoreBackup(true, backup.envelope, wrong)
                }
            } finally { wrong.fill(0) }
            for (bad in listOf(backup.envelope.copyOf().also { it[3] = 1 },
                backup.envelope.copyOf().also { it[it.lastIndex] = (it.last().toInt() xor 1).toByte() },
                backup.envelope.copyOf(backup.envelope.size - 1))) {
                assertThrows(IdentityUnavailableException::class.java) { target.restoreBackup(true, bad, backup.credential) }
                assertEquals(IdentityState.Uninitialized, target.state())
                assertFalse(File(app.noBackupFilesDir, "tangkey-identity-$targetName").exists())
            }
        }
        assertEquals(rotated, source.state())
    }

    @Test fun identicalAuthenticatedImportAtStoreBoundaryDoesNotRewriteRecord() {
        val before = source.rotate(true, source.initialize())
        val raw = file.readBytes()
        source.exportBackup(true, before).use { backup ->
            val refused = assertThrows(IdentityUnavailableException::class.java) {
                source.importBackup(true, before, backup.envelope, backup.credential)
            }
            assertEquals(io.github.majhaw.tangkey.security.IdentityFailure.IDENTICAL_IDENTITY, refused.reason)
            assertArrayEquals(raw, file.readBytes())
            assertEquals(before, source.state())
            val verified = io.github.majhaw.tangkey.security.verifyCurrentArchive(backup.envelope,
                io.github.majhaw.tangkey.security.BackupCredential.encode(backup.credential), source::state)
            assertEquals(listOf(before.identity) + before.retained, verified)
            assertArrayEquals(raw, file.readBytes())
        }
    }

}
