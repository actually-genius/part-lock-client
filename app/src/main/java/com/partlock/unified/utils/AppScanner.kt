package com.partlock.unified.utils

import android.content.Context
import android.content.Intent
import android.content.pm.ApplicationInfo
import android.content.pm.PackageManager
import android.os.Build

data class ScannedApp(
    val packageName: String,
    val label: String,
    val isSystemApp: Boolean,
    val category: String
)

object AppScanner {

    fun getInstalledLaunchableApps(context: Context): List<ScannedApp> {
        val pm = context.packageManager
        val intent = Intent(Intent.ACTION_MAIN, null).apply {
            addCategory(Intent.CATEGORY_LAUNCHER)
        }

        val resolveInfos = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            pm.queryIntentActivities(intent, PackageManager.ResolveInfoFlags.of(0))
        } else {
            @Suppress("DEPRECATION")
            pm.queryIntentActivities(intent, 0)
        }

        val appsList = mutableListOf<ScannedApp>()
        val seenPackages = mutableSetOf<String>()

        for (info in resolveInfos) {
            val pkg = info.activityInfo.packageName
            if (pkg == context.packageName || seenPackages.contains(pkg)) continue
            seenPackages.add(pkg)

            val label = info.loadLabel(pm).toString()
            val isSystem = try {
                val appInfo = pm.getApplicationInfo(pkg, 0)
                (appInfo.flags and ApplicationInfo.FLAG_SYSTEM) != 0
            } catch (e: Exception) {
                false
            }

            val category = categorizeApp(pkg, label)
            appsList.add(ScannedApp(packageName = pkg, label = label, isSystemApp = isSystem, category = category))
        }

        return appsList.sortedBy { it.label.lowercase() }
    }

    private fun categorizeApp(packageName: String, label: String): String {
        val lowerPkg = packageName.lowercase()
        val lowerLabel = label.lowercase()

        return when {
            lowerPkg.contains("instagram") || lowerPkg.contains("facebook") ||
            lowerPkg.contains("twitter") || lowerPkg.contains("tiktok") ||
            lowerPkg.contains("snapchat") || lowerPkg.contains("reddit") ||
            lowerPkg.contains("telegram") || lowerPkg.contains("whatsapp") ||
            lowerPkg.contains("discord") || lowerPkg.contains("threads") ||
            lowerPkg.contains("imo") || lowerPkg.contains("soroush") ||
            lowerPkg.contains("mmdt") || lowerPkg.contains("bale") ||
            lowerPkg.contains("eitaa") || lowerPkg.contains("rubika") ||
            lowerPkg.contains("gap") || lowerPkg.contains("shad") ||
            lowerPkg.contains("skype") || lowerPkg.contains("viber") ||
            lowerPkg.contains("signal") || lowerPkg.contains("wechat") ||
            lowerLabel.contains("سروش") || lowerLabel.contains("ایتا") ||
            lowerLabel.contains("بله") || lowerLabel.contains("روبیکا") ||
            lowerLabel.contains("imo") -> "Social"

            lowerPkg.contains("game") || lowerPkg.contains("pubg") ||
            lowerPkg.contains("clash") || lowerPkg.contains("genshin") ||
            lowerPkg.contains("candycrush") || lowerPkg.contains("roblox") -> "Games"

            lowerPkg.contains("youtube") || lowerPkg.contains("netflix") ||
            lowerPkg.contains("spotify") || lowerPkg.contains("twitch") ||
            lowerPkg.contains("primevideo") -> "Entertainment"

            lowerPkg.contains("docs") || lowerPkg.contains("sheets") ||
            lowerPkg.contains("notion") || lowerPkg.contains("anki") ||
            lowerPkg.contains("calculator") || lowerPkg.contains("calendar") ||
            lowerPkg.contains("classroom") || lowerPkg.contains("keep") -> "Productivity"

            lowerPkg.contains("phone") || lowerPkg.contains("dialer") ||
            lowerPkg.contains("contacts") || lowerPkg.contains("telecom") -> "Communication"

            else -> "Other"
        }
    }
}
