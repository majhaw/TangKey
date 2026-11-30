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

    @Test fun vpnProfileMigrationPreservesWifiAndRejectsStaleEditor() {
        val local = java.net.InetAddress.getByAddress(byteArrayOf(10, 8, 0, 2)) as java.net.Inet4Address
        val peer = java.net.InetAddress.getByAddress(byteArrayOf(192.toByte(), 168.toByte(), 1, 20)) as java.net.Inet4Address
        val wifi = ServerSettings(9091, setOf(profile), emptySet())
        assertTrue(store.save(wifi))
        val legacy = store.load()
        val v1 = path.readBytes()
        assertEquals(1, v1[3].toInt())
        assertTrue(store.saveIfCurrent(legacy, ServerSettings(9091, setOf(profile), emptySet(), VpnProfile(local, setOf(peer)))))
        val v2 = store.load() as SettingsState.Ready
        assertEquals(2, path.readBytes()[3].toInt())
        assertEquals(local, v2.settings.vpnProfile?.localAddress)
        assertEquals(setOf(peer), v2.settings.vpnProfile?.clients)
        assertEquals(wifi.profiles, v2.settings.profiles)
        assertEquals(wifi.allowedClients, v2.settings.allowedClients)
        assertFalse(store.saveIfCurrent(legacy, wifi))
        assertTrue(store.saveIfCurrent(v2, wifi))
        assertArrayEquals(v1, path.readBytes())
    }
}
