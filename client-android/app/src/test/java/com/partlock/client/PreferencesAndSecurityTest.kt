package com.partlock.client

import com.partlock.client.data.PreferencesManager
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test

/**
 * Comprehensive verification of Client PreferencesManager:
 * 1. Theme persistence (Dark Purple [Default], Cyan, Green, Red) across instances
 * 2. Settings isolation and persistence (Server URL normalization, uploadAppIcons, autoSync)
 * 3. Lockdown modes: APPS_LOCKDOWN (default), FULL_LOCKDOWN, and safe mode switching prevention while locked
 * 4. Disable VPN on Lockdown boolean persistence
 * 5. 72-Hour (3-Day) Fail-Safe clamping and auto-unlock on expiration
 */
class PreferencesAndSecurityTest {

    private lateinit var fakePrefs: FakeSharedPreferences
    private lateinit var prefsManager: PreferencesManager

    @Before
    fun setUp() {
        fakePrefs = FakeSharedPreferences()
        prefsManager = PreferencesManager(fakePrefs)
    }

    @Test
    fun testDefaultThemeIsDarkPurple() {
        assertEquals("DARK_PURPLE", prefsManager.selectedTheme)
    }

    @Test
    fun testThemePersistenceAcrossAllFourThemes() {
        val themes = listOf("DARK_PURPLE", "CYAN", "GREEN", "RED")

        for (theme in themes) {
            prefsManager.selectedTheme = theme
            assertEquals(theme, prefsManager.selectedTheme)

            // Reconstruct PreferencesManager with the same storage to verify persistence across restarts
            val freshInstance = PreferencesManager(fakePrefs)
            assertEquals("Theme $theme must persist after app restart", theme, freshInstance.selectedTheme)
        }
    }

    @Test
    fun testServerUrlNormalization() {
        prefsManager.serverUrl = "  https://example.com:8443/// "
        assertEquals("https://example.com:8443", prefsManager.serverUrl)

        val freshInstance = PreferencesManager(fakePrefs)
        assertEquals("https://example.com:8443", freshInstance.serverUrl)
    }

    @Test
    fun testDefaultLockdownModeIsAppsLockdown() {
        assertEquals(PreferencesManager.LOCKDOWN_MODE_APPS, prefsManager.lockdownMode)
        assertTrue(prefsManager.isAppsLockdown())
        assertFalse(prefsManager.isFullLockdown())
    }

    @Test
    fun testFullLockdownModeToggleAndPersistence() {
        assertTrue(prefsManager.setLockdownModeSafely(PreferencesManager.LOCKDOWN_MODE_FULL))
        assertEquals(PreferencesManager.LOCKDOWN_MODE_FULL, prefsManager.lockdownMode)
        assertTrue(prefsManager.isFullLockdown())
        assertFalse(prefsManager.isAppsLockdown())

        // Verify persistence in new instance
        val freshInstance = PreferencesManager(fakePrefs)
        assertEquals(PreferencesManager.LOCKDOWN_MODE_FULL, freshInstance.lockdownMode)
        assertTrue(freshInstance.isFullLockdown())
    }

    @Test
    fun testModeSwitchingPreventedWhileActiveLockdown() {
        prefsManager.lockdownMode = PreferencesManager.LOCKDOWN_MODE_APPS
        val futureExpiry = System.currentTimeMillis() + 3600_000L // 1 hour
        prefsManager.setLocked(futureExpiry, "nonce_123")
        assertTrue(prefsManager.isLocked)

        // Attempting to switch mode while locked must be rejected
        val switched = prefsManager.setLockdownModeSafely(PreferencesManager.LOCKDOWN_MODE_FULL)
        assertFalse("Cannot switch lockdown mode while device is actively locked", switched)
        assertEquals("Lockdown mode must remain APPS_LOCKDOWN", PreferencesManager.LOCKDOWN_MODE_APPS, prefsManager.lockdownMode)

        // After unlock, mode switching is permitted
        prefsManager.setUnlocked()
        assertFalse(prefsManager.isLocked)
        val switchedAfterUnlock = prefsManager.setLockdownModeSafely(PreferencesManager.LOCKDOWN_MODE_FULL)
        assertTrue("Switching mode must succeed after device is unlocked", switchedAfterUnlock)
        assertEquals(PreferencesManager.LOCKDOWN_MODE_FULL, prefsManager.lockdownMode)
    }

    @Test
    fun testDisableVpnOnLockdownPersistence() {
        // Default must be false
        assertFalse(prefsManager.disableVpnOnLockdown)

        // Toggle to true
        prefsManager.disableVpnOnLockdown = true
        assertTrue(prefsManager.disableVpnOnLockdown)

        // Persists across instances
        val freshInstance = PreferencesManager(fakePrefs)
        assertTrue(freshInstance.disableVpnOnLockdown)

        // Toggle back to false
        freshInstance.disableVpnOnLockdown = false
        assertFalse(PreferencesManager(fakePrefs).disableVpnOnLockdown)
    }

    @Test
    fun testUploadAppIconsPersistence() {
        // Default must be true
        assertTrue(prefsManager.uploadAppIcons)

        // Toggle to false
        prefsManager.uploadAppIcons = false
        assertFalse(prefsManager.uploadAppIcons)

        // Persists across instances
        val freshInstance = PreferencesManager(fakePrefs)
        assertFalse(freshInstance.uploadAppIcons)

        // Toggle back to true
        freshInstance.uploadAppIcons = true
        assertTrue(PreferencesManager(fakePrefs).uploadAppIcons)
    }

    @Test
    fun testThreeDayFailsafeClamping() {
        val now = System.currentTimeMillis()
        val tenDaysFromNow = now + (10L * 24 * 60 * 60 * 1000) // 10 days
        val maxAllowedExpiry = now + PreferencesManager.MAX_LOCK_DURATION_MS

        prefsManager.setLocked(tenDaysFromNow, "nonce_safety_test")
        assertTrue(prefsManager.isLocked)

        // expiresAt must be clamped to at most now + 3 days (allow up to 2000ms delta for test execution)
        assertTrue(
            "Lock duration must be strictly capped to 3 days (72 hours)",
            prefsManager.expiresAt <= maxAllowedExpiry + 2000L
        )
    }

    @Test
    fun testAutoUnlockOnExpiration() {
        val pastExpiry = System.currentTimeMillis() - 1000L // 1 second ago
        prefsManager.setLocked(pastExpiry, "nonce_expired")

        // Reading isLocked should detect expiration and auto-unlock locally
        assertFalse("Device must automatically unlock when current time >= expiresAt", prefsManager.isLocked)
        assertEquals(0L, prefsManager.expiresAt)
        assertNull(prefsManager.sessionNonce)
    }
}
