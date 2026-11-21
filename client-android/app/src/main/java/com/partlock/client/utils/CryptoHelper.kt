package com.partlock.client.utils

import android.util.Base64
import java.security.MessageDigest
import java.security.SecureRandom
import javax.crypto.Cipher
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.IvParameterSpec
import javax.crypto.spec.SecretKeySpec

data class EncryptedGcmPayload(
    val iv: String,
    val ciphertext: String,
    val tag: String
)

object CryptoHelper {
    private const val ALGORITHM = "AES/CBC/PKCS5Padding"
    private val random = SecureRandom()

    private fun getKey(authToken: String): ByteArray {
        val digest = MessageDigest.getInstance("SHA-256")
        return digest.digest(authToken.toByteArray(Charsets.UTF_8))
    }

    fun encryptGcm(data: String, authToken: String): EncryptedGcmPayload {
        val keyBytes = getKey(authToken)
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

        return EncryptedGcmPayload(ivBase64, ciphertextBase64, tagBase64)
    }

    fun decryptGcm(ivBase64: String, ciphertextBase64: String, tagBase64: String, authToken: String): String {
        val keyBytes = getKey(authToken)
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

    fun encrypt(data: String, authToken: String): String {
        val iv = ByteArray(16)
        random.nextBytes(iv)
        val cipher = Cipher.getInstance(ALGORITHM)
        cipher.init(Cipher.ENCRYPT_MODE, SecretKeySpec(getKey(authToken), "AES"), IvParameterSpec(iv))
        val encrypted = cipher.doFinal(data.toByteArray())
        
        val combined = iv + encrypted
        return Base64.encodeToString(combined, Base64.NO_WRAP)
    }

    fun decrypt(data: String, authToken: String): String {
        val decoded = Base64.decode(data, Base64.NO_WRAP)
        val iv = decoded.sliceArray(0..15)
        val encrypted = decoded.sliceArray(16 until decoded.size)
        
        val cipher = Cipher.getInstance(ALGORITHM)
        cipher.init(Cipher.DECRYPT_MODE, SecretKeySpec(getKey(authToken), "AES"), IvParameterSpec(iv))
        return String(cipher.doFinal(encrypted))
    }
}
