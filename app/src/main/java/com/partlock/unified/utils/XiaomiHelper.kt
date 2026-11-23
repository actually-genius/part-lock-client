package com.partlock.unified.utils

import android.app.AppOpsManager
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.PowerManager
import android.os.Process
import android.provider.Settings

object XiaomiHelper {

    fun isXiaomi(): Boolean {
        val manufacturer = Build.MANUFACTURER.lowercase()
        val brand = Build.BRAND.lowercase()
        return manufacturer.contains("xiaomi") || brand.contains("xiaomi") ||
               manufacturer.contains("redmi") || brand.contains("redmi") ||
               manufacturer.contains("poco") || brand.contains("poco")
    }

    /**
     * Checks if the app is exempt from battery saver / aggressive app sleep.
     */
    fun isIgnoringBatteryOptimizations(context: Context): Boolean {
        val powerManager = context.getSystemService(Context.POWER_SERVICE) as PowerManager
        return powerManager.isIgnoringBatteryOptimizations(context.packageName)
    }

    /**
     * Checks if all critical Xiaomi exemptions are met.
     */
    fun areXiaomiExemptionsMet(context: Context): Boolean {
        if (!isXiaomi()) return true
        return isIgnoringBatteryOptimizations(context) && isMIUIBackgroundPopupAllowed(context)
    }

    /**
     * Checks whether MIUI's "Display pop-up windows while running in the background"
     * permission (Op 10021) is granted.
     */
    fun isMIUIBackgroundPopupAllowed(context: Context): Boolean {
        if (!isXiaomi()) return true
        return try {
            val appOps = context.getSystemService(Context.APP_OPS_SERVICE) as AppOpsManager
            val method = appOps.javaClass.getMethod(
                "checkOpNoThrow",
                Int::class.javaPrimitiveType,
                Int::class.javaPrimitiveType,
                String::class.java
            )
            // OP_BACKGROUND_START_ACTIVITY = 10021
            val result = method.invoke(appOps, 10021, Process.myUid(), context.packageName) as Int
            result == AppOpsManager.MODE_ALLOWED
        } catch (_: Exception) {
            true
        }
    }

    /**
     * Returns an Intent to direct user to MIUI / HyperOS Autostart Management.
     */
    fun getAutostartSettingsIntent(context: Context): Intent? {
        val intents = listOf(
            Intent().setComponent(ComponentName("com.miui.securitycenter", "com.miui.permcenter.autostart.AutoStartManagementActivity")),
            Intent().setComponent(ComponentName("com.miui.securitycenter", "com.miui.powercenter.PowerSettings")),
            Intent().setComponent(ComponentName("com.miui.powercenter", "com.miui.powercenter.PowerSettings")),
            Intent().setComponent(ComponentName("com.letv.android.letvsafe", "com.letv.android.letvsafe.AutobootManageActivity")),
            Intent().setComponent(ComponentName("com.huawei.systemmanager", "com.huawei.systemmanager.optimize.process.ProtectActivity")),
            Intent().setComponent(ComponentName("com.coloros.safecenter", "com.coloros.safecenter.permission.startup.StartupAppListActivity")),
            Intent().setComponent(ComponentName("com.oppo.safe", "com.oppo.safe.permission.startup.StartupAppListActivity")),
            Intent().setComponent(ComponentName("com.iqoo.secure", "com.iqoo.secure.ui.phoneoptimize.AddWhiteListActivity")),
            Intent().setComponent(ComponentName("com.vivo.permissionmanager", "com.vivo.permissionmanager.activity.BgStartUpManagerActivity"))
        )

        for (intent in intents) {
            if (context.packageManager.resolveActivity(intent, 0) != null) {
                intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                return intent
            }
        }
        return null
    }

    /**
     * Directs user to MIUI / HyperOS Autostart Management.
     */
    fun openAutostartSettings(context: Context) {
        val intent = getAutostartSettingsIntent(context)
        if (intent != null) {
            context.startActivity(intent)
            return
        }
        openAppDetails(context)
    }

    /**
     * Returns an Intent to direct user to MIUI permissions editor.
     */
    fun getMIUIPermissionsEditorIntent(context: Context): Intent? {
        val intents = listOf(
            Intent("miui.intent.action.APP_PERM_EDITOR").apply {
                setClassName("com.miui.securitycenter", "com.miui.permcenter.permissions.PermissionsEditorActivity")
                putExtra("extra_pkgname", context.packageName)
            },
            Intent("miui.intent.action.APP_PERM_EDITOR").apply {
                setClassName("com.miui.securitycenter", "com.miui.permcenter.permissions.AppPermissionsEditorActivity")
                putExtra("extra_pkgname", context.packageName)
            },
            Intent("miui.intent.action.APP_PERM_EDITOR").apply {
                putExtra("extra_pkgname", context.packageName)
            }
        )

        for (intent in intents) {
            if (context.packageManager.resolveActivity(intent, 0) != null) {
                intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                return intent
            }
        }
        return null
    }

    /**
     * Opens MIUI permissions editor for "Display pop-up windows while running in the background".
     */
    fun openMIUIPermissionsEditor(context: Context) {
        val intent = getMIUIPermissionsEditorIntent(context)
        if (intent != null) {
            context.startActivity(intent)
            return
        }
        openAppDetails(context)
    }

    /**
     * Requests battery optimization exemption.
     */
    fun requestIgnoreBatteryOptimization(context: Context) {
        try {
            val intent = Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS).apply {
                data = Uri.parse("package:${context.packageName}")
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            context.startActivity(intent)
        } catch (_: Exception) {
            val intent = Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS).apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            context.startActivity(intent)
        }
    }

    private fun openAppDetails(context: Context) {
        val intent = Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS).apply {
            data = Uri.fromParts("package", context.packageName, null)
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        context.startActivity(intent)
    }
}
