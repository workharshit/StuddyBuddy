package com.studybuddy.app.crypto

import java.nio.charset.StandardCharsets
import java.security.MessageDigest
import java.security.SecureRandom
import java.util.Base64
import javax.crypto.Cipher
import javax.crypto.Mac
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.SecretKeySpec
import kotlin.math.abs

object CryptoEngine {
    private val HKDF_SALT = "StudyBuddy-HKDF-Salt-v1".toByteArray(StandardCharsets.UTF_8)
    private val HKDF_AES_INFO = "StudyBuddy-AES256GCM-v1".toByteArray(StandardCharsets.UTF_8)
    private val HKDF_PAIR_INFO = "StudyBuddy-PairingProof-v1".toByteArray(StandardCharsets.UTF_8)
    private const val GCM_TAG_BITS = 128
    private const val NONCE_BYTES = 12
    const val MAX_CLOCK_SKEW_MS = 120_000L

    private val random = SecureRandom()

    data class DerivedKeys(
        val aesKey: ByteArray,
        val pairingMacKey: ByteArray
    )

    data class EncryptedEnvelope(
        val v: Int = 1,
        val type: String = "ENC",
        val senderId: String,
        val sessionId: String,
        val counter: Long,
        val ts: Long,
        val nonce: String,
        val ciphertext: String
    )

    class ReplayGuard(
        private val expectedSessionId: String,
        private val expectedSenderId: String,
        private val maxSkewMs: Long = MAX_CLOCK_SKEW_MS
    ) {
        private var lastCounter = 0L

        fun validate(frame: EncryptedEnvelope, nowMs: Long = System.currentTimeMillis()) {
            require(frame.v == 1 && frame.type == "ENC") { "Invalid frame version or type" }
            require(frame.senderId == expectedSenderId) { "Sender mismatch" }
            require(frame.sessionId == expectedSessionId) { "Session ID mismatch" }
            require(frame.counter > lastCounter) {
                "Replay or out-of-order counter: got ${frame.counter}, last $lastCounter"
            }
            require(abs(nowMs - frame.ts) <= maxSkewMs) {
                "Timestamp outside acceptable clock skew window"
            }
        }

        fun commit(counter: Long) {
            lastCounter = counter
        }
    }

    fun deriveKeysFromPair(myPrivateKeyB64: String, peerPublicKeyB64: String): DerivedKeys {
        val priv = Base64.getDecoder().decode(myPrivateKeyB64)
        val pub = Base64.getDecoder().decode(peerPublicKeyB64)
        val shared = X25519.computeSharedSecret(priv, pub)
        return deriveSessionKeys(shared)
    }

    fun deriveSessionKeys(sharedSecret: ByteArray): DerivedKeys {
        return DerivedKeys(
            aesKey = hkdfSha256(sharedSecret, HKDF_SALT, HKDF_AES_INFO, 32),
            pairingMacKey = hkdfSha256(sharedSecret, HKDF_SALT, HKDF_PAIR_INFO, 32)
        )
    }

    fun hkdfSha256(ikm: ByteArray, salt: ByteArray, info: ByteArray, length: Int): ByteArray {
        val prk = hmacSha256(salt, ikm)
        val mac = Mac.getInstance("HmacSHA256")
        mac.init(SecretKeySpec(prk, "HmacSHA256"))

        val result = ByteArray(length)
        var t = ByteArray(0)
        var offset = 0
        var counter = 1
        while (offset < length) {
            mac.reset()
            mac.update(t)
            mac.update(info)
            mac.update(counter.toByte())
            t = mac.doFinal()
            val copyLen = minOf(t.size, length - offset)
            System.arraycopy(t, 0, result, offset, copyLen)
            offset += copyLen
            counter++
        }
        return result
    }

    fun hmacSha256(key: ByteArray, data: ByteArray): ByteArray {
        val mac = Mac.getInstance("HmacSHA256")
        mac.init(SecretKeySpec(key, "HmacSHA256"))
        return mac.doFinal(data)
    }

    fun hmacSha256B64(key: ByteArray, message: String): String {
        val raw = hmacSha256(key, message.toByteArray(StandardCharsets.UTF_8))
        return Base64.getEncoder().encodeToString(raw)
    }

    fun constantTimeEqualsB64(expectedB64: String, actualB64: String): Boolean {
        val a = Base64.getDecoder().decode(expectedB64)
        val b = Base64.getDecoder().decode(actualB64)
        return a.isNotEmpty() && MessageDigest.isEqual(a, b)
    }

    fun buildAad(v: Int, senderId: String, sessionId: String, counter: Long, ts: Long): ByteArray {
        return "$v|$senderId|$sessionId|$counter|$ts".toByteArray(StandardCharsets.UTF_8)
    }

    fun encrypt(
        aesKey: ByteArray,
        senderId: String,
        sessionId: String,
        counter: Long,
        plaintextJson: String,
        ts: Long = System.currentTimeMillis()
    ): EncryptedEnvelope {
        val nonce = ByteArray(NONCE_BYTES).also { random.nextBytes(it) }
        val aad = buildAad(1, senderId, sessionId, counter, ts)

        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(
            Cipher.ENCRYPT_MODE,
            SecretKeySpec(aesKey, "AES"),
            GCMParameterSpec(GCM_TAG_BITS, nonce)
        )
        cipher.updateAAD(aad)
        val ciphertext = cipher.doFinal(plaintextJson.toByteArray(StandardCharsets.UTF_8))

        return EncryptedEnvelope(
            v = 1,
            type = "ENC",
            senderId = senderId,
            sessionId = sessionId,
            counter = counter,
            ts = ts,
            nonce = Base64.getEncoder().encodeToString(nonce),
            ciphertext = Base64.getEncoder().encodeToString(ciphertext)
        )
    }

    fun decrypt(
        frame: EncryptedEnvelope,
        aesKey: ByteArray,
        replayGuard: ReplayGuard? = null,
        nowMs: Long = System.currentTimeMillis()
    ): String {
        replayGuard?.validate(frame, nowMs)
        val nonce = Base64.getDecoder().decode(frame.nonce)
        require(nonce.size == NONCE_BYTES) { "Invalid GCM nonce length" }
        val combined = Base64.getDecoder().decode(frame.ciphertext)
        require(combined.size >= 16) { "Ciphertext too short for GCM tag" }

        val aad = buildAad(frame.v, frame.senderId, frame.sessionId, frame.counter, frame.ts)
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(
            Cipher.DECRYPT_MODE,
            SecretKeySpec(aesKey, "AES"),
            GCMParameterSpec(GCM_TAG_BITS, nonce)
        )
        cipher.updateAAD(aad)
        val plaintext = cipher.doFinal(combined)
        replayGuard?.commit(frame.counter)
        return String(plaintext, StandardCharsets.UTF_8)
    }

    fun randomHex(bytes: Int = 16): String {
        val arr = ByteArray(bytes)
        random.nextBytes(arr)
        return arr.joinToString("") { "%02x".format(it) }
    }
}
