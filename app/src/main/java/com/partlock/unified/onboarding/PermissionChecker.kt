package com.partlock.unified.onboarding

import android.app.AppOpsManager
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.PowerManager
import android.os.Process
import android.provider.Settings
import androidx.core.app.NotificationManagerCompat
import com.partlock.unified.profile.ProfileRole

data class PermissionItem(
    val id: String,
    val title: String,
    val rationale: String,
    val instructions: String,
    val isGranted: Boolean,
    val intentAction: () -> Intent
)

open class PermissionChecker(protected val context: Context) {

    open fun isOverlayGranted(): Boolean {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
            Settings.canDrawOverlays(context)
        } else {
            true
        }
    }

    open fun isUsageAccessGranted(): Boolean {
        return try {
            val appOps = context.getSystemService(Context.APP_OPS_SERVICE) as? AppOpsManager ?: return false
            val mode = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                appOps.unsafeCheckOpNoThrow(
                    AppOpsManager.OPSTR_GET_USAGE_STATS,
                    Process.myUid(),
                    context.packageName
                )
            } else {
                @Suppress("DEPRECATION")
                appOps.checkOpNoThrow(
                    AppOpsManager.OPSTR_GET_USAGE_STATS,
                    Process.myUid(),
                    context.packageName
                )
            }
            mode == AppOpsManager.MODE_ALLOWED
        } catch (_: Exception) {
            false
        }
    }

    open fun isNotificationsGranted(): Boolean {
        return NotificationManagerCompat.from(context).areNotificationsEnabled()
    }

    open fun isBatteryOptimizationExempt(): Boolean {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
            val pm = context.getSystemService(Context.POWER_SERVICE) as? PowerManager ?: return false
            pm.isIgnoringBatteryOptimizations(context.packageName)
        } else {
            true
        }
    }

    fun getPermissionsForRole(role: ProfileRole): List<PermissionItem> {
        val packageName = context.packageName

        return when (role) {
            ProfileRole.SUB -> listOf(
                PermissionItem(
                    id = "overlay",
                    title = "Display Over Other Apps (Overlay)",
                    rationale = "Required to enforce full-screen focus overlay and prevent access to blocked apps during active lock sessions.",
                    instructions = "Tap 'Grant Permission', find PartLock in the system list, and enable 'Allow display over other apps'.",
                    isGranted = isOverlayGranted(),
                    intentAction = {
                        Intent(
                            Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
                            Uri.parse("package:$packageName")
                        ).apply { addFlags(Intent.FLAG_ACTIVITY_NEW_TASK) }
                    }
                ),
                PermissionItem(
                    id = "usage_access",
                    title = "Usage Access",
                    rationale = "Allows PartLock to inspect the active foreground package in real-time to detect when a blocked app is opened.",
                    instructions = "Tap 'Grant Permission', select PartLock in Usage Access settings, and toggle the switch to ON.",
                    isGranted = isUsageAccessGranted(),
                    intentAction = {
                        Intent(Settings.ACTION_USAGE_ACCESS_SETTINGS).apply {
                            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                        }
                    }
                ),
                PermissionItem(
                    id = "notifications",
                    title = "Notifications",
                    rationale = "Ensures persistent foreground lock enforcement service notifications and security tamper alerts are visible.",
                    instructions = "Tap 'Grant Permission' and choose 'Allow' on the system notification prompt.",
                    isGranted = isNotificationsGranted(),
                    intentAction = {
                        Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS).apply {
                            putExtra(Settings.EXTRA_APP_PACKAGE, packageName)
                            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                        }
                    }
                ),
                PermissionItem(
                    id = "battery_optimization",
                    title = "Battery Optimization Exemption",
                    rationale = "Prevents Android OS and MIUI/HyperOS background task killers from terminating lock enforcement.",
                    instructions = "Tap 'Grant Permission' and select 'Don't optimize' or 'No restrictions' for PartLock.",
                    isGranted = isBatteryOptimizationExempt(),
                    intentAction = {
                        Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS).apply {
                            data = Uri.parse("package:$packageName")
                            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                        }
                    }
                )
            )

            ProfileRole.DOM -> listOf(
                PermissionItem(
                    id = "notifications",
                    title = "Notifications",
                    rationale = "Required for instant delivery of Sub tamper alerts, failsafe warnings, and real-time device status updates.",
                    instructions = "Tap 'Grant Permission' and allow notifications for PartLock.",
                    isGranted = isNotificationsGranted(),
                    intentAction = {
                        Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS).apply {
                            putExtra(Settings.EXTRA_APP_PACKAGE, packageName)
                            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                        }
                    }
                ),
                PermissionItem(
                    id = "battery_optimization",
                    title = "Battery Optimization Exemption",
                    rationale = "Maintains persistent WebSocket supervision connection to receive tamper alerts immediately while in background.",
                    instructions = "Tap 'Grant Permission' and select 'No restrictions' or 'Don't optimize' for PartLock.",
                    isGranted = isBatteryOptimizationExempt(),
                    intentAction = {
                        Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS).apply {
                            data = Uri.parse("package:$packageName")
                            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                        }
                    }
                )
            )
        }
    }
}
