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
