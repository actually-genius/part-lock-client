package com.partlock.client.network

import android.content.Context
import android.os.Build
import android.os.Handler
import android.os.Looper
import com.partlock.client.data.PreferencesManager
import com.partlock.client.service.FocusEnforcementService
import com.partlock.client.utils.AppLogger
import com.partlock.client.utils.CryptoHelper
import com.partlock.client.utils.ScannedApp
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
import java.util.concurrent.TimeUnit

class ApiClient(private val context: Context) {

    private val prefs = PreferencesManager(context)
    private val mainHandler = Handler(Looper.getMainLooper())
    private val client = OkHttpClient.Builder()
        .connectTimeout(10, TimeUnit.SECONDS)
        .readTimeout(15, TimeUnit.SECONDS)
        .build()

    private fun runOnMain(action: () -> Unit) {
        if (Looper.myLooper() == Looper.getMainLooper()) {
            action()
        } else {
            mainHandler.post(action)
        }
    }

    private var webSocket: WebSocket? = null
    private val jsonMediaType = "application/json; charset=utf-8".toMediaType()

    var onLockStateChanged: ((Boolean) -> Unit)? = null
    var onPolicyUpdated: (() -> Unit)? = null
    var onDeviceUnpaired: (() -> Unit)? = null

    private fun getAuthToken(): String? {
        return prefs.controllerAuthTokens.values.firstOrNull() ?: prefs.clientToken
    }

    /**
     * Tests connectivity to the server /api/health endpoint.
     */
    fun testConnection(targetUrl: String? = null, onResult: (Boolean, Long) -> Unit) {
        val base = (targetUrl ?: prefs.serverUrl).trimEnd('/')
        if (base.isBlank()) {
            runOnMain { onResult(false, 0) }
            return
        }
        val url = "$base/api/health"
        val start = System.currentTimeMillis()
        val request = Request.Builder().url(url).get().build()

        AppLogger.d("Net", "Pinging server health at $url")
        client.newCall(request).enqueue(object : Callback {
            override fun onFailure(call: Call, e: IOException) {
                AppLogger.w("Net", "Health ping failed for $url: ${e.message}")
                runOnMain { onResult(false, 0) }
            }
            override fun onResponse(call: Call, response: Response) {
                val latency = System.currentTimeMillis() - start
                val ok = response.isSuccessful
                AppLogger.i("Net", "Health ping response HTTP ${response.code} in ${latency}ms")
                runOnMain { onResult(ok, latency) }
            }
        })
    }

    /**
     * Updates server URL, persists it, and reconnects the real-time WebSocket.
     */
    fun updateServerUrl(newUrl: String) {
        val cleanUrl = newUrl.trim().trimEnd('/')
        AppLogger.i("Net", "Updating server URL from ${prefs.serverUrl} to $cleanUrl")
        prefs.serverUrl = cleanUrl
        webSocket?.close(1000, "Server URL updated")
        connectWebSocket()
    }

