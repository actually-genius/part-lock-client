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
        val cleanServer = if (!serverUrl.startsWith("http://") && !serverUrl.startsWith("https://")) {
            "http://${serverUrl.trim().trimEnd('/')}"
        } else {
            serverUrl.trim().trimEnd('/')
        }

        var jsonStr: String? = null

        // 1. Try native Rust bridge
        if (NativeLoader.isNativeLoaded && authToken.isNotBlank()) {
            try {
                val respJson = NativeUnifiedBridge.nativeDomFetchDevice(
                    serverUrl = cleanServer,
                    deviceId = deviceId,
                    authToken = authToken
                )
                if (respJson.isNotBlank() && respJson.startsWith("{") && !respJson.contains("\"error\"")) {
                    jsonStr = respJson
                }
            } catch (e: Throwable) {
                AppLogger.w(TAG, "Native fetchDevice failed: ${e.message}, attempting HTTP fallback...")
            }
        }

        // 2. HTTP GET Fallback
        if (jsonStr == null) {
            try {
                val endpoint = "$cleanServer/api/devices/$deviceId"
                val conn = (URL(endpoint).openConnection() as HttpURLConnection).apply {
                    connectTimeout = 8000
                    readTimeout = 8000
                    requestMethod = "GET"
                    setRequestProperty("Authorization", "Bearer $authToken")
                    setRequestProperty("Accept", "application/json")
                }
                val code = conn.responseCode
                val body = if (code in 200..299) {
                    conn.inputStream.bufferedReader().use { it.readText() }
                } else {
                    conn.errorStream?.bufferedReader()?.use { it.readText() } ?: ""
                }
                conn.disconnect()
                if (code in 200..299 && body.isNotBlank()) {
                    jsonStr = body
                } else {
                    return@withContext Result.failure(Exception("HTTP $code: $body"))
                }
            } catch (e: Exception) {
                AppLogger.e(TAG, "HTTP fetchDevice error for $deviceId: ${e.message}", e)
                return@withContext Result.failure(e)
            }
        }

        try {
            val root = JSONObject(jsonStr)
            if (root.has("error")) {
                return@withContext Result.failure(Exception(root.getString("error")))
            }

            val devObj = root.optJSONObject("device") ?: root
            val lockObj = devObj.optJSONObject("lockState") ?: devObj.optJSONObject("lock_state")

            val isLocked = lockObj?.optBoolean("isLocked", lockObj.optBoolean("locked", false))
                ?: devObj.optBoolean("isLocked", devObj.optBoolean("locked", false))

            val lockExpiresAt = lockObj?.optLong("expiresAt", 0L)?.takeIf { it > 0 }
                ?: lockObj?.optLong("lockExpiresAt", 0L)?.takeIf { it > 0 }
                ?: lockObj?.optLong("expires_at", 0L)?.takeIf { it > 0 }
                ?: devObj.optLong("lockExpiresAt", 0L).takeIf { it > 0 }
                ?: devObj.optLong("lock_expires_at", 0L).takeIf { it > 0 }

            val mode = lockObj?.optString("mode", lockObj.optString("lockdownMode", lockObj.optString("lockdown_mode", "APPS_LOCKDOWN")))
                ?: devObj.optString("lockdownMode", devObj.optString("lockdown_mode", "APPS_LOCKDOWN"))

            val policyObj = devObj.optJSONObject("policy")
            val allowedList = mutableListOf<String>()
            val blockedList = mutableListOf<String>()

            val allowArr = policyObj?.optJSONArray("allowedPackages") ?: policyObj?.optJSONArray("allowed_packages")
            if (allowArr != null) {
                for (i in 0 until allowArr.length()) allowedList.add(allowArr.getString(i))
            }

            val blockArr = policyObj?.optJSONArray("blockedPackages") ?: policyObj?.optJSONArray("blocked_packages")
            if (blockArr != null) {
                for (i in 0 until blockArr.length()) blockedList.add(blockArr.getString(i))
            }

            val totalApps = devObj.optInt("totalApps", devObj.optInt("total_apps", 0))
            val blockedApps = if (blockedList.isNotEmpty()) blockedList.size else devObj.optInt("blockedApps", devObj.optInt("blocked_apps", 0))
            val alertsCount = devObj.optInt("alertsCount", devObj.optInt("alerts_count", 0))
            val name = devObj.optString("deviceName", devObj.optString("name", "Sub Device"))

            val detail = DomDeviceDetail(
                deviceId = deviceId,
                deviceName = name,
                isLocked = isLocked,
                lockExpiresAt = lockExpiresAt,
                lockdownMode = mode,
                totalApps = totalApps,
                blockedApps = blockedApps,
                alertsCount = alertsCount,
                allowedPackages = allowedList,
                blockedPackages = blockedList
            )
            Result.success(detail)
        } catch (e: Exception) {
            AppLogger.e(TAG, "Failed to parse device details for $deviceId: ${e.message}", e)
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
                if (respJson.isNotBlank() && (respJson.startsWith("[") || (respJson.startsWith("{") && !respJson.contains("\"error\"")))) {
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
                val now = System.currentTimeMillis()
                val params = JSONObject().apply {
                    put("durationMs", durationMs)
                    put("expiresAt", now + durationMs)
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
        val cleanServer = if (!serverUrl.startsWith("http://") && !serverUrl.startsWith("https://")) {
            "http://${serverUrl.trim().trimEnd('/')}"
        } else {
            serverUrl.trim().trimEnd('/')
        }

        // 1. Attempt Native Rust unlock
        if (NativeLoader.isNativeLoaded && authToken.isNotBlank()) {
            try {
                val respJson = NativeUnifiedBridge.nativeDomUnlockDevice(
                    serverUrl = cleanServer,
                    deviceId = deviceId,
                    authToken = authToken,
                    controllerPrivKey = controllerPrivKey
                )

                if (respJson.isNotBlank() && respJson.startsWith("{") && !respJson.contains("\"error\"")) {
                    val json = JSONObject(respJson)
                    val success = json.optBoolean("success", true)
                    return@withContext Result.success(success)
                }
            } catch (e: Throwable) {
                AppLogger.w(TAG, "Native unlock failed: ${e.message}, attempting HTTP fallback...")
            }
        }

        // 2. Direct HTTP POST fallback
        try {
            val endpoint = "$cleanServer/api/devices/$deviceId/unlock"
            val conn = (URL(endpoint).openConnection() as HttpURLConnection).apply {
                connectTimeout = 8000
                readTimeout = 8000
                requestMethod = "POST"
                doOutput = true
                setRequestProperty("Content-Type", "application/json")
                setRequestProperty("Authorization", "Bearer $authToken")
            }

            val bodyJson = JSONObject().apply {
                put("action", "COMMAND_UNLOCK")
            }

            conn.outputStream.use { it.write(bodyJson.toString().toByteArray(Charsets.UTF_8)) }
            val code = conn.responseCode
            val resp = if (code in 200..299) {
                conn.inputStream.bufferedReader().use { it.readText() }
            } else {
                conn.errorStream?.bufferedReader()?.use { it.readText() } ?: ""
            }
            conn.disconnect()

            if (code in 200..299) {
                Result.success(true)
            } else {
                Result.failure(Exception("HTTP $code: $resp"))
            }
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
        val cleanServer = if (!serverUrl.startsWith("http://") && !serverUrl.startsWith("https://")) {
            "http://${serverUrl.trim().trimEnd('/')}"
        } else {
            serverUrl.trim().trimEnd('/')
        }

        // 1. Attempt Native Rust update policy
        if (NativeLoader.isNativeLoaded && authToken.isNotBlank()) {
            try {
                val allowedJson = JSONArray(allowedPackages).toString()
                val blockedJson = JSONArray(blockedPackages).toString()

                val respJson = NativeUnifiedBridge.nativeDomUpdatePolicy(
                    serverUrl = cleanServer,
                    deviceId = deviceId,
                    authToken = authToken,
                    controllerPrivKey = controllerPrivKey,
                    allowedPackagesJson = allowedJson,
                    blockedPackagesJson = blockedJson
                )

                if (respJson.isNotBlank() && respJson.startsWith("{") && !respJson.contains("\"error\"")) {
                    val json = JSONObject(respJson)
                    val success = json.optBoolean("success", true)
                    return@withContext Result.success(success)
                }
            } catch (e: Throwable) {
                AppLogger.w(TAG, "Native updatePolicy failed: ${e.message}, attempting HTTP fallback...")
            }
        }

        // 2. Direct HTTP POST fallback
        try {
            val endpoint = "$cleanServer/api/devices/$deviceId/policy"
            val conn = (URL(endpoint).openConnection() as HttpURLConnection).apply {
                connectTimeout = 8000
                readTimeout = 8000
                requestMethod = "POST"
                doOutput = true
                setRequestProperty("Content-Type", "application/json")
                setRequestProperty("Authorization", "Bearer $authToken")
            }

            val bodyJson = JSONObject().apply {
                put("allowedPackages", JSONArray(allowedPackages))
                put("blockedPackages", JSONArray(blockedPackages))
            }

            conn.outputStream.use { it.write(bodyJson.toString().toByteArray(Charsets.UTF_8)) }
            val code = conn.responseCode
            val resp = if (code in 200..299) {
                conn.inputStream.bufferedReader().use { it.readText() }
            } else {
                conn.errorStream?.bufferedReader()?.use { it.readText() } ?: ""
            }
            conn.disconnect()

            if (code in 200..299) {
                Result.success(true)
            } else {
                Result.failure(Exception("HTTP $code: $resp"))
            }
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
