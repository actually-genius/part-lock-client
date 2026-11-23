package com.partlock.unified.sub.sync

import android.content.Context
import com.google.gson.JsonArray
import com.google.gson.JsonObject
import com.partlock.unified.bridge.NativeLoader
import com.partlock.unified.bridge.NativeUnifiedBridge
import com.partlock.unified.profile.Profile
import com.partlock.unified.profile.ProfileManager
import com.partlock.unified.profile.ProfileRole
import com.partlock.unified.sub.data.SubPreferences
import com.partlock.unified.utils.AppLogger
import com.partlock.unified.utils.AppScanner
import com.partlock.unified.utils.IconHelper
import com.partlock.unified.utils.ScannedApp
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.security.MessageDigest

sealed class SyncState {
    object Idle : SyncState()
    object Syncing : SyncState()
    data class Success(
        val appCount: Int,
        val hash: String,
        val timestamp: Long = System.currentTimeMillis()
    ) : SyncState()
    data class Error(
        val message: String,
        val timestamp: Long = System.currentTimeMillis()
    ) : SyncState()

    val isLoading: Boolean get() = this is Syncing
}

class AutoSyncManager private constructor(private val appContext: Context) {

    private val profileManager = ProfileManager.getInstance(appContext)
    private val scope = CoroutineScope(Dispatchers.Main + SupervisorJob())

    private var debounceJob: Job? = null
    private val _syncState = MutableStateFlow<SyncState>(SyncState.Idle)
    val syncState: StateFlow<SyncState> = _syncState.asStateFlow()

    companion object {
        private const val TAG = "AutoSync"
        const val DEBOUNCE_DELAY_MS = 5000L

        @Volatile
        private var instance: AutoSyncManager? = null

        fun getInstance(context: Context): AutoSyncManager {
            return instance ?: synchronized(this) {
                instance ?: AutoSyncManager(context.applicationContext).also { instance = it }
            }
        }
    }

    /**
     * Compute SHA-256 hash of the scanned applications list.
     * Guaranteed deterministic order by sorting by packageName.
     * Delegates to Rust native backend via NativeUnifiedBridge when loaded.
     */
    fun computeHash(apps: List<ScannedApp>): String {
        if (NativeLoader.isNativeLoaded) {
            try {
                val array = JsonArray()
                for (app in apps) {
                    val obj = JsonObject()
                    obj.addProperty("packageName", app.packageName)
                    obj.addProperty("label", app.label)
                    obj.addProperty("isSystemApp", app.isSystemApp)
                    obj.addProperty("category", app.category)
                    array.add(obj)
                }
                val hash = NativeUnifiedBridge.nativeSubComputeInventoryHash(array.toString())
                if (hash.length == 64 && !hash.startsWith("{\"error\":")) {
                    return hash
                }
            } catch (_: Throwable) {
                // Fallback to Kotlin SHA-256
            }
        }

        val md = MessageDigest.getInstance("SHA-256")
        val sorted = apps.sortedBy { it.packageName }
        val sb = StringBuilder()
        for (app in sorted) {
            sb.append(app.packageName)
                .append(":")
                .append(app.label)
                .append(":")
                .append(app.isSystemApp)
                .append(":")
                .append(app.category)
                .append(";")
        }
        val digest = md.digest(sb.toString().toByteArray(Charsets.UTF_8))
        return digest.joinToString("") { "%02x".format(it) }
    }

    fun triggerAutoSync(reason: String, delayMs: Long = DEBOUNCE_DELAY_MS) {
        val pairedSubProfiles = profileManager.getAllProfiles().filter { it.role == ProfileRole.SUB && it.isPaired && it.autoSyncEnabled }
        if (pairedSubProfiles.isEmpty()) {
            AppLogger.d(TAG, "No active paired Sub profiles with auto-sync enabled. Skipping: $reason")
            return
        }

        AppLogger.i(TAG, "Auto-sync requested: reason='$reason'. Debouncing for ${delayMs}ms...")
        debounceJob?.cancel()
        debounceJob = scope.launch {
            delay(delayMs)
            performSyncAll(force = false, reason = reason)
        }
    }

