package com.partlock.client.data

import android.content.Context
import android.content.SharedPreferences
import java.util.UUID

class PreferencesManager(private val prefs: SharedPreferences) {

    constructor(context: Context) : this(
        context.getSharedPreferences("partlock_client_prefs", Context.MODE_PRIVATE)
    )

    companion object {
        private const val KEY_DEVICE_ID = "device_id"
        private const val KEY_SERVER_URL = "server_url"
        private const val KEY_IS_PAIRED = "is_paired"
        private const val KEY_CLIENT_PRIV_KEY = "client_priv_key"
        private const val KEY_CLIENT_PUB_KEY = "client_pub_key"
        private const val KEY_CLIENT_TOKEN = "client_token"
        private const val KEY_CONTROLLER_PUB_KEYS = "controller_pub_keys" // Changed from KEY_CONTROLLER_PUB_KEY
        private const val KEY_CONTROLLER_AUTH_TOKENS = "controller_auth_tokens"
        private const val KEY_IS_LOCKED = "is_locked"
        private const val KEY_LOCKED_AT = "locked_at"
        private const val KEY_EXPIRES_AT = "expires_at"
        private const val KEY_ALLOWED_PACKAGES = "allowed_packages"
        private const val KEY_BLOCKED_PACKAGES = "blocked_packages"
        private const val KEY_SESSION_NONCE = "session_nonce"
        const val KEY_SELECTED_THEME = "selected_theme"
        const val KEY_AUTO_SYNC_ENABLED = "auto_sync_enabled"
        const val KEY_LAST_SYNCED_APPS_HASH = "last_synced_apps_hash"
        const val KEY_LAST_SYNC_TIMESTAMP = "last_sync_timestamp"
        const val KEY_SYNC_FREQUENCY_MINUTES = "sync_frequency_minutes"
        const val KEY_LOCKDOWN_MODE = "lockdown_mode"
        const val LOCKDOWN_MODE_APPS = "APPS_LOCKDOWN"
        const val LOCKDOWN_MODE_FULL = "FULL_LOCKDOWN"
        const val KEY_DISABLE_VPN_ON_LOCKDOWN = "disable_vpn_on_lockdown"
        const val KEY_UPLOAD_APP_ICONS = "upload_app_icons"

        // Maximum lock duration: 3 Days (72 Hours)
        const val MAX_LOCK_DURATION_MS = 3L * 24 * 60 * 60 * 1000
    }

    var deviceId: String
        get() {
            var id = prefs.getString(KEY_DEVICE_ID, null)
            if (id == null) {
                id = "dev_" + UUID.randomUUID().toString().substring(0, 8)
                prefs.edit().putString(KEY_DEVICE_ID, id).apply()
            }
            return id
        }
        set(value) = prefs.edit().putString(KEY_DEVICE_ID, value).apply()

    var serverUrl: String
        get() = prefs.getString(KEY_SERVER_URL, "") ?: ""
        set(value) = prefs.edit().putString(KEY_SERVER_URL, value.trim().trimEnd('/')).apply()

    var selectedTheme: String
        get() = prefs.getString(KEY_SELECTED_THEME, "DARK_PURPLE") ?: "DARK_PURPLE"
        set(value) = prefs.edit().putString(KEY_SELECTED_THEME, value).apply()

    var isPaired: Boolean
        get() = prefs.getBoolean(KEY_IS_PAIRED, false)
        set(value) = prefs.edit().putBoolean(KEY_IS_PAIRED, value).apply()

    var autoSyncEnabled: Boolean
        get() = prefs.getBoolean(KEY_AUTO_SYNC_ENABLED, true)
        set(value) = prefs.edit().putBoolean(KEY_AUTO_SYNC_ENABLED, value).apply()

    var lastSyncedAppsHash: String?
        get() = prefs.getString(KEY_LAST_SYNCED_APPS_HASH, null)
        set(value) = prefs.edit().putString(KEY_LAST_SYNCED_APPS_HASH, value).apply()

