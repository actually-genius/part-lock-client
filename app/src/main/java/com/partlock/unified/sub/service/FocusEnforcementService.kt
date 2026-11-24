package com.partlock.unified.sub.service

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
import androidx.core.app.NotificationCompat
import com.partlock.unified.UnifiedApp
import com.partlock.unified.profile.ProfileManager
import com.partlock.unified.profile.ProfileRole
import com.partlock.unified.sub.FocusLockActivity
import com.partlock.unified.sub.LockOverlayManager
import com.partlock.unified.sub.data.SubPreferences
import com.partlock.unified.sub.network.SubApiClient
import com.partlock.unified.sub.receiver.BootReceiver
import com.partlock.unified.sub.receiver.FailsafeAlarmReceiver
import com.partlock.unified.utils.AppLogger
import com.partlock.unified.utils.EmergencyHelper
import com.partlock.unified.utils.VpnHelper
import com.partlock.unified.utils.XiaomiHelper
import kotlinx.coroutines.*

class FocusEnforcementService : Service() {

    private val scope = CoroutineScope(Dispatchers.Default + SupervisorJob())
    private lateinit var profileManager: ProfileManager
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

    private lateinit var subApiClient: SubApiClient
    private var syncTickCounter = 0

    override fun onCreate() {
        super.onCreate()
        profileManager = (application as UnifiedApp).profileManager
        usageStatsManager = getSystemService(Context.USAGE_STATS_SERVICE) as UsageStatsManager
        overlayManager = LockOverlayManager(this)
        subApiClient = SubApiClient.getInstance(this)

        subApiClient.onLockStateChanged = { profileId, isLocked ->
            if (!isLocked) {
                overlayManager.hide()
            } else {
                scope.launch {
                    val subProfiles = profileManager.getAllProfiles().filter { it.role == ProfileRole.SUB }
                    val activeLockedPrefs = subProfiles.map { SubPreferences(this@FocusEnforcementService, it.id) }
                        .firstOrNull { it.isLocked }
                    if (activeLockedPrefs != null) {
                        val fg = getForegroundPackageName()
                        val isFull = activeLockedPrefs.isFullLockdown()
                        val shouldBlock = activeLockedPrefs.isPackageBlocked(this@FocusEnforcementService, fg)
                        if (isFull || (fg.isNotEmpty() && shouldBlock)) {
                            enforceBlock(fg.ifEmpty { "device" }, activeLockedPrefs, isFullLockdown = isFull)
                        }
                    }
                }
            }
        }

        subApiClient.onPolicyUpdated = { profileId ->
            scope.launch {
                val subProfiles = profileManager.getAllProfiles().filter { it.role == ProfileRole.SUB }
                val activeLockedPrefs = subProfiles.map { SubPreferences(this@FocusEnforcementService, it.id) }
                    .firstOrNull { it.isLocked }
                if (activeLockedPrefs != null) {
                    val fg = getForegroundPackageName()
                    val isFull = activeLockedPrefs.isFullLockdown()
                    val shouldBlock = activeLockedPrefs.isPackageBlocked(this@FocusEnforcementService, fg)
                    if (isFull || (fg.isNotEmpty() && shouldBlock)) {
                        enforceBlock(fg.ifEmpty { "device" }, activeLockedPrefs, isFullLockdown = isFull)
                    } else {
                        overlayManager.hide()
                    }
                }
            }
        }

        subApiClient.onPairingConfirmed = { profileId ->
            val profile = profileManager.getAllProfiles().firstOrNull { it.id == profileId }
            if (profile != null) {
                subApiClient.connectWebSocket(profile)
            }
        }

        // Connect WebSockets for all paired Sub profiles
        val pairedSubProfiles = profileManager.getAllProfiles().filter { it.role == ProfileRole.SUB && it.isPaired }
        for (p in pairedSubProfiles) {
            subApiClient.connectWebSocket(p)
        }

        startForegroundNotification()
        startMonitoringLoop()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        startForegroundNotification()
        return START_STICKY
    }

