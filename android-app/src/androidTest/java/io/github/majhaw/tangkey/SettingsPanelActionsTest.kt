// SPDX-License-Identifier: GPL-3.0-only
package io.github.majhaw.tangkey

import androidx.test.platform.app.InstrumentationRegistry
import io.github.majhaw.tangkey.security.AndroidSettingsStore
import io.github.majhaw.tangkey.security.ServerSettings
import io.github.majhaw.tangkey.security.ServerSettingsCodec
import io.github.majhaw.tangkey.security.SettingsDraft
import io.github.majhaw.tangkey.security.SettingsPanelActions
import io.github.majhaw.tangkey.security.SettingsState
import java.util.UUID
import org.junit.Assert.*
import org.junit.Test

class SettingsPanelActionsTest {
    private val draft = SettingsDraft("9090", "02:11:22:33:44:55 My Wi-Fi ", true, "192.168.1.2")
    private fun invalid(value: SettingsDraft) {
        var writes = 0
        val actions = SettingsPanelActions({ SettingsState.Missing }, { _, _ -> writes++; true })
        assertEquals(SettingsPanelActions.Outcome.INVALID, actions.save(SettingsState.Missing, value))
        assertEquals(0, writes)
    }

    @Test fun detectedProfileAddsOnlyToDraftAndPreservesOtherFields() {
        val profile = io.github.majhaw.tangkey.security.WifiProfile.of("Other Wi-Fi ", "a4:b1:c2:d3:e4:f5")
        val next = requireNotNull(draft.addDetectedProfile(profile, profile))
        assertEquals(draft.port, next.port)
        assertEquals(draft.clients, next.clients)
        assertEquals(draft.restrictClients, next.restrictClients)
        assertEquals(draft.parse().profiles + profile, next.parse().profiles)
        assertEquals(next, next.addDetectedProfile(profile, profile))
    }

    @Test fun changedOrUnavailableDetectionCannotAdd() {
        val profile = io.github.majhaw.tangkey.security.WifiProfile.of("Other", "a4:b1:c2:d3:e4:f5")
        assertNull(draft.addDetectedProfile(profile, null))
        assertNull(draft.addDetectedProfile(profile, profile.copy(ssid = "Changed")))
        assertNull(draft.addDetectedProfile(profile, profile.copy(bssid = "a4:b1:c2:d3:e4:f6")))
    }

    @Test fun detectedProfileCannotBypassDraftValidationOrCapacity() {
        val profile = io.github.majhaw.tangkey.security.WifiProfile.of("Other", "a4:b1:c2:d3:e4:f5")
        assertNull(draft.copy(port = "80").addDetectedProfile(profile, profile))
        val full = draft.copy(profiles = (1..32).joinToString("\n") {
            "10:22:33:44:55:" + it.toString(16).padStart(2, '0') + " Test"
        })
        assertEquals(32, full.parse().profiles.size)
        assertNull(full.addDetectedProfile(profile, profile))
    }

    @Test fun canonicalRoundTripPreservesSsidAndClientPolicy() {
        val settings = draft.parse()
        assertEquals("My Wi-Fi ", settings.profiles.single().ssid)
        assertEquals(draft, SettingsDraft.from(settings))
        val roundTrip = ServerSettingsCodec.decode(ServerSettingsCodec.encode(settings))
        assertEquals(draft, SettingsDraft.from(roundTrip))
    }

    @Test fun nullAndEmptyAllowlistRemainDistinct() {
        val unrestricted = draft.copy(restrictClients = false, clients = "").parse()
        val denyAll = draft.copy(clients = "").parse()
        assertNull(unrestricted.allowedClients)
        assertTrue(requireNotNull(denyAll.allowedClients).isEmpty())
        assertFalse(SettingsDraft.from(unrestricted).restrictClients)
        assertTrue(SettingsDraft.from(denyAll).restrictClients)
    }

    @Test fun invalidPortsNeverWrite() {
        for (port in listOf("0", "1023", "65536", "-1", " 9090", "9e3", "")) invalid(draft.copy(port = port))
    }

