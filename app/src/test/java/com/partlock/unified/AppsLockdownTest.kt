package com.partlock.unified

import android.content.ContextWrapper
import android.content.pm.PackageManager
import com.partlock.unified.sub.data.SubPreferences
import com.partlock.unified.sub.service.AppsLockdownAction
import com.partlock.unified.sub.service.AppsLockdownController
import com.partlock.unified.sub.service.ForegroundAppTracker
import com.partlock.unified.sub.service.UsageEventRecord
import org.junit.Assert.*
import org.junit.Test

class AppsLockdownTest {

    private class FakeAppContext : ContextWrapper(null) {
        override fun getPackageName(): String = "com.partlock.unified"
        override fun getPackageManager(): PackageManager {
            throw UnsupportedOperationException("No PackageManager in unit test")
        }
    }

    @Test
    fun foregroundTrackerRemembersAppPastThirtySeconds() {
        val tracker = ForegroundAppTracker()
        val t0 = 1_000_000L

        val initial = tracker.processEvents(
            events = listOf(
                UsageEventRecord("com.instagram.android", ForegroundAppTracker.EVENT_ACTIVITY_RESUMED, t0 - 5_000L),
                UsageEventRecord("com.miui.home", ForegroundAppTracker.EVENT_ACTIVITY_RESUMED, t0 - 1_000L),
                UsageEventRecord("com.instagram.android", ForegroundAppTracker.EVENT_ACTIVITY_STOPPED, t0 - 500L)
            ),
            nowMs = t0
        )
        assertEquals("com.miui.home", initial)

        // 5 minutes later with zero new events (previous implementation dropped after 30s!)
        val fiveMinutesLater = t0 + 5 * 60 * 1000L
        val afterIdle = tracker.processEvents(events = emptyList(), nowMs = fiveMinutesLater)
        assertEquals("com.miui.home", afterIdle)
        assertFalse(tracker.needsColdStartSeed())
    }

    @Test
    fun foregroundTrackerDoesNotLetPreviousAppStopClearNewApp() {
        val tracker = ForegroundAppTracker()
        val t0 = 2_000_000L

        val pkg = tracker.processEvents(
            events = listOf(
                UsageEventRecord("com.instagram.android", ForegroundAppTracker.EVENT_ACTIVITY_RESUMED, t0 + 100),
                UsageEventRecord("com.android.chrome", ForegroundAppTracker.EVENT_ACTIVITY_RESUMED, t0 + 400),
                UsageEventRecord("com.instagram.android", ForegroundAppTracker.EVENT_ACTIVITY_STOPPED, t0 + 800)
            ),
            nowMs = t0 + 1000
        )
        assertEquals("com.android.chrome", pkg)
    }

    @Test
    fun foregroundTrackerIgnoresSystemUiUnlessExplicitlyBlocked() {
        val tracker = ForegroundAppTracker()
        val t0 = 3_000_000L

        val pkgDefault = tracker.processEvents(
            events = listOf(
                UsageEventRecord("com.android.chrome", ForegroundAppTracker.EVENT_ACTIVITY_RESUMED, t0 + 100),
                UsageEventRecord("com.miui.securitycenter", ForegroundAppTracker.EVENT_ACTIVITY_RESUMED, t0 + 200)
            ),
            nowMs = t0 + 300,
            blockedPackages = emptySet()
        )
        assertEquals("com.android.chrome", pkgDefault)

        val pkgBlocked = tracker.processEvents(
            events = listOf(
                UsageEventRecord("com.android.chrome", ForegroundAppTracker.EVENT_ACTIVITY_RESUMED, t0 + 100),
                UsageEventRecord("com.miui.securitycenter", ForegroundAppTracker.EVENT_ACTIVITY_RESUMED, t0 + 400)
            ),
            nowMs = t0 + 500,
            blockedPackages = setOf("com.miui.securitycenter")
        )
        assertEquals("com.miui.securitycenter", pkgBlocked)
    }

