package com.sniperoftdm.emberfrost.ml.registry

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.security.KeyPairGenerator
import java.security.Signature

class Ed25519VerifierTest {

    @Test
    fun rfc8032_section7_1_testVector1_emptyMessage_verifies() {
        val pubHex = "d75a980182b10ab7d54bfed3c964073a0ee172f3daa62325af021a68f707511a"
        val sigHex =
            "e5564300c360ac729086e2cc806e828a84877f1eb8e5d974d873e06522490155" +
                "5fb8821590a33bacc61e39701cf9b46bd25bf5f0595bbe24655141438e7a100b"
        assertTrue(Ed25519Verifier.verifyHex(pubHex, ByteArray(0), sigHex))
        assertFalse(Ed25519Verifier.verifyHex(pubHex, byteArrayOf(0x01), sigHex))
    }

    @Test
    fun rfc8032_section7_1_testVector2_oneByteMessage_verifies() {
        val pubHex = "3d4017c3e843895a92b70aa74d1b7ebc9c982ccf2ec4968cc0cd55f12af4660c"
        val sigHex =
            "92a009a9f0d4cab8720e820b5f642540a2b27b5416503f8fb3762223ebdb69da" +
                "085ac1e43e15996e458f3613d0f11d8c387b2eaeb4302aeeb00d291612bb0c00"
        assertTrue(Ed25519Verifier.verifyHex(pubHex, byteArrayOf(0x72), sigHex))
    }

    @Test
    fun rfc8032_section7_1_testVector3_twoByteMessage_verifies() {
        val pubHex = "fc51cd8e6218a1a38da47ed00230f0580816ed13ba3303ac5deb911548908025"
        val sigHex =
            "6291d657deec24024827e69c3abe01a30ce548a284743a445e3680d7db5ac3ac" +
                "18ff9b538d16f290ae67f760984dc6594a7c15e9716ed28dc027beceea1ec40a"
        val msg = byteArrayOf(0xaf.toByte(), 0x82.toByte())
        assertTrue(Ed25519Verifier.verifyHex(pubHex, msg, sigHex))
    }

    @Test
    fun jdkEd25519GeneratedSignature_verifiesAndRejectsTampering() {
        val kpg = KeyPairGenerator.getInstance("Ed25519")
        val kp = kpg.generateKeyPair()
        val x509 = kp.public.encoded
        val rawPub = x509.copyOfRange(x509.size - 32, x509.size)

        val payload = "{\"manifestVersion\":7,\"models\":[]}".toByteArray(Charsets.UTF_8)
        val signer = Signature.getInstance("Ed25519")
        signer.initSign(kp.private)
        signer.update(payload)
        val sig = signer.sign()

        assertTrue(Ed25519Verifier.verify(rawPub, payload, sig))

        val tampered = payload.copyOf().also { it[0] = (it[0].toInt() xor 0xFF).toByte() }
        assertFalse(Ed25519Verifier.verify(rawPub, tampered, sig))

        val badSig = sig.copyOf().also { it[63] = (it[63].toInt() xor 0x01).toByte() }
        assertFalse(Ed25519Verifier.verify(rawPub, payload, badSig))
    }
}
