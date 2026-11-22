package com.partlock.client

import com.partlock.client.data.PreferencesManager
import com.partlock.client.utils.VpnHelper
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test

class LockdownAndVpnTest {

    private lateinit var fakePrefs: FakeSharedPreferences
    private lateinit var prefsManager: PreferencesManager

    @Before
    fun setUp() {
        fakePrefs = FakeSharedPreferences()
        prefsManager = PreferencesManager(fakePrefs)
    }

    @Test
    fun testDefaultLockdownModeIsApps() {
        assertEquals(PreferencesManager.LOCKDOWN_MODE_APPS, prefsManager.lockdownMode)
        assertTrue(prefsManager.isAppsLockdown())
        assertFalse(prefsManager.isFullLockdown())
    }

    @Test
    fun testSwitchToFullLockdown() {
        val success = prefsManager.setLockdownModeSafely(PreferencesManager.LOCKDOWN_MODE_FULL)
        assertTrue(success)
        assertEquals(PreferencesManager.LOCKDOWN_MODE_FULL, prefsManager.lockdownMode)
        assertTrue(prefsManager.isFullLockdown())
        assertFalse(prefsManager.isAppsLockdown())
    }

    @Test
    fun testLockdownModeCaseInsensitivity() {
        prefsManager.lockdownMode = "full"
        assertEquals(PreferencesManager.LOCKDOWN_MODE_FULL, prefsManager.lockdownMode)
        assertTrue(prefsManager.isFullLockdown())

        prefsManager.lockdownMode = "apps"
        assertEquals(PreferencesManager.LOCKDOWN_MODE_APPS, prefsManager.lockdownMode)
        assertTrue(prefsManager.isAppsLockdown())
    }

    @Test
    fun testModeSwitchingPreventedWhileLocked() {
        // Initially in APPS mode
        assertEquals(PreferencesManager.LOCKDOWN_MODE_APPS, prefsManager.lockdownMode)

        // Lock the device
        val futureExpiry = System.currentTimeMillis() + 3600_000L
        prefsManager.setLocked(futureExpiry, "test_nonce_123")
        assertTrue(prefsManager.isLocked)

        // Attempt to switch to FULL mode while locked - MUST be rejected!
        val switched = prefsManager.setLockdownModeSafely(PreferencesManager.LOCKDOWN_MODE_FULL)
        assertFalse("Should NOT allow mode switching while locked", switched)
        assertEquals("Mode must remain unchanged", PreferencesManager.LOCKDOWN_MODE_APPS, prefsManager.lockdownMode)

        // Unlock
        prefsManager.setUnlocked()
        assertFalse(prefsManager.isLocked)

        // Now mode switching should be permitted
        val switchedAfterUnlock = prefsManager.setLockdownModeSafely(PreferencesManager.LOCKDOWN_MODE_FULL)
        assertTrue("Should allow mode switching after unlock", switchedAfterUnlock)
        assertEquals(PreferencesManager.LOCKDOWN_MODE_FULL, prefsManager.lockdownMode)
    }

    @Test
    fun testDisableVpnOnLockdownSettingPersistence() {
        // Default is false
        assertFalse(prefsManager.disableVpnOnLockdown)

        // Enable setting
        prefsManager.disableVpnOnLockdown = true
        assertTrue(prefsManager.disableVpnOnLockdown)

        // Disable setting
        prefsManager.disableVpnOnLockdown = false
        assertFalse(prefsManager.disableVpnOnLockdown)
    }

    @Test
    fun testVpnActionResultContracts() {
        val disabledResult = VpnHelper.VpnActionResult.DisabledInSettings
        assertTrue(disabledResult.toString().contains("OFF"))

        val noVpnResult = VpnHelper.VpnActionResult.NoActiveVpn
        assertTrue(noVpnResult.toString().contains("No active VPN"))

        val platformRestricted = VpnHelper.VpnActionResult.PlatformRestricted(
            message = "Android restricted direct 3rd-party VPN termination; opened system settings",
            settingsLaunched = true
        )
        assertTrue(platformRestricted.settingsLaunched)
        assertTrue(platformRestricted.message.contains("Android restricted"))
        assertFalse("Platform restricted is not a false disconnect report", platformRestricted.toString().contains("VPN disconnected: "))

        val disconnected = VpnHelper.VpnActionResult.Disconnected("Local VpnService stopped")
        assertEquals("Local VpnService stopped", disconnected.detail)
    }

    @Test
    fun test3DayFailsafeEnforcement() {
        val now = System.currentTimeMillis()
        // Try requesting 10 days in the future
        val tenDays = now + (10L * 24 * 60 * 60 * 1000)
        prefsManager.setLocked(tenDays, "failsafe_nonce")

        assertTrue(prefsManager.isLocked)
        // Expiry must be clamped to at most now + 3 days (MAX_LOCK_DURATION_MS)
        val maxAllowed = now + PreferencesManager.MAX_LOCK_DURATION_MS
        assertTrue("Expiry must not exceed 3 days", prefsManager.expiresAt <= maxAllowed + 50)
    }
}
