package com.partlock.unified.dom.network

import com.google.gson.Gson
import com.google.gson.reflect.TypeToken
import com.partlock.unified.bridge.NativeLoader
import com.partlock.unified.bridge.NativeUnifiedBridge
import com.partlock.unified.dom.data.DeviceApp
import com.partlock.unified.dom.data.DomDeviceDetail
import com.partlock.unified.dom.data.PairingResult
import com.partlock.unified.dom.data.TamperAlert
import com.partlock.unified.profile.Profile
import com.partlock.unified.utils.AppLogger
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import com.partlock.unified.utils.CryptoHelper
import java.net.HttpURLConnection
import java.net.URL

/**
 * High-level Dom API client bridging to NativeUnifiedBridge and Rust backend.
 * All operations execute off the main thread on Dispatchers.IO.
 */
object DomApiClient {

    private const val TAG = "DomApiClient"
    private val gson = Gson()

    /**
     * Ensures the profile has an ECDSA P-256 keypair, generating one via Rust JNI if missing.
     */
    suspend fun ensureKeyPair(profile: Profile): Profile = withContext(Dispatchers.IO) {
        if (!profile.publicKey.isNullOrBlank() && !profile.privateKey.isNullOrBlank()) {
            return@withContext profile
        }

        try {
            val keyPairJson = NativeUnifiedBridge.nativeDomGenerateKeyPair()
            val jsonObj = JSONObject(keyPairJson)
            val pub = jsonObj.optString("publicKey", jsonObj.optString("public_key", ""))
            val priv = jsonObj.optString("privateKey", jsonObj.optString("private_key", ""))

            if (pub.isNotBlank() && priv.isNotBlank()) {
                profile.publicKey = pub
                profile.privateKey = priv
                AppLogger.i(TAG, "Generated fresh ECDSA P-256 keypair for Dom profile: ${profile.name}")
            } else {
                AppLogger.w(TAG, "Keypair generation returned empty keys: $keyPairJson")
            }
        } catch (e: Exception) {
            AppLogger.e(TAG, "Failed to generate Dom keypair", e)
        }
        profile
    }

    /**
     * Confirms pairing with a partner Sub device using a 6-digit pairing code.
     */
    suspend fun confirmPairing(
        serverUrl: String,
        pairingCode: String,
        profile: Profile
    ): Result<PairingResult> = withContext(Dispatchers.IO) {
        ensureKeyPair(profile)
        val pubKey = profile.publicKey ?: return@withContext Result.failure(IllegalStateException("Missing Dom public key"))
        val privKey = profile.privateKey ?: return@withContext Result.failure(IllegalStateException("Missing Dom private key"))

        try {
            val respJson = NativeUnifiedBridge.nativeDomConfirmPairing(
                serverUrl = serverUrl.trimEnd('/'),
                pairingCode = pairingCode.trim(),
                controllerPubKey = pubKey,
                controllerPrivKey = privKey
            )

            val json = JSONObject(respJson)
            if (json.has("error")) {
                val errorMsg = json.getString("error")
                return@withContext Result.failure(Exception(errorMsg))
            }

            val deviceId = json.optString("deviceId", json.optString("device_id", ""))
            val deviceName = json.optString("deviceName", json.optString("device_name", "Sub Device"))
            val clientPubKey = json.optString("clientPublicKey", json.optString("client_public_key", ""))
            val authToken = json.optString(
                "controllerAuthToken",
                json.optString(
                    "controller_auth_token",
                    json.optString("authToken", json.optString("auth_token", ""))
                )
            )

            if (deviceId.isBlank() || authToken.isBlank()) {
                return@withContext Result.failure(Exception("Invalid pairing response: missing deviceId or authToken"))
            }

            val result = PairingResult(
                success = true,
                deviceId = deviceId,
                deviceName = deviceName,
                clientPublicKey = clientPubKey,
                authToken = authToken
            )
            Result.success(result)
        } catch (e: Exception) {
            AppLogger.e(TAG, "Pairing confirmation error", e)
            Result.failure(e)
        }
    }