    @Test fun invalidProfilesNeverWrite() {
        for (profiles in listOf("not a profile", "00:00:00:00:00:00 x", "ff:ff:ff:ff:ff:ff x",
            "02:11:22:33:44:55 ", "02:11:22:33:44:55 " + "x".repeat(33),
            draft.profiles + "\n" + draft.profiles)) invalid(draft.copy(profiles = profiles))
    }

    @Test fun rejectsDnsPublicIpv6AndDuplicates() {
        for (clients in listOf("localhost", "8.8.8.8", "::1", "192.168.1.256", "192.168.01.2",
            "192.168.1.2\n192.168.1.2")) invalid(draft.copy(clients = clients))
        invalid(draft.copy(restrictClients = false))
    }

    @Test fun unavailableNeverWritesAndReadExceptionFailsClosed() {
        var writes = 0
        val actions = SettingsPanelActions({ error("read failure") }, { _, _ -> writes++; true })
        assertEquals(SettingsState.Unavailable, actions.refresh())
        assertEquals(SettingsPanelActions.Outcome.UNAVAILABLE_OR_CHANGED,
            actions.save(SettingsState.Unavailable, draft))
        assertEquals(0, writes)
    }

    @Test fun failedWriteDoesNotRetry() {
        var writes = 0
        val actions = SettingsPanelActions({ SettingsState.Missing }, { _, _ -> writes++; false })
        assertEquals(SettingsPanelActions.Outcome.UNAVAILABLE_OR_CHANGED,
            actions.save(SettingsState.Missing, draft))
        assertEquals(1, writes)
    }

    @Test fun actualStoreRejectsStaleEditorAndPreservesNewerSettings() {
        val app = InstrumentationRegistry.getInstrumentation().targetContext
        val namespace = "editor-" + UUID.randomUUID().toString()
        val store = AndroidSettingsStore(app, namespace)
        val file = java.io.File(app.noBackupFilesDir, "tangkey-settings-$namespace.bin")
        try {
            val missing = store.load()
            assertEquals(SettingsState.Missing, missing)
            assertTrue(store.saveIfCurrent(missing, draft.parse()))
            assertFalse(store.saveIfCurrent(missing, ServerSettings(9091)))
            val old = store.load()
            assertTrue(store.saveIfCurrent(old, draft.copy(port = "9092").parse()))
            assertFalse(store.saveIfCurrent(old, ServerSettings(9093)))
            assertEquals(draft.copy(port = "9092"), SettingsDraft.from((store.load() as SettingsState.Ready).settings))
            assertFalse(store.saveIfCurrent(SettingsState.Unavailable, ServerSettings()))
        } finally {
            file.delete()
            java.io.File(file.path + ".bak").delete()
            java.io.File(file.path + ".new").delete()
        }
    }

    @Test fun vpnDraftRoundTripPreservesWifiAndCannotImplicitlyAuthorize() {
        val vpn = draft.copy(vpnLocal = "10.8.0.2", vpnClients = "192.168.1.20")
        val restored = ServerSettingsCodec.decode(ServerSettingsCodec.encode(vpn.parse()))
        assertEquals(vpn, SettingsDraft.from(restored))
        assertEquals(draft.parse().profiles, restored.profiles)
        assertEquals(draft.parse().allowedClients, restored.allowedClients)
        assertNull(draft.parse().vpnProfile)
        assertNull(vpn.copy(vpnLocal = "", vpnClients = "").parse().vpnProfile)
    }

    @Test fun vpnDraftRejectsMissingPublicDuplicateAndSelfClients() {
        val vpn = draft.copy(vpnLocal = "10.8.0.2", vpnClients = "192.168.1.20")
        for (clients in listOf("", "8.8.8.8", "10.8.0.2", "192.168.1.20\n192.168.1.20", "192.168.01.20", "::1", "pi.local"))
            invalid(vpn.copy(vpnClients = clients))
        for (local in listOf("", "8.8.8.8", "10.8.0.2/32", "localhost"))
            invalid(vpn.copy(vpnLocal = local))
    }
}