    var lastSyncTimestamp: Long
        get() = prefs.getLong(KEY_LAST_SYNC_TIMESTAMP, 0L)
        set(value) = prefs.edit().putLong(KEY_LAST_SYNC_TIMESTAMP, value).apply()

    var syncFrequencyMinutes: Int
        get() = prefs.getInt(KEY_SYNC_FREQUENCY_MINUTES, 15)
        set(value) = prefs.edit().putInt(KEY_SYNC_FREQUENCY_MINUTES, value).apply()

    var clientPrivateKey: String?
        get() = prefs.getString(KEY_CLIENT_PRIV_KEY, null)
        set(value) = prefs.edit().putString(KEY_CLIENT_PRIV_KEY, value).apply()

    var clientPublicKey: String?
        get() = prefs.getString(KEY_CLIENT_PUB_KEY, null)
        set(value) = prefs.edit().putString(KEY_CLIENT_PUB_KEY, value).apply()

    var clientToken: String?
        get() = prefs.getString(KEY_CLIENT_TOKEN, null)
        set(value) = prefs.edit().putString(KEY_CLIENT_TOKEN, value).apply()

    fun getOrCreateClientKeyPair(): Pair<String, String> {
        val priv = clientPrivateKey
        val pub = clientPublicKey
        if (!priv.isNullOrEmpty() && !pub.isNullOrEmpty()) {
            return Pair(priv, pub)
        }
        val keyGen = java.security.KeyPairGenerator.getInstance("EC")
        val ecSpec = java.security.spec.ECGenParameterSpec("secp256r1")
        keyGen.initialize(ecSpec, java.security.SecureRandom())
        val pair = keyGen.generateKeyPair()

        val privBase64 = java.util.Base64.getEncoder().encodeToString(pair.private.encoded)
        val pubBase64 = java.util.Base64.getEncoder().encodeToString(pair.public.encoded)

        clientPrivateKey = privBase64
        clientPublicKey = pubBase64
        return Pair(privBase64, pubBase64)
    }

    var controllerPublicKeys: Map<String, String>
        get() {
            val json = prefs.getString(KEY_CONTROLLER_PUB_KEYS, "{}") ?: "{}"
            val obj = org.json.JSONObject(json)
            val map = mutableMapOf<String, String>()
            obj.keys().forEach { key ->
                map[key] = obj.getString(key)
            }
            return map
        }
        set(value) {
            val obj = org.json.JSONObject()
            value.forEach { (k, v) -> obj.put(k, v) }
            prefs.edit().putString(KEY_CONTROLLER_PUB_KEYS, obj.toString()).apply()
        }

    var controllerAuthTokens: Map<String, String>
        get() {
            val json = prefs.getString(KEY_CONTROLLER_AUTH_TOKENS, "{}") ?: "{}"
            val obj = org.json.JSONObject(json)
            val map = mutableMapOf<String, String>()
            obj.keys().forEach { key ->
                map[key] = obj.getString(key)
            }
            return map
        }
        set(value) {
            val obj = org.json.JSONObject()
            value.forEach { (k, v) -> obj.put(k, v) }
            prefs.edit().putString(KEY_CONTROLLER_AUTH_TOKENS, obj.toString()).apply()
        }

    var isLocked: Boolean
        get() {
            val locked = prefs.getBoolean(KEY_IS_LOCKED, false)
            if (locked) {
                val exp = expiresAt
                val now = System.currentTimeMillis()
                // 3-Day Fail-Safe check: auto-unlock if expired
                if (now >= exp) {
                    setUnlockedLocally()
                    return false
                }
            }
            return locked
        }
        private set(value) = prefs.edit().putBoolean(KEY_IS_LOCKED, value).apply()

    var lockedAt: Long
        get() = prefs.getLong(KEY_LOCKED_AT, 0L)
        private set(value) = prefs.edit().putLong(KEY_LOCKED_AT, value).apply()

    var expiresAt: Long
        get() = prefs.getLong(KEY_EXPIRES_AT, 0L)
        private set(value) = prefs.edit().putLong(KEY_EXPIRES_AT, value).apply()