    /**
     * Fetches detailed partner device status and lock state.
     */
    suspend fun fetchDevice(
        serverUrl: String,
        deviceId: String,
        authToken: String
    ): Result<DomDeviceDetail> = withContext(Dispatchers.IO) {
        try {
            val respJson = NativeUnifiedBridge.nativeDomFetchDevice(
                serverUrl = serverUrl.trimEnd('/'),
                deviceId = deviceId,
                authToken = authToken
            )

            val json = JSONObject(respJson)
            if (json.has("error")) {
                return@withContext Result.failure(Exception(json.getString("error")))
            }

            val isLocked = json.optBoolean("isLocked", json.optBoolean("locked", false))
            val lockExpiresAt = if (json.has("lockExpiresAt") && !json.isNull("lockExpiresAt")) {
                json.getLong("lockExpiresAt")
            } else if (json.has("lock_expires_at") && !json.isNull("lock_expires_at")) {
                json.getLong("lock_expires_at")
            } else null

            val totalApps = json.optInt("totalApps", json.optInt("total_apps", 0))
            val blockedApps = json.optInt("blockedApps", json.optInt("blocked_apps", 0))
            val alertsCount = json.optInt("alertsCount", json.optInt("alerts_count", 0))
            val name = json.optString("deviceName", json.optString("name", "Sub Device"))
            val mode = json.optString("lockdownMode", json.optString("lockdown_mode", "APPS_LOCKDOWN"))

            val detail = DomDeviceDetail(
                deviceId = deviceId,
                deviceName = name,
                isLocked = isLocked,
                lockExpiresAt = lockExpiresAt,
                lockdownMode = mode,
                totalApps = totalApps,
                blockedApps = blockedApps,
                alertsCount = alertsCount
            )
            Result.success(detail)
        } catch (e: Exception) {
            AppLogger.e(TAG, "Failed to fetch device details for $deviceId", e)
            Result.failure(e)
        }
    }

    /**
     * Fetches installed app inventory for partner Sub device.
     */
    suspend fun fetchAppInventory(
        serverUrl: String,
        deviceId: String,
        authToken: String
    ): Result<List<DeviceApp>> = withContext(Dispatchers.IO) {
        val cleanServer = if (!serverUrl.startsWith("http://") && !serverUrl.startsWith("https://")) {
            "http://${serverUrl.trim().trimEnd('/')}"
        } else {
            serverUrl.trim().trimEnd('/')
        }

        var appsJson: String? = null

        // 1. Attempt Native Rust fetch
        if (NativeLoader.isNativeLoaded && authToken.isNotBlank()) {
            try {
                val respJson = NativeUnifiedBridge.nativeDomFetchAppInventory(
                    serverUrl = cleanServer,
                    deviceId = deviceId,
                    authToken = authToken
                )
                if (respJson.isNotBlank() && (!respJson.startsWith("{") || !respJson.contains("\"error\""))) {
                    appsJson = respJson
                }
            } catch (e: Throwable) {
                AppLogger.w(TAG, "Native fetchAppInventory failed: ${e.message}, falling back to HTTP...")
            }
        }

        // 2. Direct HTTP GET Fallback with AES-GCM Decryption
        if (appsJson == null) {
            try {
                val endpoint = "$cleanServer/api/devices/$deviceId/apps"
                val conn = (URL(endpoint).openConnection() as HttpURLConnection).apply {
                    connectTimeout = 8000
                    readTimeout = 12000
                    requestMethod = "GET"
                    setRequestProperty("Authorization", "Bearer $authToken")
                    setRequestProperty("Accept", "application/json")
                }

                val code = conn.responseCode
                if (code == 404) {
                    conn.disconnect()
                    return@withContext Result.failure(Exception("No app inventory uploaded yet by Sub device"))
                }

                val body = if (code in 200..299) {
                    conn.inputStream.bufferedReader().use { it.readText() }
                } else {
                    val err = conn.errorStream?.bufferedReader()?.use { it.readText() } ?: ""
                    conn.disconnect()
                    return@withContext Result.failure(Exception("HTTP $code: $err"))
                }
                conn.disconnect()

                val root = JSONObject(body)
                if (root.optBoolean("e2e", false)) {
                    val iv = root.getString("iv")
                    val cipher = root.getString("ciphertext")
                    val tag = root.getString("tag")
                    appsJson = CryptoHelper.decryptGcm(iv, cipher, tag, authToken)
                } else if (root.has("apps") || root.has("inventory")) {
                    appsJson = body
                }
            } catch (e: Exception) {
                AppLogger.e(TAG, "HTTP fetchAppInventory error: ${e.message}", e)
                return@withContext Result.failure(e)
            }
        }

        if (appsJson.isNullOrBlank()) {
            return@withContext Result.failure(Exception("Failed to retrieve or decrypt apps inventory"))
        }

        try {
            val apps = mutableListOf<DeviceApp>()
            val jsonArray = if (appsJson.startsWith("[")) {
                JSONArray(appsJson)
            } else {
                val obj = JSONObject(appsJson)
                when {
                    obj.has("apps") -> obj.getJSONArray("apps")
                    obj.has("inventory") -> obj.getJSONArray("inventory")
                    else -> JSONArray()
                }
            }

            for (i in 0 until jsonArray.length()) {
                val item = jsonArray.getJSONObject(i)
                val pkg = item.optString("packageName", item.optString("package_name", ""))
                val label = item.optString("label", pkg)
                val system = item.optBoolean("isSystemApp", item.optBoolean("is_system_app", false))
                val category = item.optString("category", "general")
                val blocked = item.optBoolean("isBlocked", item.optBoolean("is_blocked", false))

                if (pkg.isNotBlank()) {
                    apps.add(
                        DeviceApp(
                            packageName = pkg,
                            label = label,
                            isSystemApp = system,
                            category = category,
                            isBlocked = blocked
                        )
                    )
                }
            }

            Result.success(apps)
        } catch (e: Exception) {
            AppLogger.e(TAG, "Failed to parse app inventory: ${e.message}", e)
            Result.failure(e)
        }
    }

