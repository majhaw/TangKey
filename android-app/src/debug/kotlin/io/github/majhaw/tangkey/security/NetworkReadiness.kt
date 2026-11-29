// SPDX-License-Identifier: GPL-3.0-only
package io.github.majhaw.tangkey.security

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.location.LocationManager
import android.os.Build
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay

/** Point-in-time debug preflight; never authorizes recovery or opens sockets. */
internal data class NetworkPrerequisites(
    val networkState: Boolean,
    val wifiState: Boolean,
    val preciseLocation: Boolean,
    val locationEnabled: Boolean,
    val localNetwork: Boolean
) {
    val complete: Boolean get() = networkState && wifiState && preciseLocation && locationEnabled && localNetwork

    companion object {
        fun read(context: Context): NetworkPrerequisites {
            fun granted(permission: String) =
                context.checkSelfPermission(permission) == PackageManager.PERMISSION_GRANTED
            return try {
                NetworkPrerequisites(
                    granted(Manifest.permission.ACCESS_NETWORK_STATE),
                    granted(Manifest.permission.ACCESS_WIFI_STATE),
                    granted(Manifest.permission.ACCESS_FINE_LOCATION),
                    context.getSystemService(LocationManager::class.java)?.isLocationEnabled == true,
                    Build.VERSION.SDK_INT < 37 || granted(Manifest.permission.ACCESS_LOCAL_NETWORK)
                )
            } catch (_: Exception) { NetworkPrerequisites(false, false, false, false, false) }
        }
    }
}

internal enum class Readiness {
    MISSING_PERMISSIONS, SETTINGS_MISSING, SETTINGS_UNAVAILABLE, NO_TRUSTED_PROFILES,
    IDENTITY_UNINITIALIZED, IDENTITY_UNAVAILABLE, NO_VERIFIED_WIFI, UNTRUSTED_WIFI,
    NO_ELIGIBLE_CLIENT, PREFLIGHT_PASSED_DISABLED, FAILED
}

internal object NetworkReadiness {
    fun evaluate(
        prerequisites: NetworkPrerequisites,
        settings: SettingsState,
        identity: IdentityState,
        link: WifiLink?
    ): Readiness {
        if (!prerequisites.complete) return Readiness.MISSING_PERMISSIONS
        val config = when (settings) {
            SettingsState.Missing -> return Readiness.SETTINGS_MISSING
            SettingsState.Unavailable -> return Readiness.SETTINGS_UNAVAILABLE
            is SettingsState.Ready -> settings.settings
        }
        if (config.profiles.isEmpty()) return Readiness.NO_TRUSTED_PROFILES
        when (identity) {
            IdentityState.Uninitialized -> return Readiness.IDENTITY_UNINITIALIZED
            IdentityState.Unavailable -> return Readiness.IDENTITY_UNAVAILABLE
            is IdentityState.Ready -> Unit
        }
        if (link == null) return Readiness.NO_VERIFIED_WIFI
        if (link.profile !in config.profiles) return Readiness.UNTRUSTED_WIFI
        if (config.allowedClients?.none { link.subnet.accepts(it) } == true)
            return Readiness.NO_ELIGIBLE_CLIENT
        return Readiness.PREFLIGHT_PASSED_DISABLED
    }

    /** One explicit bounded observation. The monitor is always closed on completion
     * or coroutine cancellation. Platform calls themselves have no hard time bound.
     */
    suspend fun inspect(context: Context): Readiness {
        val app = context.applicationContext
        return try {
            val prerequisites = NetworkPrerequisites.read(app)
            if (!prerequisites.complete) return Readiness.MISSING_PERMISSIONS
            val settings = AndroidSettingsStore(app).load()
            val identity = IdentityPanelActions.forContext(app).refresh()
            val initial = evaluate(prerequisites, settings, identity, null)
            if (initial != Readiness.NO_VERIFIED_WIFI) return initial
            val config = (settings as SettingsState.Ready).settings
            AndroidNetworkMonitor(app).use { monitor ->
                // Apply only to this ephemeral disabled policy. Never select an active mode.
                config.applyDisabled(monitor.policy)
                if (!monitor.start()) return Readiness.NO_VERIFIED_WIFI
                var link: WifiLink? = null
                for (attempt in 0 until 20) {
                    link = monitor.inspectLink()
                    if (link != null) break
                    delay(100)
                }
                val fresh = NetworkPrerequisites.read(app)
                val latest = AndroidSettingsStore(app).load()
                if (latest !is SettingsState.Ready ||
                    !ServerSettingsCodec.encode(latest.settings).contentEquals(ServerSettingsCodec.encode(config)))
                    return Readiness.SETTINGS_UNAVAILABLE
                if (monitor.policy.openBinding() != null) return Readiness.FAILED
                evaluate(fresh, latest, identity, link?.takeIf { monitor.inspectLink() == it })
            }
        } catch (e: CancellationException) { throw e }
        catch (_: Exception) { Readiness.FAILED }
        catch (_: LinkageError) { Readiness.FAILED }
    }
}
