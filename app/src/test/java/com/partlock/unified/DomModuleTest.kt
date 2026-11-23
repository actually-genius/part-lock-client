package com.partlock.unified

import com.partlock.unified.bridge.NativeUnifiedBridge
import com.partlock.unified.dom.data.DeviceApp
import com.partlock.unified.dom.data.DomDeviceDetail
import com.partlock.unified.dom.data.PairingResult
import com.partlock.unified.dom.data.TamperAlert
import com.partlock.unified.dom.network.DomApiClient
import com.partlock.unified.profile.Profile
import com.partlock.unified.profile.ProfileManager
import com.partlock.unified.profile.ProfileRole
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test

/**
 * Unit test suite for Dom (controller) module in PartLock Unified.
 */
class DomModuleTest {

    private lateinit var fakePrefs: FakeSharedPreferences
    private lateinit var profileManager: ProfileManager

    @Before
    fun setUp() {
        fakePrefs = FakeSharedPreferences()
        profileManager = ProfileManager(fakePrefs)
    }

    @Test
    fun testDomEnsureKeyPairGeneratesValidKeys() = runBlocking {
        val profile = Profile(
            name = "Test Dom",
            role = ProfileRole.DOM,
            serverUrl = "http://127.0.0.1:3000"
        )
        assertNull(profile.publicKey)
        assertNull(profile.privateKey)

        val updatedProfile = DomApiClient.ensureKeyPair(profile)
        assertNotNull(updatedProfile.publicKey)
        assertNotNull(updatedProfile.privateKey)
        assertTrue(updatedProfile.publicKey!!.isNotBlank())
        assertTrue(updatedProfile.privateKey!!.isNotBlank())

        // Calling again does not overwrite existing keypair
        val pubBefore = updatedProfile.publicKey
        val privBefore = updatedProfile.privateKey
        val secondCall = DomApiClient.ensureKeyPair(updatedProfile)
        assertEquals(pubBefore, secondCall.publicKey)
        assertEquals(privBefore, secondCall.privateKey)
    }

    @Test
    fun testDeviceAppModelPropertiesAndMutation() {
        val app = DeviceApp(
            packageName = "com.instagram.android",
            label = "Instagram",
            isSystemApp = false,
            category = "social",
            isBlocked = false
        )

        assertEquals("com.instagram.android", app.packageName)
        assertEquals("Instagram", app.label)
        assertFalse(app.isSystemApp)
        assertEquals("social", app.category)
        assertFalse(app.isBlocked)

        // Mutate blocked status
        app.isBlocked = true
        assertTrue(app.isBlocked)
    }

    @Test
    fun testTamperAlertModel() {
        val now = System.currentTimeMillis()
        val alert = TamperAlert(
            id = "alert_123",
            timestamp = now,
            alertType = "UNINSTALL_ATTEMPT",
            details = "User attempted to uninstall focus overlay"
        )

        assertEquals("alert_123", alert.id)
        assertEquals(now, alert.timestamp)
        assertEquals("UNINSTALL_ATTEMPT", alert.alertType)
        assertTrue(alert.details.contains("uninstall"))
    }

    @Test
    fun testDomDeviceDetailModel() {
        val detail = DomDeviceDetail(
            deviceId = "sub_device_abc",
            deviceName = "Partner Pixel",
            isLocked = true,
            lockExpiresAt = System.currentTimeMillis() + 3600_000,
            lockdownMode = "FULL_LOCKDOWN",
            totalApps = 45,
            blockedApps = 12,
            alertsCount = 2,
            allowedPackages = listOf("com.android.phone"),
            blockedPackages = listOf("com.instagram.android")
        )

        assertEquals("sub_device_abc", detail.deviceId)
        assertEquals("Partner Pixel", detail.deviceName)
        assertTrue(detail.isLocked)
        assertNotNull(detail.lockExpiresAt)
        assertEquals("FULL_LOCKDOWN", detail.lockdownMode)
        assertEquals(45, detail.totalApps)
        assertEquals(12, detail.blockedApps)
        assertEquals(2, detail.alertsCount)
        assertEquals(listOf("com.android.phone"), detail.allowedPackages)
        assertEquals(listOf("com.instagram.android"), detail.blockedPackages)
    }

