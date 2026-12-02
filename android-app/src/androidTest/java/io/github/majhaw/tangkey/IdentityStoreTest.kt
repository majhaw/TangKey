// SPDX-License-Identifier: GPL-3.0-only
package io.github.majhaw.tangkey

import androidx.test.platform.app.InstrumentationRegistry
import io.github.majhaw.tangkey.core.Es512
import io.github.majhaw.tangkey.core.PublicJwk
import io.github.majhaw.tangkey.security.resetExperimental
import io.github.majhaw.tangkey.security.AndroidIdentityStore
import io.github.majhaw.tangkey.security.IdentityState
import io.github.majhaw.tangkey.security.IdentityUnavailableException
import java.io.File
import java.security.KeyStore
import java.security.interfaces.ECPublicKey
import java.util.UUID
import org.junit.After
import org.junit.Assert.*
import org.junit.Test

class IdentityStoreTest {
    private val context = InstrumentationRegistry.getInstrumentation().targetContext
    private val namespace = "test-" + UUID.randomUUID().toString()
    private val directory = File(context.noBackupFilesDir, "tangkey-identity-$namespace")
    private val alias = "io.github.majhaw.tangkey.identity.v1.$namespace"
    private val store get() = AndroidIdentityStore(context, namespace)
    private val record get() = File(directory, "identity.enc")

