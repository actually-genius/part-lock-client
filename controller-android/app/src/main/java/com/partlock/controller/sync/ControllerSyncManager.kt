package com.partlock.controller.sync

import android.app.Activity
import android.app.Application
import android.content.Context
import android.os.Bundle
import com.partlock.controller.data.AccountManager
import com.partlock.controller.network.ControllerApiClient
import com.partlock.controller.network.DeviceApp
import com.partlock.controller.utils.AppLogger
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import org.json.JSONObject

sealed class ControllerSyncState {
    object Idle : ControllerSyncState()
    object Refreshing : ControllerSyncState()
    data class Success(val timestamp: Long = System.currentTimeMillis()) : ControllerSyncState()
    data class Error(val message: String, val timestamp: Long = System.currentTimeMillis()) : ControllerSyncState()

    val isRefreshing: Boolean get() = this is Refreshing
}

class ControllerSyncManager private constructor(private val appContext: Context) {

    private val scope = CoroutineScope(Dispatchers.Main + SupervisorJob())
    private var apiClient: ControllerApiClient? = null
    private var accountManager: AccountManager? = null

    private var refreshJob: Job? = null
    private var periodicJob: Job? = null
    private var isRefreshing = false
    private var pendingRefresh = false

    private val _syncState = MutableStateFlow<ControllerSyncState>(ControllerSyncState.Idle)
    val syncState: StateFlow<ControllerSyncState> = _syncState.asStateFlow()

    var onDeviceStateUpdated: ((JSONObject) -> Unit)? = null
    var onAppsUpdated: ((List<DeviceApp>) -> Unit)? = null

    companion object {
        private const val TAG = "ControllerSync"
        private const val PERIODIC_INTERVAL_MS = 8000L
        private const val DEBOUNCE_DELAY_MS = 500L

        @Volatile
        private var instance: ControllerSyncManager? = null

        fun initialize(
            application: Application,
            apiClient: ControllerApiClient,
            accountManager: AccountManager
        ): ControllerSyncManager {
            return instance ?: synchronized(this) {
                instance ?: ControllerSyncManager(application.applicationContext).also { mgr ->
                    instance = mgr
                    mgr.apiClient = apiClient
                    mgr.accountManager = accountManager
                    mgr.registerLifecycleCallbacks(application)
                    mgr.startPeriodicSync()
                }
            }
        }

        fun getInstance(context: Context): ControllerSyncManager {
            return instance ?: synchronized(this) {
                instance ?: ControllerSyncManager(context.applicationContext).also { mgr ->
                    instance = mgr
                }
            }
        }
    }

    fun attachDependencies(apiClient: ControllerApiClient, accountManager: AccountManager) {
        this.apiClient = apiClient
        this.accountManager = accountManager
        startPeriodicSync()
    }

    /**
     * Start lifecycle-aware periodic sync loop.
     */
    fun startPeriodicSync() {
        periodicJob?.cancel()
        periodicJob = scope.launch {
            while (true) {
                delay(PERIODIC_INTERVAL_MS)
                val targetId = accountManager?.getActiveAccount()?.pairedDeviceId
                if (!targetId.isNullOrEmpty() && !isRefreshing) {
                    refreshDeviceState(targetId, force = false)
                }
            }
        }
    }

    fun stopPeriodicSync() {
        periodicJob?.cancel()
        periodicJob = null
    }

    /**
     * Smoothly trigger device refresh with debouncing.
     */
    fun triggerRefresh(reason: String, delayMs: Long = 0L, onComplete: ((Boolean) -> Unit)? = null) {
        val targetId = accountManager?.getActiveAccount()?.pairedDeviceId
        if (targetId.isNullOrEmpty()) {
            AppLogger.d(TAG, "triggerRefresh skipped ($reason): No paired device")
            onComplete?.invoke(false)
            return
        }

        if (delayMs > 0) {
            refreshJob?.cancel()
            refreshJob = scope.launch {
                delay(delayMs)
                refreshDeviceState(targetId, force = true, onComplete = onComplete)
            }
        } else {
            refreshDeviceState(targetId, force = true, onComplete = onComplete)
        }
    }

    /**
     * Refreshes the specified device state from the server.
     */
    fun refreshDeviceState(
        deviceId: String,
        force: Boolean = false,
        onComplete: ((Boolean) -> Unit)? = null
    ) {
        val client = apiClient
        if (client == null) {
            AppLogger.w(TAG, "refreshDeviceState aborted: apiClient not attached")
            onComplete?.invoke(false)
            return
        }

        if (isRefreshing) {
            pendingRefresh = true
            AppLogger.d(TAG, "Refresh already in-flight; queued pending refresh for $deviceId")
            return
        }

        isRefreshing = true
        _syncState.value = ControllerSyncState.Refreshing
        AppLogger.d(TAG, "Refreshing device state for $deviceId...")

        client.fetchDevice(deviceId) { dev ->
            isRefreshing = false
            if (dev != null) {
                _syncState.value = ControllerSyncState.Success()
                AppLogger.d(TAG, "Device $deviceId refreshed successfully")

                // Update callbacks
                onDeviceStateUpdated?.invoke(dev)
                client.onDeviceStateUpdated?.invoke(dev)

                val appsList = client.parseAppsPayload(dev)
                if (appsList.isNotEmpty()) {
                    onAppsUpdated?.invoke(appsList)
                    client.onAppsReceived?.invoke(appsList)
                }

                onComplete?.invoke(true)
            } else {
                val err = "Failed to refresh device $deviceId"
                _syncState.value = ControllerSyncState.Error(err)
                AppLogger.w(TAG, err)
                onComplete?.invoke(false)
            }

            if (pendingRefresh) {
                pendingRefresh = false
                triggerRefresh("queued_pending")
            }
        }
    }

    /**
     * Notification hooks for explicit state-change events.
     */
    fun onLockStateChanged(deviceId: String) {
        AppLogger.i(TAG, "Lock state changed for $deviceId. Refreshing immediately...")
        triggerRefresh("lock_state_changed", delayMs = DEBOUNCE_DELAY_MS)
    }

    fun onPolicyChanged(deviceId: String) {
        AppLogger.i(TAG, "Policy changed for $deviceId. Refreshing immediately...")
        triggerRefresh("policy_changed", delayMs = DEBOUNCE_DELAY_MS)
    }

    fun onAlertsAcknowledged(deviceId: String) {
        AppLogger.i(TAG, "Alerts acknowledged for $deviceId. Refreshing...")
        triggerRefresh("alerts_ack", delayMs = DEBOUNCE_DELAY_MS)
    }

    fun onForegroundResume() {
        AppLogger.i(TAG, "Controller returned to foreground. Refreshing active device...")
        triggerRefresh("foreground_resume", delayMs = 200L)
    }

    private fun registerLifecycleCallbacks(application: Application) {
        application.registerActivityLifecycleCallbacks(object : Application.ActivityLifecycleCallbacks {
            private var startedCount = 0
            private var isChangingConfig = false

            override fun onActivityStarted(activity: Activity) {
                if (++startedCount == 1 && !isChangingConfig) {
                    onForegroundResume()
                }
            }

            override fun onActivityStopped(activity: Activity) {
                isChangingConfig = activity.isChangingConfigurations
                --startedCount
            }

            override fun onActivityCreated(activity: Activity, savedInstanceState: Bundle?) {}
            override fun onActivityResumed(activity: Activity) {}
            override fun onActivityPaused(activity: Activity) {}
            override fun onActivitySaveInstanceState(activity: Activity, outState: Bundle) {}
            override fun onActivityDestroyed(activity: Activity) {}
        })
    }
}