    /**
     * Issues a cryptographically signed lock command to partner Sub device.
     */
    suspend fun sendLockCommand(
        serverUrl: String,
        deviceId: String,
        authToken: String,
        controllerPrivKey: String,
        durationMs: Long,
        mode: String = "APPS_LOCKDOWN",
        allowedPackages: List<String> = emptyList(),
        blockedPackages: List<String> = emptyList()
    ): Result<Boolean> = withContext(Dispatchers.IO) {
        val cleanServer = if (!serverUrl.startsWith("http://") && !serverUrl.startsWith("https://")) {
            "http://${serverUrl.trim().trimEnd('/')}"
        } else {
            serverUrl.trim().trimEnd('/')
        }

        try {
            val allowedJson = JSONArray(allowedPackages).toString()
            // Encode mode along with blockedPackages to pass both cleanly to native bridge
            val blockedObj = JSONObject().apply {
                put("mode", mode)
                put("lockdownMode", mode)
                put("blocked", JSONArray(blockedPackages))
            }
            val blockedJson = blockedObj.toString()

            var nativeSuccess = false
            if (NativeLoader.isNativeLoaded && authToken.isNotBlank()) {
                try {
                    val respJson = NativeUnifiedBridge.nativeDomLockDevice(
                        serverUrl = cleanServer,
                        deviceId = deviceId,
                        authToken = authToken,
                        controllerPrivKey = controllerPrivKey,
                        durationMs = durationMs,
                        allowedPackagesJson = allowedJson,
                        blockedPackagesJson = blockedJson
                    )

                    val json = JSONObject(respJson)
                    if (!json.has("error")) {
                        nativeSuccess = json.optBoolean("success", true)
                        return@withContext Result.success(nativeSuccess)
                    }
                } catch (e: Throwable) {
                    AppLogger.w(TAG, "Native lock failed: ${e.message}, attempting HTTP...")
                }
            }

            // Direct HTTP POST fallback
            val endpoint = "$cleanServer/api/devices/$deviceId/lock"
            val conn = (URL(endpoint).openConnection() as HttpURLConnection).apply {
                connectTimeout = 8000
                readTimeout = 8000
                requestMethod = "POST"
                doOutput = true
                setRequestProperty("Content-Type", "application/json")
                setRequestProperty("Authorization", "Bearer $authToken")
            }

            val bodyJson = JSONObject().apply {
                put("mode", mode)
                put("lockdownMode", mode)
                val params = JSONObject().apply {
                    put("durationMs", durationMs)
                    put("mode", mode)
                    put("lockdownMode", mode)
                    put("allowedPackages", JSONArray(allowedPackages))
                    put("blockedPackages", JSONArray(blockedPackages))
                }
                put("params", params)
            }

            conn.outputStream.use { it.write(bodyJson.toString().toByteArray(Charsets.UTF_8)) }
            val code = conn.responseCode
            val resp = if (code in 200..299) {
                conn.inputStream.bufferedReader().use { it.readText() }
            } else {
                conn.errorStream?.bufferedReader()?.use { it.readText() } ?: ""
            }
            conn.disconnect()

            val success = code in 200..299
            if (success) {
                Result.success(true)
            } else {
                Result.failure(Exception("HTTP $code: $resp"))
            }
        } catch (e: Exception) {
            AppLogger.e(TAG, "Failed to send lock command to $deviceId", e)
            Result.failure(e)
        }
    }

