// SPDX-License-Identifier: GPL-3.0-only
package io.github.majhaw.tangkey.security

import android.content.Context
import android.os.UserManager
import android.util.AtomicFile
import java.io.File

sealed interface SettingsState {
    data object Missing : SettingsState
    data object Unavailable : SettingsState
    data class Ready(val settings: ServerSettings) : SettingsState
}

/** Credential-protected, no-backup preferences. Never activates a policy on read. */
internal class AndroidSettingsStore(context: Context, private val namespace: String = "primary") {
    init { require(namespace.matches(Regex("[a-z0-9-]{1,64}"))) }
    private val app = context.applicationContext.also {
        require(!context.isDeviceProtectedStorage && !it.isDeviceProtectedStorage)
    }
    private val path = File(app.noBackupFilesDir, "tangkey-settings-$namespace.bin")
    private val file = AtomicFile(path)
    private fun unlocked() = app.getSystemService(UserManager::class.java)?.isUserUnlocked == true

    fun load(): SettingsState = synchronized(lock) {
        try {
            if (!unlocked()) SettingsState.Unavailable
            else if (!file.baseFile.exists() && !File(path.path + ".bak").exists() &&
                !File(path.path + ".new").exists()) SettingsState.Missing
            else SettingsState.Ready(ServerSettingsCodec.decode(readBounded()))
        } catch (_: Exception) { SettingsState.Unavailable }
    }

    /** An unavailable record is not silently replaced; explicit reset is a separate UI operation. */
    fun save(settings: ServerSettings): Boolean = try { RecoveryServiceInterlock.mutate(namespace) { synchronized(lock) {
        try {
            if (!unlocked() || load() == SettingsState.Unavailable) return@synchronized false
            val bytes = ServerSettingsCodec.encode(settings)
            val stream = file.startWrite()
            try {
                stream.write(bytes)
                file.finishWrite(stream)
            } catch (e: Exception) {
                file.failWrite(stream)
                throw e
            }
            readBounded().contentEquals(bytes)
        } catch (_: Exception) { false }
    } } } catch (_: Exception) { false }

    /** Compare the complete persisted snapshot under the same process-wide lock.
     * No stale editor can overwrite a changed trust policy or unavailable record.
     */
    fun saveIfCurrent(expected: SettingsState, settings: ServerSettings): Boolean = try { RecoveryServiceInterlock.mutate(namespace) { synchronized(lock) {
        try {
            val current = load()
            val matches = when (expected) {
                SettingsState.Missing -> current == SettingsState.Missing
                SettingsState.Unavailable -> false
                is SettingsState.Ready -> current is SettingsState.Ready &&
                    ServerSettingsCodec.encode(expected.settings)
                        .contentEquals(ServerSettingsCodec.encode(current.settings))
            }
            matches && save(settings)
        } catch (_: Exception) { false }
    } } } catch (_: Exception) { false }

    private fun readBounded(): ByteArray = file.openRead().use { input ->
        val buffer = ByteArray(ServerSettingsCodec.MAX_BYTES + 1)
        var size = 0
        while (size < buffer.size) {
            val count = input.read(buffer, size, buffer.size - size)
            if (count < 0) break
            check(count > 0)
            size += count
        }
        check(size <= ServerSettingsCodec.MAX_BYTES)
        buffer.copyOf(size)
    }

    private companion object { val lock = Any() }
}
