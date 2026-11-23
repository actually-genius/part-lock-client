package com.partlock.unified

import com.partlock.unified.bridge.NativeLoader
import com.partlock.unified.bridge.NativeUnifiedBridge
import com.partlock.unified.sub.data.SubPreferences
import com.partlock.unified.sub.sync.AutoSyncManager
import com.partlock.unified.utils.ScannedApp
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test

class SubPreferencesAndFailsafeTest {

    private lateinit var fakePrefs: FakeSharedPreferences
    private lateinit var subPrefs: SubPreferences

    @Before
    fun setup() {
        fakePrefs = FakeSharedPreferences()
        subPrefs = SubPreferences(fakePrefs, "test_sub_profile_1")
    }

    @Test
    fun testSubInitialStateIsUnlocked() {
        assertFalse("Initial state must be unlocked", subPrefs.isLocked)
        assertEquals(0L, subPrefs.expiresAt)
        assertEquals(0L, subPrefs.lockedAt)
    }

    @Test
    fun testSubFailsafeDurationClamp72h() {
        val now = System.currentTimeMillis()
        val fiveDaysMillis = 5L * 24 * 60 * 60 * 1000
        val requestedExpiresAt = now + fiveDaysMillis

        subPrefs.setLocked(requestedExpiresAt, "nonce_123")

        assertTrue("Device must be locked", subPrefs.isLocked)
        val maxAllowedExpiry = now + (3L * 24 * 60 * 60 * 1000)
        assertTrue(
            "Lock expiry ($subPrefs.expiresAt) must be clamped to <= now + 72h ($maxAllowedExpiry)",
            subPrefs.expiresAt <= maxAllowedExpiry + 5000L
        )
    }

    @Test
    fun testSubUnlockClearsState() {
        val now = System.currentTimeMillis()
        subPrefs.setLocked(now + 3600_000, "nonce_456")
        assertTrue(subPrefs.isLocked)

        subPrefs.setUnlocked()
        assertFalse(subPrefs.isLocked)
        assertEquals(0L, subPrefs.expiresAt)
        assertNull(subPrefs.sessionNonce)
    }

    @Test
    fun testSubLockdownModeToggleSafety() {
        // Mode toggle is allowed when UNLOCKED
        assertFalse(subPrefs.isLocked)
        assertTrue(subPrefs.setLockdownModeSafely(SubPreferences.LOCKDOWN_MODE_FULL))
        assertTrue(subPrefs.isFullLockdown())

        assertTrue(subPrefs.setLockdownModeSafely(SubPreferences.LOCKDOWN_MODE_APPS))
        assertTrue(subPrefs.isAppsLockdown())

        // Mode toggle is strictly REJECTED when LOCKED
        subPrefs.setLocked(System.currentTimeMillis() + 60_000, "nonce_789")
        assertTrue(subPrefs.isLocked)

        val changedWhileLocked = subPrefs.setLockdownModeSafely(SubPreferences.LOCKDOWN_MODE_FULL)
        assertFalse("Cannot toggle lockdown mode while actively locked", changedWhileLocked)
        assertEquals(SubPreferences.LOCKDOWN_MODE_APPS, subPrefs.lockdownMode)
    }

    @Test
    fun testNativeLoaderLoadsSuccessfully() {
        assertTrue("NativeLoader must load native engine successfully", NativeLoader.isNativeLoaded)
    }

    @Test
    fun testNativeSubClampDurationDirect() {
        if (NativeLoader.isNativeLoaded) {
            val clamped = NativeUnifiedBridge.nativeSubClampLockDuration(5L * 24 * 60 * 60 * 1000)
            assertEquals("Native clamp must return exactly 72 hours", 72L * 60 * 60 * 1000, clamped)

            val withinBounds = NativeUnifiedBridge.nativeSubClampLockDuration(3600_000L)
            assertEquals("Duration within 72h must be unchanged", 3600_000L, withinBounds)
        }
    }

