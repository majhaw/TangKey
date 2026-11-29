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
