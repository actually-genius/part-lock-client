package com.partlock.unified.sub.network

import android.content.Context
import android.os.Handler
import android.os.Looper
import com.google.gson.JsonArray
import com.google.gson.JsonObject
import com.partlock.unified.bridge.NativeLoader
import com.partlock.unified.bridge.NativeUnifiedBridge
import com.partlock.unified.profile.Profile
import com.partlock.unified.profile.ProfileManager
import com.partlock.unified.profile.ProfileRole
import com.partlock.unified.sub.data.SubPreferences
import com.partlock.unified.sub.service.FocusEnforcementService
import com.partlock.unified.utils.AppLogger
import com.partlock.unified.utils.CryptoHelper
import com.partlock.unified.utils.IconHelper
import com.partlock.unified.utils.ScannedApp
import kotlinx.coroutines.*
import okhttp3.*
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit

class SubApiClient private constructor(private val context: Context) {

    private val profileManager = ProfileManager.getInstance(context)
    private val mainHandler = Handler(Looper.getMainLooper())
    private val client = OkHttpClient.Builder()
        .connectTimeout(10, TimeUnit.SECONDS)
        .readTimeout(15, TimeUnit.SECONDS)
        .build()

    private val jsonMediaType = "application/json; charset=utf-8".toMediaType()
    private val activeWebSockets = ConcurrentHashMap<String, WebSocket>()
    private val reconnectJobs = ConcurrentHashMap<String, Job>()
    private val scope = CoroutineScope(Dispatchers.IO + SupervisorJob())

    var onLockStateChanged: ((profileId: String, isLocked: Boolean) -> Unit)? = null
    var onPolicyUpdated: ((profileId: String) -> Unit)? = null
    var onPairingConfirmed: ((profileId: String) -> Unit)? = null

    companion object {
        private const val TAG = "SubApiClient"

        @Volatile
        private var instance: SubApiClient? = null

        fun getInstance(context: Context): SubApiClient {
            return instance ?: synchronized(this) {
                instance ?: SubApiClient(context.applicationContext).also { instance = it }
            }
        }

        fun normalizeUrl(url: String): String {
            val trimmed = url.trim().trimEnd('/')
            return if (!trimmed.startsWith("http://") && !trimmed.startsWith("https://")) {
                "http://$trimmed"
            } else {
                trimmed
            }
        }
    }

    private fun runOnMain(action: () -> Unit) {
        if (Looper.myLooper() == Looper.getMainLooper()) {
            action()
        } else {
            mainHandler.post(action)
        }
    }