    @Test
    fun appsLockdownStandardKickAndReturnHomeFlow() {
        val controller = AppsLockdownController()
        var now = 10_000L

        // 1. User opens blocked app
        val a1 = controller.evaluate(
            nowMs = now,
            isScreenInteractive = true,
            foregroundPkg = "com.instagram.android",
            isEmergencyOrPartLock = false,
            isHomeLauncher = false,
            isPackageBlocked = true,
            isOverlayShowing = false
        )
        assertEquals(
            AppsLockdownAction.EnforceBlock("com.instagram.android", shouldKickHome = true, showManualHomeHint = false),
            a1
        )

        // 2. OS transitions to Home Launcher; overlay stays visible until user dismisses
        now += 250L
        val a2 = controller.evaluate(
            nowMs = now,
            isScreenInteractive = true,
            foregroundPkg = "com.sec.android.app.launcher",
            isEmergencyOrPartLock = false,
            isHomeLauncher = true,
            isPackageBlocked = false,
            isOverlayShowing = true
        )
        assertEquals(AppsLockdownAction.None, a2)

        // 3. User taps Return Home on overlay
        val dismiss = controller.onReturnHomeRequested(now, isCurrentBlocked = false)
        assertTrue(dismiss.hideImmediately)
        assertFalse(dismiss.launchHomeIntent)

        now += 250L
        val a3 = controller.evaluate(
            nowMs = now,
            isScreenInteractive = true,
            foregroundPkg = "com.sec.android.app.launcher",
            isEmergencyOrPartLock = false,
            isHomeLauncher = true,
            isPackageBlocked = false,
            isOverlayShowing = false
        )
        assertEquals(AppsLockdownAction.None, a3)
    }

    @Test
    fun appsLockdownHandlesOemBlockedHomeStartWithoutSpammingAndAutoHidesOnManualHome() {
        val controller = AppsLockdownController()
        var now = 20_000L

        // 1. Blocked app opened -> first kick
        val first = controller.evaluate(
            nowMs = now,
            isScreenInteractive = true,
            foregroundPkg = "com.zhiliaoapp.musically",
            isEmergencyOrPartLock = false,
            isHomeLauncher = false,
            isPackageBlocked = true,
            isOverlayShowing = false
        ) as AppsLockdownAction.EnforceBlock
        assertTrue(first.shouldKickHome)

        // 2. 250ms later, still in blocked app (OEM blocked background start) -> NO spam kick!
        now += 250L
        val second = controller.evaluate(
            nowMs = now,
            isScreenInteractive = true,
            foregroundPkg = "com.zhiliaoapp.musically",
            isEmergencyOrPartLock = false,
            isHomeLauncher = false,
            isPackageBlocked = true,
            isOverlayShowing = true
        ) as AppsLockdownAction.EnforceBlock
        assertFalse(second.shouldKickHome)

        // 3. User taps Return Home while still stuck in blocked app
        val returnRes = controller.onReturnHomeRequested(now, isCurrentBlocked = true)
        assertTrue(returnRes.hideImmediately)
        assertTrue(returnRes.launchHomeIntent)

        // During 600ms grace period, controller waits for OS transition
        now += 250L
        assertEquals(
            AppsLockdownAction.None,
            controller.evaluate(now, true, "com.zhiliaoapp.musically", false, false, true, false)
        )

        // After grace period, if OEM STILL blocked homeIntent, overlay re-shows with manual home hint
        now += 500L
        val reshow = controller.evaluate(
            nowMs = now,
            isScreenInteractive = true,
            foregroundPkg = "com.zhiliaoapp.musically",
            isEmergencyOrPartLock = false,
            isHomeLauncher = false,
            isPackageBlocked = true,
            isOverlayShowing = false
        ) as AppsLockdownAction.EnforceBlock
        assertTrue(reshow.showManualHomeHint)

        // 4. User manually presses device Home button -> overlay hides automatically on Home
        now += 250L
        val onManualHome = controller.evaluate(
            nowMs = now,
            isScreenInteractive = true,
            foregroundPkg = "com.miui.home",
            isEmergencyOrPartLock = false,
            isHomeLauncher = true,
            isPackageBlocked = false,
            isOverlayShowing = true
        )
        assertEquals(AppsLockdownAction.HideOverlay, onManualHome)
    }