    /**
     * Request 6-digit pairing code from server.
     */
    fun initPairing(onResult: (Boolean, String?) -> Unit) {
        if (prefs.serverUrl.isBlank()) {
            AppLogger.w("Pairing", "initPairing aborted: serverUrl is empty")
            runOnMain { onResult(false, null) }
            return
        }
        val url = "${prefs.serverUrl}/api/pair/init"
        val (_, pubKey) = prefs.getOrCreateClientKeyPair()

        val json = JSONObject().apply {
            put("deviceId", prefs.deviceId)
            put("deviceName", "${Build.MANUFACTURER} ${Build.MODEL}")
            put("clientPublicKey", pubKey)
        }

        AppLogger.i("Pairing", "Requesting pairing code for deviceId=${prefs.deviceId} from $url")

        val request = Request.Builder()
            .url(url)
            .post(json.toString().toRequestBody(jsonMediaType))
            .build()

        client.newCall(request).enqueue(object : Callback {
            override fun onFailure(call: Call, e: IOException) {
                AppLogger.e("Pairing", "initPairing network error: ${e.message}", e)
                runOnMain { onResult(false, null) }
            }

            override fun onResponse(call: Call, response: Response) {
                try {
                    val body = response.body?.string() ?: ""
                    AppLogger.i("Pairing", "initPairing response HTTP ${response.code}: $body")

                    val obj = JSONObject(body)
                    val code = obj.optString("pairingCode")
                    val clientTok = obj.optString("clientToken")
                    if (clientTok.isNotEmpty()) {
                        prefs.clientToken = clientTok
                        AppLogger.d("Pairing", "Saved clientToken from server")
                    }

                    val ok = response.isSuccessful && code.isNotEmpty()
                    if (ok) {
                        AppLogger.i("Pairing", "Pairing PIN obtained successfully: $code")
                    } else {
                        val errMsg = obj.optString("error", "Server returned HTTP ${response.code}")
                        AppLogger.e("Pairing", "Failed to obtain pairing PIN: $errMsg")
                    }
                    runOnMain { onResult(ok, if (ok) code else null) }
                } catch (e: Exception) {
                    AppLogger.e("Pairing", "initPairing response parse error: ${e.message}", e)
                    runOnMain { onResult(false, null) }
                }
            }
        })
    }

    /**
     * Uploads scanned apps list.
     */
    fun uploadApps(apps: List<ScannedApp>, onComplete: (Boolean) -> Unit = {}) {
        if (!prefs.isPaired) {
            AppLogger.w("Apps", "uploadApps aborted: Device is not paired")
            runOnMain { onComplete(false) }
            return
        }

        val array = JSONArray()
        for (app in apps) {
            array.put(JSONObject().apply {
                put("packageName", app.packageName)
                put("label", app.label)
                put("isSystemApp", app.isSystemApp)
                put("category", app.category)
            })
        }

        val url = "${prefs.serverUrl}/api/devices/${prefs.deviceId}/apps"
        val clientToken = prefs.clientToken ?: ""
        // Use controller auth token for E2E encryption so controller can decrypt; fallback to clientToken
        val encKey = prefs.controllerAuthTokens.values.firstOrNull() ?: clientToken.ifEmpty { "PartLockSharedKey" }

        // Encrypt with AES-GCM for End-to-End privacy
        val encryptedPayload = CryptoHelper.encryptGcm(array.toString(), encKey)
        val bodyJson = JSONObject().apply {
            put("e2e", true)
            put("iv", encryptedPayload.iv)
            put("ciphertext", encryptedPayload.ciphertext)
            put("tag", encryptedPayload.tag)
        }

        val request = Request.Builder()
            .url(url)
            .addHeader("Authorization", "Bearer $clientToken")
            .addHeader("X-Client-Token", clientToken)
            .post(bodyJson.toString().toRequestBody(jsonMediaType))
            .build()

        AppLogger.d("Apps", "Uploading ${apps.size} scanned apps to $url...")

        client.newCall(request).enqueue(object : Callback {
            override fun onFailure(call: Call, e: IOException) {
                AppLogger.e("Apps", "uploadApps network failure: ${e.message}", e)
                runOnMain { onComplete(false) }
            }

            override fun onResponse(call: Call, response: Response) {
                val ok = response.isSuccessful
                val respBody = response.body?.string() ?: ""
                if (ok) {
                    AppLogger.i("Apps", "Apps uploaded successfully (${apps.size} apps). Server: $respBody")
                    // Trigger decoupled icon upload if permitted by 3-tier rules
                    try {
                        val ctx = com.partlock.client.PartLockApp.instance
                        com.partlock.client.utils.IconHelper.uploadAppIcons(ctx, prefs, apps.map { it.packageName })
                    } catch (e: Exception) {
                        AppLogger.w("Apps", "Non-fatal error initiating icon upload: ${e.message}")
                    }
                } else {
                    AppLogger.e("Apps", "uploadApps rejected by server: HTTP ${response.code} - $respBody")
                }
                runOnMain { onComplete(ok) }
            }
        })
    }