    /**
     * Polls/syncs device state for a Sub profile from /api/devices/:deviceId.
     * Uses native Rust bridge if available, with direct HTTP fallback.
     */
    fun syncDeviceState(profile: Profile, onComplete: ((Boolean) -> Unit)? = null) {
        val serverUrl = normalizeUrl(profile.serverUrl)
        if (serverUrl.isBlank()) {
            onComplete?.invoke(false)
            return
        }

        val subPrefs = SubPreferences(context, profile.id)
        val deviceId = subPrefs.deviceId
        val clientToken = subPrefs.clientToken ?: profile.authToken ?: ""

        if (clientToken.isBlank()) {
            AppLogger.d(TAG, "syncDeviceState aborted for ${profile.name}: clientToken is missing")
            onComplete?.invoke(false)
            return
        }

        scope.launch {
            var rawJson: String? = null

            // 1. Try Native Rust bridge
            if (NativeLoader.isNativeLoaded) {
                try {
                    val resp = NativeUnifiedBridge.nativeSubSyncDeviceState(serverUrl, deviceId, clientToken)
                    if (resp != "null" && !resp.startsWith("{\"error\":")) {
                        rawJson = resp
                    }
                } catch (_: Throwable) {
                    // Fall through to HTTP
                }
            }

            // 2. Direct HTTP GET fallback
            if (rawJson == null) {
                try {
                    val endpoint = "$serverUrl/api/devices/$deviceId"
                    val conn = (URL(endpoint).openConnection() as HttpURLConnection).apply {
                        connectTimeout = 6000
                        readTimeout = 6000
                        requestMethod = "GET"
                        setRequestProperty("Authorization", "Bearer $clientToken")
                        setRequestProperty("X-Client-Token", clientToken)
                        setRequestProperty("Accept", "application/json")
                    }

                    val code = conn.responseCode
                    if (code in 200..299) {
                        rawJson = conn.inputStream.bufferedReader().use { it.readText() }
                    } else if (code == 404) {
                        AppLogger.w(TAG, "Device $deviceId not found on server (404)")
                        if (profile.isPaired) {
                            runOnMain {
                                profile.isPaired = false
                                profile.pairedDeviceId = null
                                profileManager.updateProfile(profile)
                                subPrefs.setUnlocked()
                                onLockStateChanged?.invoke(profile.id, false)
                            }
                        }
                        conn.disconnect()
                        withContext(Dispatchers.Main) { onComplete?.invoke(false) }
                        return@launch
                    }
                    conn.disconnect()
                } catch (e: Exception) {
                    AppLogger.w(TAG, "HTTP sync failed for ${profile.name}: ${e.message}")
                }
            }

            if (rawJson.isNullOrBlank()) {
                withContext(Dispatchers.Main) { onComplete?.invoke(false) }
                return@launch
            }

            try {
                val root = JSONObject(rawJson)
                val dev = root.optJSONObject("device") ?: root
                var profileUpdated = false

                // 1. Check pairing status
                val isPaired = dev.optBoolean("isPaired", false)
                if (isPaired && !profile.isPaired) {
                    profile.isPaired = true
                    profileUpdated = true
                    AppLogger.i(TAG, "Device ${profile.name} confirmed paired by server!")
                    runOnMain {
                        onPairingConfirmed?.invoke(profile.id)
                    }
                }

                // Extract controller public key and auth token
                val controllersObj = dev.optJSONObject("controllers")
                var extractedControllerToken: String? = null
                var extractedControllerKey: String? = null

                if (controllersObj != null) {
                    val keys = controllersObj.keys()
                    while (keys.hasNext()) {
                        val key = keys.next()
                        extractedControllerKey = key
                        val cObj = controllersObj.optJSONObject(key)
                        val tok = cObj?.optString("authToken", "") ?: ""
                        if (tok.isNotBlank()) {
                            extractedControllerToken = tok
                            break
                        }
                    }
                }

                if (extractedControllerToken.isNullOrBlank()) {
                    val legacyToken = dev.optString("authToken", "")
                    if (legacyToken.isNotBlank()) {
                        extractedControllerToken = legacyToken
                    }
                }

                if (!extractedControllerToken.isNullOrBlank()) {
                    subPrefs.controllerAuthToken = extractedControllerToken
                    if (profile.partnerPublicKey.isNullOrBlank() && !extractedControllerKey.isNullOrBlank()) {
                        profile.partnerPublicKey = extractedControllerKey
                        profileUpdated = true
                    }
                }

                val devName = dev.optString("deviceName", "")
                if (devName.isNotBlank() && profile.pairedDeviceName.isNullOrBlank()) {
                    profile.pairedDeviceName = devName
                    profileUpdated = true
                }

                if (profileUpdated) {
                    profileManager.updateProfile(profile)
                }

                // 2. Sync policy
                val policy = dev.optJSONObject("policy")
                if (policy != null) {
                    var policyChanged = false
                    val allowArr = policy.optJSONArray("allowedPackages") ?: policy.optJSONArray("allowed_packages")
                    if (allowArr != null) {
                        val set = mutableSetOf<String>()
                        for (i in 0 until allowArr.length()) set.add(allowArr.getString(i))
                        if (set != subPrefs.allowedPackages) {
                            subPrefs.allowedPackages = set
                            policyChanged = true
                        }
                    }
                    val blockArr = policy.optJSONArray("blockedPackages") ?: policy.optJSONArray("blocked_packages")
                    if (blockArr != null) {
                        val set = mutableSetOf<String>()
                        for (i in 0 until blockArr.length()) set.add(blockArr.getString(i))
                        if (set != subPrefs.blockedPackages) {
                            subPrefs.blockedPackages = set
                            policyChanged = true
                        }
                    }
                    if (policyChanged) {
                        runOnMain { onPolicyUpdated?.invoke(profile.id) }
                    }
                }

                // 3. Sync lock state
                val lockObj = dev.optJSONObject("lockState") ?: dev.optJSONObject("lock_state")
                if (lockObj != null) {
                    val serverLocked = lockObj.optBoolean("isLocked", lockObj.optBoolean("locked", false))
                    val expiresAt = lockObj.optLong("expiresAt", lockObj.optLong("expires_at", lockObj.optLong("lockExpiresAt", 0L)))
                    val nonce = if (lockObj.has("sessionNonce") && !lockObj.isNull("sessionNonce")) {
                        lockObj.optString("sessionNonce", "")
                    } else if (lockObj.has("session_nonce") && !lockObj.isNull("session_nonce")) {
                        lockObj.optString("session_nonce", "")
                    } else ""
                    val rawMode = sequenceOf("mode", "lockdownMode", "lockdown_mode")
                        .mapNotNull { key -> if (lockObj.has(key) && !lockObj.isNull(key)) lockObj.optString(key, "").takeIf { it.isNotBlank() } else null }
                        .firstOrNull() ?: profile.lockdownMode
                    val normalizedMode = if (rawMode.contains("FULL", ignoreCase = true)) {
                        SubPreferences.LOCKDOWN_MODE_FULL
                    } else {
                        SubPreferences.LOCKDOWN_MODE_APPS
                    }
                    val now = System.currentTimeMillis()

                    if (serverLocked && expiresAt > now) {
                        val effectiveExpiry = expiresAt.coerceAtMost(now + SubPreferences.MAX_LOCK_DURATION_MS)
                        val nonceChanged = nonce.isNotBlank() && subPrefs.sessionNonce != nonce
                        val modeChanged = subPrefs.lockdownMode != normalizedMode
                        val expiryChanged = kotlin.math.abs(subPrefs.expiresAt - effectiveExpiry) > 10_000L
                        val shouldUpdateLock = !subPrefs.isLocked || modeChanged || nonceChanged ||
                            (nonce.isBlank() && expiryChanged)
                        if (shouldUpdateLock) {
                            AppLogger.i(TAG, "Server lock active! Locking Sub device ${profile.name} until $expiresAt (mode=$normalizedMode)")
                            subPrefs.setLocked(expiresAt, nonce, normalizedMode)
                            runOnMain {
                                onLockStateChanged?.invoke(profile.id, true)
                                FocusEnforcementService.start(context)
                            }
                        }
                    } else if (!serverLocked && subPrefs.isLocked) {
                        AppLogger.i(TAG, "Server lock cleared! Unlocking Sub device ${profile.name}")
                        subPrefs.setUnlocked()
                        runOnMain { onLockStateChanged?.invoke(profile.id, false) }
                    }
                }

                withContext(Dispatchers.Main) { onComplete?.invoke(true) }
            } catch (e: Exception) {
                AppLogger.e(TAG, "Error parsing sync response: ${e.message}", e)
                withContext(Dispatchers.Main) { onComplete?.invoke(false) }
            }
        }
    }

