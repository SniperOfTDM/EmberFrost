package com.sniperoftdm.emberfrost.storage.integrity

/**
 * ECDSA P-256 key provider abstraction allowing hardware-backed Android Keystore in
 * production and standard JCA keys in JVM unit tests.
 */
interface IntegrityKeyProvider {
    val isHardwareBacked: Boolean
    fun publicKeyX509Encoded(): ByteArray
    fun signEcdsaP256(payload: ByteArray): ByteArray
    fun verifyEcdsaP256(payload: ByteArray, signatureDer: ByteArray, publicKeyX509: ByteArray): Boolean
}
