package com.partlock.controller

import com.partlock.controller.data.AccountManager
import com.partlock.controller.data.LegacyMigrationSource
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test
import java.security.KeyFactory
import java.security.Signature
import java.security.spec.PKCS8EncodedKeySpec
import java.security.spec.X509EncodedKeySpec
import java.util.Base64

class AccountManagerTest {

    private lateinit var fakePrefs: FakeSharedPreferences

    @Before
    fun setUp() {
        fakePrefs = FakeSharedPreferences()
    }

    @Test
    fun testInitialAccountCreatedWhenPrefsEmpty() {
        val manager = AccountManager(fakePrefs)
        val accounts = manager.getAccounts()

        assertEquals("Should create exactly one initial account", 1, accounts.size)
        val initial = accounts[0]
        assertEquals("Default Account", initial.name)
        assertEquals(AccountManager.DEFAULT_SERVER_URL, initial.serverUrl)
        assertNotNull("Private key must be present", initial.controllerPrivateKey)
        assertNotNull("Public key must be present", initial.controllerPublicKey)
        assertTrue("Private key must not be blank", initial.controllerPrivateKey.isNotBlank())
        assertTrue("Public key must not be blank", initial.controllerPublicKey.isNotBlank())

        assertEquals("Initial account should be active", initial.id, manager.getActiveAccountId())
        assertEquals("Active account object matches initial", initial, manager.getActiveAccount())
    }

    @Test
    fun testCreateMultipleAccountsWithIsolatedKeysAcrossDifferentUrls() {
        val manager = AccountManager(fakePrefs)
        val acc1 = manager.createAccount("Server A", "https://server-a.example.com")
        val acc2 = manager.createAccount("Server B", "https://server-b.example.com")

        val accounts = manager.getAccounts()
        assertTrue("Should contain acc1", accounts.any { it.id == acc1.id })
        assertTrue("Should contain acc2", accounts.any { it.id == acc2.id })

        assertNotEquals("Account IDs must differ", acc1.id, acc2.id)
        assertNotEquals("Server URLs must differ", acc1.serverUrl, acc2.serverUrl)
        assertNotEquals("Private keys must be strictly isolated", acc1.controllerPrivateKey, acc2.controllerPrivateKey)
        assertNotEquals("Public keys must be strictly isolated", acc1.controllerPublicKey, acc2.controllerPublicKey)
    }

    @Test
    fun testCreateMultipleAccountsWithIsolatedKeysOnSameUrl() {
        val manager = AccountManager(fakePrefs)
        val serverUrl = "https://same-server.example.com"
        val accA = manager.createAccount("User 1", serverUrl)
        val accB = manager.createAccount("User 2", serverUrl)

        assertEquals(serverUrl, accA.serverUrl)
        assertEquals(serverUrl, accB.serverUrl)

        assertNotEquals("Account IDs must differ", accA.id, accB.id)
        assertNotEquals("Private keys must be isolated even on identical server URL", accA.controllerPrivateKey, accB.controllerPrivateKey)
        assertNotEquals("Public keys must be isolated even on identical server URL", accA.controllerPublicKey, accB.controllerPublicKey)
    }

    @Test
    fun testSwitchActiveAccount() {
        val manager = AccountManager(fakePrefs)
        val acc1 = manager.createAccount("Account 1", "https://server1.com")
        val acc2 = manager.createAccount("Account 2", "https://server2.com")

        val switchedTo2 = manager.switchAccount(acc2.id)
        assertTrue(switchedTo2)
        assertEquals(acc2.id, manager.getActiveAccountId())
        assertEquals(acc2.id, manager.getActiveAccount()?.id)

        val switchedTo1 = manager.switchAccount(acc1.id)
        assertTrue(switchedTo1)
        assertEquals(acc1.id, manager.getActiveAccountId())
        assertEquals(acc1.id, manager.getActiveAccount()?.id)

        val invalidSwitch = manager.switchAccount("non_existent_id")
        assertFalse(invalidSwitch)
        assertEquals(acc1.id, manager.getActiveAccountId())
    }

