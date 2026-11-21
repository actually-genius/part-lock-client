package com.partlock.controller.utils

import org.json.JSONArray
import org.json.JSONObject
import java.security.KeyFactory
import java.security.MessageDigest
import java.security.Signature
import java.security.spec.PKCS8EncodedKeySpec
import java.util.Base64
import javax.crypto.Cipher
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.SecretKeySpec

object CryptoHelper {

    /**
     * Produces a deterministic canonical JSON string matching Node.js canonicalizePayload
     * with keys sorted alphabetically at each level, excluding 'signature'.
     */
    fun canonicalizeJson(value: Any?): String {
        return when (value) {
            null, JSONObject.NULL -> "null"
            is String -> "\"" + value.replace("\\", "\\\\")
                .replace("\"", "\\\"")
                .replace("\n", "\\n")
                .replace("\r", "\\r")
                .replace("\t", "\\t") + "\""
            is Number, is Boolean -> value.toString()
            is Map<*, *> -> {
                val sortedKeys = value.keys.map { it.toString() }.filter { it != "signature" }.sorted()
                val entries = sortedKeys.map { k ->
                    "\"$k\":" + canonicalizeJson(value[k])
                }
                "{" + entries.joinToString(",") + "}"
            }
            is List<*> -> {
                val items = value.map { canonicalizeJson(it) }
                "[" + items.joinToString(",") + "]"
            }
            is JSONArray -> {
                val list = mutableListOf<Any?>()
                for (i in 0 until value.length()) list.add(value.get(i))
                canonicalizeJson(list)
            }
            is JSONObject -> {
                val map = mutableMapOf<String, Any?>()
                val keys = value.keys()
                while (keys.hasNext()) {
                    val k = keys.next()
                    map[k] = value.get(k)
                }
                canonicalizeJson(map)
            }
            else -> value.toString()
        }
    }

    /**
     * Signs a canonical JSON payload with NIST P-256 EC private key using SHA256withECDSA.
     * Returns Base64-encoded ASN.1 DER signature.
     */
    fun signPayload(canonicalJson: String, privateKeyPkcs8Base64: String): String {
        val cleanKey = privateKeyPkcs8Base64
            .replace("-----BEGIN PRIVATE KEY-----", "")
            .replace("-----END PRIVATE KEY-----", "")
            .replace("\\s+".toRegex(), "")
        val keyBytes = Base64.getDecoder().decode(cleanKey)
        val keySpec = PKCS8EncodedKeySpec(keyBytes)
        val keyFactory = KeyFactory.getInstance("EC")
        val privateKey = keyFactory.generatePrivate(keySpec)

        val signer = Signature.getInstance("SHA256withECDSA")
        signer.initSign(privateKey)
        signer.update(canonicalJson.toByteArray(Charsets.UTF_8))
        val sigBytes = signer.sign()
        return Base64.getEncoder().encodeToString(sigBytes)
    }

    /**
     * Decrypts AES-GCM encrypted payload from client app inventory.
     */
    fun decryptGcm(ivBase64: String, ciphertextBase64: String, tagBase64: String, authToken: String): String {
        val digest = MessageDigest.getInstance("SHA-256")
        val keyBytes = digest.digest(authToken.toByteArray(Charsets.UTF_8))
        val key = SecretKeySpec(keyBytes, "AES")

        val iv = Base64.getDecoder().decode(ivBase64.trim())
        val cipherBytes = Base64.getDecoder().decode(ciphertextBase64.trim())
        val tagBytes = Base64.getDecoder().decode(tagBase64.trim())
        val combined = cipherBytes + tagBytes

        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.DECRYPT_MODE, key, GCMParameterSpec(128, iv))
        val decrypted = cipher.doFinal(combined)
        return String(decrypted, Charsets.UTF_8)
    }
}