    /**
     * Issues a cryptographically signed unlock command to partner Sub device.
     */
    suspend fun sendUnlockCommand(
        serverUrl: String,
        deviceId: String,
        authToken: String,
        controllerPrivKey: String
    ): Result<Boolean> = withContext(Dispatchers.IO) {
        try {
            val respJson = NativeUnifiedBridge.nativeDomUnlockDevice(
                serverUrl = serverUrl.trimEnd('/'),
                deviceId = deviceId,
                authToken = authToken,
                controllerPrivKey = controllerPrivKey
            )

            val json = JSONObject(respJson)
            if (json.has("error")) {
                return@withContext Result.failure(Exception(json.getString("error")))
            }

            val success = json.optBoolean("success", true)
            Result.success(success)
        } catch (e: Exception) {
            AppLogger.e(TAG, "Failed to send unlock command to $deviceId", e)
            Result.failure(e)
        }
    }

    /**
     * Updates partner Sub device policy (allowed and blocked apps).
     */
    suspend fun updatePolicy(
        serverUrl: String,
        deviceId: String,
        authToken: String,
        controllerPrivKey: String,
        allowedPackages: List<String>,
        blockedPackages: List<String>
    ): Result<Boolean> = withContext(Dispatchers.IO) {
        try {
            val allowedJson = JSONArray(allowedPackages).toString()
            val blockedJson = JSONArray(blockedPackages).toString()

            val respJson = NativeUnifiedBridge.nativeDomUpdatePolicy(
                serverUrl = serverUrl.trimEnd('/'),
                deviceId = deviceId,
                authToken = authToken,
                controllerPrivKey = controllerPrivKey,
                allowedPackagesJson = allowedJson,
                blockedPackagesJson = blockedJson
            )

            val json = JSONObject(respJson)
            if (json.has("error")) {
                return@withContext Result.failure(Exception(json.getString("error")))
            }

            val success = json.optBoolean("success", true)
            Result.success(success)
        } catch (e: Exception) {
            AppLogger.e(TAG, "Failed to update policy on $deviceId", e)
            Result.failure(e)
        }
    }

    /**
     * Acknowledges tamper alerts for partner device.
     */
    suspend fun ackAlerts(
        serverUrl: String,
        deviceId: String,
        authToken: String
    ): Boolean = withContext(Dispatchers.IO) {
        try {
            NativeUnifiedBridge.nativeDomAckAlerts(
                serverUrl = serverUrl.trimEnd('/'),
                deviceId = deviceId,
                authToken = authToken
            )
        } catch (e: Exception) {
            AppLogger.e(TAG, "Failed to ack alerts on $deviceId", e)
            false
        }
    }

    /**
     * Tests server latency ping with Native Rust engine and HTTP fallback.
     */
    suspend fun testConnection(serverUrl: String): Long = withContext(Dispatchers.IO) {
        val clean = serverUrl.trim().trimEnd('/')
        if (clean.isBlank()) return@withContext -1L
        val formatted = if (!clean.startsWith("http://") && !clean.startsWith("https://")) {
            "http://$clean"
        } else {
            clean
        }

        var latency = -1L
        if (NativeLoader.isNativeLoaded) {
            try {
                latency = NativeUnifiedBridge.nativeDomTestConnection(formatted)
            } catch (e: Exception) {
                AppLogger.w(TAG, "Native ping failed: ${e.message}")
            }
        }

        if (latency < 0) {
            try {
                val pingUrl = if (formatted.endsWith("/api/health")) formatted else "$formatted/api/health"
                val conn = (java.net.URL(pingUrl).openConnection() as java.net.HttpURLConnection).apply {
                    connectTimeout = 4000
                    readTimeout = 4000
                    requestMethod = "GET"
                    instanceFollowRedirects = true
                }
                val start = System.currentTimeMillis()
                conn.connect()
                val code = conn.responseCode
                val elapsed = System.currentTimeMillis() - start
                conn.disconnect()
                if (code in 200..299) {
                    latency = elapsed
                }
            } catch (e: Exception) {
                AppLogger.w(TAG, "HTTP fallback ping failed: ${e.message}")
            }
        }

        latency
    }
}
