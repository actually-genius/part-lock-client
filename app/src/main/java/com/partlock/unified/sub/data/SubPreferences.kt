package com.partlock.unified.sub.data

import android.content.Context
import android.content.SharedPreferences
import com.partlock.unified.bridge.NativeLoader
import com.partlock.unified.bridge.NativeUnifiedBridge
import com.partlock.unified.utils.EmergencyHelper
import java.util.UUID

class SubPreferences(private val prefs: SharedPreferences, val profileId: String) {

    constructor(context: Context, profileId: String) : this(
        context.getSharedPreferences("partlock_sub_prefs_$profileId", Context.MODE_PRIVATE),
        profileId
    )

    companion object {
        private const val KEY_DEVICE_ID = "device_id"
        private const val KEY_CLIENT_TOKEN = "client_token"
        private const val KEY_CONTROLLER_AUTH_TOKEN = "controller_auth_token"
        private const val KEY_CONTROLLER_PUB_KEY = "controller_pub_key"
        private const val KEY_IS_LOCKED = "is_locked"
        private const val KEY_LOCKED_AT = "locked_at"
        private const val KEY_EXPIRES_AT = "expires_at"
        private const val KEY_ALLOWED_PACKAGES = "allowed_packages"
        private const val KEY_BLOCKED_PACKAGES = "blocked_packages"
        private const val KEY_SESSION_NONCE = "session_nonce"
        private const val KEY_LAST_SYNCED_APPS_HASH = "last_synced_apps_hash"
        private const val KEY_LAST_SYNC_TIMESTAMP = "last_sync_timestamp"
        private const val KEY_LOCKDOWN_MODE = "lockdown_mode"
        const val LOCKDOWN_MODE_APPS = "APPS_LOCKDOWN"
        const val LOCKDOWN_MODE_FULL = "FULL_LOCKDOWN"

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

    var clientToken: String?
        get() = prefs.getString(KEY_CLIENT_TOKEN, null)
        set(value) = prefs.edit().putString(KEY_CLIENT_TOKEN, value).apply()

    var controllerAuthToken: String?
        get() = prefs.getString(KEY_CONTROLLER_AUTH_TOKEN, null)
        set(value) = prefs.edit().putString(KEY_CONTROLLER_AUTH_TOKEN, value).apply()

    var controllerPublicKey: String?
        get() = prefs.getString(KEY_CONTROLLER_PUB_KEY, null)
        set(value) = prefs.edit().putString(KEY_CONTROLLER_PUB_KEY, value).apply()

    var lastSyncedAppsHash: String?
        get() = prefs.getString(KEY_LAST_SYNCED_APPS_HASH, null)
        set(value) = prefs.edit().putString(KEY_LAST_SYNCED_APPS_HASH, value).apply()

    var lastSyncTimestamp: Long
        get() = prefs.getLong(KEY_LAST_SYNC_TIMESTAMP, 0L)
        set(value) = prefs.edit().putLong(KEY_LAST_SYNC_TIMESTAMP, value).apply()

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

    /**
     * Locks device and strictly enforces that expiresAt cannot exceed now + 3 days.
     * Enforced by Rust native failsafe backend via NativeUnifiedBridge.
     */
    fun setLocked(requestedExpiresAt: Long, nonce: String, mode: String? = null) {
        val now = System.currentTimeMillis()
        val minExpiry = now + 60_000L
        val validRequested = if (requestedExpiresAt <= now) {
            now + 60 * 60 * 1000L
        } else {
            requestedExpiresAt
        }

        val finalExpiry = if (NativeLoader.isNativeLoaded) {
            try {
                val dur = validRequested - now
                val clampedDur = NativeUnifiedBridge.nativeSubClampLockDuration(dur)
                now + clampedDur
            } catch (_: Throwable) {
                val maxExpiry = now + MAX_LOCK_DURATION_MS
                validRequested.coerceIn(minExpiry, maxExpiry)
            }
        } else {
            val maxExpiry = now + MAX_LOCK_DURATION_MS
            validRequested.coerceIn(minExpiry, maxExpiry)
        }

        val editor = prefs.edit()
            .putBoolean(KEY_IS_LOCKED, true)
            .putLong(KEY_LOCKED_AT, now)
            .putLong(KEY_EXPIRES_AT, finalExpiry)
            .putString(KEY_SESSION_NONCE, nonce)

        if (!mode.isNullOrBlank()) {
            val cleanMode = if (mode.contains("FULL", ignoreCase = true)) LOCKDOWN_MODE_FULL else LOCKDOWN_MODE_APPS
            editor.putString(KEY_LOCKDOWN_MODE, cleanMode)
        }

        editor.apply()
    }

    fun setUnlocked() {
        prefs.edit()
            .putBoolean(KEY_IS_LOCKED, false)
            .putLong(KEY_LOCKED_AT, 0L)
            .putLong(KEY_EXPIRES_AT, 0L)
            .putString(KEY_SESSION_NONCE, null)
            .apply()
    }

    private fun setUnlockedLocally() {
        prefs.edit()
            .putBoolean(KEY_IS_LOCKED, false)
            .putLong(KEY_LOCKED_AT, 0L)
            .putLong(KEY_EXPIRES_AT, 0L)
            .putString(KEY_SESSION_NONCE, null)
            .apply()
    }

    /**
     * Checks if a package should be blocked based on whitelist priority,
     * emergency dialer status, and current lockdown mode.
     */
    fun isPackageBlocked(context: Context, packageName: String): Boolean {
        if (!isLocked) return false
        if (packageName.isEmpty()) return false

        // Emergency dialers always take priority
        if (EmergencyHelper.isEmergencyDialer(context, packageName)) {
            return false
        }

        // In apps lockdown, PartLock itself is never blocked
        if (!isFullLockdown() && packageName == context.packageName) {
            return false
        }

        // Whitelist priority: allowed packages are never blocked
        if (allowedPackages.contains(packageName)) {
            return false
        }

        return if (isFullLockdown()) {
            // Full Lockdown blocks all non-allowed packages including Home Launcher and PartLock UI
            true
        } else {
            // Apps Lockdown: Home launcher is allowed so user can navigate to allowed apps
            if (EmergencyHelper.isHomeLauncher(context, packageName)) {
                return false
            }
            // Blocked packages
            blockedPackages.contains(packageName)
        }
    }

    fun registerChangeListener(listener: SharedPreferences.OnSharedPreferenceChangeListener) {
        prefs.registerOnSharedPreferenceChangeListener(listener)
    }

    fun unregisterChangeListener(listener: SharedPreferences.OnSharedPreferenceChangeListener) {
        prefs.unregisterOnSharedPreferenceChangeListener(listener)
    }
}
