package com.partlock.unified.utils

import android.util.Base64
import com.partlock.unified.bridge.NativeLoader
import com.partlock.unified.bridge.NativeUnifiedBridge
import java.security.MessageDigest
import java.security.SecureRandom
import javax.crypto.Cipher
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.SecretKeySpec

data class EncryptedGcmPayload(
    val e2e: Boolean = true,
    val iv: String,
    val ciphertext: String,
    val tag: String
)

object CryptoHelper {

    private val random = SecureRandom()

    private fun deriveKey(authToken: String): ByteArray {
        val digest = MessageDigest.getInstance("SHA-256")
        return digest.digest(authToken.toByteArray(Charsets.UTF_8))
    }

    /**
     * Encrypts plaintext string using AES-256-GCM.
     * Uses Rust native bridge if loaded; otherwise uses infallible Java javax.crypto fallback.
     */
    fun encryptGcm(data: String, authToken: String): EncryptedGcmPayload {
        if (NativeLoader.isNativeLoaded && authToken.isNotBlank()) {
            try {
                val encJson = NativeUnifiedBridge.nativeSubEncryptAppInventory(authToken, data)
                if (encJson.startsWith("{") && !encJson.contains("\"error\"")) {
                    val obj = org.json.JSONObject(encJson)
                    return EncryptedGcmPayload(
                        e2e = true,
                        iv = obj.getString("iv"),
                        ciphertext = obj.getString("ciphertext"),
                        tag = obj.getString("tag")
                    )
                }
            } catch (_: Throwable) {
                // Fallback to pure Java implementation
            }
        }

        val keyBytes = deriveKey(authToken)
        val key = SecretKeySpec(keyBytes, "AES")
        val iv = ByteArray(12)
        random.nextBytes(iv)

        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.ENCRYPT_MODE, key, GCMParameterSpec(128, iv))
        val encrypted = cipher.doFinal(data.toByteArray(Charsets.UTF_8))

        // In Java AES/GCM/NoPadding, authentication tag (16 bytes = 128 bits) is at the end of encrypted bytes
        val tagLength = 16
        val cipherLength = encrypted.size - tagLength
        val cipherBytes = encrypted.copyOfRange(0, cipherLength)
        val tagBytes = encrypted.copyOfRange(cipherLength, encrypted.size)

        val ivBase64 = Base64.encodeToString(iv, Base64.NO_WRAP)
        val ciphertextBase64 = Base64.encodeToString(cipherBytes, Base64.NO_WRAP)
        val tagBase64 = Base64.encodeToString(tagBytes, Base64.NO_WRAP)

        return EncryptedGcmPayload(
            e2e = true,
            iv = ivBase64,
            ciphertext = ciphertextBase64,
            tag = tagBase64
        )
    }

    /**
     * Decrypts AES-256-GCM payload.
     * Uses Rust native bridge if loaded; otherwise uses Java javax.crypto fallback.
     */
    fun decryptGcm(ivBase64: String, ciphertextBase64: String, tagBase64: String, authToken: String): String {
        if (NativeLoader.isNativeLoaded && authToken.isNotBlank()) {
            try {
                val decrypted = NativeUnifiedBridge.nativeDomDecryptGcm(ivBase64, ciphertextBase64, tagBase64, authToken)
                if (!decrypted.startsWith("{\"error\":")) {
                    return decrypted
                }
            } catch (_: Throwable) {
                // Fallback to pure Java implementation
            }
        }

        val keyBytes = deriveKey(authToken)
        val key = SecretKeySpec(keyBytes, "AES")
        val iv = Base64.decode(ivBase64, Base64.NO_WRAP)
        val cipherBytes = Base64.decode(ciphertextBase64, Base64.NO_WRAP)
        val tagBytes = Base64.decode(tagBase64, Base64.NO_WRAP)
        val combined = cipherBytes + tagBytes

        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.DECRYPT_MODE, key, GCMParameterSpec(128, iv))
        val decrypted = cipher.doFinal(combined)
        return String(decrypted, Charsets.UTF_8)
    }
}