    /**
     * Connects persistent WebSocket for real-time lock commands and policy updates.
     */
    fun connectWebSocket(profile: Profile) {
        val serverUrl = normalizeUrl(profile.serverUrl)
        if (serverUrl.isBlank()) return

        val subPrefs = SubPreferences(context, profile.id)
        val deviceId = subPrefs.deviceId
        val clientToken = subPrefs.clientToken ?: profile.authToken ?: ""

        val existing = activeWebSockets[profile.id]
        if (existing != null) {
            return
        }

        val wsUrl = serverUrl.replace("http://", "ws://").replace("https://", "wss://") + "/ws"
        val request = Request.Builder()
            .url(wsUrl)
            .apply {
                if (clientToken.isNotBlank()) {
                    addHeader("Authorization", "Bearer $clientToken")
                    addHeader("X-Client-Token", clientToken)
                }
            }
            .build()

        AppLogger.i(TAG, "Connecting Sub WebSocket to $wsUrl for profile ${profile.name}...")

        val ws = client.newWebSocket(request, object : WebSocketListener() {
            override fun onOpen(webSocket: WebSocket, response: Response) {
                AppLogger.i(TAG, "Sub WebSocket connected for ${profile.name}. Sending IDENTIFY...")
                activeWebSockets[profile.id] = webSocket

                val identify = JSONObject().apply {
                    put("type", "IDENTIFY")
                    put("role", "client")
                    put("deviceId", deviceId)
                    if (clientToken.isNotBlank()) {
                        put("clientToken", clientToken)
                    }
                }
                webSocket.send(identify.toString())
            }

            override fun onMessage(webSocket: WebSocket, text: String) {
                AppLogger.d(TAG, "Sub WebSocket received for ${profile.name}: $text")
                handleIncomingMessage(profile, subPrefs, text)
            }

            override fun onFailure(webSocket: WebSocket, t: Throwable, response: Response?) {
                AppLogger.w(TAG, "Sub WebSocket failure for ${profile.name}: ${t.message}. Reconnecting in 10s...")
                activeWebSockets.remove(profile.id)
                scheduleReconnect(profile)
            }

            override fun onClosed(webSocket: WebSocket, code: Int, reason: String) {
                AppLogger.w(TAG, "Sub WebSocket closed for ${profile.name}: $code - $reason")
                activeWebSockets.remove(profile.id)
                scheduleReconnect(profile)
            }
        })

        activeWebSockets[profile.id] = ws
    }