    @Test
    fun testDomPairingResultModel() {
        val successRes = PairingResult(
            success = true,
            deviceId = "dev_999",
            deviceName = "Galaxy S24",
            clientPublicKey = "MFkwEwYHKoZIzj0CAQYIKoZIzj0DAQcDQgAE...",
            authToken = "tok_sec_123"
        )
        assertTrue(successRes.success)
        assertEquals("dev_999", successRes.deviceId)
        assertNull(successRes.error)

        val failureRes = PairingResult(
            success = false,
            deviceId = "",
            deviceName = "",
            clientPublicKey = "",
            authToken = "",
            error = "Pairing code expired"
        )
        assertFalse(failureRes.success)
        assertEquals("Pairing code expired", failureRes.error)
    }

    @Test
    fun testDomProfileRoleSwitchConstraintAndUnpairing() {
        val domProfile = Profile(
            name = "Dom Profile",
            role = ProfileRole.DOM,
            serverUrl = "http://127.0.0.1:3000",
            isPaired = false
        )
        profileManager.addProfile(domProfile)

        // Unpaired Dom profile can switch role
        assertTrue(domProfile.canChangeRole())
        val switched = profileManager.switchRole(domProfile.id, ProfileRole.SUB)
        assertTrue(switched)
        assertEquals(ProfileRole.SUB, profileManager.getActiveProfile()?.role)

        // Switch back to DOM
        profileManager.switchRole(domProfile.id, ProfileRole.DOM)
        val activeDom = profileManager.getActiveProfile()!!
        assertEquals(ProfileRole.DOM, activeDom.role)

        // Pair the Dom profile
        activeDom.isPaired = true
        activeDom.pairedDeviceId = "partner_sub_456"
        activeDom.pairedDeviceName = "Partner Phone"
        activeDom.authToken = "auth_tok_789"
        profileManager.updateProfile(activeDom)

        // Paired Dom profile CANNOT change role
        val pairedProfile = profileManager.getActiveProfile()!!
        assertFalse(pairedProfile.canChangeRole())
        val blockedSwitch = profileManager.switchRole(pairedProfile.id, ProfileRole.SUB)
        assertFalse("Role switch must be rejected while paired", blockedSwitch)
        assertEquals(ProfileRole.DOM, profileManager.getActiveProfile()?.role)

        // Unpair the Dom profile
        pairedProfile.isPaired = false
        pairedProfile.pairedDeviceId = null
        pairedProfile.pairedDeviceName = null
        pairedProfile.authToken = null
        profileManager.updateProfile(pairedProfile)

        // Unpaired Dom profile can change role again
        val unpairingResult = profileManager.getActiveProfile()!!
        assertTrue(unpairingResult.canChangeRole())
        val allowedSwitch = profileManager.switchRole(unpairingResult.id, ProfileRole.SUB)
        assertTrue("Role switch should succeed after unpairing", allowedSwitch)
        assertEquals(ProfileRole.SUB, profileManager.getActiveProfile()?.role)
    }

    @Test
    fun testNativeDomCanonicalizeAndSignPayload() {
        val rawJson = """{"b": 2, "a": 1, "nested": {"z": true, "x": "hello"}}"""
        val canon = NativeUnifiedBridge.nativeDomCanonicalizeJson(rawJson)
        assertNotNull(canon)
        assertFalse("Canonicalize should not return error: $canon", canon.contains("error"))
        // Keys should be sorted: "a" appears before "b"
        assertTrue(canon.indexOf("\"a\"") < canon.indexOf("\"b\""))

        // Generate keypair and sign
        val keyPairJson = NativeUnifiedBridge.nativeDomGenerateKeyPair()
        val jsonObj = com.google.gson.JsonParser.parseString(keyPairJson).asJsonObject
        val privKey = if (jsonObj.has("privateKey")) jsonObj.get("privateKey").asString else jsonObj.get("private_key").asString

        val signature = NativeUnifiedBridge.nativeDomSignPayload(canon, privKey)
        assertNotNull(signature)
        assertFalse("Signature must not be an error: $signature", signature.contains("error"))
        assertTrue("Signature should be base64 string", signature.isNotBlank())
    }
}
