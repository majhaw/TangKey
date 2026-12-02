// SPDX-License-Identifier: GPL-3.0-only
package io.github.majhaw.tangkey

import androidx.test.platform.app.InstrumentationRegistry
import io.github.majhaw.tangkey.core.IdentityMaterial
import io.github.majhaw.tangkey.core.Es512
import io.github.majhaw.tangkey.core.PublicJwk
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

class IdentityBackupTest {
    private val app = InstrumentationRegistry.getInstrumentation().targetContext
    private val sourceName = "backup-" + UUID.randomUUID().toString()
    private val targetName = "backup-" + UUID.randomUUID().toString()
    private val source get() = AndroidIdentityStore(app, sourceName)
    private val target get() = AndroidIdentityStore(app, targetName)

    @After fun cleanup() {
        val keystore = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
        for (name in listOf(sourceName, targetName)) {
            keystore.deleteEntry("io.github.majhaw.tangkey.identity.v1.$name")
            File(app.noBackupFilesDir, "tangkey-identity-$name").deleteRecursively()
            android.util.AtomicFile(AndroidIdentityStore(app, name).historyFile).delete()
        }
    }

    @Test fun envelopeRoundTripAndFreshCredential() {
        val payload = IdentityMaterial.generate()
        try {
            IdentityBackup.seal(payload).use { first ->
                IdentityBackup.seal(payload).use { second ->
                    assertEquals(IdentityBackup.ENVELOPE_SIZE, first.envelope.size)
                    assertEquals(32, first.credential.size)
                    assertFalse(first.credential.contentEquals(second.credential))
                    assertFalse(first.envelope.contentEquals(second.envelope))
                    val opened = IdentityBackup.open(first.envelope, first.credential)
                    try { assertArrayEquals(payload, opened) } finally { opened.fill(0) }
                }
            }
        } finally { payload.fill(0) }
    }

    @Test fun wrongCredentialAndTamperReject() {
        val payload = IdentityMaterial.generate()
        try {
            IdentityBackup.seal(payload).use { backup ->
                val wrong = backup.credential.copyOf().also { it[0] = (it[0].toInt() xor 1).toByte() }
                try {
                    assertThrows(Exception::class.java) { IdentityBackup.open(backup.envelope, wrong) }
                    for (offset in listOf(0, 4, 16, backup.envelope.lastIndex)) {
                        val changed = backup.envelope.copyOf().also { it[offset] = (it[offset].toInt() xor 1).toByte() }
                        assertThrows(Exception::class.java) { IdentityBackup.open(changed, backup.credential) }
                    }
                } finally { wrong.fill(0) }
            }
        } finally { payload.fill(0) }
    }

    @Test fun rejectsInvalidSizesAndMalformedIdentity() {
        val payload = IdentityMaterial.generate()
        try {
            IdentityBackup.seal(payload).use { backup ->
                assertThrows(IllegalArgumentException::class.java) { IdentityBackup.open(backup.envelope.copyOf(7), backup.credential) }
                assertThrows(IllegalArgumentException::class.java) { IdentityBackup.open(backup.envelope + byteArrayOf(0), backup.credential) }
                assertThrows(IllegalArgumentException::class.java) { IdentityBackup.open(backup.envelope, ByteArray(31)) }
            }
            payload.fill(0, 0, 66)
            assertThrows(IllegalArgumentException::class.java) { IdentityBackup.seal(payload) }
        } finally { payload.fill(0) }
    }

    @Test fun closingBackupClearsCallerCredential() {
        val payload = IdentityMaterial.generate()
        try {
            val backup = IdentityBackup.seal(payload)
            backup.close()
            assertTrue(backup.credential.all { it == 0.toByte() })
        } finally { payload.fill(0) }
    }

    @Test fun restoresSamePublicIdentityAndRecoveryUnderNewWrappingKey() {
        val original = source.initialize()
        source.exportBackup(true).use { backup ->
            val restored = target.restoreBackup(true, backup.envelope, backup.credential)
            assertEquals(original.identity, restored.identity)
            assertEquals(restored, target.state())
            val peer = PublicJwk.fromJava(Es512.generateSigningKey().public as ECPublicKey)
            val expected = source.recover(original.identity.exchangeKid, peer)
            assertNotNull(expected)
            assertEquals(expected, target.recover(restored.identity.exchangeKid, peer))
        }
    }

    @Test fun wrongCredentialLeavesPristineTargetAndCannotOverwrite() {
        val original = source.initialize()
        source.exportBackup(true).use { backup ->
            val wrong = backup.credential.copyOf().also { it[0] = (it[0].toInt() xor 1).toByte() }
            try {
                assertThrows(IdentityUnavailableException::class.java) { target.restoreBackup(true, backup.envelope, wrong) }
                assertEquals(IdentityState.Uninitialized, target.state())
                assertFalse(File(app.noBackupFilesDir, "tangkey-identity-$targetName").exists())
            } finally { wrong.fill(0) }
            val existing = target.initialize()
            assertNotEquals(original.identity, existing.identity)
            assertThrows(IdentityUnavailableException::class.java) { target.restoreBackup(true, backup.envelope, backup.credential) }
            assertEquals(existing, target.state())
        }
    }

    @Test fun unconfirmedOperationsAndUnavailableStoresCannotExportOrRestore() {
        assertThrows(IdentityUnavailableException::class.java) { source.exportBackup(true) }
        val ready = source.initialize()
        assertThrows(IllegalStateException::class.java) { source.exportBackup(false) }
        source.exportBackup(true).use { backup ->
            assertThrows(IllegalStateException::class.java) { target.restoreBackup(false, backup.envelope, backup.credential) }
            assertEquals(IdentityState.Uninitialized, target.state())
            assertEquals(ready, source.state())
            assertTrue(File(app.noBackupFilesDir, "tangkey-identity-$targetName").mkdir())
            assertEquals(IdentityState.Unavailable, target.state())
            assertThrows(IdentityUnavailableException::class.java) { target.restoreBackup(true, backup.envelope, backup.credential) }
            assertThrows(IdentityUnavailableException::class.java) { target.exportBackup(true) }
            assertEquals(IdentityState.Unavailable, target.state())
        }
    }
}
