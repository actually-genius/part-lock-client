package com.partlock.unified.utils

import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build

object EmergencyHelper {

    private val KNOWN_DIALERS = setOf(
        "com.android.phone",
        "com.google.android.dialer",
        "com.android.dialer",
        "com.android.contacts",
        "com.samsung.android.dialer",
        "com.samsung.android.incallui",
        "com.android.incallui",
        "com.google.android.incallui",
        "com.android.server.telecom",
        "com.android.emergency",
        "com.google.android.apps.safetyhub"
    )

    private val KNOWN_LAUNCHERS = setOf(
        "com.miui.home",
        "com.mi.android.globallauncher",
        "com.sec.android.app.launcher",
        "com.google.android.apps.nexuslauncher",
        "com.android.launcher3",
        "com.android.launcher",
        "com.huawei.android.launcher",
        "com.hihonor.android.launcher",
        "com.oppo.launcher",
        "com.coloros.launcher",
        "com.oneplus.launcher",
        "net.oneplus.launcher",
        "com.bbk.launcher2",
        "com.vivo.launcher",
        "com.motorola.launcher3",
        "com.nothing.launcher",
        "com.asus.launcher",
        "com.sonyericsson.home",
        "com.transsion.XOSLauncher",
        "com.transsion.hios.launcher",
        "com.teslacoilsw.launcher"
    )

    /**
     * Universal Emergency Dialer launcher.
     * Tries multiple standard and vendor-specific emergency dialer intents.
     */
    fun openEmergencyDialer(context: Context): Boolean {
        val dialIntents = listOf(
            Intent(Intent.ACTION_DIAL, Uri.parse("tel:")),
            Intent(Intent.ACTION_DIAL),
            Intent("android.intent.action.CALL_BUTTON"),
            Intent("com.android.phone.EmergencyDialer.DIAL"),
            Intent(Intent.ACTION_VIEW, Uri.parse("tel:"))
        )

        for (intent in dialIntents) {
            try {
                intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                context.startActivity(intent)
                return true
            } catch (_: Exception) {}
        }
        return false
    }

    /**
     * Checks if package is an emergency/system telephony dialer (excluding PartLock).
     */
    fun isEmergencyDialer(context: Context, packageName: String): Boolean {
        if (packageName.isEmpty()) return false
        if (KNOWN_DIALERS.contains(packageName)) return true

        try {
            val dialIntent = Intent(Intent.ACTION_DIAL, Uri.parse("tel:112"))
            val pm = context.packageManager
            val resolveInfo = pm.resolveActivity(dialIntent, 0)
            if (resolveInfo?.activityInfo?.packageName == packageName) {
                return true
            }
            val matches = queryActivities(pm, dialIntent)
            if (matches.any { it == packageName }) {
                return true
            }
        } catch (_: Exception) {}

        return false
    }

    /**
     * Checks if package is PartLock itself or an emergency/system telephony dialer.
     */
    fun isEmergencyDialerOrPartLock(context: Context, packageName: String): Boolean {
        if (packageName.isEmpty()) return false
        if (packageName == context.packageName) return true
        return isEmergencyDialer(context, packageName)
    }

    /**
     * Checks if package is a Home Launcher (so user can view home screen & tap allowed apps).
     */
    fun isHomeLauncher(context: Context, packageName: String): Boolean {
        if (packageName.isEmpty()) return false
        if (KNOWN_LAUNCHERS.contains(packageName)) return true

        try {
            val homeIntent = Intent(Intent.ACTION_MAIN).apply {
                addCategory(Intent.CATEGORY_HOME)
            }
            val pm = context.packageManager
            val resolveInfo = pm.resolveActivity(homeIntent, PackageManager.MATCH_DEFAULT_ONLY)
            val resolvedPkg = resolveInfo?.activityInfo?.packageName
            if (!resolvedPkg.isNullOrEmpty() && resolvedPkg != "android" && resolvedPkg == packageName) {
                return true
            }
            val allLaunchers = queryActivities(pm, homeIntent)
            if (allLaunchers.any { it == packageName }) {
                return true
            }
        } catch (_: Exception) {}

        return false
    }

    fun createHomeIntent(context: Context): Intent {
        val homeIntent = Intent(Intent.ACTION_MAIN).apply {
            addCategory(Intent.CATEGORY_HOME)
            flags = Intent.FLAG_ACTIVITY_NEW_TASK
        }
        try {
            val resolveInfo = context.packageManager.resolveActivity(homeIntent, PackageManager.MATCH_DEFAULT_ONLY)
            val resolvedPkg = resolveInfo?.activityInfo?.packageName
            if (!resolvedPkg.isNullOrEmpty() && resolvedPkg != "android" && resolvedPkg != context.packageName) {
                homeIntent.setPackage(resolvedPkg)
            }
        } catch (_: Exception) {}
        return homeIntent
    }

    fun isEmergencyOrSystemPackage(context: Context, packageName: String): Boolean {
        return isEmergencyDialerOrPartLock(context, packageName) || isHomeLauncher(context, packageName)
    }

    private fun queryActivities(pm: PackageManager, intent: Intent): List<String> {
        val infos = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            pm.queryIntentActivities(intent, PackageManager.ResolveInfoFlags.of(0))
        } else {
            @Suppress("DEPRECATION")
            pm.queryIntentActivities(intent, 0)
        }
        return infos.mapNotNull { it.activityInfo?.packageName }
            .filter { it.isNotEmpty() && it != "android" }
    }
}
