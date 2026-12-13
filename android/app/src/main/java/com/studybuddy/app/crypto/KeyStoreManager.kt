package com.studybuddy.app.crypto

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import java.nio.charset.StandardCharsets
import java.security.KeyStore
import java.util.Base64
import java.util.UUID
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

data class PairedPcRecord(
    val pcDeviceId: String,
    val pcDeviceName: String,
    val pcPublicKeyB64: String,
    val sharedAesKeyB64: String,
    val lastKnownIp: String,
    val lastKnownPort: Int
)

/**
 * Wraps the local X25519 identity and paired PC shared secret using an AES-256-GCM
 * master key stored inside Android Keystore. Plaintext key material never hits disk.
 */
class KeyStoreManager(context: Context) {
    private val prefs = context.getSharedPreferences("studybuddy_keystore_vault", Context.MODE_PRIVATE)

    companion object {
        private const val ANDROID_KEYSTORE = "AndroidKeyStore"
        private const val MASTER_KEY_ALIAS = "studybuddy_master_aes_key_v1"
        private const val KEY_DEVICE_ID = "device_id"
        private const val KEY_PRIV = "x25519_priv_enc"
        private const val KEY_PUB = "x25519_pub"
        private const val KEY_PC_ID = "pc_id"
        private const val KEY_PC_NAME = "pc_name"
        private const val KEY_PC_PUB = "pc_pub"
        private const val KEY_PC_SECRET_ENC = "pc_secret_enc"
        private const val KEY_PC_IP = "pc_ip"
        private const val KEY_PC_PORT = "pc_port"
    }

    @Synchronized
    fun getOrCreateDeviceId(): String {
        val existing = prefs.getString(KEY_DEVICE_ID, null)
        if (!existing.isNullOrBlank()) return existing
        val created = "android-${UUID.randomUUID()}"
        prefs.edit().putString(KEY_DEVICE_ID, created).apply()
        return created
    }

    @Synchronized
    fun getOrCreateKeyPair(): Pair<String, String> {
        val encPriv = prefs.getString(KEY_PRIV, null)
        val pub = prefs.getString(KEY_PUB, null)
        if (!encPriv.isNullOrBlank() && !pub.isNullOrBlank()) {
            return decryptWithKeystore(encPriv) to pub
        }
        val kp = X25519.generateKeyPair()
        val privB64 = Base64.getEncoder().encodeToString(kp.privateKey)
        val pubB64 = Base64.getEncoder().encodeToString(kp.publicKey)
        prefs.edit()
            .putString(KEY_PRIV, encryptWithKeystore(privB64))
            .putString(KEY_PUB, pubB64)
            .apply()
        return privB64 to pubB64
    }

    @Synchronized
    fun savePairedPc(record: PairedPcRecord) {
        prefs.edit()
            .putString(KEY_PC_ID, record.pcDeviceId)
            .putString(KEY_PC_NAME, record.pcDeviceName)
            .putString(KEY_PC_PUB, record.pcPublicKeyB64)
            .putString(KEY_PC_SECRET_ENC, encryptWithKeystore(record.sharedAesKeyB64))
            .putString(KEY_PC_IP, record.lastKnownIp)
            .putInt(KEY_PC_PORT, record.lastKnownPort)
            .apply()
    }

    @Synchronized
    fun updateLastKnownEndpoint(ip: String, port: Int) {
        if (getPairedPc() == null) return
        prefs.edit()
            .putString(KEY_PC_IP, ip)
            .putInt(KEY_PC_PORT, port)
            .apply()
    }

    @Synchronized
    fun getPairedPc(): PairedPcRecord? {
        val id = prefs.getString(KEY_PC_ID, null) ?: return null
        val name = prefs.getString(KEY_PC_NAME, null) ?: return null
        val pub = prefs.getString(KEY_PC_PUB, null) ?: return null
        val encSecret = prefs.getString(KEY_PC_SECRET_ENC, null) ?: return null
        val ip = prefs.getString(KEY_PC_IP, null) ?: return null
        val port = prefs.getInt(KEY_PC_PORT, 8787)
        val secret = decryptWithKeystore(encSecret)
        return PairedPcRecord(id, name, pub, secret, ip, port)
    }

    @Synchronized
    fun clearPairedPc() {
        prefs.edit()
            .remove(KEY_PC_ID)
            .remove(KEY_PC_NAME)
            .remove(KEY_PC_PUB)
            .remove(KEY_PC_SECRET_ENC)
            .remove(KEY_PC_IP)
            .remove(KEY_PC_PORT)
            .apply()
    }

    private fun getOrCreateMasterKey(): SecretKey {
        val ks = KeyStore.getInstance(ANDROID_KEYSTORE).apply { load(null) }
        val existing = ks.getKey(MASTER_KEY_ALIAS, null) as? SecretKey
        if (existing != null) return existing

        val generator = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, ANDROID_KEYSTORE)
        val spec = KeyGenParameterSpec.Builder(
            MASTER_KEY_ALIAS,
            KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT
        )
            .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
            .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
            .setKeySize(256)
            .build()
        generator.init(spec)
        return generator.generateKey()
    }

    private fun encryptWithKeystore(plaintext: String): String {
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.ENCRYPT_MODE, getOrCreateMasterKey())
        val iv = cipher.iv
        val enc = cipher.doFinal(plaintext.toByteArray(StandardCharsets.UTF_8))
        val combined = ByteArray(1 + iv.size + enc.size)
        combined[0] = iv.size.toByte()
        System.arraycopy(iv, 0, combined, 1, iv.size)
        System.arraycopy(enc, 0, combined, 1 + iv.size, enc.size)
        return Base64.getEncoder().encodeToString(combined)
    }

    private fun decryptWithKeystore(encoded: String): String {
        val combined = Base64.getDecoder().decode(encoded)
        val ivLen = combined[0].toInt() and 0xFF
        val iv = combined.copyOfRange(1, 1 + ivLen)
        val ciphertext = combined.copyOfRange(1 + ivLen, combined.size)
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.DECRYPT_MODE, getOrCreateMasterKey(), GCMParameterSpec(128, iv))
        val plain = cipher.doFinal(ciphertext)
        return String(plain, StandardCharsets.UTF_8)
    }
}
