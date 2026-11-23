package com.partlock.unified

import com.partlock.unified.profile.Profile
import com.partlock.unified.profile.ProfileManager
import com.partlock.unified.profile.ProfileRole
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test

class RoleSwitchConstraintTest {

    private lateinit var fakePrefs: FakeSharedPreferences
    private lateinit var profileManager: ProfileManager

    @Before
    fun setUp() {
        fakePrefs = FakeSharedPreferences()
        profileManager = ProfileManager(fakePrefs)
    }

    @Test
    fun testUnpairedProfileCanSwitchRole() {
        val profile = Profile(
            name = "Test Profile",
            role = ProfileRole.DOM,
            isPaired = false,
            pairedDeviceId = null
        )
        profileManager.addProfile(profile)
        assertTrue(profile.canChangeRole())

        // Switch from DOM to SUB
        val switchedToSub = profileManager.switchRole(profile.id, ProfileRole.SUB)
        assertTrue("Unpaired profile must be permitted to switch role", switchedToSub)

        val updated = profileManager.getActiveProfile()
        assertEquals(ProfileRole.SUB, updated?.role)

        // Switch back to DOM
        val switchedBack = profileManager.switchRole(profile.id, ProfileRole.DOM)
        assertTrue(switchedBack)
        assertEquals(ProfileRole.DOM, profileManager.getActiveProfile()?.role)
    }

    @Test
    fun testPairedProfileCannotSwitchRole() {
        val pairedProfile = Profile(
            name = "Paired Dom",
            role = ProfileRole.DOM,
            isPaired = true,
            pairedDeviceId = "device_sub_999"
        )
        profileManager.addProfile(pairedProfile)
        assertFalse("Paired profile cannot change role", pairedProfile.canChangeRole())

        // Attempting to switch role while paired must be rejected
        val switchAttempt = profileManager.switchRole(pairedProfile.id, ProfileRole.SUB)
        assertFalse("Role switch must fail when profile is actively paired", switchAttempt)

        val unchanged = profileManager.getActiveProfile()
        assertEquals("Role must remain DOM", ProfileRole.DOM, unchanged?.role)
    }

    @Test
    fun testRoleSwitchPermittedAfterUnpairing() {
        val profile = Profile(
            name = "Dynamic Profile",
            role = ProfileRole.SUB,
            isPaired = true,
            pairedDeviceId = "partner_123"
        )
        profileManager.addProfile(profile)
        assertFalse(profile.canChangeRole())

        // Attempt switch while paired -> fails
        assertFalse(profileManager.switchRole(profile.id, ProfileRole.DOM))
        assertEquals(ProfileRole.SUB, profileManager.getActiveProfile()?.role)

        // Simulate unpairing / disconnect
        val active = profileManager.getActiveProfile()!!
        active.isPaired = false
        active.pairedDeviceId = null
        profileManager.updateProfile(active)

        // Now canChangeRole() is true
        assertTrue(profileManager.getActiveProfile()!!.canChangeRole())

        // Switch role succeeds
        val switchSuccess = profileManager.switchRole(profile.id, ProfileRole.DOM)
        assertTrue("Role switch must succeed once unpair is completed", switchSuccess)
        assertEquals(ProfileRole.DOM, profileManager.getActiveProfile()?.role)
    }
}
