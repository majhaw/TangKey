// SPDX-License-Identifier: GPL-3.0-only
package io.github.majhaw.tangkey

import io.github.majhaw.tangkey.core.IdentityMaterial
import io.github.majhaw.tangkey.security.*
import java.net.Inet4Address
import java.net.InetAddress
import org.junit.Assert.*
import org.junit.Test

class NetworkReadinessTest {
    private val permissions = NetworkPrerequisites(true, true, true, true, true)
    private val profile = WifiProfile.of("Test", "02:11:22:33:44:55")
    private val local = InetAddress.getByAddress(byteArrayOf(192.toByte(), 168.toByte(), 7, 10)) as Inet4Address
    private val link = WifiLink(1, profile, PrivateIpv4Subnet(local, 24))
    private val config = SettingsState.Ready(ServerSettings(profiles = setOf(profile)))

    private fun identity(): IdentityState.Ready {
        val payload = IdentityMaterial.generate()
        return try { IdentityState.Ready(IdentityMaterial.metadata(payload), false) }
        finally { payload.fill(0) }
    }

    @Test fun eachMissingPrerequisiteDenies() {
        for (p in listOf(permissions.copy(networkState = false), permissions.copy(wifiState = false),
            permissions.copy(preciseLocation = false), permissions.copy(locationEnabled = false),
            permissions.copy(localNetwork = false))) {
            assertEquals(Readiness.MISSING_PERMISSIONS, NetworkReadiness.evaluate(p, config, IdentityState.Uninitialized, link))
        }
    }

    @Test fun missingAndUnavailableSettingsDistinct() {
        assertEquals(Readiness.SETTINGS_MISSING, NetworkReadiness.evaluate(permissions, SettingsState.Missing, IdentityState.Uninitialized, link))
        assertEquals(Readiness.SETTINGS_UNAVAILABLE, NetworkReadiness.evaluate(permissions, SettingsState.Unavailable, IdentityState.Uninitialized, link))
    }

    @Test fun emptyProfilesDeny() {
        assertEquals(Readiness.NO_TRUSTED_PROFILES, NetworkReadiness.evaluate(permissions,
            SettingsState.Ready(ServerSettings()), IdentityState.Uninitialized, link))
    }

    @Test fun missingIdentityDenies() {
        assertEquals(Readiness.IDENTITY_UNINITIALIZED, NetworkReadiness.evaluate(permissions, config, IdentityState.Uninitialized, link))
        assertEquals(Readiness.IDENTITY_UNAVAILABLE, NetworkReadiness.evaluate(permissions, config, IdentityState.Unavailable, link))
    }

    @Test fun unknownAndUntrustedWifiDeny() {
        val ready = identity()
        assertEquals(Readiness.NO_VERIFIED_WIFI, NetworkReadiness.evaluate(permissions, config, ready, null))
        assertEquals(Readiness.UNTRUSTED_WIFI, NetworkReadiness.evaluate(permissions, config, ready,
            link.copy(profile = WifiProfile.of("Other", profile.bssid))))
    }

    @Test fun emptyOrOffLinkAllowlistDenies() {
        val ready = identity()
        for (clients in listOf(emptySet<Inet4Address>(), setOf(local),
            setOf(InetAddress.getByAddress(byteArrayOf(10, 0, 0, 2)) as Inet4Address))) {
            assertEquals(Readiness.NO_ELIGIBLE_CLIENT, NetworkReadiness.evaluate(permissions,
                SettingsState.Ready(ServerSettings(profiles = setOf(profile), allowedClients = clients)), ready, link))
        }
    }

    @Test fun validPreflightStillDoesNotAuthorize() {
        val ready = identity()
        val peer = InetAddress.getByAddress(byteArrayOf(192.toByte(), 168.toByte(), 7, 20)) as Inet4Address
        val settings = ServerSettings(profiles = setOf(profile), allowedClients = setOf(peer))
        val policy = RecoveryAuthorization({ 1L }, { link })
        settings.applyDisabled(policy)
        assertEquals(Readiness.PREFLIGHT_PASSED_DISABLED,
            NetworkReadiness.evaluate(permissions, SettingsState.Ready(settings), ready, link))
        assertNull(policy.openBinding())
        assertNull(policy.authorize(peer))
    }

    @Test fun unrestrictedClientsStillRequireTrustedWifi() {
        val ready = identity()
        assertEquals(Readiness.PREFLIGHT_PASSED_DISABLED, NetworkReadiness.evaluate(permissions, config, ready, link))
        assertEquals(Readiness.NO_VERIFIED_WIFI, NetworkReadiness.evaluate(permissions, config, ready, null))
    }
}
