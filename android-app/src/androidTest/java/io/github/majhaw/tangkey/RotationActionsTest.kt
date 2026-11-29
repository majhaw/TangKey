// SPDX-License-Identifier: GPL-3.0-only
package io.github.majhaw.tangkey

import io.github.majhaw.tangkey.core.IdentityMaterial
import io.github.majhaw.tangkey.security.*
import org.junit.Assert.*
import org.junit.Test

class RotationActionsTest {
    @Test fun confirmationAndIndependentRecoveryAcknowledgementRequired() {
        val payload = IdentityMaterial.generate()
        try {
            val ready = IdentityState.Ready(IdentityMaterial.metadata(payload), false)
            IdentityBackup.seal(payload).use { archive ->
                var calls = 0
                val actions = RotationActions({ ready }) { _, _, _ ->
                    calls++
                    error("must not mutate")
                }
                for ((confirmed, acknowledged) in listOf(false to true, true to false, false to false)) {
                    val input = BackupCredential.encode(archive.credential)
                    assertNull(actions.rotateConfirmed(confirmed, acknowledged, ready, archive.envelope, input))
                    assertTrue(input.all { it == '\u0000' })
                }
                assertEquals(0, calls)
            }
        } finally { payload.fill(0) }
    }

    @Test fun reviewedRotationRejectsDifferentArchiveAndClearsInput() {
        val payload = IdentityMaterial.generate()
        try {
            val ready = IdentityState.Ready(IdentityMaterial.metadata(payload), false)
            IdentityBackup.seal(payload).use { archive ->
                IdentityBackup.seal(payload).use { other ->
                    val workflow = BackupWorkflow({ ready }, { error("export") }, { _, _ -> error("restore") })
                    val previewInput = BackupCredential.encode(archive.credential)
                    val reviewed = requireNotNull(workflow.reviewRotation(archive.envelope, previewInput))
                    assertTrue(previewInput.all { it == '\u0000' })
                    assertEquals(ready, reviewed.expected)
                    var calls = 0
                    val actions = RotationActions({ ready }) { _, _, _ -> calls++; error("must not mutate") }
                    val changed = BackupCredential.encode(other.credential)
                    assertNull(actions.rotateReviewed(true, true, reviewed, other.envelope, changed))
                    assertTrue(changed.all { it == '\u0000' })
                    assertEquals(0, calls)
                }
            }
        } finally { payload.fill(0) }
    }

    @Test fun rotationReviewRejectsCapacityAndUnavailableState() {
        val payload = IdentityMaterial.generate()
        try {
            val ready = IdentityState.Ready(IdentityMaterial.metadata(payload), false)
            IdentityBackup.seal(payload).use { archive ->
                for (state in listOf(IdentityState.Unavailable, IdentityState.Uninitialized,
                    ready.copy(retained = List(io.github.majhaw.tangkey.core.IdentityKeyring.MAX_GENERATIONS - 1) { ready.identity }))) {
                    val workflow = BackupWorkflow({ state }, { error("export") }, { _, _ -> error("restore") })
                    val input = BackupCredential.encode(archive.credential)
                    assertNull(workflow.reviewRotation(archive.envelope, input))
                    assertTrue(input.all { it == '\u0000' })
                }
            }
        } finally { payload.fill(0) }
    }

    @Test fun failedMutationConsumesCredentialAndDoesNotRetry() {
        val payload = IdentityMaterial.generate()
        try {
            val ready = IdentityState.Ready(IdentityMaterial.metadata(payload), false)
            IdentityBackup.seal(payload).use { archive ->
                var calls = 0
                var owned: ByteArray? = null
                val actions = RotationActions({ ready }) { _, _, credential ->
                    calls++
                    owned = credential
                    error("simulated failure")
                }
                val input = BackupCredential.encode(archive.credential)
                assertNull(actions.rotateConfirmed(true, true, ready, archive.envelope, input))
                assertEquals(1, calls)
                assertTrue(input.all { it == '\u0000' })
                assertTrue(requireNotNull(owned).all { it == 0.toByte() })
            }
        } finally { payload.fill(0) }
    }
}
