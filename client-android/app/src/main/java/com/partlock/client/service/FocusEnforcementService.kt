package com.partlock.client.service

import android.app.*
import android.app.usage.UsageEvents
import android.app.usage.UsageStatsManager
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.net.Uri
import android.os.Build
import android.os.IBinder
import android.provider.Settings
import android.util.Log
import androidx.core.app.NotificationCompat
import com.partlock.client.FocusLockActivity
import com.partlock.client.PartLockApp
import com.partlock.client.data.PreferencesManager
import com.partlock.client.network.ApiClient
import com.partlock.client.receiver.BootReceiver
import com.partlock.client.receiver.FailsafeAlarmReceiver
import com.partlock.client.ui.LockOverlayManager
import com.partlock.client.utils.EmergencyHelper
import com.partlock.client.utils.VpnHelper
import com.partlock.client.utils.XiaomiHelper
import kotlinx.coroutines.*

class FocusEnforcementService : Service() {

    private val scope = CoroutineScope(Dispatchers.Default + SupervisorJob())
    private lateinit var prefs: PreferencesManager
    private lateinit var apiClient: ApiClient
    private lateinit var usageStatsManager: UsageStatsManager
    private lateinit var overlayManager: LockOverlayManager

    private var cachedForegroundPackage: String = ""
    private var isTamperReportedForOverlay = false
    private var isTamperReportedForSettings = false
    private var isXiaomiNotificationShown = false

    companion object {
        private const val NOTIFICATION_ID_FOREGROUND = 1001
        private const val NOTIFICATION_ID_FULLSCREEN = 1002
        private const val NOTIFICATION_ID_XIAOMI_OPTIMIZATION = 1003
        private const val TAG = "FocusEnforcementService"

        fun start(context: Context) {
            val intent = Intent(context, FocusEnforcementService::class.java)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                context.startForegroundService(intent)
            } else {
                context.startService(intent)
            }
        }

