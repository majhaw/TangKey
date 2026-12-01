// SPDX-License-Identifier: GPL-3.0-only
package io.github.majhaw.tangkey.server

import io.github.majhaw.tangkey.core.Es512
import io.github.majhaw.tangkey.core.PublicJwk
import java.net.InetAddress
import java.security.interfaces.ECPublicKey
import org.junit.jupiter.api.Assertions.*
import org.junit.jupiter.api.Test

class TangProtocolTest {
    private val peer = InetAddress.getByName("127.0.0.1")
    private val key = PublicJwk.fromJava(Es512.generateSigningKey().public as ECPublicKey)
    private val kid = key.thumbprint()
    private val unknown = "A".repeat(43).let { if (it == kid) "B".repeat(43) else it }
    private var calls = 0
    private var advertisementCalls = 0
    private var duringAdvertisement: () -> Unit = {}
    private var generation = 1L
    private var allowed = true
    private var duringRecovery: () -> Unit = {}
    private val keys = object : TangKeyOperations {
        override fun advertisement(signingKid: String?): String? {
            advertisementCalls++
            duringAdvertisement()
            return if (signingKid == null || signingKid == kid) "{}" else null
        }
        override fun recover(exchangeKid: String, request: PublicJwk): PublicJwk? {
            calls++
            duringRecovery()
            return if (exchangeKid == kid) request else null
        }
    }
    private val policy = object : RecoveryPolicy {
        override fun authorize(peer: InetAddress): Long? = if (allowed && peer.isLoopbackAddress) generation else null
        override fun isCurrent(peer: InetAddress, permit: Long) = allowed && permit == generation && peer.isLoopbackAddress
    }
    private fun rec(path: String = "/rec/$kid", body: ByteArray = key.exchangeJson().toByteArray(),
                    type: String? = "application/jwk+json", from: InetAddress = peer) =
        TangRequest("POST", path, type, body, from)
    private fun get(path: String) = TangRequest("GET", path, null, byteArrayOf(), peer)
    private fun run(request: TangRequest, protocol: TangProtocol = TangProtocol(keys, policy)): TangResponse {
        var result: TangResponse? = null
        protocol.dispatch(request) { check(result == null); result = it }
        return requireNotNull(result)
    }

    @Test fun advertisementRoutes() {
        for (path in listOf("/adv", "/adv/", "/adv/$kid")) {
            val response = run(get(path))
            assertEquals(200, response.status)
            assertEquals("application/jose+json", response.contentType)
        }
        assertEquals(404, run(get("/adv/$unknown")).status)
    }
    @Test fun successfulRecovery() {
        val response = run(rec())
        assertEquals(200, response.status)
        assertEquals("application/jwk+json", response.contentType)
        assertEquals(key, PublicJwk.parseRecovery(response.body))
        assertEquals(1, calls)
    }
    @Test fun deferredDeliveryRetainsOriginalPermit() {
        val protocol = TangProtocol(keys, policy)
        var guard: (() -> Boolean)? = null
        protocol.dispatchGuarded(rec()) { response, current ->
            assertEquals(200, response.status)
            guard = current
        }
        val original = requireNotNull(guard)
        assertTrue(original())
        generation++
        assertFalse(original())
        allowed = false
        assertFalse(original())
    }
    @Test fun defaultDeny() {
        assertEquals(403, run(rec(), TangProtocol(keys)).status)
        assertEquals(0, calls)
    }
    @Test fun unauthorizedPeer() {
        assertEquals(403, run(rec(from = InetAddress.getByName("192.0.2.1"))).status)
        assertEquals(0, calls)
    }
    @Test fun revokedDuringRecovery() {
        duringRecovery = { generation++ }
        val response = run(rec())
        assertEquals(403, response.status)
        assertEquals(0, response.body.size)
        assertEquals(1, calls)
    }
    @Test fun rejectMalformedAndPrivateMaterial() {
        assertEquals(400, run(rec(body = "{}".toByteArray())).status)
        val privateJson = key.canonicalJson().dropLast(1) + ""","d":"test"}"""
        assertEquals(400, run(rec(body = privateJson.toByteArray())).status)
        assertEquals(0, calls)
    }
    @Test fun enforceBodyAndMediaType() {
        assertEquals(413, run(rec(body = ByteArray(4097))).status)
        assertEquals(415, run(rec(type = "application/json")).status)
        assertEquals(415, run(rec(type = null)).status)
        assertEquals(0, calls)
    }
    @Test fun strictPathsAndMethods() {
        assertEquals(405, run(get("/rec/$kid")).status)
        assertEquals("POST", run(get("/rec/$kid")).allow)
        assertEquals(404, run(get("/other")).status)
        assertEquals(400, run(get("/adv?x=1")).status)
        assertEquals(400, run(get("/adv/%2f")).status)
        assertEquals(404, run(get("/rec/short")).status)
    }
    @Test fun unknownExchangeKey() {
        assertEquals(404, run(rec(path = "/rec/$unknown")).status)
    }
    @Test fun backendFailureIsSanitized() {
        duringRecovery = { error("private test detail") }
        val response = run(rec())
        assertEquals(503, response.status)
        assertEquals(0, response.body.size)
    }
    @Test fun globalBudgetAndRefill() {
        var time = 0L
        val protocol = TangProtocol(keys, policy, RecoveryBudget(2, 1) { time })
        assertEquals(200, run(rec(), protocol).status)
        assertEquals(200, run(rec(), protocol).status)
        assertEquals(429, run(rec(), protocol).status)
        time += 1_000_000_000L
        assertEquals(200, run(rec(), protocol).status)
    }
    @Test fun advertisementBudgetIsIndependentAndRefills() {
        var time = 0L
        val protocol = TangProtocol(keys, policy, RecoveryBudget(1, 1) { time },
            RecoveryBudget(2, 1) { time })
        // Rejected protocol input never enters the private operation.
        assertEquals(400, run(get("/adv?x=1"), protocol).status)
        assertEquals(0, advertisementCalls)
        assertEquals(200, run(get("/adv"), protocol).status)
        assertEquals(404, run(get("/adv/$unknown"), protocol).status)
        val limited = run(get("/adv/$kid"), protocol)
        assertEquals(429, limited.status)
        assertEquals(0, limited.body.size)
        assertEquals(2, advertisementCalls)
        assertEquals(200, run(rec(), protocol).status)
        assertEquals(429, run(rec(), protocol).status)
        time += 1_000_000_000L
        assertEquals(200, run(get("/adv"), protocol).status)
        assertEquals(200, run(rec(), protocol).status)
        assertEquals(3, advertisementCalls)
        assertEquals(2, calls)
    }

    @Test fun advertisementConcurrencySlotReleasedAfterFailure() {
        val protocol = TangProtocol(keys, policy, advertisementBudget = RecoveryBudget(8, 1) { 0L })
        duringAdvertisement = {
            assertEquals(429, run(get("/adv"), protocol).status)
            error("private advertisement detail")
        }
        val failed = run(get("/adv"), protocol)
        assertEquals(503, failed.status)
        assertEquals(0, failed.body.size)
        assertEquals(1, advertisementCalls)
        duringAdvertisement = {}
        assertEquals(200, run(get("/adv"), protocol).status)
        assertEquals(2, advertisementCalls)
    }

    @Test fun portRange() {
        assertEquals(9090, TangProtocol.DEFAULT_PORT)
        assertTrue(TangProtocol.validPort(1024))
        assertTrue(TangProtocol.validPort(65535))
        assertFalse(TangProtocol.validPort(1023))
        assertFalse(TangProtocol.validPort(65536))
    }
}
