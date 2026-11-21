package com.partlock.controller.network

import android.content.Context
import android.os.Handler
import android.os.Looper
import com.partlock.controller.utils.AppLogger
import com.partlock.controller.utils.CryptoHelper
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import okhttp3.*
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject
import java.io.IOException
import java.util.UUID
import java.util.concurrent.TimeUnit

data class DeviceApp(
    val packageName: String,
    val label: String,
    val isSystemApp: Boolean,
    val category: String,
    var isBlocked: Boolean = false
)

data class TamperAlert(
    val id: String,
    val timestamp: Long,
    val alertType: String,
    val details: String
)

data class PairingResult(
    val success: Boolean,
    val deviceId: String,
    val deviceName: String,
    val clientPublicKey: String,
    val authToken: String
)

typealias PairingConfirmation = PairingResult

class ControllerApiClient(
    private val context: Context? = null
) {
    private val prefs = context?.getSharedPreferences("controller_network_prefs", Context.MODE_PRIVATE)
    private val mainHandler = Handler(Looper.getMainLooper())

    private var _serverUrl: String = prefs?.getString("server_url", "") ?: ""

    var serverUrl: String
        get() = _serverUrl
        set(value) {
            val normalized = value.trim().trimEnd('/')
            _serverUrl = normalized
            prefs?.edit()?.putString("server_url", normalized)?.apply()
        }

    var authToken: String? = null
    var clientPublicKey: String? = null
    var controllerPublicKey: String? = null
    var controllerPrivateKey: String? = null

    private val client: OkHttpClient = OkHttpClient.Builder()
        .connectTimeout(10, TimeUnit.SECONDS)
        .readTimeout(15, TimeUnit.SECONDS)
        .addInterceptor { chain ->
            val original = chain.request()
            val builder = original.newBuilder()
            val token = authToken
            if (!token.isNullOrBlank() && original.header("Authorization") == null) {
                builder.header("Authorization", "Bearer $token")
            }
            chain.proceed(builder.build())
        }
        .build()

    private var webSocket: WebSocket? = null
    private val jsonMediaType = "application/json; charset=utf-8".toMediaType()

    var onTamperAlertReceived: ((TamperAlert) -> Unit)? = null
    var onAppsReceived: ((List<DeviceApp>) -> Unit)? = null
    var onDeviceStateUpdated: ((JSONObject) -> Unit)? = null
    var onPolicyReceived: ((Set<String>, Set<String>) -> Unit)? = null
    var onLockStateReceived: ((Boolean, Long, Long) -> Unit)? = null
    var onDeviceDisconnected: ((String) -> Unit)? = null

    companion object {
        const val MAX_LOCK_DURATION_MS = 3L * 24 * 60 * 60 * 1000 // 3 Days Max
    }

    private fun runOnMain(action: () -> Unit) {
        if (Looper.myLooper() == Looper.getMainLooper()) {
            action()
        } else {
            mainHandler.post(action)
        }
    }

    /**
     * Updates active account session credentials dynamically.
     */
    fun updateAccountSession(newServerUrl: String, newAuthToken: String?) {
        this.serverUrl = newServerUrl
        this.authToken = newAuthToken
    }

    fun updateActiveAccount(
        newServerUrl: String,
        newAuthToken: String?,
        newClientPublicKey: String? = null,
        newControllerPublicKey: String? = null,
        newControllerPrivateKey: String? = null
    ) {
        AppLogger.i("Account", "Switching active account session: url=$newServerUrl, hasToken=${!newAuthToken.isNullOrEmpty()}, hasPubKey=${!newControllerPublicKey.isNullOrEmpty()}")
        this.serverUrl = newServerUrl
        this.authToken = newAuthToken
        this.clientPublicKey = newClientPublicKey
        this.controllerPublicKey = newControllerPublicKey
        this.controllerPrivateKey = newControllerPrivateKey
    }

    /**
     * Updates server URL, saves to preferences, closes current WebSocket, and reconnects.
     */
    fun updateServerUrl(newUrl: String) {
        AppLogger.i("Net", "Server URL updated to $newUrl")
        serverUrl = newUrl
        disconnectWebSocket(1000, "URL changed by user")
        connectWebSocket()
    }

    /**
     * Pings the server /api/health endpoint to test connectivity and measure latency.
     */
    fun testConnection(targetUrl: String? = null, onResult: (Boolean, Long) -> Unit) {
        val base = (targetUrl ?: serverUrl).trim().trimEnd('/')
        val url = "$base/api/health"
        val start = System.currentTimeMillis()
        val request = Request.Builder().url(url).get().build()

        AppLogger.d("Net", "Pinging health at $url")

        client.newCall(request).enqueue(object : Callback {
            override fun onFailure(call: Call, e: IOException) {
                AppLogger.w("Net", "Health ping failed for $url: ${e.message}")
                runOnMain { onResult(false, 0) }
            }
            override fun onResponse(call: Call, response: Response) {
                val latency = System.currentTimeMillis() - start
                val success = response.isSuccessful
                AppLogger.i("Net", "Health ping response HTTP ${response.code} in ${latency}ms")
                runOnMain { onResult(success, latency) }
            }
        })
    }

    /**
     * Fetches paired devices list from /api/devices.
     */
    fun fetchDevices(onResult: (List<JSONObject>) -> Unit) {
        val url = "$serverUrl/api/devices"
        val token = authToken
        if (token.isNullOrBlank()) {
            AppLogger.w("Net", "fetchDevices aborted: authToken is null")
            runOnMain { onResult(emptyList()) }
            return
        }

        val request = Request.Builder()
            .url(url)
            .addHeader("Authorization", "Bearer $token")
            .get()
            .build()

        AppLogger.d("Net", "Fetching devices from $url")

        client.newCall(request).enqueue(object : Callback {
            override fun onFailure(call: Call, e: IOException) {
                AppLogger.e("Net", "fetchDevices network error: ${e.message}", e)
                runOnMain { onResult(emptyList()) }
            }
            override fun onResponse(call: Call, response: Response) {
                try {
                    val body = response.body?.string() ?: ""
                    AppLogger.d("Net", "fetchDevices response HTTP ${response.code}: $body")
                    val obj = JSONObject(body)
                    val arr = obj.optJSONArray("devices")
                    val list = mutableListOf<JSONObject>()
                    if (arr != null) {
                        for (i in 0 until arr.length()) {
                            list.add(arr.getJSONObject(i))
                        }
                    }
                    runOnMain { onResult(list) }
                } catch (e: Exception) {
                    AppLogger.e("Net", "fetchDevices parse error: ${e.message}", e)
                    runOnMain { onResult(emptyList()) }
                }
            }
        })
    }

    fun getDevices(onResult: (List<JSONObject>) -> Unit) {
        fetchDevices(onResult)
    }

    /**
     * Confirms pairing with a 6-digit PIN.
     * Signs the request cryptographically with the active account's NIST P-256 controller key.
     */
    fun confirmPairing(
        pairingCode: String,
        onResult: (success: Boolean, result: PairingResult?, errorMsg: String?) -> Unit
    ) {
        if (serverUrl.isBlank()) {
            AppLogger.w("Pairing", "confirmPairing aborted: serverUrl is empty")
            runOnMain { onResult(false, null, "Please configure Server URL first") }
            return
        }
        val url = "$serverUrl/api/pair/confirm"
        val pubKey = controllerPublicKey ?: ""
        val privKey = controllerPrivateKey
        val timestamp = System.currentTimeMillis()
        val nonce = "nc_" + UUID.randomUUID().toString().replace("-", "").substring(0, 12)

        AppLogger.i("Pairing", "confirmPairing starting: PIN=$pairingCode, url=$url, pubKey=${pubKey.take(20)}...")

        val bodyMap = mutableMapOf<String, Any?>(
            "pairingCode" to pairingCode,
            "controllerPublicKey" to pubKey,
            "timestamp" to timestamp,
            "nonce" to nonce
        )

        if (!privKey.isNullOrBlank()) {
            try {
                val canonical = CryptoHelper.canonicalizeJson(bodyMap)
                val signature = CryptoHelper.signPayload(canonical, privKey)
                bodyMap["signature"] = signature
                AppLogger.d("Pairing", "Signed pairing confirmation payload with ECC P-256 key")
            } catch (e: Exception) {
                AppLogger.w("Pairing", "Signing pairing payload failed: ${e.message}")
            }
        } else {
            AppLogger.w("Pairing", "No controllerPrivateKey available; sending unsigned confirm")
        }

        val bodyJson = JSONObject(bodyMap)
        val request = Request.Builder()
            .url(url)
            .post(bodyJson.toString().toRequestBody(jsonMediaType))
            .build()

        client.newCall(request).enqueue(object : Callback {
            override fun onFailure(call: Call, e: IOException) {
                AppLogger.e("Pairing", "confirmPairing network failure: ${e.message}", e)
                runOnMain { onResult(false, null, e.message) }
            }
            override fun onResponse(call: Call, response: Response) {
                try {
                    val body = response.body?.string() ?: ""
                    AppLogger.i("Pairing", "confirmPairing response HTTP ${response.code}: $body")
                    val obj = JSONObject(body)

                    if (response.isSuccessful && (obj.optBoolean("success", false) || obj.has("deviceId"))) {
                        val devId = obj.optString("deviceId")
                        val devName = obj.optString("deviceName", "Android Device")
                        val clientPub = obj.optString("clientPublicKey")
                        val token = obj.optString("controllerAuthToken").ifEmpty { obj.optString("authToken") }

                        authToken = token
                        clientPublicKey = clientPub

                        AppLogger.i("Pairing", "Pairing SUCCESS! Linked with $devName ($devId)")
                        val result = PairingResult(
                            success = true,
                            deviceId = devId,
                            deviceName = devName,
                            clientPublicKey = clientPub,
                            authToken = token
                        )
                        runOnMain { onResult(true, result, null) }
                    } else {
                        val err = obj.optString("error", "Pairing failed (HTTP ${response.code})")
                        AppLogger.e("Pairing", "Server rejected pairing: $err")
                        runOnMain { onResult(false, null, err) }
                    }
                } catch (e: Exception) {
                    AppLogger.e("Pairing", "confirmPairing response parse error: ${e.message}", e)
                    runOnMain { onResult(false, null, e.message) }
                }
            }
        })
    }

    /**
     * Backward-compatibility overload for confirmPairing.
     */
    fun confirmPairing(pairingCode: String, onLegacyResult: (Boolean, String?) -> Unit) {
        confirmPairing(pairingCode) { success, result, errorMsg ->
            onLegacyResult(success, if (success) result?.deviceId else errorMsg)
        }
    }

    /**
     * Fetches device state from /api/devices/:id.
     */
    fun fetchDevice(deviceId: String, onResult: (JSONObject?) -> Unit) {
        if (serverUrl.isBlank()) {
            runOnMain { onResult(null) }
            return
        }
        val url = "$serverUrl/api/devices/$deviceId"
        val request = Request.Builder().url(url).get().build()

        AppLogger.d("Net", "fetchDevice from $url")

        client.newCall(request).enqueue(object : Callback {
            override fun onFailure(call: Call, e: IOException) {
                AppLogger.e("Net", "fetchDevice network error: ${e.message}", e)
                runOnMain { onResult(null) }
            }
            override fun onResponse(call: Call, response: Response) {
                try {
                    val body = response.body?.string() ?: ""
                    AppLogger.d("Net", "fetchDevice response HTTP ${response.code}")
                    if (response.code == 404) {
                        AppLogger.w("Net", "Device $deviceId not found on server (404). Triggering unpair/cleanup.")
                        runOnMain { onDeviceDisconnected?.invoke(deviceId) }
                        runOnMain { onResult(null) }
                        return
                    }
                    val obj = JSONObject(body)
                    val dev = obj.optJSONObject("device")
                    runOnMain { onResult(dev) }
                } catch (e: Exception) {
                    AppLogger.e("Net", "fetchDevice parse error: ${e.message}", e)
                    runOnMain { onResult(null) }
                }
            }
        })
    }

    /**
     * Fetches installed application inventory from /api/devices/:id/apps.
     * Decrypts E2E ciphertext transparently using session credentials.
     */
    fun fetchApps(deviceId: String, onResult: (List<DeviceApp>) -> Unit) {
        val url = "$serverUrl/api/devices/$deviceId/apps"
        val request = Request.Builder().url(url).get().build()

        AppLogger.d("Apps", "Fetching apps for device $deviceId from $url")

        client.newCall(request).enqueue(object : Callback {
            override fun onFailure(call: Call, e: IOException) {
                AppLogger.e("Apps", "fetchApps network error: ${e.message}", e)
                runOnMain { onResult(emptyList()) }
            }
            override fun onResponse(call: Call, response: Response) {
                try {
                    val body = response.body?.string() ?: ""
                    AppLogger.d("Apps", "fetchApps response HTTP ${response.code}")
                    val obj = JSONObject(body)
                    val appsList = parseAppsPayload(obj)
                    AppLogger.i("Apps", "Parsed ${appsList.size} apps for device $deviceId")
                    runOnMain { onResult(appsList) }
                } catch (e: Exception) {
                    AppLogger.e("Apps", "fetchApps parse error: ${e.message}", e)
                    runOnMain { onResult(emptyList()) }
                }
            }
        })
    }

    /**
     * Parses an application payload object, decrypting E2E ciphertext if present.
     */
    fun parseAppsPayload(rawObj: JSONObject): List<DeviceApp> {
        try {
            // Check if encrypted payload is directly in rawObj or nested under "apps"
            val targetObj = if (rawObj.optJSONObject("apps")?.optBoolean("e2e", false) == true) {
                rawObj.optJSONObject("apps")!!
            } else {
                rawObj
            }

            // Check for E2E encrypted payload
            if (targetObj.optBoolean("e2e", false)) {
                val iv = targetObj.optString("iv")
                val ciphertext = targetObj.optString("ciphertext")
                val tag = targetObj.optString("tag")
                val token = authToken
                if (!token.isNullOrBlank()) {
                    try {
                        val decrypted = CryptoHelper.decryptGcm(iv, ciphertext, tag, token)
                        AppLogger.d("Apps", "Decrypted E2E app inventory successfully (${decrypted.length} chars)")
                        val arr = JSONArray(decrypted)
                        return parseAppsJsonArray(arr)
                    } catch (e: Exception) {
                        AppLogger.w("Apps", "Decryption with authToken failed: ${e.message}")
                    }
                } else {
                    AppLogger.w("Apps", "Cannot decrypt E2E apps: missing authToken")
                    return emptyList()
                }
            }

            // Check if plaintext array directly or nested under "apps"
            val appsObj = rawObj.optJSONObject("apps")
            val arr = appsObj?.optJSONArray("apps") ?: rawObj.optJSONArray("apps")
            if (arr != null) {
                return parseAppsJsonArray(arr)
            }
        } catch (e: Exception) {
            AppLogger.e("Apps", "Failed to parse apps payload: ${e.message}", e)
        }
        return emptyList()
    }

    private fun parseAppsJsonArray(arr: JSONArray): List<DeviceApp> {
        val list = mutableListOf<DeviceApp>()
        for (i in 0 until arr.length()) {
            val item = arr.getJSONObject(i)
            list.add(
                DeviceApp(
                    packageName = item.optString("packageName"),
                    label = item.optString("label"),
                    isSystemApp = item.optBoolean("isSystemApp", false),
                    category = item.optString("category", "General"),
                    isBlocked = item.optBoolean("isBlocked", false)
                )
            )
        }
        return list
    }

    /**
     * Sends LOCK command to server, signing with Controller ECC key if available.
     */
    fun sendLockCommand(
        deviceId: String,
        durationHours: Double,
        reason: String,
        allowedPackages: List<String>,
        blockedPackages: List<String>,
        onResult: (Boolean, String?) -> Unit
    ) {
        val durationMs = (durationHours * 3600 * 1000).toLong()
        val clampedDuration = durationMs.coerceIn(1800000L, MAX_LOCK_DURATION_MS)
        val expiresAt = System.currentTimeMillis() + clampedDuration
        val nonce = "nc_lock_" + UUID.randomUUID().toString().replace("-", "").substring(0, 10)
        val timestamp = System.currentTimeMillis()

        val paramsMap = mapOf(
            "allowedPackages" to allowedPackages,
            "blockedPackages" to blockedPackages,
            "durationMs" to clampedDuration,
            "expiresAt" to expiresAt,
            "reason" to reason
        )

        val payloadMap = mapOf(
            "action" to "LOCK_DEVICE",
            "deviceId" to deviceId,
            "nonce" to nonce,
            "timestamp" to timestamp,
            "params" to paramsMap
        )

        val requestBody = JSONObject()
        val privKey = controllerPrivateKey
        if (!privKey.isNullOrBlank()) {
            try {
                val canonical = CryptoHelper.canonicalizeJson(payloadMap)
                val signature = CryptoHelper.signPayload(canonical, privKey)
                requestBody.put("payload", JSONObject(canonical))
                requestBody.put("signature", signature)
                AppLogger.d("Lock", "Signed LOCK_DEVICE payload with ECC key")
            } catch (e: Exception) {
                AppLogger.w("Lock", "Signing lock payload failed: ${e.message}")
                requestBody.put("params", JSONObject(paramsMap))
                requestBody.put("nonce", nonce)
            }
        } else {
            requestBody.put("params", JSONObject(paramsMap))
            requestBody.put("nonce", nonce)
        }

        val url = "$serverUrl/api/devices/$deviceId/lock"
        AppLogger.i("Lock", "Sending LOCK command to $url for $deviceId (duration: ${durationHours}h)")

        val request = Request.Builder()
            .url(url)
            .post(requestBody.toString().toRequestBody(jsonMediaType))
            .build()

        client.newCall(request).enqueue(object : Callback {
            override fun onFailure(call: Call, e: IOException) {
                AppLogger.e("Lock", "sendLockCommand network error: ${e.message}", e)
                runOnMain { onResult(false, e.message) }
            }
            override fun onResponse(call: Call, response: Response) {
                val body = response.body?.string() ?: ""
                AppLogger.i("Lock", "sendLockCommand response HTTP ${response.code}: $body")
                val ok = response.isSuccessful
                runOnMain { onResult(ok, if (ok) null else body) }
            }
        })
    }

    /**
     * Sends UNLOCK command to server, signing with Controller ECC key if available.
     */
    fun sendUnlockCommand(deviceId: String, onResult: (Boolean, String?) -> Unit) {
        val nonce = "nc_unlock_" + UUID.randomUUID().toString().replace("-", "").substring(0, 10)
        val timestamp = System.currentTimeMillis()
        val payloadMap = mapOf(
            "action" to "UNLOCK_DEVICE",
            "deviceId" to deviceId,
            "nonce" to nonce,
            "timestamp" to timestamp
        )

        val requestBody = JSONObject()
        val privKey = controllerPrivateKey
        if (!privKey.isNullOrBlank()) {
            try {
                val canonical = CryptoHelper.canonicalizeJson(payloadMap)
                val signature = CryptoHelper.signPayload(canonical, privKey)
                requestBody.put("payload", JSONObject(canonical))
                requestBody.put("signature", signature)
                AppLogger.d("Lock", "Signed UNLOCK_DEVICE payload with ECC key")
            } catch (e: Exception) {
                AppLogger.w("Lock", "Signing unlock payload failed: ${e.message}")
                requestBody.put("nonce", nonce)
            }
        } else {
            requestBody.put("nonce", nonce)
        }

        val url = "$serverUrl/api/devices/$deviceId/unlock"
        AppLogger.i("Lock", "Sending UNLOCK command to $url for $deviceId")

        val request = Request.Builder()
            .url(url)
            .post(requestBody.toString().toRequestBody(jsonMediaType))
            .build()

        client.newCall(request).enqueue(object : Callback {
            override fun onFailure(call: Call, e: IOException) {
                AppLogger.e("Lock", "sendUnlockCommand network error: ${e.message}", e)
                runOnMain { onResult(false, e.message) }
            }
            override fun onResponse(call: Call, response: Response) {
                val body = response.body?.string() ?: ""
                AppLogger.i("Lock", "sendUnlockCommand response HTTP ${response.code}: $body")
                val ok = response.isSuccessful
                runOnMain { onResult(ok, if (ok) null else body) }
            }
        })
    }

    /**
     * Updates policy whitelist and blacklist packages on server.
     */
    fun updatePolicy(
        deviceId: String,
        allowedPackages: List<String>,
        blockedPackages: List<String>,
        onResult: (Boolean) -> Unit
    ) {
        val nonce = "nc_pol_" + UUID.randomUUID().toString().replace("-", "").substring(0, 10)
        val timestamp = System.currentTimeMillis()
        val paramsMap = mapOf(
            "allowedPackages" to allowedPackages,
            "blockedPackages" to blockedPackages
        )
        val payloadMap = mapOf(
            "action" to "UPDATE_POLICY",
            "deviceId" to deviceId,
            "nonce" to nonce,
            "timestamp" to timestamp,
            "params" to paramsMap
        )

        val requestBody = JSONObject()
        val privKey = controllerPrivateKey
        if (!privKey.isNullOrBlank()) {
            try {
                val canonical = CryptoHelper.canonicalizeJson(payloadMap)
                val signature = CryptoHelper.signPayload(canonical, privKey)
                requestBody.put("payload", JSONObject(canonical))
                requestBody.put("signature", signature)
                AppLogger.d("Policy", "Signed UPDATE_POLICY payload with ECC key")
            } catch (e: Exception) {
                AppLogger.w("Policy", "Signing policy payload failed: ${e.message}")
                requestBody.put("allowedPackages", JSONArray(allowedPackages))
                requestBody.put("blockedPackages", JSONArray(blockedPackages))
                requestBody.put("nonce", nonce)
            }
        } else {
            requestBody.put("allowedPackages", JSONArray(allowedPackages))
            requestBody.put("blockedPackages", JSONArray(blockedPackages))
            requestBody.put("nonce", nonce)
        }

        val url = "$serverUrl/api/devices/$deviceId/policy"
        AppLogger.i("Policy", "Updating policy on $url for device $deviceId")

        val request = Request.Builder()
            .url(url)
            .post(requestBody.toString().toRequestBody(jsonMediaType))
            .build()

        client.newCall(request).enqueue(object : Callback {
            override fun onFailure(call: Call, e: IOException) {
                AppLogger.e("Policy", "updatePolicy network error: ${e.message}", e)
                runOnMain { onResult(false) }
            }
            override fun onResponse(call: Call, response: Response) {
                AppLogger.i("Policy", "updatePolicy response HTTP ${response.code}")
                runOnMain { onResult(response.isSuccessful) }
            }
        })
    }

    fun sendPolicyUpdate(
        deviceId: String,
        allowedPackages: List<String>,
        blockedPackages: List<String>,
        onResult: (Boolean, String?) -> Unit
    ) {
        updatePolicy(deviceId, allowedPackages, blockedPackages) { ok ->
            onResult(ok, if (ok) null else "Server rejected policy update")
        }
    }

    /**
     * Acknowledges tamper alerts for a device.
     */
    fun acknowledgeAlerts(deviceId: String, onResult: (Boolean) -> Unit = {}) {
        val url = "$serverUrl/api/devices/$deviceId/alerts/ack"
        val request = Request.Builder()
            .url(url)
            .post("{}".toRequestBody(jsonMediaType))
            .build()

        AppLogger.i("Alert", "Acknowledging alerts on $url for device $deviceId")

        client.newCall(request).enqueue(object : Callback {
            override fun onFailure(call: Call, e: IOException) {
                AppLogger.e("Alert", "acknowledgeAlerts network error: ${e.message}", e)
                runOnMain { onResult(false) }
            }
            override fun onResponse(call: Call, response: Response) {
                AppLogger.i("Alert", "acknowledgeAlerts response HTTP ${response.code}")
                runOnMain { onResult(response.isSuccessful) }
            }
        })
    }

    /**
     * Unpairs and requests complete purge of all device data from server storage.
     */
    fun disconnectAndWipeDevice(deviceId: String, onResult: (Boolean, String?) -> Unit) {
        if (serverUrl.isBlank()) {
            runOnMain { onResult(true, null) }
            return
        }
        val url = "$serverUrl/api/devices/$deviceId/disconnect"
        val token = authToken

        AppLogger.w("Net", "Requesting server-side wipe and disconnect for device $deviceId...")

        val bodyJson = JSONObject().apply {
            put("deviceId", deviceId)
            if (!token.isNullOrEmpty()) put("token", token)
        }

        val request = Request.Builder()
            .url(url)
            .apply {
                if (!token.isNullOrEmpty()) addHeader("Authorization", "Bearer $token")
            }
            .post(bodyJson.toString().toRequestBody(jsonMediaType))
            .build()

        client.newCall(request).enqueue(object : Callback {
            override fun onFailure(call: Call, e: IOException) {
                AppLogger.w("Net", "Disconnect network failure: ${e.message}")
                runOnMain { onResult(false, e.message) }
            }

            override fun onResponse(call: Call, response: Response) {
                val body = response.body?.string() ?: ""
                AppLogger.i("Net", "Disconnect response HTTP ${response.code}: $body")
                val ok = response.isSuccessful
                runOnMain { onResult(ok, if (ok) null else body) }
            }
        })
    }

    fun disconnectWebSocket(code: Int = 1000, reason: String = "Account switched") {
        try {
            webSocket?.close(code, reason)
        } catch (e: Exception) {
            AppLogger.w("WS", "Error closing WebSocket: ${e.message}")
        }
        webSocket = null
    }

    fun connectWebSocket(activeDeviceId: String? = null) {
        if (serverUrl.isBlank()) {
            AppLogger.d("WS", "Skipping controller WebSocket: serverUrl is empty")
            return
        }
        val wsUrl = serverUrl.replace("http://", "ws://").replace("https://", "wss://") + "/ws"
        val request = Request.Builder().url(wsUrl).build()

        AppLogger.d("WS", "Connecting Controller WebSocket to $wsUrl...")

        webSocket = client.newWebSocket(request, object : WebSocketListener() {
            override fun onOpen(webSocket: WebSocket, response: Response) {
                AppLogger.i("WS", "Controller WebSocket connected. Identifying...")
                val identify = JSONObject().apply {
                    put("type", "IDENTIFY")
                    put("role", "controller")
                    if (!activeDeviceId.isNullOrEmpty()) {
                        put("deviceId", activeDeviceId)
                    }
                    if (!authToken.isNullOrEmpty()) {
                        put("authToken", authToken)
                    }
                }
                webSocket.send(identify.toString())
            }

            override fun onMessage(webSocket: WebSocket, text: String) {
                try {
                    AppLogger.d("WS", "Received Controller WS message: $text")
                    val msg = JSONObject(text)
                    when (msg.optString("type")) {
                        "TAMPER_ALERT" -> {
                            val alertObj = msg.optJSONObject("alert") ?: return
                            val alert = TamperAlert(
                                id = alertObj.optString("id"),
                                timestamp = alertObj.optLong("timestamp"),
                                alertType = alertObj.optString("alertType"),
                                details = alertObj.optString("details")
                            )
                            AppLogger.w("WS", "Received TAMPER_ALERT: ${alert.alertType}")
                            runOnMain { onTamperAlertReceived?.invoke(alert) }
                        }
                        "APPS_UPDATED" -> {
                            val appsList = parseAppsPayload(msg)
                            AppLogger.i("WS", "Received APPS_UPDATED: ${appsList.size} apps")
                            runOnMain { onAppsReceived?.invoke(appsList) }
                        }
                        "DEVICE_STATE" -> {
                            val dev = msg.optJSONObject("device")
                            if (dev != null) {
                                runOnMain { onDeviceStateUpdated?.invoke(dev) }
                            }
                        }
                        "POLICY_UPDATED" -> {
                            val policyObj = msg.optJSONObject("policy")
                            if (policyObj != null) {
                                val allowArr = policyObj.optJSONArray("allowedPackages")
                                val blockArr = policyObj.optJSONArray("blockedPackages")
                                val allowSet = mutableSetOf<String>()
                                val blockSet = mutableSetOf<String>()
                                if (allowArr != null) for (i in 0 until allowArr.length()) allowSet.add(allowArr.getString(i))
                                if (blockArr != null) for (i in 0 until blockArr.length()) blockSet.add(blockArr.getString(i))
                                runOnMain { onPolicyReceived?.invoke(allowSet, blockSet) }
                            }
                        }
                        "COMMAND_LOCK" -> {
                            val lockObj = msg.optJSONObject("lockState")
                            val lAt = lockObj?.optLong("lockedAt") ?: System.currentTimeMillis()
                            val expAt = lockObj?.optLong("expiresAt") ?: (System.currentTimeMillis() + 4 * 3600 * 1000)
                            runOnMain { onLockStateReceived?.invoke(true, lAt, expAt) }
                        }
                        "COMMAND_UNLOCK" -> {
                            runOnMain { onLockStateReceived?.invoke(false, 0L, 0L) }
                        }
                        "DISCONNECTED" -> {
                            val unlinkedId = msg.optString("deviceId", activeDeviceId ?: "")
                            AppLogger.w("WS", "Received DISCONNECTED for device $unlinkedId from server")
                            runOnMain { onDeviceDisconnected?.invoke(unlinkedId) }
                        }
                    }
                } catch (e: Exception) {
                    AppLogger.e("WS", "Error parsing controller WS message: ${e.message}", e)
                }
            }

            override fun onFailure(webSocket: WebSocket, t: Throwable, response: Response?) {
                AppLogger.w("WS", "Controller WebSocket failure: ${t.message}. Reconnecting in 5s...")
                CoroutineScope(Dispatchers.IO).launch {
                    delay(5000)
                    connectWebSocket(activeDeviceId)
                }
            }

            override fun onClosed(webSocket: WebSocket, code: Int, reason: String) {
                if (code == 1000) {
                    AppLogger.d("WS", "Controller WebSocket closed normally (1000)")
                    return
                }
                AppLogger.w("WS", "Controller WebSocket closed ($code: $reason). Reconnecting...")
                CoroutineScope(Dispatchers.IO).launch {
                    delay(5000)
                    connectWebSocket(activeDeviceId)
                }
            }
        })
    }
}
