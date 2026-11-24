package com.partlock.unified.utils

import android.content.Context
import android.content.Intent
import android.net.Uri

object EmergencyHelper {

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

        // Known telephony, dialer & emergency packages across Android brands
        val knownDialers = setOf(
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
        if (knownDialers.contains(packageName)) return true

        // Check if package resolves to the ACTION_DIAL intent
        try {
            val dialIntent = Intent(Intent.ACTION_DIAL, Uri.parse("tel:112"))
            val resolveInfo = context.packageManager.resolveActivity(dialIntent, 0)
            if (resolveInfo?.activityInfo?.packageName == packageName) {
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

        // Always exempt PartLock itself
        if (packageName == context.packageName) return true

        return isEmergencyDialer(context, packageName)
    }

    /**
     * Checks if package is the default Home Launcher (so user can view home screen & tap allowed apps).
     */
    fun isHomeLauncher(context: Context, packageName: String): Boolean {
        if (packageName.isEmpty()) return false

        val knownLaunchers = setOf(
            "com.miui.home",
            "com.sec.android.app.launcher",
            "com.google.android.apps.nexuslauncher",
            "com.android.launcher3",
            "com.huawei.android.launcher",
            "com.oppo.launcher",
            "com.oneplus.launcher"
        )
        if (knownLaunchers.contains(packageName)) return true

        try {
            val homeIntent = Intent(Intent.ACTION_MAIN).apply {
                addCategory(Intent.CATEGORY_HOME)
            }
            val resolveInfo = context.packageManager.resolveActivity(homeIntent, 0)
            if (resolveInfo?.activityInfo?.packageName == packageName) {
                return true
            }
        } catch (_: Exception) {}

        return false
    }

    fun isEmergencyOrSystemPackage(context: Context, packageName: String): Boolean {
        return isEmergencyDialerOrPartLock(context, packageName) || isHomeLauncher(context, packageName)
    }
}