    var sessionNonce: String?
        get() = prefs.getString(KEY_SESSION_NONCE, null)
        private set(value) = prefs.edit().putString(KEY_SESSION_NONCE, value).apply()

    var allowedPackages: Set<String>
        get() = prefs.getStringSet(KEY_ALLOWED_PACKAGES, setOf(
            "com.android.phone",
            "com.android.server.telecom",
            "com.google.android.dialer",
            "com.android.calculator2",
            "com.miui.calculator"
        )) ?: emptySet()
        set(value) = prefs.edit().putStringSet(KEY_ALLOWED_PACKAGES, value).apply()

    var blockedPackages: Set<String>
        get() = prefs.getStringSet(KEY_BLOCKED_PACKAGES, emptySet()) ?: emptySet()
        set(value) = prefs.edit().putStringSet(KEY_BLOCKED_PACKAGES, value).apply()

    /**
     * Locks device and strictly enforces that expiresAt cannot exceed now + 3 days.
     */
    fun setLocked(requestedExpiresAt: Long, nonce: String) {
        val now = System.currentTimeMillis()
        val maxExpiry = now + MAX_LOCK_DURATION_MS
        val finalExpiry = if (requestedExpiresAt in 1..maxExpiry) requestedExpiresAt else maxExpiry

        prefs.edit()
            .putBoolean(KEY_IS_LOCKED, true)
            .putLong(KEY_LOCKED_AT, now)
            .putLong(KEY_EXPIRES_AT, finalExpiry)
            .putString(KEY_SESSION_NONCE, nonce)
            .apply()
    }

    /**
     * Explicit unlock by authorized controller command.
     */
    fun setUnlocked() {
        prefs.edit()
            .putBoolean(KEY_IS_LOCKED, false)
            .putLong(KEY_LOCKED_AT, 0L)
            .putLong(KEY_EXPIRES_AT, 0L)
            .putString(KEY_SESSION_NONCE, null)
            .apply()
    }

    /**
     * Local 3-day fail-safe trigger.
     */
    private fun setUnlockedLocally() {
        prefs.edit()
            .putBoolean(KEY_IS_LOCKED, false)
            .putLong(KEY_LOCKED_AT, 0L)
            .putLong(KEY_EXPIRES_AT, 0L)
            .putString(KEY_SESSION_NONCE, null)
            .apply()
    }

    /**
     * Clears pairing state while preserving device identity.
     */
    fun clearPairing() {
        prefs.edit()
            .putBoolean(KEY_IS_PAIRED, false)
            .remove(KEY_CONTROLLER_PUB_KEYS)
            .remove(KEY_CONTROLLER_AUTH_TOKENS)
            .apply()
    }

    var lockdownMode: String
        get() {
            val mode = prefs.getString(KEY_LOCKDOWN_MODE, LOCKDOWN_MODE_APPS) ?: LOCKDOWN_MODE_APPS
            return if (mode.equals("FULL", ignoreCase = true) || mode.equals(LOCKDOWN_MODE_FULL, ignoreCase = true)) {
                LOCKDOWN_MODE_FULL
            } else {
                LOCKDOWN_MODE_APPS
            }
        }
        set(value) = prefs.edit().putString(KEY_LOCKDOWN_MODE, value).apply()

    fun isFullLockdown(): Boolean = lockdownMode == LOCKDOWN_MODE_FULL
    fun isAppsLockdown(): Boolean = !isFullLockdown()

    fun setLockdownModeSafely(mode: String): Boolean {
        if (isLocked) {
            return false // Locked: cannot switch modes while lockdown is active!
        }
        lockdownMode = mode
        return true
    }

    var disableVpnOnLockdown: Boolean
        get() = prefs.getBoolean(KEY_DISABLE_VPN_ON_LOCKDOWN, false)
        set(value) = prefs.edit().putBoolean(KEY_DISABLE_VPN_ON_LOCKDOWN, value).apply()

    var uploadAppIcons: Boolean
        get() = prefs.getBoolean(KEY_UPLOAD_APP_ICONS, true)
        set(value) = prefs.edit().putBoolean(KEY_UPLOAD_APP_ICONS, value).apply()
}
