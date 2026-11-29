// SPDX-License-Identifier: GPL-3.0-only
package io.github.majhaw.tangkey

import androidx.test.platform.app.InstrumentationRegistry
import io.github.majhaw.tangkey.security.*
import java.io.File
import java.util.UUID
import org.junit.After
import org.junit.Assert.*
import org.junit.Test

class SettingsStoreTest {
    private val context = InstrumentationRegistry.getInstrumentation().targetContext
    private val namespace = "test-" + UUID.randomUUID()
    private val path = File(context.noBackupFilesDir, "tangkey-settings-$namespace.bin")
    private val store get() = AndroidSettingsStore(context, namespace)
    private val profile = WifiProfile.of("Home", "10:22:33:44:55:66")

    @After fun cleanup() {
        for (suffix in listOf("", ".new", ".bak")) File(path.path + suffix).delete()
    }

    @Test fun missingRecordDoesNotProvision() {
        assertEquals(SettingsState.Missing, store.load())
        assertFalse(path.exists())
    }

    @Test fun saveReopenAndReplacePreferences() {
        assertTrue(store.save(ServerSettings(9091, setOf(profile), emptySet())))
        val first = (store.load() as SettingsState.Ready).settings
        assertEquals(9091, first.port)
        assertEquals(setOf(profile), first.profiles)
        assertTrue(first.allowedClients!!.isEmpty())
        assertTrue(store.save(ServerSettings(9092)))
        val second = (store.load() as SettingsState.Ready).settings
        assertEquals(9092, second.port)
        assertTrue(second.profiles.isEmpty())
        assertNull(second.allowedClients)
        assertTrue(path.canonicalPath.startsWith(context.noBackupFilesDir.canonicalPath + File.separator))
    }

    @Test fun corruptionIsUnavailableAndNotSilentlyOverwritten() {
        assertTrue(store.save(ServerSettings()))
        val corrupted = byteArrayOf(1, 2, 3)
        path.writeBytes(corrupted)
        assertEquals(SettingsState.Unavailable, store.load())
        assertFalse(store.save(ServerSettings(9091)))
        assertArrayEquals(corrupted, path.readBytes())
    }

    @Test fun directBootContextRejected() {
        assertThrows(IllegalArgumentException::class.java) {
            AndroidSettingsStore(context.createDeviceProtectedStorageContext(), namespace)
        }
    }
}
