// SPDX-License-Identifier: GPL-3.0-only
package io.github.majhaw.tangkey

import io.github.majhaw.tangkey.core.IdentityMaterial
import io.github.majhaw.tangkey.security.BackupExportSession
import io.github.majhaw.tangkey.security.IdentityBackup
import org.junit.Assert.*
import org.junit.Test

class SecureBackupScreenTest {
    @Test fun hexInputIsBoundedCanonicalAndSingleUse() {
        val input = HexEntry()
        input.add('G')
        assertEquals(0, input.length)
        repeat(63) { input.add('a') }
        assertNull(input.take())
        input.add('b')
        input.add('c')
        assertEquals(64, input.length)
        val result = requireNotNull(input.take())
        try {
            assertEquals('b', result.last())
            assertEquals(0, input.length)
            assertNull(input.take())
        } finally { result.fill('\u0000') }
    }

    @Test fun clearAndEraseResetEntry() {
        val input = HexEntry()
        input.add('a')
        input.erase()
        input.erase()
        assertEquals(0, input.length)
        repeat(64) { input.add('f') }
        input.clear()
        assertEquals(0, input.length)
        assertNull(input.take())
    }

    @Test fun staleWorkerCannotPublishAfterForegroundCancellation() {
        val gate = ExportScreenGate()
        val token = gate.restart()
        gate.restart()
        val payload = IdentityMaterial.generate()
        try {
            val backup = IdentityBackup.seal(payload)
            val session = BackupExportSession(backup, { 0L })
            assertFalse(gate.attach(token, session))
            assertNull(gate.session())
            assertEquals(BackupExportSession.State.ABORTED, session.state())
            assertTrue(backup.credential.all { it == 0.toByte() })
        } finally { payload.fill(0) }
    }

    @Test fun foregroundCancellationClosesAttachedSession() {
        val gate = ExportScreenGate()
        val token = gate.restart()
        val payload = IdentityMaterial.generate()
        try {
            val backup = IdentityBackup.seal(payload)
            val session = BackupExportSession(backup, { 0L })
            assertTrue(gate.attach(token, session))
            gate.restart()
            assertFalse(gate.isCurrent(token))
            assertNull(gate.session())
            assertTrue(backup.credential.all { it == 0.toByte() })
            assertFalse(session.writeArchive { error("cancelled") })
        } finally { payload.fill(0) }
    }
}