    @Test
    fun testUpdateAccount() {
        val manager = AccountManager(fakePrefs)
        val initial = manager.getActiveAccount()!!

        val updated = initial.copy(
            pairedDeviceId = "dev_98765",
            pairedDeviceName = "Study Phone Pro",
            clientPublicKey = "MFkwEwYHKoZIzj0CAQYIKoZIzj0DAQcDQgAEtestclientpubkey",
            authToken = "auth_tok_jwt_secure_123"
        )
        manager.updateAccount(updated)

        val fetched = manager.getActiveAccount()!!
        assertEquals("dev_98765", fetched.pairedDeviceId)
        assertEquals("Study Phone Pro", fetched.pairedDeviceName)
        assertEquals("MFkwEwYHKoZIzj0CAQYIKoZIzj0DAQcDQgAEtestclientpubkey", fetched.clientPublicKey)
        assertEquals("auth_tok_jwt_secure_123", fetched.authToken)
        assertTrue(fetched.isPaired)
    }

    @Test
    fun testDeleteAccountAndAutoSwitch() {
        val manager = AccountManager(fakePrefs)
        val accX = manager.createAccount("Account X", "https://x.com")
        val accY = manager.createAccount("Account Y", "https://y.com")

        manager.switchAccount(accY.id)
        assertEquals(accY.id, manager.getActiveAccountId())

        manager.deleteAccount(accY.id)

        val accountsAfterDelete = manager.getAccounts()
        assertFalse("Account Y must be removed", accountsAfterDelete.any { it.id == accY.id })
        assertNotEquals("Active account must no longer be Account Y", accY.id, manager.getActiveAccountId())
        assertNotNull("Active account should be updated to a remaining account", manager.getActiveAccount())
    }

    @Test
    fun testPersistenceAcrossManagerInstances() {
        val manager1 = AccountManager(fakePrefs)
        val created = manager1.createAccount("Persistent Acc", "https://persisted.com")
        manager1.switchAccount(created.id)

        val manager2 = AccountManager(fakePrefs)
        val accounts2 = manager2.getAccounts()

        assertEquals(manager1.getAccounts().size, accounts2.size)
        assertEquals(created.id, manager2.getActiveAccountId())
        val fetched2 = manager2.getActiveAccount()
        assertEquals(created.id, fetched2?.id)
        assertEquals(created.controllerPrivateKey, fetched2?.controllerPrivateKey)
        assertEquals(created.controllerPublicKey, fetched2?.controllerPublicKey)
        assertEquals(created.serverUrl, fetched2?.serverUrl)
    }

    @Test
    fun testMigrationFromLegacyPreferences() {
        val dummyPriv = "MIGHAgEAMBMGByqGSM49AgEGCCqGSM49AwEHBG0wawIBAQQgtestprivkey"
        val dummyPub = "MFkwEwYHKoZIzj0CAQYIKoZIzj0DAQcDQgAEtestpubkey"

        val legacyMock = object : LegacyMigrationSource {
            override fun getLegacyEccKeys(): Pair<String, String>? = Pair(dummyPriv, dummyPub)
            override fun getLegacyServerUrl(): String? = "https://legacy.partlock.com"
            override fun getLegacyPairedDeviceId(): String? = "dev_legacy_42"
        }

        val manager = AccountManager(fakePrefs, legacyMock)
        val active = manager.getActiveAccount()

        assertNotNull(active)
        assertEquals("Default Account", active?.name)
        assertEquals("https://legacy.partlock.com", active?.serverUrl)
        assertEquals("dev_legacy_42", active?.pairedDeviceId)
        assertEquals(dummyPriv, active?.controllerPrivateKey)
        assertEquals(dummyPub, active?.controllerPublicKey)
    }

    @Test
    fun testGeneratedKeypairIsCryptographicallyValid() {
        val manager = AccountManager(fakePrefs)
        val account = manager.getActiveAccount()!!

        val privBytes = Base64.getDecoder().decode(account.controllerPrivateKey)
        val pubBytes = Base64.getDecoder().decode(account.controllerPublicKey)

        val kf = KeyFactory.getInstance("EC")
        val privKey = kf.generatePrivate(PKCS8EncodedKeySpec(privBytes))
        val pubKey = kf.generatePublic(X509EncodedKeySpec(pubBytes))

        assertNotNull("Private key object must be valid", privKey)
        assertNotNull("Public key object must be valid", pubKey)

        // Sign test payload with private key and verify with public key
        val data = "PartLock-Account-Keypair-Test".toByteArray(Charsets.UTF_8)
        val signer = Signature.getInstance("SHA256withECDSA")
        signer.initSign(privKey)
        signer.update(data)
        val signature = signer.sign()

        val verifier = Signature.getInstance("SHA256withECDSA")
        verifier.initVerify(pubKey)
        verifier.update(data)
        assertTrue("Signature verification must pass for generated account keypair", verifier.verify(signature))
    }
}