    /**
     * Dispatches instant tamper / bypass alert to Controller.
     */
    fun reportTamperAlert(alertType: String, details: String) {
        val url = "${prefs.serverUrl}/api/devices/${prefs.deviceId}/alerts"
        val token = prefs.clientToken ?: getAuthToken() ?: return

        val json = JSONObject().apply {
            put("alertType", alertType)
            put("details", details)
        }

        val request = Request.Builder()
            .url(url)
            .addHeader("Authorization", "Bearer $token")
            .addHeader("X-Client-Token", prefs.clientToken ?: "")
            .post(json.toString().toRequestBody(jsonMediaType))
            .build()

        AppLogger.w("Alert", "Reporting security tamper alert: $alertType - $details")

        client.newCall(request).enqueue(object : Callback {
            override fun onFailure(call: Call, e: IOException) {
                AppLogger.e("Alert", "Failed to report tamper alert: ${e.message}", e)
            }
            override fun onResponse(call: Call, response: Response) {
                AppLogger.i("Alert", "Tamper alert response HTTP ${response.code}")
            }
        })
    }

    /**
     * Maintains persistent WebSocket connection.
     */
    fun connectWebSocket() {
        if (prefs.serverUrl.isBlank()) {
            AppLogger.d("WS", "Skipping connectWebSocket: serverUrl is empty")
            return
        }
        val wsUrl = prefs.serverUrl.replace("http://", "ws://").replace("https://", "wss://") + "/ws"
        val token = prefs.clientToken ?: getAuthToken()
        val request = Request.Builder()
            .url(wsUrl)
            .apply {
                if (token != null) addHeader("Authorization", "Bearer $token")
                if (!prefs.clientToken.isNullOrEmpty()) addHeader("X-Client-Token", prefs.clientToken!!)
            }
            .build()

        AppLogger.d("WS", "Connecting WebSocket to $wsUrl...")

        webSocket = client.newWebSocket(request, object : WebSocketListener() {
            override fun onOpen(webSocket: WebSocket, response: Response) {
                AppLogger.i("WS", "WebSocket connected. Identifying device ${prefs.deviceId}...")
                val identify = JSONObject().apply {
                    put("type", "IDENTIFY")
                    put("role", "client")
                    put("deviceId", prefs.deviceId)
                    if (!prefs.clientToken.isNullOrEmpty()) {
                        put("clientToken", prefs.clientToken)
                    }
                }
                webSocket.send(identify.toString())
            }

            override fun onMessage(webSocket: WebSocket, text: String) {
                AppLogger.d("WS", "Received WS message: $text")
                handleIncomingMessage(text)
            }

            override fun onFailure(webSocket: WebSocket, t: Throwable, response: Response?) {
                AppLogger.w("WS", "WebSocket failure. Reconnecting in 30s: ${t.message}")
                reconnectWebSocket()
            }

            override fun onClosed(webSocket: WebSocket, code: Int, reason: String) {
                AppLogger.w("WS", "WebSocket closed ($code: $reason). Reconnecting...")
                reconnectWebSocket()
            }
        })
    }