    @Test
    fun testSubAppInventoryHashDeterministic() {
        val apps = listOf(
            ScannedApp("com.instagram.android", "Instagram", false, "Social"),
            ScannedApp("com.google.android.youtube", "YouTube", false, "Entertainment"),
            ScannedApp("com.whatsapp", "WhatsApp", false, "Social")
        )

        val hash1 = if (NativeLoader.isNativeLoaded) {
            val jsonArray = com.google.gson.JsonArray()
            for (app in apps) {
                val obj = com.google.gson.JsonObject()
                obj.addProperty("packageName", app.packageName)
                obj.addProperty("label", app.label)
                obj.addProperty("isSystemApp", app.isSystemApp)
                obj.addProperty("category", app.category)
                jsonArray.add(obj)
            }
            NativeUnifiedBridge.nativeSubComputeInventoryHash(jsonArray.toString())
        } else {
            "dummy_hash"
        }

        if (NativeLoader.isNativeLoaded) {
            assertEquals("Inventory hash must be 64-char SHA-256 hex string", 64, hash1.length)

            // Reordered input list must produce identical hash (deterministic sorting)
            val reordered = listOf(apps[2], apps[0], apps[1])
            val jsonArray2 = com.google.gson.JsonArray()
            for (app in reordered) {
                val obj = com.google.gson.JsonObject()
                obj.addProperty("packageName", app.packageName)
                obj.addProperty("label", app.label)
                obj.addProperty("isSystemApp", app.isSystemApp)
                obj.addProperty("category", app.category)
                jsonArray2.add(obj)
            }
            val hash2 = NativeUnifiedBridge.nativeSubComputeInventoryHash(jsonArray2.toString())
            assertEquals("Hash must be identical regardless of insertion order", hash1, hash2)
        }
    }

    @Test
    fun testSubTokensPersistence() {
        assertNull(subPrefs.clientToken)
        assertNull(subPrefs.controllerAuthToken)
        assertNull(subPrefs.controllerPublicKey)

        subPrefs.clientToken = "tok_client_123"
        subPrefs.controllerAuthToken = "tok_ctrl_456"
        subPrefs.controllerPublicKey = "pk_ctrl_789"

        assertEquals("tok_client_123", subPrefs.clientToken)
        assertEquals("tok_ctrl_456", subPrefs.controllerAuthToken)
        assertEquals("pk_ctrl_789", subPrefs.controllerPublicKey)
    }

    @Test
    fun testSubSetLockedWithMode() {
        val now = System.currentTimeMillis()
        subPrefs.setLocked(now + 3600_000, "nonce_mode_test", SubPreferences.LOCKDOWN_MODE_FULL)

        assertTrue(subPrefs.isLocked)
        assertTrue(subPrefs.isFullLockdown())
        assertEquals(SubPreferences.LOCKDOWN_MODE_FULL, subPrefs.lockdownMode)
    }

    @Test
    fun testSubSetLockedWithZeroExpiryDefaultsToFuture() {
        subPrefs.setLocked(0L, "nonce_zero_test", SubPreferences.LOCKDOWN_MODE_APPS)
        assertTrue("Lock with 0 expiry must default to active future expiry", subPrefs.isLocked)
        assertTrue(subPrefs.expiresAt > System.currentTimeMillis())
    }

    @Test
    fun testCryptoHelperRoundtrip() {
        val plaintext = """[{"packageName":"com.partlock.test","label":"PartLock"}]"""
        val authToken = "secret_controller_token_12345"

        val encrypted = com.partlock.unified.utils.CryptoHelper.encryptGcm(plaintext, authToken)
        assertNotNull(encrypted.iv)
        assertNotNull(encrypted.ciphertext)
        assertNotNull(encrypted.tag)
        assertTrue(encrypted.e2e)

        val decrypted = com.partlock.unified.utils.CryptoHelper.decryptGcm(
            encrypted.iv,
            encrypted.ciphertext,
            encrypted.tag,
            authToken
        )
        assertEquals(plaintext, decrypted)
    }
}
