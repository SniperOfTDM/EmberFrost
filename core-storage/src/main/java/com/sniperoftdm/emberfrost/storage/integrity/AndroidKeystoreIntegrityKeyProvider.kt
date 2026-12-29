package com.sniperoftdm.emberfrost.storage.integrity

import android.os.Build
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyInfo
import android.security.keystore.KeyProperties
import java.security.KeyFactory
import java.security.KeyPairGenerator
import java.security.KeyStore
import java.security.Signature
import java.security.spec.ECGenParameterSpec
import java.security.spec.X509EncodedKeySpec

/**
 * P1 Hardware-Backed Android Keystore ECDSA (P-256 / secp256r1) Key Provider.
 * Attempts StrongBox hardware backing first and falls back cleanly to TEE hardware keystore.
 */
class AndroidKeystoreIntegrityKeyProvider(
    private val keyAlias: String = DEFAULT_KEY_ALIAS
) : IntegrityKeyProvider {

    private val keyStore: KeyStore = KeyStore.getInstance(ANDROID_KEYSTORE).apply { load(null) }

    init {
        ensureKeyExists()
    }

    override val isHardwareBacked: Boolean
        get() = runCatching {
            val entry = keyStore.getEntry(keyAlias, null) as? KeyStore.PrivateKeyEntry ?: return false
            val factory = KeyFactory.getInstance(entry.privateKey.algorithm, ANDROID_KEYSTORE)
            val info = factory.getKeySpec(entry.privateKey, KeyInfo::class.java)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                info.securityLevel == KeyProperties.SECURITY_LEVEL_STRONGBOX ||
                    info.securityLevel == KeyProperties.SECURITY_LEVEL_TRUSTED_ENVIRONMENT
            } else {
                @Suppress("DEPRECATION")
                info.isInsideSecureHardware
            }
        }.getOrDefault(false)

    override fun publicKeyX509Encoded(): ByteArray {
        val cert = keyStore.getCertificate(keyAlias)
            ?: throw IllegalStateException("Keystore certificate missing for alias $keyAlias")
        return cert.publicKey.encoded
    }

    override fun signEcdsaP256(payload: ByteArray): ByteArray {
        val entry = keyStore.getEntry(keyAlias, null) as? KeyStore.PrivateKeyEntry
            ?: throw IllegalStateException("Keystore private key missing for alias $keyAlias")
        val sig = Signature.getInstance("SHA256withECDSA")
        sig.initSign(entry.privateKey)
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

    private fun ensureKeyExists() {
        if (keyStore.containsAlias(keyAlias)) return
        val generatedStrongBox = runCatching { generateKey(useStrongBox = true) }.isSuccess
        if (!generatedStrongBox) {
            generateKey(useStrongBox = false)
        }
    }

    private fun generateKey(useStrongBox: Boolean) {
        val kpg = KeyPairGenerator.getInstance(KeyProperties.KEY_ALGORITHM_EC, ANDROID_KEYSTORE)
        val builder = KeyGenParameterSpec.Builder(
            keyAlias,
            KeyProperties.PURPOSE_SIGN or KeyProperties.PURPOSE_VERIFY
        )
            .setAlgorithmParameterSpec(ECGenParameterSpec("secp256r1"))
            .setDigests(KeyProperties.DIGEST_SHA256)
        if (useStrongBox && Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            builder.setIsStrongBoxBacked(true)
        }
        kpg.initialize(builder.build())
        kpg.generateKeyPair()
    }

    companion object {
        const val ANDROID_KEYSTORE = "AndroidKeyStore"
        const val DEFAULT_KEY_ALIAS = "emberfrost_capture_integrity_p256_v1"
    }
}
