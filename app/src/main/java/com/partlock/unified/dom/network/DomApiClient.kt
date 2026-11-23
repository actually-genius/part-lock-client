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
        try {
            val respJson = NativeUnifiedBridge.nativeDomFetchAppInventory(
                serverUrl = serverUrl.trimEnd('/'),
                deviceId = deviceId,
                authToken = authToken
            )

            if (respJson.startsWith("{") && respJson.contains("\"error\"")) {
                val json = JSONObject(respJson)
                return@withContext Result.failure(Exception(json.getString("error")))
            }

            val apps = mutableListOf<DeviceApp>()
            val jsonArray = if (respJson.startsWith("[")) {
                JSONArray(respJson)
            } else {
                val obj = JSONObject(respJson)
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
            AppLogger.e(TAG, "Failed to fetch app inventory for $deviceId", e)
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
        allowedPackages: List<String> = emptyList(),
        blockedPackages: List<String> = emptyList()
    ): Result<Boolean> = withContext(Dispatchers.IO) {
        try {
            val allowedJson = JSONArray(allowedPackages).toString()
            val blockedJson = JSONArray(blockedPackages).toString()

            val respJson = NativeUnifiedBridge.nativeDomLockDevice(
                serverUrl = serverUrl.trimEnd('/'),
                deviceId = deviceId,
                authToken = authToken,
                controllerPrivKey = controllerPrivKey,
                durationMs = durationMs,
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
