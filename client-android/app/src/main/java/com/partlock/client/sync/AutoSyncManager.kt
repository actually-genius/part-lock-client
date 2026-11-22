package com.partlock.client.sync

import android.app.Activity
import android.app.Application
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.Build
import android.os.Bundle
import com.partlock.client.data.PreferencesManager
import com.partlock.client.network.ApiClient
import com.partlock.client.receiver.PackageChangeReceiver
import com.partlock.client.utils.AppLogger
import com.partlock.client.utils.AppScanner
import com.partlock.client.utils.ScannedApp
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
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

    private val prefs = PreferencesManager(appContext)
    private val apiClient = ApiClient(appContext)
    private val scope = CoroutineScope(Dispatchers.Main + SupervisorJob())

    private var debounceJob: Job? = null
    private val _syncState = MutableStateFlow<SyncState>(SyncState.Idle)
    val syncState: StateFlow<SyncState> = _syncState.asStateFlow()

    companion object {
        private const val TAG = "AutoSync"
        const val DEBOUNCE_DELAY_MS = 5000L

        @Volatile
        private var instance: AutoSyncManager? = null

        fun initialize(application: Application): AutoSyncManager {
            return instance ?: synchronized(this) {
                instance ?: AutoSyncManager(application.applicationContext).also { mgr ->
                    instance = mgr
                    mgr.registerLifecycleCallbacks(application)
                    mgr.registerPackageReceiver(application)
                    // Auto-sync on startup with 5-second debounce
                    AppLogger.i(TAG, "AutoSyncManager initialized. Scheduling startup sync (5s debounce)...")
                    mgr.triggerAutoSync("app_startup", delayMs = DEBOUNCE_DELAY_MS)
                }
            }
        }

        fun getInstance(context: Context): AutoSyncManager {
            return instance ?: synchronized(this) {
                instance ?: AutoSyncManager(context.applicationContext).also { mgr ->
                    instance = mgr
                    if (context is Application) {
                        mgr.registerLifecycleCallbacks(context)
                    }
                    mgr.registerPackageReceiver(context.applicationContext)
                }
            }
        }
    }

    /**
     * Compute SHA-256 hash of the scanned applications list.
     * Guaranteed deterministic order by sorting by packageName.
     */
    fun computeHash(apps: List<ScannedApp>): String {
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

    /**
     * Trigger debounced auto-sync with 5-second delay.
     * Cancels any pending debounced sync so multiple triggers collapse into one.
     */
    fun triggerAutoSync(reason: String, delayMs: Long = DEBOUNCE_DELAY_MS) {
        if (!prefs.autoSyncEnabled) {
            AppLogger.d(TAG, "Auto-sync is disabled in settings. Skipping trigger: $reason")
            return
        }
        if (!prefs.isPaired) {
            AppLogger.d(TAG, "Device is not paired. Skipping trigger: $reason")
            return
        }

        AppLogger.i(TAG, "Auto-sync requested: reason='$reason'. Debouncing for ${delayMs}ms...")
        debounceJob?.cancel()
        debounceJob = scope.launch {
            delay(delayMs)
            performSync(force = false, reason = reason)
        }
    }

    /**
     * Trigger immediate manual sync (fallback).
     * Bypasses the 5s debounce timer and forces app upload if requested.
     */
    fun triggerManualSync(onComplete: ((Boolean, Int) -> Unit)? = null) {
        AppLogger.i(TAG, "Manual sync triggered by user. Executing immediately...")
        debounceJob?.cancel()
        scope.launch {
            performSync(force = true, reason = "manual", onComplete = onComplete)
        }
    }

    /**
     * Called when app returns to foreground.
     */
    fun onForegroundResume() {
        AppLogger.i(TAG, "Foreground resume event detected. Triggering auto-sync...")
        triggerAutoSync("foreground_resume", delayMs = DEBOUNCE_DELAY_MS)
    }

    /**
     * Called by BroadcastReceiver when a package is added, removed, or replaced.
     */
    fun onPackageChanged(packageName: String?) {
        AppLogger.i(TAG, "Package change detected: $packageName. Triggering auto-sync...")
        triggerAutoSync("package_change:$packageName", delayMs = DEBOUNCE_DELAY_MS)
    }

    private fun performSync(
        force: Boolean,
        reason: String,
        onComplete: ((Boolean, Int) -> Unit)? = null
    ) {
        if (!prefs.isPaired) {
            val err = "Device not paired"
            AppLogger.w(TAG, "performSync aborted: $err")
            _syncState.value = SyncState.Error(err)
            onComplete?.invoke(false, 0)
            return
        }
        if (prefs.serverUrl.isBlank()) {
            val err = "Server URL is not configured"
            AppLogger.w(TAG, "performSync aborted: $err")
            _syncState.value = SyncState.Error(err)
            onComplete?.invoke(false, 0)
            return
        }

        _syncState.value = SyncState.Syncing
        AppLogger.i(TAG, "Starting sync (force=$force, reason='$reason')...")

        // First sync latest device state from server to ensure pairing and tokens are fresh
        apiClient.syncDeviceState { _ ->
            scope.launch(Dispatchers.IO) {
                try {
                    if (!prefs.isPaired) {
                        val err = "Device unlinked or not paired"
                        AppLogger.w(TAG, "performSync aborted: $err")
                        withContext(Dispatchers.Main) {
                            _syncState.value = SyncState.Error(err)
                            onComplete?.invoke(false, 0)
                        }
                        return@launch
                    }

                    val apps = AppScanner.getInstalledLaunchableApps(appContext)
                    val currentHash = computeHash(apps)
                    val cachedHash = prefs.lastSyncedAppsHash

                    // SHA-256 Hash caching: skip network upload if unchanged
                    if (!force && currentHash == cachedHash) {
                        AppLogger.i(
                            TAG,
                            "Installed apps unchanged (hash=${currentHash.take(12)}..., count=${apps.size}). Skipping redundant upload."
                        )
                        withContext(Dispatchers.Main) {
                            _syncState.value = SyncState.Success(apps.size, currentHash)
                            onComplete?.invoke(true, apps.size)
                        }
                        return@launch
                    }

                    AppLogger.i(
                        TAG,
                        "Uploading ${apps.size} scanned apps to server (SHA-256: ${currentHash.take(12)}...)..."
                    )
                    apiClient.uploadApps(apps) { uploadSuccess ->
                        scope.launch(Dispatchers.Main) {
                            if (uploadSuccess) {
                                prefs.lastSyncedAppsHash = currentHash
                                prefs.lastSyncTimestamp = System.currentTimeMillis()
                                _syncState.value = SyncState.Success(apps.size, currentHash)
                                AppLogger.i(TAG, "Sync complete! Successfully synced ${apps.size} apps.")
                                onComplete?.invoke(true, apps.size)
                            } else {
                                val errMsg = "Failed to upload apps to server. Check server connection."
                                _syncState.value = SyncState.Error(errMsg)
                                AppLogger.e(TAG, "Sync failed: $errMsg")
                                onComplete?.invoke(false, 0)
                            }
                        }
                    }
                } catch (e: Exception) {
                    AppLogger.e(TAG, "Error during sync: ${e.message}", e)
                    withContext(Dispatchers.Main) {
                        _syncState.value = SyncState.Error(e.message ?: "Sync error")
                        onComplete?.invoke(false, 0)
                    }
                }
            }
        }
    }

    private fun registerLifecycleCallbacks(application: Application) {
        application.registerActivityLifecycleCallbacks(object : Application.ActivityLifecycleCallbacks {
            private var startedActivities = 0
            private var isConfigurationChange = false

            override fun onActivityStarted(activity: Activity) {
                if (++startedActivities == 1 && !isConfigurationChange) {
                    AppLogger.i(TAG, "Application entered foreground. Triggering auto-sync...")
                    onForegroundResume()
                }
            }

            override fun onActivityStopped(activity: Activity) {
                isConfigurationChange = activity.isChangingConfigurations
                --startedActivities
            }

            override fun onActivityCreated(activity: Activity, savedInstanceState: Bundle?) {}
            override fun onActivityResumed(activity: Activity) {}
            override fun onActivityPaused(activity: Activity) {}
            override fun onActivitySaveInstanceState(activity: Activity, outState: Bundle) {}
            override fun onActivityDestroyed(activity: Activity) {}
        })
    }

    private fun registerPackageReceiver(context: Context) {
        try {
            val filter = IntentFilter().apply {
                addAction(Intent.ACTION_PACKAGE_ADDED)
                addAction(Intent.ACTION_PACKAGE_REMOVED)
                addAction(Intent.ACTION_PACKAGE_REPLACED)
                addDataScheme("package")
            }
            val receiver = PackageChangeReceiver()
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                context.registerReceiver(receiver, filter, Context.RECEIVER_EXPORTED)
            } else {
                context.registerReceiver(receiver, filter)
            }
            AppLogger.d(TAG, "Dynamically registered PackageChangeReceiver successfully")
        } catch (e: Exception) {
            AppLogger.w(TAG, "Failed registering dynamic PackageChangeReceiver: ${e.message}")
        }
    }
}
