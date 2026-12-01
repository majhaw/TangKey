// SPDX-License-Identifier: GPL-3.0-only
package io.github.majhaw.tangkey.core

import java.security.KeyPair
import java.security.SecureRandom
import java.security.Signature
import java.security.interfaces.ECPrivateKey
import java.security.interfaces.ECPublicKey
import org.bouncycastle.asn1.ASN1Encodable
import org.bouncycastle.asn1.ASN1Encoding
import org.bouncycastle.asn1.ASN1Integer
import org.bouncycastle.asn1.ASN1Sequence
import org.bouncycastle.asn1.DERSequence

/** JCA performs the ECDSA primitive; ASN.1 library handles DER/JOSE conversion. */
object Es512 {
    fun generateSigningKey(): KeyPair = P521.generate()

    fun sign(key: ECPrivateKey, message: ByteArray): ByteArray {
        require(P521.matches(key.params)) { "Wrong signing curve" }
        val der = Signature.getInstance("SHA512withECDSA").apply {
            initSign(key, SecureRandom())
            update(message)
        }.sign()
        val seq = ASN1Sequence.getInstance(der)
        check(seq.size() == 2 && seq.getEncoded(ASN1Encoding.DER).contentEquals(der))
        val r = ASN1Integer.getInstance(seq.getObjectAt(0)).value
        val s = ASN1Integer.getInstance(seq.getObjectAt(1)).value
        check(r.signum() > 0 && r < P521.order && s.signum() > 0 && s < P521.order)
        return P521.fixed(r) + P521.fixed(s)
    }

    fun verify(key: PublicJwk, message: ByteArray, raw: ByteArray): Boolean {
        if (raw.size != 132) return false
        val r = P521.unsigned(raw.copyOfRange(0, 66))
        val s = P521.unsigned(raw.copyOfRange(66, 132))
        if (r.signum() <= 0 || r >= P521.order || s.signum() <= 0 || s >= P521.order) return false
        val der = DERSequence(arrayOf<ASN1Encodable>(ASN1Integer(r), ASN1Integer(s))).getEncoded(ASN1Encoding.DER)
        return Signature.getInstance("SHA512withECDSA").apply {
            initVerify(key.toJava())
            update(message)
        }.verify(der)
    }
}

/** Default payload contains only active public keys. A targeted legacy
 * advertisement also includes the requested retained public verification key.
 * Both signers authenticate the entire payload; only active exchange keys appear.
 */
object Advertisement {
    fun create(signing: KeyPair, exchange: List<PublicJwk>): String =
        create(signing, exchange, null)

    internal fun create(signing: KeyPair, exchange: List<PublicJwk>, retainedSigner: KeyPair?): String {
        require(exchange.isNotEmpty() && exchange.size <= 32 && exchange.distinct().size == exchange.size)
        val public = PublicJwk.fromJava(signing.public as ECPublicKey)
        require(public !in exchange) { "Signing and exchange keys must differ" }
        val retainedPublic = retainedSigner?.let { PublicJwk.fromJava(it.public as ECPublicKey) }
        require(retainedPublic == null || (retainedPublic != public && retainedPublic !in exchange))
        val keys = (listOf(public.signingJson()) + listOfNotNull(retainedPublic?.signingJson()) +
            exchange.map { it.exchangeJson() }).joinToString(",")
        val payload = P521.encode("""{"keys":[$keys]}""".toByteArray(Charsets.UTF_8))
        val protected = P521.encode("""{"alg":"ES512","cty":"jwk-set+json"}""".toByteArray(Charsets.UTF_8))
        val input = "$protected.$payload".toByteArray(Charsets.US_ASCII)
        val signatures = listOfNotNull(signing, retainedSigner).joinToString(",") { pair ->
            val signer = PublicJwk.fromJava(pair.public as ECPublicKey)
            val raw = Es512.sign(pair.private as ECPrivateKey, input)
            check(Es512.verify(signer, input, raw)) { "Signing key pair mismatch" }
            val signature = P521.encode(raw)
            """{"protected":"$protected","signature":"$signature"}"""
        }
        return """{"payload":"$payload","signatures":[$signatures]}"""
    }
}
