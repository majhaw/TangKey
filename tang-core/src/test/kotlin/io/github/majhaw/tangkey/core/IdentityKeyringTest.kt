// SPDX-License-Identifier: GPL-3.0-only
package io.github.majhaw.tangkey.core

import java.security.interfaces.ECPublicKey
import java.util.Base64
import org.junit.jupiter.api.Assertions.*
import org.junit.jupiter.api.Test

class IdentityKeyringTest {
    private inline fun withRing(use: (ByteArray, ByteArray) -> Unit) {
        val identity = IdentityMaterial.generate()
        try {
            val ring = IdentityKeyring.fromIdentity(identity)
            try { use(identity, ring) } finally { ring.fill(0) }
        } finally { identity.fill(0) }
    }

    private fun payloadOf(adv: String): String {
        val encoded = requireNotNull(Regex(""""payload":"([A-Za-z0-9_-]+)"""").find(adv)).groupValues[1]
        return String(Base64.getUrlDecoder().decode(encoded), Charsets.UTF_8)
    }

    private fun verifies(adv: String, signer: PublicJwk): Boolean {
        val payload = requireNotNull(Regex(""""payload":"([A-Za-z0-9_-]+)"""").find(adv)).groupValues[1]
        return Regex(""""protected":"([A-Za-z0-9_-]+)","signature":"([A-Za-z0-9_-]+)"""")
            .findAll(adv).any {
                val input = ("${it.groupValues[1]}.$payload").toByteArray(Charsets.US_ASCII)
                Es512.verify(signer, input, Base64.getUrlDecoder().decode(it.groupValues[2]))
            }
    }

    @Test fun migrationPreservesEveryByteAndPublicIdentity() = withRing { identity, ring ->
        assertEquals(IdentityKeyring.MIN_SIZE, ring.size)
        assertEquals(IdentityMaterial.metadata(identity), IdentityKeyring.metadata(ring).active)
        assertTrue(IdentityKeyring.metadata(ring).retained.isEmpty())
        val copied = ring.copyOfRange(5, ring.size)
        try { assertArrayEquals(identity, copied) } finally { copied.fill(0) }
    }

    @Test fun rotationRetainsPreviousPayloadWithoutMutatingSource() = withRing { _, ring ->
        val before = IdentityKeyring.metadata(ring).active
        val next = IdentityKeyring.rotate(ring)
        try {
            val after = IdentityKeyring.metadata(next)
            assertNotEquals(before.signingKid, after.active.signingKid)
            assertNotEquals(before.exchangeKid, after.active.exchangeKid)
            assertEquals(listOf(before), after.retained)
            assertEquals(before, IdentityKeyring.metadata(ring).active)
            val copied = next.copyOfRange(5 + IdentityMaterial.SIZE, next.size)
            val original = ring.copyOfRange(5, ring.size)
            try { assertArrayEquals(original, copied) } finally { copied.fill(0); original.fill(0) }
        } finally { next.fill(0) }
    }

    @Test fun defaultAdvertisementContainsOnlyActivePublicKeys() = withRing { _, ring ->
        val next = IdentityKeyring.rotate(ring)
        try {
            val m = IdentityKeyring.metadata(next)
            val adv = requireNotNull(IdentityKeyring.advertisement(next, null))
            val payload = payloadOf(adv)
            assertTrue(payload.contains(m.active.signing.x))
            assertTrue(payload.contains(m.active.exchange.x))
            assertFalse(payload.contains(m.retained.single().signing.x))
            assertFalse(payload.contains(m.retained.single().exchange.x))
            assertFalse(payload.contains("\"d\""))
            assertTrue(verifies(adv, m.active.signing))
            assertFalse(verifies(adv, m.retained.single().signing))
        } finally { next.fill(0) }
    }

    @Test fun targetedLegacyAdvertisementSignsActivePayloadWithBothSigners() = withRing { _, ring ->
        val next = IdentityKeyring.rotate(ring)
        try {
            val m = IdentityKeyring.metadata(next)
            val retained = m.retained.single()
            val adv = requireNotNull(IdentityKeyring.advertisement(next, retained.signingKid))
            val ordinary = requireNotNull(IdentityKeyring.advertisement(next, m.active.signingKid))
            val targeted = payloadOf(adv)
            assertNotEquals(payloadOf(ordinary), targeted)
            assertTrue(targeted.contains(m.active.signing.x))
            assertTrue(targeted.contains(m.active.exchange.x))
            assertTrue(targeted.contains(retained.signing.x))
            assertFalse(targeted.contains(retained.exchange.x))
            assertFalse(payloadOf(ordinary).contains(retained.signing.x))
            assertFalse(targeted.contains("\"d\""))
            assertTrue(verifies(adv, m.active.signing))
            assertTrue(verifies(adv, retained.signing))
            assertFalse(verifies(ordinary, retained.signing))
            assertNull(IdentityKeyring.advertisement(next, retained.exchangeKid))
            assertNull(IdentityKeyring.advertisement(next, "unknown"))
        } finally { next.fill(0) }
    }

    @Test fun retainedRecoveryResultUnchangedAndRolesStrict() = withRing { _, ring ->
        val old = IdentityKeyring.metadata(ring).active
        val peer = PublicJwk.fromJava(Es512.generateSigningKey().public as ECPublicKey)
        val expected = IdentityKeyring.recover(ring, old.exchangeKid, peer)
        assertNotNull(expected)
        val next = IdentityKeyring.rotate(ring)
        try {
            assertEquals(expected, IdentityKeyring.recover(next, old.exchangeKid, peer))
            val active = IdentityKeyring.metadata(next).active
            assertNotNull(IdentityKeyring.recover(next, active.exchangeKid, peer))
            assertNull(IdentityKeyring.recover(next, old.signingKid, peer))
            assertNull(IdentityKeyring.recover(next, active.signingKid, peer))
            assertNull(IdentityKeyring.recover(next, "unknown", peer))
        } finally { next.fill(0) }
    }

    @Test fun capacityRefusalNeverDropsKeys() = withRing { _, initial ->
        var ring = initial.copyOf()
        try {
            val original = IdentityKeyring.metadata(ring).active
            repeat(IdentityKeyring.MAX_GENERATIONS - 1) {
                val next = IdentityKeyring.rotate(ring)
                ring.fill(0)
                ring = next
            }
            val before = IdentityKeyring.metadata(ring).generations
            assertEquals(original, before.last())
            assertThrows(IllegalArgumentException::class.java) { IdentityKeyring.rotate(ring) }
            assertEquals(before, IdentityKeyring.metadata(ring).generations)
        } finally { ring.fill(0) }
    }

    @Test fun retirementRemovesOnlySelectedRetainedPair() = withRing { _, ring ->
        val two = IdentityKeyring.rotate(ring)
        val three = IdentityKeyring.rotate(two)
        try {
            val before = IdentityKeyring.metadata(three)
            val selected = before.retained.first()
            val peer = PublicJwk.fromJava(Es512.generateSigningKey().public as ECPublicKey)
            assertThrows(IllegalArgumentException::class.java) { IdentityKeyring.retire(three, before.active) }
            val after = IdentityKeyring.retire(three, selected)
            try {
                assertEquals(before.active, IdentityKeyring.metadata(after).active)
                assertEquals(listOf(before.retained.last()), IdentityKeyring.metadata(after).retained)
                assertEquals(before.generations, IdentityKeyring.metadata(three).generations)
                assertNull(IdentityKeyring.advertisement(after, selected.signingKid))
                assertNull(IdentityKeyring.recover(after, selected.exchangeKid, peer))
                for (id in IdentityKeyring.metadata(after).generations)
                    assertEquals(IdentityKeyring.recover(three, id.exchangeKid, peer),
                        IdentityKeyring.recover(after, id.exchangeKid, peer))
            } finally { after.fill(0) }
        } finally { two.fill(0); three.fill(0) }
    }

    @Test fun malformedVersionCountLengthAndScalarRejected() = withRing { _, ring ->
        val variants = listOf(
            ring.copyOf().also { it[3] = 2 },
            ring.copyOf().also { it[4] = 0 },
            ring.copyOf().also { it[4] = 2 },
            ring.copyOf(ring.size - 1),
            ring + byteArrayOf(0),
            ring.copyOf().also { it.fill(0, 5, 71) }
        )
        try {
            for (invalid in variants) assertThrows(IllegalArgumentException::class.java) { IdentityKeyring.metadata(invalid) }
        } finally { variants.forEach { it.fill(0) } }
    }

    @Test fun protocolOperationsValidateEveryGenerationBeforeRouting() = withRing { _, ring ->
        val two = IdentityKeyring.rotate(ring)
        try {
            val m = IdentityKeyring.metadata(two)
            val peer = PublicJwk.fromJava(Es512.generateSigningKey().public as ECPublicKey)
            for (offset in listOf(5, 5 + 198, 5 + IdentityMaterial.SIZE, 5 + IdentityMaterial.SIZE + 198)) {
                val damaged = two.copyOf().also { it.fill(0, offset, offset + 66) }
                val before = damaged.copyOf()
                try {
                    for (kid in listOf(null, m.active.signingKid, m.retained.single().signingKid, "unknown"))
                        assertThrows(IllegalArgumentException::class.java) {
                            IdentityKeyring.advertisement(damaged, kid)
                        }
                    for (kid in listOf(m.active.exchangeKid, m.retained.single().exchangeKid, "unknown"))
                        assertThrows(IllegalArgumentException::class.java) {
                            IdentityKeyring.recover(damaged, kid, peer)
                        }
                    assertArrayEquals(before, damaged)
                } finally { damaged.fill(0); before.fill(0) }
            }
        } finally { two.fill(0) }
    }

    @Test fun expectedOrderedGenerationsAndBoundsAreEnforced() = withRing { _, initial ->
        var ring = initial.copyOf()
        try {
            repeat(3) {
                val next = IdentityKeyring.rotate(ring)
                ring.fill(0)
                ring = next
            }
            val expected = IdentityKeyring.metadata(ring).generations
            val peer = PublicJwk.fromJava(Es512.generateSigningKey().public as ECPublicKey)
            for ((index, identity) in expected.withIndex()) {
                assertEquals(identity, IdentityMaterial.metadataAt(ring, 5 + index * IdentityMaterial.SIZE))
                assertTrue(verifies(requireNotNull(IdentityKeyring.advertisement(ring, identity.signingKid, expected)), identity.signing))
                assertEquals(IdentityKeyring.recover(ring, identity.exchangeKid, peer),
                    IdentityKeyring.recover(ring, identity.exchangeKid, peer, expected))
            }
            for (offset in listOf(-1, Int.MAX_VALUE, ring.size - IdentityMaterial.SIZE + 1))
                assertThrows(IllegalArgumentException::class.java) { IdentityMaterial.metadataAt(ring, offset) }
            for (wrong in listOf(emptyList(), expected.dropLast(1), expected.reversed(),
                listOf(expected.first()) + expected.drop(1).reversed())) {
                for (kid in listOf(null, expected.last().signingKid, "unknown"))
                    assertThrows(IllegalArgumentException::class.java) {
                        IdentityKeyring.advertisement(ring, kid, wrong)
                    }
                for (kid in listOf(expected.last().exchangeKid, "unknown"))
                    assertThrows(IllegalArgumentException::class.java) {
                        IdentityKeyring.recover(ring, kid, peer, wrong)
                    }
            }
            assertEquals(expected, IdentityKeyring.metadata(ring).generations)
        } finally { ring.fill(0) }
    }

    @Test fun promotionPreservesExactGenerationBytesAndRecovery() = withRing { _, initial ->
        val two = IdentityKeyring.rotate(initial)
        val three = IdentityKeyring.rotate(two)
        try {
            val before = IdentityKeyring.metadata(three).generations
            val selected = before.last()
            val request = PublicJwk.fromJava(Es512.generateSigningKey().public as ECPublicKey)
            val snapshot = three.copyOf()
            try {
                assertThrows(IllegalArgumentException::class.java) { IdentityKeyring.makeActive(three, before.first()) }
                val promoted = IdentityKeyring.makeActive(three, selected)
                try {
                    val wanted = listOf(selected) + before.dropLast(1)
                    assertEquals(wanted, IdentityKeyring.metadata(promoted).generations)
                    for ((index, identity) in wanted.withIndex()) {
                        val originalOffset = 5 + before.indexOf(identity) * IdentityMaterial.SIZE
                        val newOffset = 5 + index * IdentityMaterial.SIZE
                        for (i in 0 until IdentityMaterial.SIZE)
                            assertEquals(three[originalOffset + i], promoted[newOffset + i])
                        assertEquals(IdentityKeyring.recover(three, identity.exchangeKid, request),
                            IdentityKeyring.recover(promoted, identity.exchangeKid, request))
                    }
                    val default = payloadOf(requireNotNull(IdentityKeyring.advertisement(promoted, null)))
                    assertTrue(default.contains(selected.exchange.x))
                    assertFalse(default.contains(before.first().exchange.x))
                    val targeted = requireNotNull(IdentityKeyring.advertisement(promoted, before.first().signingKid))
                    assertTrue(verifies(targeted, before.first().signing))
                    assertTrue(verifies(targeted, selected.signing))
                    assertTrue(payloadOf(targeted).contains(before.first().signing.x))
                    assertFalse(payloadOf(targeted).contains(before.first().exchange.x))
                    assertArrayEquals(snapshot, three)
                } finally { promoted.fill(0) }
            } finally { snapshot.fill(0) }
        } finally { two.fill(0); three.fill(0) }
    }

    @Test fun activeDeletionRequiresExplicitReplacementAndNeverDropsOtherKeys() = withRing { _, initial ->
        val two = IdentityKeyring.rotate(initial)
        val three = IdentityKeyring.rotate(two)
        try {
            val before = IdentityKeyring.metadata(three).generations
            val removed = before.first()
            val replacement = before.last()
            assertThrows(IllegalArgumentException::class.java) { IdentityKeyring.remove(three, removed, null) }
            assertThrows(IllegalArgumentException::class.java) { IdentityKeyring.remove(three, removed, removed) }
            assertThrows(IllegalArgumentException::class.java) { IdentityKeyring.remove(three, before[1], replacement) }
            assertThrows(IllegalArgumentException::class.java) {
                IdentityKeyring.remove(initial, IdentityKeyring.metadata(initial).active, null)
            }
            val result = IdentityKeyring.remove(three, removed, replacement)
            try {
                assertEquals(listOf(replacement, before[1]), IdentityKeyring.metadata(result).generations)
                val request = PublicJwk.fromJava(Es512.generateSigningKey().public as ECPublicKey)
                assertNull(IdentityKeyring.recover(result, removed.exchangeKid, request))
                assertNull(IdentityKeyring.advertisement(result, removed.signingKid))
                for (id in before.drop(1))
                    assertEquals(IdentityKeyring.recover(three, id.exchangeKid, request),
                        IdentityKeyring.recover(result, id.exchangeKid, request))
                val retainedDeletion = IdentityKeyring.remove(result, before[1], null)
                try { assertEquals(listOf(replacement), IdentityKeyring.metadata(retainedDeletion).generations) }
                finally { retainedDeletion.fill(0) }
                assertEquals(before, IdentityKeyring.metadata(three).generations)
            } finally { result.fill(0) }
        } finally { two.fill(0); three.fill(0) }
    }

    @Test fun duplicateGenerationRejected() = withRing { identity, ring ->
        val duplicate = ring + identity
        duplicate[4] = 2
        try { assertThrows(IllegalArgumentException::class.java) { IdentityKeyring.metadata(duplicate) } }
        finally { duplicate.fill(0) }
    }
}