    private fun keyStore() = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }

    @After fun cleanup() {
        keyStore().deleteEntry(alias)
        directory.deleteRecursively()
        android.util.AtomicFile(store.historyFile).delete()
    }

    @Test fun rejectDeviceProtectedContext() {
        val directBoot = context.createDeviceProtectedStorageContext()
        assertTrue(directBoot.isDeviceProtectedStorage)
        assertThrows(IllegalArgumentException::class.java) {
            AndroidIdentityStore(directBoot, namespace)
        }
        assertEquals(IdentityState.Uninitialized, store.state())
    }

    @Test fun explicitProvisioningAndReopen() {
        assertEquals(IdentityState.Uninitialized, store.state())
        assertFalse(directory.exists())
        assertFalse(keyStore().containsAlias(alias))
        assertThrows(IdentityUnavailableException::class.java) { store.advertisement(null) }
        assertEquals(IdentityState.Uninitialized, store.state())
        val ready = store.initialize()
        assertNotEquals(ready.identity.signingKid, ready.identity.exchangeKid)
        assertEquals(ready, store.state())
        assertThrows(IdentityUnavailableException::class.java) { store.initialize() }
        assertEquals(ready, store.state())
    }

    @Test fun encryptedRecordAndNonExportableWrappingKey() {
        val ready = store.initialize()
        assertEquals(428L, record.length())
        val raw = record.readBytes()
        assertArrayEquals(byteArrayOf(0x54, 0x4b, 0x49, 1), raw.copyOfRange(0, 4))
        assertNull(keyStore().getKey(alias, null).encoded)
        assertTrue(record.canonicalPath.startsWith(context.noBackupFilesDir.canonicalPath + File.separator))
        assertEquals(ready, store.state())
    }

    @Test fun authenticatedCiphertextRejectsTamper() {
        store.initialize()
        val bytes = record.readBytes()
        bytes[bytes.lastIndex] = (bytes.last().toInt() xor 1).toByte()
        record.writeBytes(bytes)
        assertEquals(IdentityState.Unavailable, store.state())
        assertThrows(IdentityUnavailableException::class.java) { store.advertisement(null) }
        assertThrows(IdentityUnavailableException::class.java) { store.initialize() }
        assertArrayEquals(bytes, record.readBytes())
    }

    @Test fun authenticatedButInvalidPairDeniesBothProtocolOperations() {
        val ready = store.initialize()
        val key = keyStore().getKey(alias, null) as javax.crypto.SecretKey
        val blob = record.readBytes()
        val magic = blob.copyOfRange(0, 4)
        val aad = ("TangKey identity v1:" + context.packageName + ":" + namespace).toByteArray(Charsets.UTF_8)
        val decrypt = javax.crypto.Cipher.getInstance("AES/GCM/NoPadding")
        decrypt.init(javax.crypto.Cipher.DECRYPT_MODE, key, javax.crypto.spec.GCMParameterSpec(128, blob.copyOfRange(4, 16)))
        decrypt.updateAAD(magic)
        decrypt.updateAAD(aad)
        val payload = decrypt.doFinal(blob, 16, blob.size - 16)
        try {
            // Valid AEAD but invalid signing scalar: recovery must still validate both roles.
            payload.fill(0, 0, 66)
            val encrypt = javax.crypto.Cipher.getInstance("AES/GCM/NoPadding")
            encrypt.init(javax.crypto.Cipher.ENCRYPT_MODE, key)
            encrypt.updateAAD(magic)
            encrypt.updateAAD(aad)
            val invalid = magic + encrypt.iv + encrypt.doFinal(payload)
            record.writeBytes(invalid)
            val peer = PublicJwk.fromJava(Es512.generateSigningKey().public as ECPublicKey)
            assertThrows(IdentityUnavailableException::class.java) { store.advertisement(null) }
            assertThrows(IdentityUnavailableException::class.java) { store.recover(ready.identity.exchangeKid, peer) }
            assertThrows(IdentityUnavailableException::class.java) { store.recover("unknown", peer) }
            assertEquals(IdentityState.Unavailable, store.state())
            assertArrayEquals(invalid, record.readBytes())
        } finally { payload.fill(0) }
    }

    @Test fun missingRecordDoesNotRegenerate() {
        store.initialize()
        assertTrue(record.delete())
        assertEquals(IdentityState.Unavailable, store.state())
        assertThrows(IdentityUnavailableException::class.java) { store.initialize() }
        assertTrue(keyStore().containsAlias(alias))
        assertFalse(record.exists())
    }

    @Test fun missingKeystoreKeyDoesNotRegenerate() {
        store.initialize()
        val encrypted = record.readBytes()
        keyStore().deleteEntry(alias)
        assertEquals(IdentityState.Unavailable, store.state())
        assertThrows(IdentityUnavailableException::class.java) { store.initialize() }
        assertFalse(keyStore().containsAlias(alias))
        assertArrayEquals(encrypted, record.readBytes())
    }

    @Test fun interruptedProvisioningFailsClosed() {
        assertTrue(directory.mkdir())
        File(directory, "initialized").writeBytes(byteArrayOf(0x54, 0x4b, 0x49, 1))
        assertEquals(IdentityState.Unavailable, store.state())
        assertThrows(IdentityUnavailableException::class.java) { store.initialize() }
        assertFalse(keyStore().containsAlias(alias))
    }

    @Test fun truncatedAndOversizedRecordsRejected() {
        store.initialize()
        val original = record.readBytes()
        for (bytes in listOf(original.copyOf(7), original + byteArrayOf(0))) {
            record.writeBytes(bytes)
            assertEquals(IdentityState.Unavailable, store.state())
            assertThrows(IdentityUnavailableException::class.java) { store.initialize() }
        }
    }

    @Test fun confirmedResetReturnsPristineAndAllowsNewIdentity() {
        val ready = store.initialize()
        assertEquals(IdentityState.Uninitialized, store.resetExperimental(true, ready))
        assertFalse(directory.exists())
        assertFalse(keyStore().containsAlias(alias))
        assertEquals(IdentityState.Uninitialized, store.state())
        assertNotEquals(ready.identity, store.initialize().identity)
    }

    @Test fun unconfirmedOrStaleResetDoesNotDelete() {
        val old = store.initialize()
        assertThrows(IllegalStateException::class.java) { store.resetExperimental(false, old) }
        val rotated = store.rotate(true, old)
        assertThrows(IdentityUnavailableException::class.java) { store.resetExperimental(true, old) }
        assertEquals(rotated, store.state())
        assertTrue(keyStore().containsAlias(alias))
    }

    @Test fun resetRejectsDamagedIdentityAndUnknownFile() {
        val ready = store.initialize()
        val unknown = File(directory, "unexpected")
        unknown.writeText("preserve")
        assertThrows(IdentityUnavailableException::class.java) { store.resetExperimental(true, ready) }
        assertEquals(ready, store.state())
        assertTrue(unknown.exists())
        assertTrue(unknown.delete())
        assertTrue(record.delete())
        assertThrows(IdentityUnavailableException::class.java) { store.resetExperimental(true, ready) }
        assertTrue(keyStore().containsAlias(alias))
        assertEquals(IdentityState.Unavailable, store.state())
    }

    @Test fun serviceOperationsRequireExactStartupSnapshotAndWrappingBacking() {
        val ready = store.initialize()
        val before = record.readBytes()
        val peer = PublicJwk.fromJava(Es512.generateSigningKey().public as ECPublicKey)
        assertNotNull(store.advertisementFor(ready, ready.identity.signingKid))
        assertEquals(store.recover(ready.identity.exchangeKid, peer),
            store.recoverFor(ready, ready.identity.exchangeKid, peer))
        assertNull(store.advertisementFor(ready, "unknown"))
        assertNull(store.recoverFor(ready, "unknown", peer))
        val mismatches = listOf(ready.copy(hardwareBacked = !ready.hardwareBacked),
            ready.copy(retained = listOf(ready.identity)),
            ready.copy(identity = io.github.majhaw.tangkey.core.PublicIdentity(peer, ready.identity.exchange)))
        for (mismatch in mismatches) {
            assertThrows(IdentityUnavailableException::class.java) { store.advertisementFor(mismatch, null) }
            assertThrows(IdentityUnavailableException::class.java) { store.advertisementFor(mismatch, "unknown") }
            assertThrows(IdentityUnavailableException::class.java) {
                store.recoverFor(mismatch, ready.identity.exchangeKid, peer)
            }
            assertThrows(IdentityUnavailableException::class.java) { store.recoverFor(mismatch, "unknown", peer) }
        }
        assertArrayEquals(before, record.readBytes())
        assertEquals(ready, store.state())
    }

    @Test fun productDeletionRequiresConfirmationAndPreservesUnknownFiles() {
        val ready = store.initialize()
        val unknown = File(directory, "unexpected")
        unknown.writeText("preserve")
        assertThrows(IllegalStateException::class.java) { store.deleteIdentity(false, ready) }
        assertThrows(IdentityUnavailableException::class.java) { store.deleteIdentity(true, ready) }
        assertEquals(ready, store.state())
        assertEquals("preserve", unknown.readText())
        assertTrue(unknown.delete())
        assertEquals(IdentityState.Uninitialized, store.deleteIdentity(true, ready))
        assertFalse(directory.exists())
        assertFalse(keyStore().containsAlias(alias))
    }

    @Test fun unavailableIdentityCanBeExplicitlyDeletedWithoutRegeneration() {
        val ready = store.initialize()
        val damaged = record.readBytes().also { it[it.lastIndex] = (it.last().toInt() xor 1).toByte() }
        record.writeBytes(damaged)
        assertEquals(IdentityState.Unavailable, store.state())
        assertThrows(IdentityUnavailableException::class.java) { store.deleteIdentity(true, ready) }
        assertArrayEquals(damaged, record.readBytes())
        assertEquals(IdentityState.Uninitialized, store.deleteIdentity(true, IdentityState.Unavailable))
        assertFalse(keyStore().containsAlias(alias))
        assertFalse(directory.exists())
        assertEquals(IdentityState.Uninitialized, store.state())
    }

    @Test fun interruptedAtomicWritePreservesLastCommittedIdentity() {
        val ready = store.initialize()
        val before = record.readBytes()
        val atomic = android.util.AtomicFile(record)
        val output = atomic.startWrite()
        output.write(byteArrayOf(1, 2, 3))
        atomic.failWrite(output)
        assertArrayEquals(before, record.readBytes())
        assertEquals(ready, store.state())
    }

    @Test fun interruptedExplicitDeletionFailsClosedAndCanBeRetried() {
        val ready = store.initialize()
        val before = record.readBytes()
        File(directory, "initialized").writeBytes(byteArrayOf(0x54, 0x4b, 0x44, 1))
        assertEquals(IdentityState.Unavailable, store.state())
        assertTrue(keyStore().containsAlias(alias))
        assertArrayEquals(before, record.readBytes())
        assertThrows(IdentityUnavailableException::class.java) {
            store.advertisementFor(ready, null)
        }
        assertThrows(IdentityUnavailableException::class.java) { store.initialize() }
        assertThrows(IdentityUnavailableException::class.java) { store.deleteIdentity(true, ready) }
        assertEquals(IdentityState.Uninitialized, store.deleteIdentity(true, IdentityState.Unavailable))
        assertFalse(keyStore().containsAlias(alias))
        assertFalse(directory.exists())
    }

    @Test fun firstUseConcurrentCallsReuseIdentity() {
        assertEquals(io.github.majhaw.tangkey.security.IdentityStartup.FRESH, store.startupState())
        assertFalse(directory.exists())
        assertFalse(store.historyFile.exists())
        val pool = java.util.concurrent.Executors.newFixedThreadPool(2)
        try {
            val a = pool.submit<IdentityState> { store.initializeFirstUse() }
            val b = pool.submit<IdentityState> { store.initializeFirstUse() }
            val first = a.get(60, java.util.concurrent.TimeUnit.SECONDS)
            assertTrue(first is IdentityState.Ready)
            assertEquals(first, b.get(60, java.util.concurrent.TimeUnit.SECONDS))
            val raw = record.readBytes()
            assertEquals(first, store.initializeFirstUse())
            assertEquals(io.github.majhaw.tangkey.security.IdentityStartup.READY, store.startupState())
            assertArrayEquals(raw, record.readBytes())
        } finally { pool.shutdownNow() }
    }

    @Test fun explicitDeletionSurvivesReopenWithoutAutomaticRecreation() {
        val ready = store.initialize()
        assertEquals(IdentityState.Uninitialized, store.deleteIdentity(true, ready))
        assertEquals(io.github.majhaw.tangkey.security.IdentityStartup.DELETED, store.startupState())
        assertEquals(IdentityState.Uninitialized, store.initializeFirstUse())
        assertFalse(keyStore().containsAlias(alias))
        assertFalse(directory.exists())
        assertTrue(store.historyFile.exists())
        assertNotEquals(ready.identity, store.initialize().identity)
    }

    @Test fun missingRecordAndAliasAfterKnownInitializationFailClosed() {
        store.initialize()
        keyStore().deleteEntry(alias)
        assertTrue(directory.deleteRecursively())
        assertEquals(io.github.majhaw.tangkey.security.IdentityStartup.UNAVAILABLE, store.startupState())
        assertEquals(IdentityState.Unavailable, store.initializeFirstUse())
        assertThrows(IdentityUnavailableException::class.java) { store.initialize() }
        assertFalse(directory.exists())
    }

    @Test fun legacyIdentityRegisteredWithoutChangingRecordOrKey() {
        val ready = store.initialize()
        val raw = record.readBytes()
        android.util.AtomicFile(store.historyFile).delete()
        assertEquals(io.github.majhaw.tangkey.security.IdentityStartup.READY, store.startupState())
        assertEquals(ready, store.state())
        assertArrayEquals(raw, record.readBytes())
        assertTrue(store.historyFile.exists())
        assertTrue(keyStore().containsAlias(alias))
    }

    @Test fun corruptLifecycleHistoryNeverTriggersAutomaticInitialization() {
        store.historyFile.writeBytes(byteArrayOf(1, 2, 3))
        assertEquals(io.github.majhaw.tangkey.security.IdentityStartup.UNAVAILABLE, store.startupState())
        assertEquals(IdentityState.Unavailable, store.initializeFirstUse())
        assertFalse(directory.exists())
        assertFalse(keyStore().containsAlias(alias))
    }

    @Test fun interruptedFirstUseHistoryWithoutRecordNeverCreatesReplacement() {
        File(store.historyFile.path + ".new").writeBytes(byteArrayOf(0x54, 0x4b, 0x48, 1))
        assertEquals(io.github.majhaw.tangkey.security.IdentityStartup.UNAVAILABLE, store.startupState())
        assertEquals(IdentityState.Unavailable, store.initializeFirstUse())
        assertFalse(directory.exists())
        assertFalse(keyStore().containsAlias(alias))
    }

    @Test fun signingAndRecoveryUsePersistedIdentity() {
        val public = store.initialize().identity
        val adv = requireNotNull(store.advertisement(public.signingKid))
        assertTrue(adv.contains("\"signatures\""))
        assertNull(store.advertisement(public.exchangeKid))
        val request = PublicJwk.fromJava(Es512.generateSigningKey().public as ECPublicKey)
        val result = store.recover(public.exchangeKid, request)
        assertNotNull(result)
        assertEquals(result, store.recover(public.exchangeKid, request))
        assertNull(store.recover(public.signingKid, request))
        assertEquals(public, (store.state() as IdentityState.Ready).identity)
    }
}