        fun stop(context: Context) {
            val intent = Intent(context, FocusEnforcementService::class.java)
            context.stopService(intent)
        }
    }

    override fun onCreate() {
        super.onCreate()
        prefs = PreferencesManager(this)
        apiClient = ApiClient(this)
        usageStatsManager = getSystemService(Context.USAGE_STATS_SERVICE) as UsageStatsManager
        overlayManager = LockOverlayManager(this)

        startForegroundNotification()
        apiClient.connectWebSocket()

        apiClient.onLockStateChanged = { isLocked ->
            if (isLocked) {
                scheduleFailsafeAlarm()

                // Execute VPN disconnection behavior if configured
                VpnHelper.handleVpnOnLockdown(this@FocusEnforcementService)

                // Immediately inspect the foreground app when lock is activated
                val currentPkg = getForegroundPackageName()
                val blocked = prefs.blockedPackages
                val allowed = prefs.allowedPackages
                val shouldBlock = blocked.contains(currentPkg) ||
                        (!allowed.contains(currentPkg) && blocked.isNotEmpty())

                if (shouldBlock && !EmergencyHelper.isEmergencyOrSystemPackage(this@FocusEnforcementService, currentPkg)) {
                    // User is currently using a restricted app right now — lock it immediately!
                    val remainingMillis = (prefs.expiresAt - System.currentTimeMillis()).coerceAtLeast(0L)
                    overlayManager.show(currentPkg, remainingMillis, prefs.expiresAt, prefs.lockdownMode)
                } else if (prefs.isFullLockdown()) {
                    // In Full Lockdown: if user is not in PartLock, bring up the locked mode screen
                    if (!EmergencyHelper.isEmergencyDialerOrPartLock(this@FocusEnforcementService, currentPkg)) {
                        val lockIntent = Intent(this@FocusEnforcementService, FocusLockActivity::class.java).apply {
                            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP)
                        }
                        try {
                            startActivity(lockIntent)
                        } catch (_: Exception) {}
                    }
                }
                // In Apps Lockdown: PartLock management app remains interactive!
            } else {
                cancelFailsafeAlarm()
                overlayManager.hide()
            }
        }

        startMonitoringLoop()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        startForegroundNotification()
        return START_STICKY
    }

    private fun startForegroundNotification() {
        val notification = NotificationCompat.Builder(this, PartLockApp.CHANNEL_ID_ENFORCER)
            .setContentTitle("PartLock Study Focus Active")
            .setContentText("Enforcing accountability rules. Emergency unlock in 3 days max.")
            .setSmallIcon(android.R.drawable.ic_lock_lock)
            .setOngoing(true)
            .setPriority(NotificationCompat.PRIORITY_LOW)
            .build()
        
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            startForeground(NOTIFICATION_ID_FOREGROUND, notification, ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC)
        } else {
            startForeground(NOTIFICATION_ID_FOREGROUND, notification)
        }
    }

    private fun showXiaomiOptimizationNotification() {
        val intent = XiaomiHelper.getAutostartSettingsIntent(this)
            ?: XiaomiHelper.getMIUIPermissionsEditorIntent(this)
            ?: Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS).apply {
                data = Uri.fromParts("package", packageName, null)
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }

        val pendingIntent = PendingIntent.getActivity(
            this,
            0,
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val notification = NotificationCompat.Builder(this, PartLockApp.CHANNEL_ID_ALERTS)
            .setContentTitle("Xiaomi Device: Action Required")
            .setContentText("Tap to fix background stability settings.")
            .setSmallIcon(android.R.drawable.ic_dialog_alert)
            .setOngoing(true)
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setContentIntent(pendingIntent)
            .build()

        val notificationManager = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        notificationManager.notify(NOTIFICATION_ID_XIAOMI_OPTIMIZATION, notification)
    }

    private fun startMonitoringLoop() {
        var lastSyncTime = 0L
        scope.launch {
            while (isActive) {
                try {
                    val now = System.currentTimeMillis()
                    // Keep lock state and policies continuously synchronized with backend (fallback for WebSocket)
                    if (now - lastSyncTime >= 3000L) {
                        lastSyncTime = now
                        apiClient.syncDeviceState()
                    }

                    // Xiaomi Stability Fix: Check for battery optimization and background popup permissions
                    if (XiaomiHelper.isXiaomi() && !XiaomiHelper.areXiaomiExemptionsMet(this@FocusEnforcementService)) {
                        if (!isXiaomiNotificationShown) {
                            isXiaomiNotificationShown = true
                            showXiaomiOptimizationNotification()
                        }
                    } else if (isXiaomiNotificationShown) {
                        isXiaomiNotificationShown = false
                        val notificationManager = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
                        notificationManager.cancel(NOTIFICATION_ID_XIAOMI_OPTIMIZATION)
                    }

                    if (prefs.isLocked) {
                        // 1. Verify 3-Day Fail-Safe Deadline
                        val now = System.currentTimeMillis()
                        if (now >= prefs.expiresAt) {
                            Log.i(TAG, "3-Day Fail-Safe reached! Auto-unlocking device.")
                            prefs.setUnlocked()
                            cancelFailsafeAlarm()
                            overlayManager.hide()
                            continue
                        }

                        // 2. Tamper Detection: Overlay Permission Revoked
                        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
                            if (!Settings.canDrawOverlays(this@FocusEnforcementService)) {
                                if (!isTamperReportedForOverlay) {
                                    isTamperReportedForOverlay = true
                                    Log.w(TAG, "Tamper detected: Overlay permission revoked during active lock!")
                                    apiClient.reportTamperAlert(
                                        "OVERLAY_PERMISSION_REVOKED",
                                        "User attempted to disable overlay display permissions."
                                    )
                                }
                            } else {
                                isTamperReportedForOverlay = false
                            }
                        }

                        // 3. Inspect Foreground App
                        val foregroundPkg = getForegroundPackageName()
                        if (foregroundPkg.isNotEmpty()) {
                            // If user is inside PartLock itself or an emergency dialer, exempt and hide overlay
                            if (EmergencyHelper.isEmergencyDialerOrPartLock(this@FocusEnforcementService, foregroundPkg)) {
                                overlayManager.hide()
                                delay(250)
                                continue
                            }

                            // Tamper Detection: User attempting to force-stop or uninstall in settings
                            if (foregroundPkg == "com.android.settings") {
                                if (VpnHelper.isVpnSettingsLaunchExpected()) {
                                    // User was legitimately guided to settings for VPN disconnection
                                    isTamperReportedForSettings = false
                                } else if (!isTamperReportedForSettings) {
                                    isTamperReportedForSettings = true
                                    Log.w(TAG, "Tamper detected: Settings opened during active lock!")
                                    apiClient.reportTamperAlert(
                                        "SETTINGS_TAMPER",
                                        "User opened System Settings while lock is active."
                                    )
                                }
                            } else {
                                isTamperReportedForSettings = false
                            }

                            // 4. Enforce Access Rules
                            val allowed = prefs.allowedPackages
                            val blocked = prefs.blockedPackages

                            val shouldBlock = blocked.contains(foregroundPkg) ||
                                    (!allowed.contains(foregroundPkg) && blocked.isNotEmpty() && !EmergencyHelper.isHomeLauncher(this@FocusEnforcementService, foregroundPkg))

                            if (shouldBlock) {
                                enforceBlock(foregroundPkg)
                            } else if (allowed.contains(foregroundPkg) && !blocked.contains(foregroundPkg)) {
                                overlayManager.hide()
                            }
                        }
                    } else {
                        // Device is idle/unlocked
                        if (overlayManager.isShowing()) {
                            overlayManager.hide()
                        }
                    }
                } catch (e: Exception) {
                    Log.e(TAG, "Error in enforcement loop: ${e.message}")
                }

                delay(250) // Fast 250ms polling loop to immediately lock restricted apps
            }
        }
    }

    private fun enforceBlock(blockedPackage: String) {
        val remainingMillis = (prefs.expiresAt - System.currentTimeMillis()).coerceAtLeast(0L)

        // 1. Kick the restricted app immediately to Home Screen
        val homeIntent = Intent(Intent.ACTION_MAIN).apply {
            addCategory(Intent.CATEGORY_HOME)
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_RESET_TASK_IF_NEEDED
        }
        try {
            startActivity(homeIntent)
        } catch (_: Exception) {}

        // 2. Kill background processes of the restricted app
        try {
            val am = getSystemService(Context.ACTIVITY_SERVICE) as ActivityManager
            am.killBackgroundProcesses(blockedPackage)
        } catch (_: Exception) {}

        // 3. Pin continuous floating overlay over screen
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.M || Settings.canDrawOverlays(this)) {
            overlayManager.show(blockedPackage, remainingMillis, prefs.expiresAt, prefs.lockdownMode)
        } else {
            launchFullScreenLockIntent(blockedPackage)
        }
    }

    private fun launchFullScreenLockIntent(blockedPackage: String) {
        val lockIntent = Intent(this, FocusLockActivity::class.java).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP)
            putExtra("blocked_package", blockedPackage)
        }

        val pendingIntent = PendingIntent.getActivity(
            this,
            0,
            lockIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val notification = NotificationCompat.Builder(this, PartLockApp.CHANNEL_ID_LOCK_OVERLAY)
            .setContentTitle("PartLock: Study Focus Active")
            .setContentText("Application restricted by study accountability controller.")
            .setSmallIcon(android.R.drawable.ic_lock_lock)
            .setPriority(NotificationCompat.PRIORITY_MAX)
            .setCategory(NotificationCompat.CATEGORY_ALARM)
            .setFullScreenIntent(pendingIntent, true)
            .setAutoCancel(true)
            .build()

        val notificationManager = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        notificationManager.notify(NOTIFICATION_ID_FULLSCREEN, notification)

        try {
            startActivity(lockIntent)
        } catch (_: Exception) {}
    }

    private fun getForegroundPackageName(): String {
        val now = System.currentTimeMillis()
        // Query last 15 minutes so the currently active app is detected even if opened minutes before
        val beginTime = now - 15 * 60 * 1000
        val events = usageStatsManager.queryEvents(beginTime, now)

        val event = UsageEvents.Event()
        var latestPackage: String? = null
        var latestTimestamp = 0L

        val ignoredSystemPackages = setOf(
            "com.android.systemui",
            "android",
            "com.google.android.gms",
            "com.google.android.inputmethod.latin",
            "com.samsung.android.honeyboard",
            "com.miui.securityadd",
            "com.miui.guardprovider",
            "com.miui.securitycenter",
            "com.miui.powerkeeper",
            "com.lbe.security.miui"
        )

        while (events.hasNextEvent()) {
            events.getNextEvent(event)
            if (event.eventType == UsageEvents.Event.ACTIVITY_RESUMED ||
                event.eventType == 1 /* UsageEvents.Event.MOVE_TO_FOREGROUND */) {
                if (event.packageName !in ignoredSystemPackages && event.timeStamp >= latestTimestamp) {
                    latestTimestamp = event.timeStamp
                    latestPackage = event.packageName
                }
            }
        }

        if (!latestPackage.isNullOrEmpty()) {
            cachedForegroundPackage = latestPackage
        } else {
            try {
                val stats = usageStatsManager.queryUsageStats(
                    UsageStatsManager.INTERVAL_BEST,
                    now - 60_000,
                    now
                )
                val top = stats?.filter { it.packageName !in ignoredSystemPackages }?.maxByOrNull { it.lastTimeUsed }?.packageName
                if (!top.isNullOrEmpty()) {
                    cachedForegroundPackage = top
                }
            } catch (_: Exception) {}
        }

        return cachedForegroundPackage
    }

    private fun scheduleFailsafeAlarm() {
        val alarmManager = getSystemService(Context.ALARM_SERVICE) as AlarmManager
        val intent = Intent(this, FailsafeAlarmReceiver::class.java)
        val pendingIntent = PendingIntent.getBroadcast(
            this,
            0,
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
            alarmManager.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, prefs.expiresAt, pendingIntent)
        } else {
            alarmManager.setExact(AlarmManager.RTC_WAKEUP, prefs.expiresAt, pendingIntent)
        }
    }

    private fun cancelFailsafeAlarm() {
        val alarmManager = getSystemService(Context.ALARM_SERVICE) as AlarmManager
        val intent = Intent(this, FailsafeAlarmReceiver::class.java)
        val pendingIntent = PendingIntent.getBroadcast(
            this,
            0,
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        alarmManager.cancel(pendingIntent)
    }

    override fun onDestroy() {
        super.onDestroy()
        overlayManager.hide()
        scope.cancel()

        // If destroyed while device is locked or paired, schedule immediate revival via AlarmManager
        if (::prefs.isInitialized && (prefs.isLocked || prefs.isPaired)) {
            Log.w(TAG, "Service destroyed while lock/pair active. Scheduling revival...")
            val restartIntent = Intent(applicationContext, BootReceiver::class.java).apply {
                action = BootReceiver.ACTION_RESTART_SERVICE
            }
            val pIntent = PendingIntent.getBroadcast(
                applicationContext,
                1004,
                restartIntent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )
            val am = getSystemService(Context.ALARM_SERVICE) as AlarmManager
            am.set(AlarmManager.RTC_WAKEUP, System.currentTimeMillis() + 1000, pIntent)
        }
    }

    override fun onBind(intent: Intent?): IBinder? = null
}
