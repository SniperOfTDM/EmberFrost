package com.sniperoftdm.emberfrost.storage.integrity

import java.security.KeyFactory
import java.security.KeyPair
import java.security.KeyPairGenerator
import java.security.Signature
import java.security.spec.ECGenParameterSpec
import java.security.spec.X509EncodedKeySpec

/**
 * Standard JCA ECDSA P-256 (secp256r1) provider for JVM unit tests and offline verification.
 * Explicitly reports isHardwareBacked = false unless overridden in test simulations.
 */
class SoftwareJcaIntegrityKeyProvider(
    override val isHardwareBacked: Boolean = false
) : IntegrityKeyProvider {

    private val keyPair: KeyPair = KeyPairGenerator.getInstance("EC").apply {
        initialize(ECGenParameterSpec("secp256r1"))
    }.generateKeyPair()

    override fun publicKeyX509Encoded(): ByteArray = keyPair.public.encoded

    override fun signEcdsaP256(payload: ByteArray): ByteArray {
        val sig = Signature.getInstance("SHA256withECDSA")
        sig.initSign(keyPair.private)
        sig.update(payload)
        return sig.sign()
    }

    override fun verifyEcdsaP256(payload: ByteArray, signatureDer: ByteArray, publicKeyX509: ByteArray): Boolean {
        return runCatching {
            val pubKey = KeyFactory.getInstance("EC").generatePublic(X509EncodedKeySpec(publicKeyX509))
            val sig = Signature.getInstance("SHA256withECDSA")
            sig.initVerify(pubKey)
            sig.update(payload)
            sig.verify(signatureDer)
        }.getOrDefault(false)
    }
}
