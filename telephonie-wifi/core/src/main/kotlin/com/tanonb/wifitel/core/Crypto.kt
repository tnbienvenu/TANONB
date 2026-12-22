package com.tanonb.wifitel.core

import java.nio.ByteBuffer
import java.security.KeyFactory
import java.security.KeyPairGenerator
import java.security.MessageDigest
import java.security.spec.ECGenParameterSpec
import java.security.spec.X509EncodedKeySpec
import javax.crypto.Cipher
import javax.crypto.KeyAgreement
import javax.crypto.Mac
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.SecretKeySpec

/**
 * Clés d'un appel : échange ECDH éphémère, mélangé au code entreprise.
 * Deux téléphones n'ayant pas le même code calculent des preuves différentes.
 */
class KeyExchange {
    private val pair = KeyPairGenerator.getInstance("EC")
        .apply { initialize(ECGenParameterSpec("secp256r1")) }
        .generateKeyPair()

    val publicKey: ByteArray = pair.public.encoded

    fun derive(peerKey: ByteArray, code: String, isCaller: Boolean): SessionKeys {
        val peer = KeyFactory.getInstance("EC").generatePublic(X509EncodedKeySpec(peerKey))
        val secret = KeyAgreement.getInstance("ECDH").run {
            init(pair.private)
            doPhase(peer, true)
            generateSecret()
        }
        val salt = MessageDigest.getInstance("SHA-256").digest("wifitel:$code".toByteArray())
        val callerKey = if (isCaller) publicKey else peerKey
        val calleeKey = if (isCaller) peerKey else publicKey
        val master = hmac(salt, secret + callerKey + calleeKey)
        return SessionKeys(master, isCaller)
    }
}

class SessionKeys(private val master: ByteArray, private val isCaller: Boolean) {
    val myProof: ByteArray = hmac(master, role(isCaller, "proof"))
    private val peerProof: ByteArray = hmac(master, role(!isCaller, "proof"))

    fun checkPeerProof(proof: ByteArray): Boolean = MessageDigest.isEqual(proof, peerProof)

    private val sendKey = SecretKeySpec(hmac(master, role(isCaller, "audio")), 0, 16, "AES")
    private val receiveKey = SecretKeySpec(hmac(master, role(!isCaller, "audio")), 0, 16, "AES")
    private val sealer = Cipher.getInstance(TRANSFORM)
    private val opener = Cipher.getInstance(TRANSFORM)

    /** Paquet audio : numéro de séquence (4 octets) puis contenu chiffré AES-GCM. */
    @Synchronized
    fun seal(seq: Int, payload: ByteArray): ByteArray {
        val header = ByteBuffer.allocate(4).putInt(seq).array()
        sealer.init(Cipher.ENCRYPT_MODE, sendKey, nonce(header))
        sealer.updateAAD(header)
        return header + sealer.doFinal(payload)
    }

    /** Renvoie null si le paquet est falsifié ou chiffré avec une autre clé. */
    @Synchronized
    fun open(packet: ByteArray, length: Int = packet.size): Pair<Int, ByteArray>? {
        if (length < 4 + 16) return null
        return try {
            val header = packet.copyOf(4)
            opener.init(Cipher.DECRYPT_MODE, receiveKey, nonce(header))
            opener.updateAAD(header)
            ByteBuffer.wrap(header).int to opener.doFinal(packet, 4, length - 4)
        } catch (e: java.security.GeneralSecurityException) {
            null
        }
    }

    private fun nonce(header: ByteArray) = GCMParameterSpec(128, header.copyOf(12))

    private fun role(caller: Boolean, use: String) =
        "${if (caller) "caller" else "callee"}:$use".toByteArray()

    private companion object {
        const val TRANSFORM = "AES/GCM/NoPadding"
    }
}

private fun hmac(key: ByteArray, data: ByteArray): ByteArray =
    Mac.getInstance("HmacSHA256").run {
        init(SecretKeySpec(key, "HmacSHA256"))
        doFinal(data)
    }
