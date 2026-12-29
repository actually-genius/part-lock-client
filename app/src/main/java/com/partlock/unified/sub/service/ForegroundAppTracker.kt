package com.partlock.unified.sub.service

/**
 * Lightweight representation of a system UsageEvents.Event so foreground
 * detection can be unit-tested independently of Android framework classes.
 */
data class UsageEventRecord(
    val packageName: String,
    val eventType: Int,
    val timestamp: Long
)

/**
 * Tracks the active foreground application incrementally using UsageEvents.
 *
 * Avoids short fixed-window cliffs (e.g. 30s) and noisy UsageStats bucket
 * fallbacks so staying on Home or inside an app never degrades into stale
 * blocked-package false positives.
 */
class ForegroundAppTracker(
    private val baseIgnoredPackages: Set<String> = DEFAULT_IGNORED_PACKAGES
) {
    private var lastEventTimestamp: Long = 0L
    private var cachedPackage: String = ""
    private var hasSeededOnce: Boolean = false

    companion object {
        const val EVENT_ACTIVITY_RESUMED = 1 // UsageEvents.Event.ACTIVITY_RESUMED / MOVE_TO_FOREGROUND
        const val EVENT_ACTIVITY_PAUSED = 2  // UsageEvents.Event.ACTIVITY_PAUSED / MOVE_TO_BACKGROUND
        const val EVENT_SCREEN_NON_INTERACTIVE = 16
        const val EVENT_KEYGUARD_SHOWN = 17
        const val EVENT_ACTIVITY_STOPPED = 23

        const val INITIAL_LOOKBACK_MS = 30L * 60L * 1000L
        const val INCREMENTAL_OVERLAP_MS = 2_000L

        val DEFAULT_IGNORED_PACKAGES = setOf(
            "com.android.systemui",
            "android",
            "com.google.android.gms",
            "com.google.android.inputmethod.latin",
            "com.samsung.android.honeyboard",
            "com.touchtype.swiftkey",
            "com.samsung.android.app.cocktailbarservice",
            "com.miui.securityadd",
            "com.miui.guardprovider",
            "com.miui.securitycenter",
            "com.miui.powerkeeper",
            "com.miui.freeform",
            "com.miui.personalassistant",
            "com.mi.globalminusscreen",
            "com.samsung.android.app.spage",
            "com.lbe.security.miui",
            "com.android.intentresolver",
            "com.google.android.permissioncontroller",
            "com.android.permissioncontroller"
        )
    }

    fun queryRangeStart(nowMs: Long): Long {
        if (lastEventTimestamp <= 0L || lastEventTimestamp > nowMs) {
            return (nowMs - INITIAL_LOOKBACK_MS).coerceAtLeast(0L)
        }
        return (lastEventTimestamp - INCREMENTAL_OVERLAP_MS)
            .coerceAtLeast((nowMs - INITIAL_LOOKBACK_MS).coerceAtLeast(0L))
    }

    fun currentPackage(): String = cachedPackage

    fun needsColdStartSeed(): Boolean = !hasSeededOnce && cachedPackage.isEmpty()

    fun seedFromFallback(packageName: String?, blockedPackages: Set<String> = emptySet()) {
        hasSeededOnce = true
        if (!packageName.isNullOrEmpty() && !isIgnored(packageName, blockedPackages)) {
            cachedPackage = packageName
        }
    }

    fun reset() {
        lastEventTimestamp = 0L
        cachedPackage = ""
        hasSeededOnce = false
    }

    fun processEvents(
        events: Iterable<UsageEventRecord>,
        nowMs: Long,
        blockedPackages: Set<String> = emptySet()
    ): String {
        if (lastEventTimestamp > nowMs) {
            lastEventTimestamp = 0L
            cachedPackage = ""
        }

        var latestResumedPkg: String? = null
        var latestResumedTs = 0L
        var latestInvalidatedTs = 0L
        var maxEventTs = lastEventTimestamp

        for (event in events) {
            if (event.timestamp > maxEventTs) {
                maxEventTs = event.timestamp
            }

            when (event.eventType) {
                EVENT_ACTIVITY_RESUMED -> {
                    val pkg = event.packageName
                    if (pkg.isNotEmpty() && !isIgnored(pkg, blockedPackages) && event.timestamp >= latestResumedTs) {
                        latestResumedTs = event.timestamp
                        latestResumedPkg = pkg
                    }
                }
                EVENT_ACTIVITY_STOPPED -> {
                    val active = latestResumedPkg ?: cachedPackage
                    if (event.packageName.isNotEmpty() &&
                        event.packageName == active &&
                        event.timestamp > latestResumedTs
                    ) {
                        if (event.timestamp > latestInvalidatedTs) {
                            latestInvalidatedTs = event.timestamp
                        }
                    }
                }
                EVENT_SCREEN_NON_INTERACTIVE, EVENT_KEYGUARD_SHOWN -> {
                    if (event.timestamp > latestResumedTs && event.timestamp > latestInvalidatedTs) {
                        latestInvalidatedTs = event.timestamp
                    }
                }
            }
        }

        if (maxEventTs > lastEventTimestamp) {
            lastEventTimestamp = maxEventTs
        }

        if (latestResumedPkg != null) {
            hasSeededOnce = true
            cachedPackage = if (latestInvalidatedTs > latestResumedTs) "" else latestResumedPkg
        } else if (latestInvalidatedTs > 0L) {
            cachedPackage = ""
        }

        return cachedPackage
    }

    private fun isIgnored(packageName: String, blockedPackages: Set<String>): Boolean {
        return packageName in baseIgnoredPackages && packageName !in blockedPackages
    }
}
