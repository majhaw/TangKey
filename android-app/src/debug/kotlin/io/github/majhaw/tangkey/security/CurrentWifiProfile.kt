// SPDX-License-Identifier: GPL-3.0-only
package io.github.majhaw.tangkey.security

import android.content.Context
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay

/** Explicit local observation using the existing corroborated default Wi-Fi gate.
 * No scan, persistence, logs, network requests or trust changes.
 */
internal object CurrentWifiProfile {
    suspend fun detect(context: Context): WifiProfile? {
        val app = context.applicationContext
        return try {
            if (!NetworkPrerequisites.read(app).complete) return null
            AndroidNetworkMonitor(app).use { monitor ->
                if (!monitor.start()) return null
                repeat(20) {
                    val link = monitor.inspectLink()
                    if (link != null && monitor.inspectLink() == link &&
                        NetworkPrerequisites.read(app).complete) return link.profile
                    delay(100)
                }
                null
            }
        } catch (e: CancellationException) { throw e }
        catch (_: Exception) { null }
        catch (_: LinkageError) { null }
    }
}