    private fun scheduleReconnect(profile: Profile) {
        reconnectJobs[profile.id]?.cancel()
        reconnectJobs[profile.id] = scope.launch {
            delay(10000)
            if (profileManager.getAllProfiles().any { it.id == profile.id && it.role == ProfileRole.SUB }) {
                connectWebSocket(profile)
            }
        }
    }

    fun disconnectWebSocket(profileId: String) {
        reconnectJobs.remove(profileId)?.cancel()
        activeWebSockets.remove(profileId)?.close(1000, "Profile removed or stopped")
    }

    private fun handleIncomingMessage(profile: Profile, subPrefs: SubPreferences, rawJson: String) {
        try {
            val msg = JSONObject(rawJson)
            val type = msg.optString("type")

            when (type) {
                "PAIRING_SUCCESS" -> {
                    val controllerPubKey = msg.optString("controllerPublicKey")
                    val controllerToken = msg.optString("controllerAuthToken")

                    if (controllerToken.isNotBlank()) {
                        subPrefs.controllerAuthToken = controllerToken
                    }
                    if (controllerPubKey.isNotBlank()) {
                        subPrefs.controllerPublicKey = controllerPubKey
                        profile.partnerPublicKey = controllerPubKey
                    }
                    profile.isPaired = true
                    profileManager.updateProfile(profile)

                    AppLogger.i(TAG, "Pairing confirmed via WebSocket for ${profile.name}!")
                    runOnMain {
                        onPairingConfirmed?.invoke(profile.id)
                        FocusEnforcementService.start(context)
                    }
                }

                "COMMAND_LOCK" -> {
                    val params = msg.optJSONObject("params")
                        ?: msg.optJSONObject("signedPayload")?.optJSONObject("params")
                        ?: msg.optJSONObject("lockState")

                    val rawExpires = params?.optLong("expiresAt", 0L)
                        ?: msg.optJSONObject("lockState")?.optLong("expiresAt", 0L)
                        ?: 0L
                    val durationMs = params?.optLong("durationMs", 0L)
                        ?: msg.optJSONObject("lockState")?.optLong("durationMs", 0L)
                        ?: 0L

                    val expiresAt = when {
                        rawExpires > System.currentTimeMillis() -> rawExpires
                        durationMs > 0L -> System.currentTimeMillis() + durationMs
                        else -> System.currentTimeMillis() + 60 * 60 * 1000L
                    }

                    val nonce = msg.optString("nonce").ifEmpty {
                        msg.optJSONObject("signedPayload")?.optString("nonce")
                            ?: msg.optJSONObject("lockState")?.optString("sessionNonce")
                            ?: "ws_${System.currentTimeMillis()}"
                    }
                    val mode = params?.optString("mode", params.optString("lockdownMode", ""))?.takeIf { it.isNotBlank() }
                        ?: msg.optJSONObject("lockState")?.optString("mode", "")?.takeIf { it.isNotBlank() }
                        ?: profile.lockdownMode

                    subPrefs.setLocked(expiresAt, nonce, mode)

                    val serverPolicy = msg.optJSONObject("policy")
                    val allowArr = serverPolicy?.optJSONArray("allowedPackages")
                        ?: params?.optJSONArray("allowedPackages")
                    if (allowArr != null) {
                        val set = mutableSetOf<String>()
                        for (i in 0 until allowArr.length()) set.add(allowArr.getString(i))
                        subPrefs.allowedPackages = set
                    }

                    val blockArr = serverPolicy?.optJSONArray("blockedPackages")
                        ?: params?.optJSONArray("blockedPackages")
                    if (blockArr != null) {
                        val set = mutableSetOf<String>()
                        for (i in 0 until blockArr.length()) set.add(blockArr.getString(i))
                        subPrefs.blockedPackages = set
                    }

                    AppLogger.i(TAG, "COMMAND_LOCK enforced for ${profile.name} until $expiresAt (mode=$mode, blockedCount=${subPrefs.blockedPackages.size})")
                    runOnMain {
                        onLockStateChanged?.invoke(profile.id, true)
                        FocusEnforcementService.start(context)
                    }
                }

                "COMMAND_UNLOCK" -> {
                    subPrefs.setUnlocked()
                    AppLogger.i(TAG, "COMMAND_UNLOCK received for ${profile.name}!")
                    runOnMain { onLockStateChanged?.invoke(profile.id, false) }
                }

                "POLICY_UPDATED" -> {
                    val policy = msg.optJSONObject("policy")
                        ?: msg.optJSONObject("signedPayload")?.optJSONObject("params")
                    if (policy != null) {
                        val allowArr = policy.optJSONArray("allowedPackages")
                        if (allowArr != null) {
                            val set = mutableSetOf<String>()
                            for (i in 0 until allowArr.length()) set.add(allowArr.getString(i))
                            if (set.isNotEmpty()) subPrefs.allowedPackages = set
                        }
                        val blockArr = policy.optJSONArray("blockedPackages")
                        if (blockArr != null) {
                            val set = mutableSetOf<String>()
                            for (i in 0 until blockArr.length()) set.add(blockArr.getString(i))
                            subPrefs.blockedPackages = set
                        }
                    }
                    runOnMain { onPolicyUpdated?.invoke(profile.id) }
                }
            }
        } catch (e: Exception) {
            AppLogger.e(TAG, "Error handling WebSocket message: ${e.message}", e)
        }
    }

