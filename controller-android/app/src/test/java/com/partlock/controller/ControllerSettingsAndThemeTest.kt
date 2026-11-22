package com.partlock.controller

import com.partlock.controller.data.AccountManager
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test

/**
 * Verification of Controller Settings, Theme Persistence, and Configuration:
 * 1. Theme persistence (Dark Purple [Default], Cyan, Green, Red)
 * 2. App Icons display setting (displayAppIcons, default true)
 * 3. Auto-sync configuration (autoSyncEnabled, autoSyncFrequencyMinutes)
 * 4. Lockdown defaults (defaultLockdownMode, disableVpnOnLockdown)
 * 5. Multi-account isolation preserving settings across restarts
 */
class ControllerSettingsAndThemeTest {

    private lateinit var fakePrefs: FakeSharedPreferences
    private lateinit var accountManager: AccountManager

    @Before
    fun setUp() {
        fakePrefs = FakeSharedPreferences()
        accountManager = AccountManager(fakePrefs)
    }

    @Test
    fun testDefaultControllerThemeIsDarkPurple() {
        assertEquals("DARK_PURPLE", accountManager.selectedTheme)
    }

    @Test
    fun testControllerThemePersistenceAcrossAllThemes() {
        val themes = listOf("DARK_PURPLE", "CYAN", "GREEN", "RED")

        for (theme in themes) {
            accountManager.selectedTheme = theme
            assertEquals(theme, accountManager.selectedTheme)

            // Recreate AccountManager with the same storage to verify persistence across restarts
            val freshManager = AccountManager(fakePrefs)
            assertEquals("Controller theme $theme must persist across restarts", theme, freshManager.selectedTheme)
        }
    }

    @Test
    fun testDisplayAppIconsDefaultAndPersistence() {
        // Default must be true (Controller independently controls display)
        assertTrue(accountManager.displayAppIcons)

        // Toggle to false
        accountManager.displayAppIcons = false
        assertFalse(accountManager.displayAppIcons)

        // Persists across restarts
        val freshManager = AccountManager(fakePrefs)
        assertFalse(freshManager.displayAppIcons)

        // Toggle back to true
        freshManager.displayAppIcons = true
        assertTrue(AccountManager(fakePrefs).displayAppIcons)
    }

    @Test
    fun testAutoSyncSettingsPersistence() {
        assertTrue(accountManager.autoSyncEnabled)
        assertEquals(15, accountManager.autoSyncFrequencyMinutes)

        accountManager.autoSyncEnabled = false
        accountManager.autoSyncFrequencyMinutes = 30

        val freshManager = AccountManager(fakePrefs)
        assertFalse(freshManager.autoSyncEnabled)
        assertEquals(30, freshManager.autoSyncFrequencyMinutes)
    }

    @Test
    fun testLockdownDefaultsPersistence() {
        assertEquals("APPS_LOCKDOWN", accountManager.defaultLockdownMode)
        assertFalse(accountManager.disableVpnOnLockdown)

        accountManager.defaultLockdownMode = "FULL_LOCKDOWN"
        accountManager.disableVpnOnLockdown = true

        val freshManager = AccountManager(fakePrefs)
        assertEquals("FULL_LOCKDOWN", freshManager.defaultLockdownMode)
        assertTrue(freshManager.disableVpnOnLockdown)
    }

    @Test
    fun testAccountCreationPreservesGlobalSettings() {
        accountManager.selectedTheme = "CYAN"
        accountManager.displayAppIcons = false

        val initialAccounts = accountManager.getAccounts().size
        val newAcc = accountManager.createAccount("Work Account", "https://controller.example.com")
        assertNotNull(newAcc)
        assertEquals(initialAccounts + 1, accountManager.getAccounts().size)

        // Creating account must not wipe global appearance and display settings
        assertEquals("CYAN", accountManager.selectedTheme)
        assertFalse(accountManager.displayAppIcons)
    }
}