    /**
     * Synchronizes device state via REST GET.
     */
    fun syncDeviceState(onComplete: ((Boolean) -> Unit)? = null) {
        if (prefs.serverUrl.isBlank()) {
            AppLogger.d("Sync", "syncDeviceState aborted: serverUrl is empty")
            runOnMain { onComplete?.invoke(false) }
            return
        }
        val devId = prefs.deviceId
        if (devId.isEmpty()) {
            AppLogger.w("Sync", "syncDeviceState aborted: devId is empty")
            onComplete?.invoke(false)
            return
        }
        val url = "${prefs.serverUrl}/api/devices/$devId"
        val cToken = prefs.clientToken ?: getAuthToken()
        if (cToken == null) {
            AppLogger.w("Sync", "syncDeviceState aborted: No auth/client token")
            runOnMain { onComplete?.invoke(false) }
            return
        }

        val request = Request.Builder()
            .url(url)
            .addHeader("Authorization", "Bearer $cToken")
            .addHeader("X-Client-Token", prefs.clientToken ?: "")
            .get()
            .build()

        AppLogger.d("Sync", "Syncing device state from $url...")

        client.newCall(request).enqueue(object : Callback {
            override fun onFailure(call: Call, e: IOException) {
                AppLogger.e("Sync", "syncDeviceState network error: ${e.message}", e)
                runOnMain { onComplete?.invoke(false) }
            }

            override fun onResponse(call: Call, response: Response) {
                try {
                    val body = response.body?.string() ?: ""
                    AppLogger.d("Sync", "syncDeviceState response HTTP ${response.code}: $body")

                    if (!response.isSuccessful) {
                        AppLogger.w("Sync", "syncDeviceState server returned HTTP ${response.code}")
                        if (response.code == 404 && prefs.isPaired) {
                            AppLogger.w("Sync", "Device not found on server (404)! Partner unlinked or purged data. Purging local state.")
                            wipeLocalState()
                        }
                        runOnMain { onComplete?.invoke(false) }
                        return
                    }

                    val root = JSONObject(body)
                    val dev = root.optJSONObject("device")
                    if (dev == null) {
                        AppLogger.w("Sync", "No device object in sync response")
                        runOnMain { onComplete?.invoke(false) }
                        return
                    }

                    // 1. Check pairing status
                    val isPaired = dev.optBoolean("isPaired", false)
                    prefs.isPaired = isPaired
                    if (isPaired) {
                        // Extract and persist controller public keys and auth tokens
                        val pubKeys = prefs.controllerPublicKeys.toMutableMap()
                        val authTokens = prefs.controllerAuthTokens.toMutableMap()

                        val controllersObj = dev.optJSONObject("controllers")
                        if (controllersObj != null) {
                            val keys = controllersObj.keys()
                            while (keys.hasNext()) {
                                val pubKey = keys.next()
                                pubKeys[pubKey] = pubKey
                                val cObj = controllersObj.optJSONObject(pubKey)
                                val cToken = cObj?.optString("authToken").orEmpty()
                                if (cToken.isNotEmpty()) {
                                    authTokens[pubKey] = cToken
                                }
                            }
                        }

                        // Also extract legacy dev.authToken if present
                        val legacyToken = dev.optString("authToken", "")
                        if (legacyToken.isNotEmpty()) {
                            val defaultKey = dev.optString("clientPublicKey", "controller_default")
                            if (!authTokens.containsKey(defaultKey) && authTokens.isEmpty()) {
                                authTokens[defaultKey] = legacyToken
                                pubKeys[defaultKey] = defaultKey
                            }
                        }

                        if (pubKeys.isNotEmpty()) {
                            prefs.controllerPublicKeys = pubKeys
                        }
                        if (authTokens.isNotEmpty()) {
                            prefs.controllerAuthTokens = authTokens
                        }

                        AppLogger.i("Sync", "Device confirmed paired by server: controllers=${pubKeys.size}, authTokens=${authTokens.size}")
                        runOnMain {
                            FocusEnforcementService.start(context)
                        }
                    }

                    // 2. Sync policy
                    val policy = dev.optJSONObject("policy")
                    if (policy != null) {
                        val allowArr = policy.optJSONArray("allowedPackages")
                        if (allowArr != null) {
                            val set = mutableSetOf<String>()
                            for (i in 0 until allowArr.length()) set.add(allowArr.getString(i))
                            prefs.allowedPackages = set
                        }
                        val blockArr = policy.optJSONArray("blockedPackages")
                        if (blockArr != null) {
                            val set = mutableSetOf<String>()
                            for (i in 0 until blockArr.length()) set.add(blockArr.getString(i))
                            prefs.blockedPackages = set
                        }
                        AppLogger.i("Sync", "Policy synced: ${prefs.allowedPackages.size} allowed, ${prefs.blockedPackages.size} blocked")
                        runOnMain { onPolicyUpdated?.invoke() }
                    }

                    // 3. Sync lock state
                    val lockObj = dev.optJSONObject("lockState")
                    if (lockObj != null) {
                        val serverLocked = lockObj.optBoolean("isLocked", false)
                        val expiresAt = lockObj.optLong("expiresAt", 0L)
                        val nonce = lockObj.optString("sessionNonce", "")

                        if (serverLocked && (!prefs.isLocked || prefs.expiresAt != expiresAt)) {
                            AppLogger.i("Lock", "Server lock active! Locking device until $expiresAt (nonce=$nonce)")
                            prefs.setLocked(expiresAt, nonce)
                            runOnMain { onLockStateChanged?.invoke(true) }
                        } else if (!serverLocked && prefs.isLocked) {
                            AppLogger.i("Lock", "Server lock cleared! Unlocking device.")
                            prefs.setUnlocked()
                            runOnMain { onLockStateChanged?.invoke(false) }
                        }
                    }

                    runOnMain { onComplete?.invoke(true) }
                } catch (e: Exception) {
                    AppLogger.e("Sync", "Error parsing sync response: ${e.message}", e)
                    runOnMain { onComplete?.invoke(false) }
                }
            }
        })
    }

