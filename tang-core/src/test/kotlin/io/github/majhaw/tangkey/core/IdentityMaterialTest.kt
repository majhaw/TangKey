// SPDX-License-Identifier: GPL-3.0-only
package io.github.majhaw.tangkey.core

import org.junit.jupiter.api.Assertions.*
import org.junit.jupiter.api.Test
import java.security.interfaces.ECPublicKey

class IdentityMaterialTest {
    @Test fun distinctStableIdentity() {
        val payload = IdentityMaterial.generate()
        try {
            assertEquals(396, payload.size)
            val first = IdentityMaterial.metadata(payload)
            assertNotEquals(first.signingKid, first.exchangeKid)
            assertEquals(first, IdentityMaterial.metadata(payload))
        } finally { payload.fill(0) }
    }

    @Test fun malformedAndInconsistentIdentityRejected() {
        val payload = IdentityMaterial.generate()
        val changed = payload.copyOf()
        val shortened = payload.copyOf(395)
        try {
            changed.fill(0, 0, 66)
            assertThrows(IllegalArgumentException::class.java) { IdentityMaterial.metadata(changed) }
            assertThrows(IllegalArgumentException::class.java) { IdentityMaterial.metadata(shortened) }
            payload.copyInto(changed)
            payload.copyInto(changed, 198, 0, 198)
            assertThrows(IllegalArgumentException::class.java) { IdentityMaterial.metadata(changed) }
        } finally { payload.fill(0); changed.fill(0); shortened.fill(0) }
    }

    @Test fun storedSigningKeyCreatesVerifiableAdvertisement() {
        val payload = IdentityMaterial.generate()
        try {
            val public = IdentityMaterial.metadata(payload)
            val adv = requireNotNull(IdentityMaterial.advertisement(payload, public.signingKid))
            val values = Regex(""""(payload|protected|signature)":"([A-Za-z0-9_-]+)"""").findAll(adv)
                .associate { it.groupValues[1] to it.groupValues[2] }
            val message = (values.getValue("protected") + "." + values.getValue("payload")).toByteArray(Charsets.US_ASCII)
            val signature = java.util.Base64.getUrlDecoder().decode(values.getValue("signature"))
            assertTrue(Es512.verify(public.signing, message, signature))
            assertNull(IdentityMaterial.advertisement(payload, public.exchangeKid))
        } finally { payload.fill(0) }
    }

    @Test fun protocolOperationsRefuseAnyCorruptedPairBeforeLookup() {
        val payload = IdentityMaterial.generate()
        try {
            val public = IdentityMaterial.metadata(payload)
            val peer = PublicJwk.fromJava(Es512.generateSigningKey().public as ECPublicKey)
            for (offset in listOf(0, 198)) {
                val damaged = payload.copyOf().also { it.fill(0, offset, offset + 66) }
                val before = damaged.copyOf()
                try {
                    for (kid in listOf(null, public.signingKid, "unknown"))
                        assertThrows(IllegalArgumentException::class.java) {
                            IdentityMaterial.advertisement(damaged, kid)
                        }
                    for (kid in listOf(public.exchangeKid, "unknown"))
                        assertThrows(IllegalArgumentException::class.java) {
                            IdentityMaterial.recover(damaged, kid, peer)
                        }
                    assertArrayEquals(before, damaged)
                } finally { damaged.fill(0); before.fill(0) }
            }
        } finally { payload.fill(0) }
    }

    @Test fun expectedIdentityIsComparedBeforeLookup() {
        val payload = IdentityMaterial.generate()
        val before = payload.copyOf()
        try {
            val public = IdentityMaterial.metadata(payload)
            val peer = PublicJwk.fromJava(Es512.generateSigningKey().public as ECPublicKey)
            val expected = listOf(public)
            assertNotNull(IdentityMaterial.advertisement(payload, null, expected))
            assertEquals(IdentityMaterial.recover(payload, public.exchangeKid, peer),
                IdentityMaterial.recover(payload, public.exchangeKid, peer, expected))
            assertNull(IdentityMaterial.advertisement(payload, "unknown", expected))
            assertNull(IdentityMaterial.recover(payload, "unknown", peer, expected))
            for (wrong in listOf(emptyList(), listOf(public, public),
                listOf(PublicIdentity(peer, public.exchange)))) {
                for (kid in listOf(null, public.signingKid, "unknown"))
                    assertThrows(IllegalArgumentException::class.java) {
                        IdentityMaterial.advertisement(payload, kid, wrong)
                    }
                for (kid in listOf(public.exchangeKid, "unknown"))
                    assertThrows(IllegalArgumentException::class.java) {
                        IdentityMaterial.recover(payload, kid, peer, wrong)
                    }
            }
            assertArrayEquals(before, payload)
        } finally { payload.fill(0); before.fill(0) }
    }

    @Test fun storedExchangeKeyMatchesNativeOperation() {
        val payload = IdentityMaterial.generate()
        val scalar = payload.copyOfRange(198, 264)
        try {
            val public = IdentityMaterial.metadata(payload)
            val request = PublicJwk.fromJava(Es512.generateSigningKey().public as ECPublicKey)
            assertEquals(OpenSslEcmrCandidate.recover(scalar, request),
                IdentityMaterial.recover(payload, public.exchangeKid, request))
            assertNull(IdentityMaterial.recover(payload, public.signingKid, request))
        } finally { payload.fill(0); scalar.fill(0) }
    }
}