    /**
     * Uploads scanned apps list to server.
     * Encrypts with controllerAuthToken for E2E privacy, authenticated with clientToken.
     * Automatically falls back to direct HTTP POST if native bridge is unavailable.
     */
    suspend fun uploadAppInventory(
        profile: Profile,
        apps: List<ScannedApp>
    ): Boolean = withContext(Dispatchers.IO) {
        val serverUrl = normalizeUrl(profile.serverUrl)
        if (serverUrl.isBlank()) return@withContext false

        val subPrefs = SubPreferences(context, profile.id)
        val deviceId = subPrefs.deviceId
        val clientToken = subPrefs.clientToken ?: profile.authToken ?: ""
        // Use controllerAuthToken for encryption so Dom can decrypt; fallback to clientToken or default
        val encKey = subPrefs.controllerAuthToken ?: profile.authToken ?: "PartLockSharedKey"

        val array = JsonArray()
        for (app in apps) {
            val obj = JsonObject()
            obj.addProperty("packageName", app.packageName)
            obj.addProperty("label", app.label)
            obj.addProperty("isSystemApp", app.isSystemApp)
            obj.addProperty("category", app.category)
            array.add(obj)
        }
        val appsJson = array.toString()

        // Encrypt payload via CryptoHelper (Native AES-GCM with Java fallback)
        val encryptedPayload = CryptoHelper.encryptGcm(appsJson, encKey)
        val payloadObj = JSONObject().apply {
            put("e2e", true)
            put("iv", encryptedPayload.iv)
            put("ciphertext", encryptedPayload.ciphertext)
            put("tag", encryptedPayload.tag)
        }
        val payloadStr = payloadObj.toString()

        // 1. Try Native Upload
        if (NativeLoader.isNativeLoaded && clientToken.isNotBlank()) {
            try {
                val ok = NativeUnifiedBridge.nativeSubUploadAppInventory(
                    serverUrl,
                    deviceId,
                    clientToken,
                    payloadStr
                )
                if (ok) {
                    AppLogger.i(TAG, "Uploaded ${apps.size} apps via Rust native for ${profile.name}")
                    return@withContext true
                }
            } catch (e: Throwable) {
                AppLogger.w(TAG, "Native app upload failed: ${e.message}, attempting HTTP...")
            }
        }

        // 2. Direct HTTP Fallback
        try {
            val endpoint = "$serverUrl/api/devices/$deviceId/apps"
            val conn = (URL(endpoint).openConnection() as HttpURLConnection).apply {
                connectTimeout = 10000
                readTimeout = 15000
                requestMethod = "POST"
                doOutput = true
                setRequestProperty("Content-Type", "application/json")
                if (clientToken.isNotBlank()) {
                    setRequestProperty("Authorization", "Bearer $clientToken")
                    setRequestProperty("X-Client-Token", clientToken)
                }
            }

            conn.outputStream.use { it.write(payloadStr.toByteArray(Charsets.UTF_8)) }
            val code = conn.responseCode
            val resp = if (code in 200..299) {
                conn.inputStream.bufferedReader().use { it.readText() }
            } else {
                conn.errorStream?.bufferedReader()?.use { it.readText() } ?: ""
            }
            conn.disconnect()

            val success = code in 200..299
            if (success) {
                AppLogger.i(TAG, "Uploaded ${apps.size} apps via HTTP for ${profile.name}. Server: $resp")
            } else {
                AppLogger.e(TAG, "HTTP upload rejected: HTTP $code - $resp")
            }
            return@withContext success
        } catch (e: Exception) {
            AppLogger.e(TAG, "HTTP app upload error for ${profile.name}: ${e.message}", e)
            return@withContext false
        }
    }
}