    fun triggerManualSync(targetProfileId: String? = null, onComplete: ((Boolean, Int) -> Unit)? = null) {
        AppLogger.i(TAG, "Manual sync triggered by user. Executing immediately...")
        debounceJob?.cancel()
        scope.launch {
            performSyncAll(force = true, reason = "manual", targetProfileId = targetProfileId, onComplete = onComplete)
        }
    }

    fun onPackageChanged(packageName: String?) {
        AppLogger.i(TAG, "Package change detected: $packageName. Triggering auto-sync...")
        triggerAutoSync("package_change:$packageName", delayMs = DEBOUNCE_DELAY_MS)
    }

    fun onForegroundResume() {
        triggerAutoSync("foreground_resume", delayMs = DEBOUNCE_DELAY_MS)
    }

    private suspend fun performSyncAll(
        force: Boolean,
        reason: String,
        targetProfileId: String? = null,
        onComplete: ((Boolean, Int) -> Unit)? = null
    ) = withContext(Dispatchers.IO) {
        val allSub = profileManager.getAllProfiles().filter { it.role == ProfileRole.SUB && it.isPaired }
        val profilesToSync = if (!targetProfileId.isNullOrEmpty()) {
            allSub.filter { it.id == targetProfileId }
        } else {
            allSub
        }

        if (profilesToSync.isEmpty()) {
            val err = "No paired Sub profiles configured"
            AppLogger.w(TAG, "performSync aborted: $err")
            withContext(Dispatchers.Main) {
                _syncState.value = SyncState.Error(err)
                onComplete?.invoke(false, 0)
            }
            return@withContext
        }

        withContext(Dispatchers.Main) {
            _syncState.value = SyncState.Syncing
        }

        val apps = AppScanner.getInstalledLaunchableApps(appContext)
        val hash = computeHash(apps)
        var anySuccess = false

        for (profile in profilesToSync) {
            val subPrefs = SubPreferences(appContext, profile.id)
            if (!force && hash == subPrefs.lastSyncedAppsHash) {
                AppLogger.d(TAG, "Inventory unchanged for profile ${profile.name} (hash matches). Skipping upload.")
                anySuccess = true
                continue
            }

            // Build apps JSON array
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

            val authToken = profile.authToken ?: ""
            val encryptedPayload = if (NativeLoader.isNativeLoaded && authToken.isNotBlank()) {
                try {
                    NativeUnifiedBridge.nativeSubEncryptAppInventory(authToken, appsJson)
                } catch (_: Throwable) {
                    appsJson
                }
            } else {
                appsJson
            }

            val deviceId = subPrefs.deviceId
            val uploaded = if (NativeLoader.isNativeLoaded && profile.serverUrl.isNotBlank() && authToken.isNotBlank()) {
                try {
                    NativeUnifiedBridge.nativeSubUploadAppInventory(
                        profile.serverUrl,
                        deviceId,
                        authToken,
                        encryptedPayload
                    )
                } catch (e: Throwable) {
                    AppLogger.e(TAG, "Upload failed for profile ${profile.name}: ${e.message}")
                    false
                }
            } else {
                false
            }

            if (uploaded) {
                subPrefs.lastSyncedAppsHash = hash
                subPrefs.lastSyncTimestamp = System.currentTimeMillis()
                anySuccess = true
                AppLogger.i(TAG, "Successfully synced ${apps.size} apps for Sub profile: ${profile.name}")

                if (profile.uploadAppIcons) {
                    IconHelper.uploadAppIcons(appContext, profile, deviceId, apps.map { it.packageName })
                }
            }
        }

        withContext(Dispatchers.Main) {
            if (anySuccess) {
                _syncState.value = SyncState.Success(appCount = apps.size, hash = hash)
                onComplete?.invoke(true, apps.size)
            } else {
                _syncState.value = SyncState.Error("Sync failed across profiles")
                onComplete?.invoke(false, 0)
            }
        }
    }
}
