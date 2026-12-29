package com.partlock.unified.sub.service

sealed class AppsLockdownAction {
    object None : AppsLockdownAction()
    object HideOverlay : AppsLockdownAction()
    data class EnforceBlock(
        val blockedPackage: String,
        val shouldKickHome: Boolean,
        val showManualHomeHint: Boolean
    ) : AppsLockdownAction()
}

data class ReturnHomeResult(
    val hideImmediately: Boolean,
    val launchHomeIntent: Boolean
)

/**
 * State machine for APPS_LOCKDOWN mode so behavior is consistent across stock Android,
 * Xiaomi MIUI/HyperOS, Samsung OneUI, Oppo/Realme, and Vivo devices — including devices
 * that restrict background startActivity() calls.
 */
class AppsLockdownController(
    private val homeKickCooldownMs: Long = DEFAULT_HOME_KICK_COOLDOWN_MS,
    private val maxAutoKicksPerEntry: Int = DEFAULT_MAX_AUTO_KICKS_PER_ENTRY,
    private val returnHomeGraceMs: Long = DEFAULT_RETURN_HOME_GRACE_MS
) {
    companion object {
        const val DEFAULT_HOME_KICK_COOLDOWN_MS = 2_000L
        const val DEFAULT_MAX_AUTO_KICKS_PER_ENTRY = 2
        const val DEFAULT_RETURN_HOME_GRACE_MS = 600L
    }

    private var activeBlockedPackage: String? = null
    private var lastKickedPackage: String? = null
    private var lastHomeKickMs: Long = 0L
    private var autoKickCount: Int = 0
    private var overlayDismissedOnHome: Boolean = false
    private var awaitingManualHomeExit: Boolean = false
    private var pendingDismissGraceUntilMs: Long = 0L

    fun evaluate(
        nowMs: Long,
        isScreenInteractive: Boolean,
        foregroundPkg: String,
        isEmergencyOrPartLock: Boolean,
        isHomeLauncher: Boolean,
        isPackageBlocked: Boolean,
        isOverlayShowing: Boolean
    ): AppsLockdownAction {
        if (!isScreenInteractive) {
            reset()
            return if (isOverlayShowing) AppsLockdownAction.HideOverlay else AppsLockdownAction.None
        }

        if (foregroundPkg.isEmpty()) {
            return AppsLockdownAction.None
        }

        if (isEmergencyOrPartLock) {
            reset()
            return if (isOverlayShowing) AppsLockdownAction.HideOverlay else AppsLockdownAction.None
        }

        if (isPackageBlocked) {
            if (nowMs < pendingDismissGraceUntilMs) {
                return AppsLockdownAction.None
            }
            if (pendingDismissGraceUntilMs > 0L) {
                pendingDismissGraceUntilMs = 0L
                awaitingManualHomeExit = true
            }

            overlayDismissedOnHome = false
            activeBlockedPackage = foregroundPkg

            if (foregroundPkg != lastKickedPackage) {
                lastKickedPackage = foregroundPkg
                autoKickCount = 0
                lastHomeKickMs = 0L
            }

            val canAutoKick = autoKickCount < maxAutoKicksPerEntry &&
                (lastHomeKickMs == 0L || nowMs - lastHomeKickMs >= homeKickCooldownMs)

            if (canAutoKick) {
                autoKickCount++
                lastHomeKickMs = nowMs
            }

            val showHint = awaitingManualHomeExit ||
                (autoKickCount >= maxAutoKicksPerEntry && nowMs - lastHomeKickMs >= 500L)

            return AppsLockdownAction.EnforceBlock(
                blockedPackage = foregroundPkg,
                shouldKickHome = canAutoKick,
                showManualHomeHint = showHint
            )
        }

        if (isHomeLauncher) {
            pendingDismissGraceUntilMs = 0L
            lastKickedPackage = null
            autoKickCount = 0

            if (awaitingManualHomeExit || overlayDismissedOnHome) {
                activeBlockedPackage = null
                awaitingManualHomeExit = false
                overlayDismissedOnHome = false
                return if (isOverlayShowing) AppsLockdownAction.HideOverlay else AppsLockdownAction.None
            }

            if (!isOverlayShowing) {
                activeBlockedPackage = null
            }
            return AppsLockdownAction.None
        }

        // Keep an active blocked-app overlay visible even if a non-launcher / transient
        // package resumes after kicking the blocked app, until the user explicitly dismisses it
        // (Return Home / Back), opens Emergency/PartLock, locks the screen, or policy unblocks it.
        if (isOverlayShowing && activeBlockedPackage != null && !awaitingManualHomeExit && !overlayDismissedOnHome) {
            return AppsLockdownAction.None
        }

        // Any other foreground package in APPS_LOCKDOWN is allowed (not in blockedPackages).
        reset()
        return if (isOverlayShowing) AppsLockdownAction.HideOverlay else AppsLockdownAction.None
    }

    fun onReturnHomeRequested(nowMs: Long, isCurrentBlocked: Boolean): ReturnHomeResult {
        if (!isCurrentBlocked) {
            overlayDismissedOnHome = true
            awaitingManualHomeExit = false
            pendingDismissGraceUntilMs = 0L
            activeBlockedPackage = null
            return ReturnHomeResult(hideImmediately = true, launchHomeIntent = false)
        }

        pendingDismissGraceUntilMs = nowMs + returnHomeGraceMs
        awaitingManualHomeExit = true
        return ReturnHomeResult(hideImmediately = true, launchHomeIntent = true)
    }

    /**
     * Returns true if an active APPS_LOCKDOWN overlay should be hidden because
     * the previously blocked package was removed from the blacklist.
     */
    fun shouldHideAfterPolicyUpdate(isStillBlocked: (String) -> Boolean): Boolean {
        val pkg = activeBlockedPackage ?: return false
        if (!isStillBlocked(pkg)) {
            reset()
            return true
        }
        return false
    }

    fun reset() {
        activeBlockedPackage = null
        lastKickedPackage = null
        lastHomeKickMs = 0L
        autoKickCount = 0
        overlayDismissedOnHome = false
        awaitingManualHomeExit = false
        pendingDismissGraceUntilMs = 0L
    }
}