    private fun startForegroundNotification() {
        val notification = NotificationCompat.Builder(this, UnifiedApp.CHANNEL_ID_SERVICE)
            .setContentTitle("PartLock Sub Focus Active")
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

        val notification = NotificationCompat.Builder(this, UnifiedApp.CHANNEL_ID_ALERTS)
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
        scope.launch {
            while (isActive) {
                try {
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

                    // Query all paired Sub profiles
                    val subProfiles = profileManager.getAllProfiles().filter { it.role == ProfileRole.SUB && it.isPaired }

                    // Continuous background sync heartbeat every ~5 seconds (20 * 250ms)
                    if (syncTickCounter++ % 20 == 0) {
                        for (p in subProfiles) {
                            subApiClient.syncDeviceState(p)
                        }
                    }

                    val activeLockedPrefs = subProfiles.map { SubPreferences(this@FocusEnforcementService, it.id) }
                        .firstOrNull { it.isLocked }

                    if (activeLockedPrefs != null) {
                        // 1. Verify 3-Day Fail-Safe Deadline
                        val now = System.currentTimeMillis()
                        if (now >= activeLockedPrefs.expiresAt) {
                            AppLogger.i(TAG, "3-Day Fail-Safe reached! Auto-unlocking device.")
                            activeLockedPrefs.setUnlocked()
                            cancelFailsafeAlarm(activeLockedPrefs.profileId)
                            overlayManager.hide()
                            continue
                        }

                        // 2. Tamper Detection: Overlay Permission Revoked
                        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
                            if (!Settings.canDrawOverlays(this@FocusEnforcementService)) {
                                if (!isTamperReportedForOverlay) {
                                    isTamperReportedForOverlay = true
                                    AppLogger.w(TAG, "Tamper detected: Overlay permission revoked during active lock!")
                                }
                            } else {
                                isTamperReportedForOverlay = false
                            }
                        }

                        // 3. Inspect Foreground App
                        val foregroundPkg = getForegroundPackageName()
                        val isFull = activeLockedPrefs.isFullLockdown()

                        // Emergency dialer is always exempted
                        if (EmergencyHelper.isEmergencyDialer(this@FocusEnforcementService, foregroundPkg)) {
                            overlayManager.hide()
                            delay(250)
                            continue
                        }

                        // In Apps Lockdown, PartLock itself is exempted so user can view status / settings
                        if (!isFull && foregroundPkg == packageName) {
                            overlayManager.hide()
                            delay(250)
                            continue
                        }

                        // Tamper Detection: User attempting to force-stop or uninstall in settings
                        if (foregroundPkg == "com.android.settings") {
                            if (VpnHelper.isVpnSettingsLaunchExpected()) {
                                isTamperReportedForSettings = false
                            } else if (!isTamperReportedForSettings) {
                                isTamperReportedForSettings = true
                                AppLogger.w(TAG, "Tamper detected: Settings opened during active lock!")
                            }
                        } else {
                            isTamperReportedForSettings = false
                        }

                        // 4. Enforce Access Rules
                        val shouldBlock = activeLockedPrefs.isPackageBlocked(this@FocusEnforcementService, foregroundPkg)

                        if (isFull) {
                            // Full Lockdown: persistent overlay covers screen unless in Emergency Dialer / PartLock
                            enforceBlock(foregroundPkg.ifEmpty { "device" }, activeLockedPrefs, isFullLockdown = true)
                        } else {
                            // Apps Lockdown:
                            if (shouldBlock) {
                                enforceBlock(foregroundPkg, activeLockedPrefs, isFullLockdown = false)
                            } else {
                                // If user navigated to an explicitly allowed app, hide overlay immediately
                                if (activeLockedPrefs.allowedPackages.contains(foregroundPkg)) {
                                    overlayManager.hide()
                                }
                            }
                        }
                    } else {
                        // Device is idle/unlocked
                        if (overlayManager.isShowing()) {
                            overlayManager.hide()
                        }
                    }
                } catch (e: Exception) {
                    AppLogger.e(TAG, "Error in enforcement loop: ${e.message}")
                }

                delay(250) // Fast 250ms polling loop
            }
        }
    }

    private fun enforceBlock(blockedPackage: String, prefs: SubPreferences, isFullLockdown: Boolean) {
        val remainingMillis = (prefs.expiresAt - System.currentTimeMillis()).coerceAtLeast(0L)

        // 1. Kick restricted app to background only for Apps Lockdown
        if (!isFullLockdown) {
            val homeIntent = Intent(Intent.ACTION_MAIN).apply {
                addCategory(Intent.CATEGORY_HOME)
                flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_RESET_TASK_IF_NEEDED
            }
            try {
                startActivity(homeIntent)
            } catch (_: Exception) {}

            try {
                val am = getSystemService(Context.ACTIVITY_SERVICE) as ActivityManager
                am.killBackgroundProcesses(blockedPackage)
            } catch (_: Exception) {}
        }

        // 2. Pin continuous floating overlay over screen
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

        val notification = NotificationCompat.Builder(this, UnifiedApp.CHANNEL_ID_ALERTS)
            .setContentTitle("PartLock: Study Focus Active")
            .setContentText("Application restricted by study accountability Dom.")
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
        val beginTime = now - 30 * 1000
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

    fun scheduleFailsafeAlarm(profileId: String, expiresAt: Long) {
        val alarmManager = getSystemService(Context.ALARM_SERVICE) as AlarmManager
        val intent = Intent(this, FailsafeAlarmReceiver::class.java).apply {
            putExtra("profile_id", profileId)
        }
        val pendingIntent = PendingIntent.getBroadcast(
            this,
            profileId.hashCode(),
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
            alarmManager.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, expiresAt, pendingIntent)
        } else {
            alarmManager.setExact(AlarmManager.RTC_WAKEUP, expiresAt, pendingIntent)
        }
    }

    private fun cancelFailsafeAlarm(profileId: String) {
        val alarmManager = getSystemService(Context.ALARM_SERVICE) as AlarmManager
        val intent = Intent(this, FailsafeAlarmReceiver::class.java).apply {
            putExtra("profile_id", profileId)
        }
        val pendingIntent = PendingIntent.getBroadcast(
            this,
            profileId.hashCode(),
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        alarmManager.cancel(pendingIntent)
    }

    override fun onDestroy() {
        super.onDestroy()
        overlayManager.hide()
        scope.cancel()

        if (::subApiClient.isInitialized && ::profileManager.isInitialized) {
            val allSub = profileManager.getAllProfiles().filter { it.role == ProfileRole.SUB }
            for (p in allSub) {
                subApiClient.disconnectWebSocket(p.id)
            }
        }

        // If destroyed while any Sub service is active, schedule immediate revival via AlarmManager
        if (::profileManager.isInitialized && profileManager.hasActiveSubService()) {
            AppLogger.w(TAG, "Service destroyed while Sub profile active. Scheduling revival...")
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