    private fun reconnectWebSocket() {
        CoroutineScope(Dispatchers.IO).launch {
            delay(30000)
            connectWebSocket()
        }
    }

    /**
     * Handles incoming commands.
     */
    private fun handleIncomingMessage(rawJson: String) {
        try {
            val msg = JSONObject(rawJson)
            val type = msg.optString("type")
            AppLogger.d("WS", "Handling incoming WS command: $type")

            when (type) {
                "PAIRING_SUCCESS" -> {
                    val controllerPubKey = msg.optString("controllerPublicKey")
                    val controllerToken = msg.optString("controllerAuthToken")

                    prefs.isPaired = true
                    if (controllerPubKey.isNotEmpty()) {
                        val map = prefs.controllerPublicKeys.toMutableMap()
                        map[controllerPubKey] = controllerPubKey
                        prefs.controllerPublicKeys = map
                    }
                    if (controllerToken.isNotEmpty()) {
                        val tokenMap = prefs.controllerAuthTokens.toMutableMap()
                        tokenMap[controllerPubKey] = controllerToken
                        prefs.controllerAuthTokens = tokenMap
                    }

                    AppLogger.i("Pairing", "Pairing confirmed via WebSocket! Key: $controllerPubKey")
                    runOnMain {
                        FocusEnforcementService.start(context)
                    }
                }

                "COMMAND_LOCK" -> {
                    val params = msg.optJSONObject("params") ?: msg.optJSONObject("signedPayload")?.optJSONObject("params")
                    val expiresAt = params?.optLong("expiresAt") ?: (System.currentTimeMillis() + 4 * 3600 * 1000)
                    val nonce = msg.optString("nonce").ifEmpty {
                        msg.optJSONObject("signedPayload")?.optString("nonce") ?: ""
                    }

                    prefs.setLocked(expiresAt, nonce)

                    if (params?.has("allowedPackages") == true) {
                        val arr = params.getJSONArray("allowedPackages")
                        val set = mutableSetOf<String>()
                        for (i in 0 until arr.length()) set.add(arr.getString(i))
                        prefs.allowedPackages = set
                    }
                    if (params?.has("blockedPackages") == true) {
                        val arr = params.getJSONArray("blockedPackages")
                        val set = mutableSetOf<String>()
                        for (i in 0 until arr.length()) set.add(arr.getString(i))
                        prefs.blockedPackages = set
                    }

                    AppLogger.i("Lock", "Device locked by controller until $expiresAt")
                    runOnMain { onLockStateChanged?.invoke(true) }
                }

                "COMMAND_UNLOCK" -> {
                    prefs.setUnlocked()
                    AppLogger.i("Lock", "Device unlocked by controller")
                    runOnMain { onLockStateChanged?.invoke(false) }
                }

                "POLICY_UPDATED" -> {
                    val policy = msg.optJSONObject("policy") ?: msg.optJSONObject("signedPayload")?.optJSONObject("params")
                    if (policy != null) {
                        val allowArr = policy.optJSONArray("allowedPackages")
                        if (allowArr != null) {
                            val set = mutableSetOf<String>()
                            for (i in 0 until allowArr.length()) set.add(allowArr.getString(i))
                            prefs.allowedPackages = set
                        }
                        val blockArr = policy.optJSONArray("blockedPackages")
                        if (blockArr != null) {
                            val set = mutableSetOf<String>()
                            for (i in 0 until blockArr.length()) set.add(blockArr.getString(i))
                            prefs.blockedPackages = set
                        }
                    }
                    AppLogger.i("Sync", "Policy updated from WebSocket event")
                    runOnMain { onPolicyUpdated?.invoke() }
                }

                "DISCONNECTED" -> {
                    AppLogger.w("WS", "Server signaled DISCONNECTED: purging all local state")
                    wipeLocalState()
                }
            }
        } catch (e: Exception) {
            AppLogger.e("WS", "Error handling WS message: ${e.message}", e)
        }
    }

