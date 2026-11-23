package com.partlock.unified

import com.partlock.unified.profile.Profile
import com.partlock.unified.profile.ProfileManager
import com.partlock.unified.profile.ProfileRole
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test

class ProfileManagerTest {

    private lateinit var fakePrefs: FakeSharedPreferences
    private lateinit var profileManager: ProfileManager

    @Before
    fun setUp() {
        fakePrefs = FakeSharedPreferences()
        profileManager = ProfileManager(fakePrefs)
    }

    @Test
    fun testEmptyInitialProfiles() {
        assertTrue(profileManager.getAllProfiles().isEmpty())
        assertNull(profileManager.getActiveProfile())
    }

    @Test
    fun testAddFirstProfileBecomesActive() {
        val profile = Profile(
            name = "Work Dom",
            role = ProfileRole.DOM,
            serverUrl = "https://example.com"
        )
        assertTrue(profileManager.addProfile(profile))

        val all = profileManager.getAllProfiles()
        assertEquals(1, all.size)
        assertEquals(profile.id, all[0].id)

        val active = profileManager.getActiveProfile()
        assertNotNull(active)
        assertEquals(profile.id, active?.id)
        assertEquals(ProfileRole.DOM, active?.role)
    }

    @Test
    fun testMultiProfileSwitchingAndIsolation() {
        val domProfile = Profile(name = "Main Dom", role = ProfileRole.DOM)
        val subProfile = Profile(name = "Personal Sub", role = ProfileRole.SUB)

        profileManager.addProfile(domProfile)
        profileManager.addProfile(subProfile)

        assertEquals(2, profileManager.getAllProfiles().size)
        // First added is active by default
        assertEquals(domProfile.id, profileManager.getActiveProfile()?.id)

        // Switch to Sub profile
        assertTrue(profileManager.setActiveProfileId(subProfile.id))
        assertEquals(subProfile.id, profileManager.getActiveProfile()?.id)
        assertEquals(ProfileRole.SUB, profileManager.getActiveProfile()?.role)

        // Reconstruct ProfileManager from same storage (simulates app restart)
        val freshInstance = ProfileManager(fakePrefs)
        assertEquals(2, freshInstance.getAllProfiles().size)
        assertEquals(subProfile.id, freshInstance.getActiveProfile()?.id)
    }

    @Test
    fun testDeleteActiveProfilePromotesRemaining() {
        val p1 = Profile(name = "Profile 1", role = ProfileRole.DOM)
        val p2 = Profile(name = "Profile 2", role = ProfileRole.SUB)

        profileManager.addProfile(p1)
        profileManager.addProfile(p2)
        assertEquals(p1.id, profileManager.getActiveProfile()?.id)

        // Delete active profile p1
        assertTrue(profileManager.deleteProfile(p1.id))

        val all = profileManager.getAllProfiles()
        assertEquals(1, all.size)
        assertEquals(p2.id, all[0].id)

        // p2 is promoted to active automatically
        assertEquals(p2.id, profileManager.getActiveProfile()?.id)
    }

    @Test
    fun testParallelActiveServiceDetection() {
        assertFalse(profileManager.hasActiveSubService())
        assertFalse(profileManager.hasActiveDomService())

        val subUnpaired = Profile(name = "Sub Unpaired", role = ProfileRole.SUB, isPaired = false)
        profileManager.addProfile(subUnpaired)
        assertFalse(profileManager.hasActiveSubService()) // Not paired yet

        val subPaired = Profile(
            name = "Sub Paired",
            role = ProfileRole.SUB,
            isPaired = true,
            pairedDeviceId = "dev_123"
        )
        profileManager.addProfile(subPaired)
        assertTrue(profileManager.hasActiveSubService())
        assertFalse(profileManager.hasActiveDomService())

        val domPaired = Profile(
            name = "Dom Paired",
            role = ProfileRole.DOM,
            isPaired = true,
            pairedDeviceId = "dev_456"
        )
        profileManager.addProfile(domPaired)
        // Both Sub and Dom services active in parallel!
        assertTrue(profileManager.hasActiveSubService())
        assertTrue(profileManager.hasActiveDomService())
    }
}