    @Test
    fun appsLockdownKeepsOverlayVisibleIfTransientNonLauncherPackageAppearsAfterKick() {
        val controller = AppsLockdownController()
        var now = 50_000L

        // 1. User opens blocked app -> overlay shown and kicked home
        val kick = controller.evaluate(
            nowMs = now,
            isScreenInteractive = true,
            foregroundPkg = "com.instagram.android",
            isEmergencyOrPartLock = false,
            isHomeLauncher = false,
            isPackageBlocked = true,
            isOverlayShowing = false
        )
        assertTrue(kick is AppsLockdownAction.EnforceBlock)
        assertTrue((kick as AppsLockdownAction.EnforceBlock).shouldKickHome)

        // 2. Right after closing the blocked app, a transient/non-launcher package resumes
        now += 250L
        val transient = controller.evaluate(
            nowMs = now,
            isScreenInteractive = true,
            foregroundPkg = "com.google.android.googlequicksearchbox",
            isEmergencyOrPartLock = false,
            isHomeLauncher = false,
            isPackageBlocked = false,
            isOverlayShowing = true
        )
        assertEquals(AppsLockdownAction.None, transient)

        // 3. Even if launcher resumes afterwards, overlay still stays up until user dismisses
        now += 250L
        val onHome = controller.evaluate(
            nowMs = now,
            isScreenInteractive = true,
            foregroundPkg = "com.miui.home",
            isEmergencyOrPartLock = false,
            isHomeLauncher = true,
            isPackageBlocked = false,
            isOverlayShowing = true
        )
        assertEquals(AppsLockdownAction.None, onHome)

        // 4. User explicitly taps Return Home -> dismisses immediately
        val dismiss = controller.onReturnHomeRequested(now, isCurrentBlocked = false)
        assertTrue(dismiss.hideImmediately)
        assertFalse(dismiss.launchHomeIntent)

        // 5. After explicit dismissal, non-blocked app no longer triggers overlay
        now += 250L
        val afterDismiss = controller.evaluate(
            nowMs = now,
            isScreenInteractive = true,
            foregroundPkg = "com.android.chrome",
            isEmergencyOrPartLock = false,
            isHomeLauncher = false,
            isPackageBlocked = false,
            isOverlayShowing = false
        )
        assertEquals(AppsLockdownAction.None, afterDismiss)
    }

    @Test
    fun foregroundTrackerIgnoresTransientResolverAndMinusOnePackages() {
        val tracker = ForegroundAppTracker()
        val t0 = 4_000_000L

        val pkg = tracker.processEvents(
            events = listOf(
                UsageEventRecord("com.miui.home", ForegroundAppTracker.EVENT_ACTIVITY_RESUMED, t0 + 100),
                UsageEventRecord("com.android.intentresolver", ForegroundAppTracker.EVENT_ACTIVITY_RESUMED, t0 + 200),
                UsageEventRecord("com.miui.personalassistant", ForegroundAppTracker.EVENT_ACTIVITY_RESUMED, t0 + 300),
                UsageEventRecord("com.samsung.android.app.spage", ForegroundAppTracker.EVENT_ACTIVITY_RESUMED, t0 + 400)
            ),
            nowMs = t0 + 500
        )
        assertEquals("com.miui.home", pkg)
    }

    @Test
    fun appsLockdownHidesOverlayForAnyNonBlockedAppEvenIfNotInAllowedList() {
        val controller = AppsLockdownController()
        val action = controller.evaluate(
            nowMs = 30_000L,
            isScreenInteractive = true,
            foregroundPkg = "com.android.settings",
            isEmergencyOrPartLock = false,
            isHomeLauncher = false,
            isPackageBlocked = false,
            isOverlayShowing = true
        )
        assertEquals(AppsLockdownAction.HideOverlay, action)
    }

    @Test
    fun appsLockdownHidesOverlayWhenScreenLockedOrOff() {
        val controller = AppsLockdownController()
        val action = controller.evaluate(
            nowMs = 40_000L,
            isScreenInteractive = false,
            foregroundPkg = "com.instagram.android",
            isEmergencyOrPartLock = false,
            isHomeLauncher = false,
            isPackageBlocked = true,
            isOverlayShowing = true
        )
        assertEquals(AppsLockdownAction.HideOverlay, action)
    }

    @Test
    fun subPreferencesAppsLockdownPrioritizesExplicitBlacklistOverStaleAllowedDefaults() {
        val prefs = SubPreferences(FakeSharedPreferences(), "sub_test")
        prefs.setLocked(System.currentTimeMillis() + 600_000L, "nonce_1", SubPreferences.LOCKDOWN_MODE_APPS)
        prefs.allowedPackages = setOf("com.android.calculator2", "com.instagram.android")
        prefs.blockedPackages = setOf("com.instagram.android")

        val ctx = FakeAppContext()
        assertTrue(prefs.isPackageBlocked(ctx, "com.instagram.android"))
        assertFalse(prefs.isPackageBlocked(ctx, "com.android.calculator2"))
        assertFalse(prefs.isPackageBlocked(ctx, "com.miui.home"))
        assertFalse(prefs.isPackageBlocked(ctx, "com.partlock.unified"))
        assertFalse(prefs.isPackageBlocked(ctx, "com.android.camera"))
    }
}
