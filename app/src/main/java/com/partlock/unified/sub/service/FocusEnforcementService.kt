package com.partlock.unified.sub.service

import android.app.*
import android.app.usage.UsageEvents
import android.app.usage.UsageStatsManager
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.net.Uri
import android.os.Build
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.os.PowerManager
import android.provider.Settings
import androidx.core.app.NotificationCompat
import com.partlock.unified.UnifiedApp
import com.partlock.unified.onboarding.PermissionChecker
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
    private val mainHandler = Handler(Looper.getMainLooper())
    private var pendingFallbackLockRunnable: Runnable? = null
    private lateinit var profileManager: ProfileManager
    private lateinit var usageStatsManager: UsageStatsManager
    private lateinit var powerManager: PowerManager
    private lateinit var keyguardManager: KeyguardManager
    private lateinit var permissionChecker: PermissionChecker
    private lateinit var overlayManager: LockOverlayManager

    private val foregroundTracker = ForegroundAppTracker()
    private val appsLockdownController = AppsLockdownController()
    private var isTamperReportedForOverlay = false
    private var isTamperReportedForUsageAccess = false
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
    private var lastShownBlockedPackage: String = ""
    private var lastShownManualHomeHint: Boolean = false

    override fun onCreate() {
        super.onCreate()
        profileManager = (application as UnifiedApp).profileManager
        usageStatsManager = getSystemService(Context.USAGE_STATS_SERVICE) as UsageStatsManager
        powerManager = getSystemService(Context.POWER_SERVICE) as PowerManager
        keyguardManager = getSystemService(Context.KEYGUARD_SERVICE) as KeyguardManager
        permissionChecker = PermissionChecker(this)
        overlayManager = LockOverlayManager(this).apply {
            onReturnHomeRequested = { handleOverlayReturnHome() }
        }
        subApiClient = SubApiClient.getInstance(this)

        subApiClient.onLockStateChanged = { _, isLocked ->
            if (!isLocked) {
                cancelPendingFallbackLock()
                appsLockdownController.reset()
                lastShownBlockedPackage = ""
                lastShownManualHomeHint = false
                overlayManager.hide()
            } else {
                scope.launch {
                    val activeLockedPrefs = getActiveLockedPrefs()
                    if (activeLockedPrefs != null) {
                        evaluateAndEnforce(activeLockedPrefs)
                    }
                }
            }
        }

        subApiClient.onPolicyUpdated = { _ ->
            scope.launch {
                val activeLockedPrefs = getActiveLockedPrefs()
                if (activeLockedPrefs != null) {
                    if (!activeLockedPrefs.isFullLockdown()) {
                        val shouldHide = appsLockdownController.shouldHideAfterPolicyUpdate { pkg ->
                            activeLockedPrefs.isPackageBlocked(this@FocusEnforcementService, pkg)
                        }
                        if (shouldHide) {
                            cancelPendingFallbackLock()
                            lastShownBlockedPackage = ""
                            lastShownManualHomeHint = false
                            overlayManager.hide()
                        }
                    }
                    evaluateAndEnforce(activeLockedPrefs)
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

    private fun getActiveLockedPrefs(): SubPreferences? {
        val subProfiles = profileManager.getAllProfiles().filter { it.role == ProfileRole.SUB && it.isPaired }
        return subProfiles.map { SubPreferences(this, it.id) }.firstOrNull { it.isLocked }
    }

    private fun isScreenInteractiveAndUnlocked(): Boolean {
        val interactive = try { powerManager.isInteractive } catch (_: Exception) { true }
        val keyguardLocked = try { keyguardManager.isKeyguardLocked } catch (_: Exception) { false }
        return interactive && !keyguardLocked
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
                            cancelPendingFallbackLock()
                            appsLockdownController.reset()
                            lastShownBlockedPackage = ""
                            lastShownManualHomeHint = false
                            overlayManager.hide()
                            delay(250)
                            continue
                        }

                        // 2. Tamper Detection: Overlay & Usage Access Permissions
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

                        if (!activeLockedPrefs.isFullLockdown() && !permissionChecker.isUsageAccessGranted()) {
                            if (!isTamperReportedForUsageAccess) {
                                isTamperReportedForUsageAccess = true
                                AppLogger.w(TAG, "Tamper detected: Usage Access permission revoked during Apps Lockdown!")
                            }
                        } else {
                            isTamperReportedForUsageAccess = false
                        }

                        evaluateAndEnforce(activeLockedPrefs)
                    } else {
                        // Device is idle/unlocked
                        cancelPendingFallbackLock()
                        appsLockdownController.reset()
                        lastShownBlockedPackage = ""
                        lastShownManualHomeHint = false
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

    private fun evaluateAndEnforce(prefs: SubPreferences) {
        val foregroundPkg = getForegroundPackageName(prefs.blockedPackages)
        val isFull = prefs.isFullLockdown()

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

        if (isFull) {
            if (EmergencyHelper.isEmergencyDialer(this, foregroundPkg)) {
                overlayManager.hide()
                return
            }
            enforceBlock(
                blockedPackage = foregroundPkg.ifEmpty { "device" },
                prefs = prefs,
                isFullLockdown = true,
                shouldKickHome = false,
                showManualHomeHint = false
            )
            return
        }

        val now = System.currentTimeMillis()
        val isEmergencyOrPartLock = EmergencyHelper.isEmergencyDialerOrPartLock(this, foregroundPkg)
        val isHome = EmergencyHelper.isHomeLauncher(this, foregroundPkg)
        val isBlocked = prefs.isPackageBlocked(this, foregroundPkg)

        when (val action = appsLockdownController.evaluate(
            nowMs = now,
            isScreenInteractive = isScreenInteractiveAndUnlocked(),
            foregroundPkg = foregroundPkg,
            isEmergencyOrPartLock = isEmergencyOrPartLock,
            isHomeLauncher = isHome,
            isPackageBlocked = isBlocked,
            isOverlayShowing = overlayManager.isShowing()
        )) {
            AppsLockdownAction.HideOverlay -> {
                cancelPendingFallbackLock()
                lastShownBlockedPackage = ""
                lastShownManualHomeHint = false
                overlayManager.hide()
            }
            is AppsLockdownAction.EnforceBlock -> {
                lastShownBlockedPackage = action.blockedPackage
                lastShownManualHomeHint = action.showManualHomeHint
                enforceBlock(
                    blockedPackage = action.blockedPackage,
                    prefs = prefs,
                    isFullLockdown = false,
                    shouldKickHome = action.shouldKickHome,
                    showManualHomeHint = action.showManualHomeHint
                )
            }
            AppsLockdownAction.None -> {
                if (overlayManager.isShowing() && lastShownBlockedPackage.isNotEmpty()) {
                    val remainingMillis = (prefs.expiresAt - now).coerceAtLeast(0L)
                    overlayManager.updateDetails(
                        blockedPackage = lastShownBlockedPackage,
                        remainingMillis = remainingMillis,
                        expiresAt = prefs.expiresAt,
                        lockdownMode = prefs.lockdownMode,
                        showManualHomeHint = lastShownManualHomeHint
                    )
                }
            }
        }
    }

    private fun handleOverlayReturnHome() {
        val currentPkg = foregroundTracker.currentPackage()
        val prefs = getActiveLockedPrefs()
        val isCurrentBlocked = prefs?.isPackageBlocked(this, currentPkg) == true
        val res = appsLockdownController.onReturnHomeRequested(
            nowMs = System.currentTimeMillis(),
            isCurrentBlocked = isCurrentBlocked
        )
        if (res.hideImmediately) {
            overlayManager.hide()
        }
        if (res.launchHomeIntent) {
            launchHomeScreen()
        }
        if (!isCurrentBlocked) {
            lastShownBlockedPackage = ""
            lastShownManualHomeHint = false
        }
    }

    private fun launchHomeScreen() {
        val homeIntent = EmergencyHelper.createHomeIntent(this)
        try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
                val opts = ActivityOptions.makeBasic()
                    .setPendingIntentBackgroundActivityStartMode(
                        ActivityOptions.MODE_BACKGROUND_ACTIVITY_START_ALLOWED
                    )
                val pi = PendingIntent.getActivity(
                    this,
                    1006,
                    homeIntent,
                    PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
                )
                pi.send(this, 0, null, null, null, null, opts.toBundle())
            } else {
                startActivity(homeIntent)
            }
        } catch (_: Exception) {
            try {
                startActivity(homeIntent)
            } catch (_: Exception) {}
        }
    }

    private fun enforceBlock(
        blockedPackage: String,
        prefs: SubPreferences,
        isFullLockdown: Boolean,
        shouldKickHome: Boolean,
        showManualHomeHint: Boolean
    ) {
        val remainingMillis = (prefs.expiresAt - System.currentTimeMillis()).coerceAtLeast(0L)

        // Pin floating overlay FIRST so visible-window BAL exemption applies if homeIntent is launched
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.M || Settings.canDrawOverlays(this)) {
            overlayManager.show(
                blockedPackage = blockedPackage,
                remainingMillis = remainingMillis,
                expiresAt = prefs.expiresAt,
                lockdownMode = prefs.lockdownMode,
                showManualHomeHint = showManualHomeHint,
                onAfterAttached = if (!isFullLockdown && shouldKickHome) {
                    { launchHomeScreen() }
                } else {
                    null
                }
            )
        } else {
            cancelPendingFallbackLock()
            if (!isFullLockdown && shouldKickHome) {
                launchHomeScreen()
                val runnable = Runnable {
                    pendingFallbackLockRunnable = null
                    launchFullScreenLockIntent(blockedPackage)
                }
                pendingFallbackLockRunnable = runnable
                mainHandler.postDelayed(runnable, 150L)
            } else {
                launchFullScreenLockIntent(blockedPackage)
            }
        }
    }

    private fun cancelPendingFallbackLock() {
        pendingFallbackLockRunnable?.let { mainHandler.removeCallbacks(it) }
        pendingFallbackLockRunnable = null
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
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
                val opts = ActivityOptions.makeBasic()
                    .setPendingIntentBackgroundActivityStartMode(
                        ActivityOptions.MODE_BACKGROUND_ACTIVITY_START_ALLOWED
                    )
                pendingIntent.send(this, 0, null, null, null, null, opts.toBundle())
            } else {
                startActivity(lockIntent)
            }
        } catch (_: Exception) {
            try {
                startActivity(lockIntent)
            } catch (_: Exception) {}
        }
    }

    private fun getForegroundPackageName(blockedPackages: Set<String> = emptySet()): String {
        val now = System.currentTimeMillis()
        val beginTime = foregroundTracker.queryRangeStart(now)
        val records = mutableListOf<UsageEventRecord>()

        try {
            val events = usageStatsManager.queryEvents(beginTime, now)
            val event = UsageEvents.Event()
            while (events.hasNextEvent()) {
                events.getNextEvent(event)
                val pkg = event.packageName ?: ""
                records.add(UsageEventRecord(pkg, event.eventType, event.timeStamp))
            }
        } catch (_: Exception) {}

        val resolved = foregroundTracker.processEvents(records, now, blockedPackages)
        if (resolved.isNotEmpty()) {
            return resolved
        }

        if (foregroundTracker.needsColdStartSeed()) {
            try {
                val stats = usageStatsManager.queryUsageStats(
                    UsageStatsManager.INTERVAL_DAILY,
                    now - 24 * 60 * 60 * 1000L,
                    now
                )
                val top = stats
                    ?.filter { !it.packageName.isNullOrEmpty() && (it.packageName !in ForegroundAppTracker.DEFAULT_IGNORED_PACKAGES || it.packageName in blockedPackages) }
                    ?.maxByOrNull { it.lastTimeUsed }
                    ?.packageName
                foregroundTracker.seedFromFallback(top, blockedPackages)
            } catch (_: Exception) {
                foregroundTracker.seedFromFallback(null, blockedPackages)
            }
        }

        return foregroundTracker.currentPackage()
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
        cancelPendingFallbackLock()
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
