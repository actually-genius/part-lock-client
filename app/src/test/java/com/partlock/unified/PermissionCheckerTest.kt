package com.partlock.unified

import android.content.Context
import android.content.Intent
import com.partlock.unified.onboarding.PermissionChecker
import com.partlock.unified.profile.ProfileRole
import org.junit.Assert.*
import org.junit.Test

class PermissionCheckerTest {

    private class MockPermissionChecker : PermissionChecker(DummyContext()) {
        var overlay = false
        var usage = false
        var notifications = false
        var battery = false

        override fun isOverlayGranted(): Boolean = overlay
        override fun isUsageAccessGranted(): Boolean = usage
        override fun isNotificationsGranted(): Boolean = notifications
        override fun isBatteryOptimizationExempt(): Boolean = battery
    }

    private class DummyContext : android.content.ContextWrapper(null) {
        override fun getPackageName(): String = "com.partlock.unified"
    }

    @Test
    fun testSubRolePermissionsListAndSequence() {
        val checker = MockPermissionChecker()
        val permissions = checker.getPermissionsForRole(ProfileRole.SUB)

        assertEquals("Sub requires 4 sequential permissions", 4, permissions.size)
        assertEquals("overlay", permissions[0].id)
        assertEquals("usage_access", permissions[1].id)
        assertEquals("notifications", permissions[2].id)
        assertEquals("battery_optimization", permissions[3].id)

        // Initially all false
        assertFalse(permissions[0].isGranted)
        assertFalse(permissions[1].isGranted)
        assertFalse(permissions[2].isGranted)
        assertFalse(permissions[3].isGranted)

        // Simulate granting overlay
        checker.overlay = true
        val updated = checker.getPermissionsForRole(ProfileRole.SUB)
        assertTrue(updated[0].isGranted)
        assertFalse(updated[1].isGranted)
    }

    @Test
    fun testDomRolePermissionsListAndSequence() {
        val checker = MockPermissionChecker()
        val permissions = checker.getPermissionsForRole(ProfileRole.DOM)

        assertEquals("Dom requires 2 permissions", 2, permissions.size)
        assertEquals("notifications", permissions[0].id)
        assertEquals("battery_optimization", permissions[1].id)

        assertFalse(permissions[0].isGranted)
        assertFalse(permissions[1].isGranted)

        checker.notifications = true
        val updated = checker.getPermissionsForRole(ProfileRole.DOM)
        assertTrue(updated[0].isGranted)
        assertFalse(updated[1].isGranted)
    }
}