    /**
     * Disconnects from server, requests complete purge of all device data from server storage,
     * and wipes local pairing state, lock state, and keys.
     */
    fun disconnectAndWipe(onResult: (Boolean, String?) -> Unit) {
        val devId = prefs.deviceId
        val url = "${prefs.serverUrl}/api/devices/$devId/disconnect"
        val token = prefs.clientToken ?: getAuthToken()

        AppLogger.w("Net", "Requesting server-side wipe and disconnect for device $devId...")

        val bodyJson = JSONObject().apply {
            put("deviceId", devId)
            if (token != null) put("token", token)
        }

        val request = Request.Builder()
            .url(url)
            .apply {
                if (token != null) addHeader("Authorization", "Bearer $token")
                if (!prefs.clientToken.isNullOrEmpty()) addHeader("X-Client-Token", prefs.clientToken!!)
            }
            .post(bodyJson.toString().toRequestBody(jsonMediaType))
            .build()

        client.newCall(request).enqueue(object : Callback {
            override fun onFailure(call: Call, e: IOException) {
                AppLogger.w("Net", "Disconnect request network failure: ${e.message}. Forcing local wipe.")
                wipeLocalState()
                runOnMain { onResult(true, "Disconnected locally (server unreachable: ${e.message})") }
            }

            override fun onResponse(call: Call, response: Response) {
                val body = response.body?.string() ?: ""
                AppLogger.i("Net", "Server wipe response HTTP ${response.code}: $body")
                wipeLocalState()
                runOnMain { onResult(true, null) }
            }
        })
    }

    private fun wipeLocalState() {
        try {
            webSocket?.close(1000, "Device disconnected")
        } catch (e: Exception) {
            AppLogger.w("WS", "Error closing WebSocket: ${e.message}")
        }
        webSocket = null
        prefs.clearPairing()
        prefs.setUnlocked()
        prefs.clientToken = null
        // Reset device ID so future pairings have a clean new identity
        prefs.deviceId = "dev_" + java.util.UUID.randomUUID().toString().substring(0, 8)
        AppLogger.i("Net", "Local pairing & lock state cleared completely. New deviceId=${prefs.deviceId}")
        runOnMain {
            FocusEnforcementService.stop(context)
            onLockStateChanged?.invoke(false)
            onPolicyUpdated?.invoke()
            onDeviceUnpaired?.invoke()
        }
    }
}
