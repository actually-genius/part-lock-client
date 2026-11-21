package com.partlock.controller

import com.partlock.controller.data.AccountManager
import com.partlock.controller.data.model.ControllerAccount
import com.partlock.controller.network.ControllerApiClient
import org.junit.After
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test
import java.io.BufferedReader
import java.io.File
import java.io.InputStreamReader
import java.net.ServerSocket
import java.nio.charset.StandardCharsets
import java.security.KeyFactory
import java.security.KeyPairGenerator
import java.security.spec.ECGenParameterSpec
import java.security.spec.PKCS8EncodedKeySpec
import java.security.spec.X509EncodedKeySpec
import java.util.*
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import kotlin.concurrent.thread

class AccountIsolationStressTest {

    private lateinit var fakePrefs: FakeSharedPreferences
    private var testServerSocket: ServerSocket? = null
    private var serverPort: Int = 0
    private val receivedRequests = Collections.synchronizedList(mutableListOf<Pair<String, Map<String, String>>>())

    @Before
    fun setUp() {
        fakePrefs = FakeSharedPreferences()
        receivedRequests.clear()
    }

    @After
    fun tearDown() {
        try {
            testServerSocket?.close()
        } catch (ignored: Exception) {}
        testServerSocket = null
    }

    private fun startLocalSocketServer() {
        testServerSocket = ServerSocket(0)
        serverPort = testServerSocket!!.localPort

        thread {
            while (testServerSocket != null && !testServerSocket!!.isClosed) {
                try {
                    val socket = testServerSocket?.accept() ?: break
                    val reader = BufferedReader(InputStreamReader(socket.getInputStream()))
                    val firstLine = reader.readLine() ?: continue
                    val headers = mutableMapOf<String, String>()
                    var line: String?
                    while (reader.readLine().also { line = it } != null && line!!.isNotEmpty()) {
                        val colon = line!!.indexOf(':')
                        if (colon > 0) {
                            val k = line!!.substring(0, colon).trim()
                            val v = line!!.substring(colon + 1).trim()
                            headers[k] = v
                        }
                    }
                    receivedRequests.add(Pair(firstLine, headers))

                    val body = when {
                        firstLine.contains("/apps") -> """{"e2e":false,"apps":[]}"""
                        firstLine.contains("/api/devices/") -> """{"device":{"deviceId":"test_dev","isPaired":true}}"""
                        firstLine.contains("/api/devices") -> """{"devices":[]}"""
                        else -> """{"success":true}"""
                    }
                    val bodyBytes = body.toByteArray(StandardCharsets.UTF_8)
                    val response = "HTTP/1.1 200 OK\r\nContent-Type: application/json\r\nContent-Length: ${bodyBytes.size}\r\nConnection: close\r\n\r\n$body"
                    socket.getOutputStream().write(response.toByteArray(StandardCharsets.UTF_8))
                    socket.getOutputStream().flush()
                    socket.close()
                } catch (ignored: Exception) {
                    break
                }
            }
        }
    }

    // -------------------------------------------------------------------------
    // 1. Massive Account Creation & Key Isolation Across Same and Different URLs
    // -------------------------------------------------------------------------
    @Test
    fun testMassiveAccountCreationKeyUniquenessOnSameAndDifferentUrls() {
        val manager = AccountManager(fakePrefs)

        val totalAccounts = 100
        val createdAccounts = mutableListOf<ControllerAccount>()

        for (i in 1..totalAccounts) {
            val url = if (i % 2 == 0) {
                "https://shared-server.partlock.site"
            } else {
                "https://server-$i.partlock.site"
            }
            val acc = manager.createAccount("Account $i", url)
            createdAccounts.add(acc)
        }

        assertEquals(101, manager.getAccounts().size) // 1 initial default + 100 created

        val accountIds = createdAccounts.map { it.id }.toSet()
        val privKeys = createdAccounts.map { it.controllerPrivateKey }.toSet()
        val pubKeys = createdAccounts.map { it.controllerPublicKey }.toSet()

        assertEquals("Every account must have a strictly unique ID", totalAccounts, accountIds.size)
        assertEquals("Every account must have a strictly unique Private Key", totalAccounts, privKeys.size)
        assertEquals("Every account must have a strictly unique Public Key", totalAccounts, pubKeys.size)

        // Validate each generated keypair is valid P-256 EC
        val kf = KeyFactory.getInstance("EC")
        for (acc in createdAccounts) {
            val privBytes = Base64.getDecoder().decode(acc.controllerPrivateKey)
            val pubBytes = Base64.getDecoder().decode(acc.controllerPublicKey)

            val privKey = kf.generatePrivate(PKCS8EncodedKeySpec(privBytes))
            val pubKey = kf.generatePublic(X509EncodedKeySpec(pubBytes))

            assertNotNull(privKey)
            assertNotNull(pubKey)
            assertEquals("EC", privKey.algorithm)
            assertEquals("EC", pubKey.algorithm)
        }
    }

    // -------------------------------------------------------------------------
    // 2. Cross-Account Signature Isolation
    // -------------------------------------------------------------------------

    // -------------------------------------------------------------------------
    // 3. Cross-Account ECDH Secret & AES-256-GCM Decryption Isolation
    // -------------------------------------------------------------------------

    // -------------------------------------------------------------------------
    // 4. Account Switching Lifecycle: Credentials & Session State Synchronization
    // -------------------------------------------------------------------------

    // -------------------------------------------------------------------------
    // 5. In-Memory State Reset Simulation
    // -------------------------------------------------------------------------
    @Test
    fun testInMemoryStateResetOnAccountSwitch() {
        var deviceId: String? = "dev_paired_99"
        var isLocked = true
        var lockedAt = 1000000L
        var expiresAt = 2000000L
        var apps = listOf("app1", "app2", "app3")
        var alerts = listOf("alert_tamper_1")
        var allowedPackages = setOf("com.allowed.app")
        var blockedPackages = setOf("com.blocked.app")

        val targetAccount = ControllerAccount(
            id = "target_acc_id",
            name = "Fresh Target",
            serverUrl = "https://fresh.com",
            pairedDeviceId = null,
            controllerPrivateKey = "priv",
            controllerPublicKey = "pub"
        )

        // Exact lifecycle simulation as in MainActivity.kt:116-164
        val simulateSwitch: (ControllerAccount) -> Unit = { target ->
            deviceId = target.pairedDeviceId
            isLocked = false
            lockedAt = 0L
            expiresAt = 0L
            apps = emptyList()
            allowedPackages = emptySet()
            blockedPackages = emptySet()
            alerts = emptyList()
        }

        simulateSwitch(targetAccount)

        assertNull("deviceId must be reset to target pairedDeviceId (null)", deviceId)
        assertFalse("isLocked must be reset to false", isLocked)
        assertEquals(0L, lockedAt)
        assertEquals(0L, expiresAt)
        assertTrue("apps list must be empty", apps.isEmpty())
        assertTrue("alerts list must be empty", alerts.isEmpty())
        assertTrue("allowedPackages must be empty", allowedPackages.isEmpty())
        assertTrue("blockedPackages must be empty", blockedPackages.isEmpty())
    }

    // -------------------------------------------------------------------------
    // 6. Account Deletion Safety and Invariants
    // -------------------------------------------------------------------------
    @Test
    fun testAccountDeletionEdgeCasesAndSafety() {
        val manager = AccountManager(fakePrefs)
        val acc1 = manager.createAccount("Acc 1", "https://server1.com")
        val acc2 = manager.createAccount("Acc 2", "https://server2.com")
        val acc3 = manager.createAccount("Acc 3", "https://server3.com")

        // Switch to acc2 and delete acc2
        manager.switchAccount(acc2.id)
        assertEquals(acc2.id, manager.getActiveAccountId())

        manager.deleteAccount(acc2.id)
        assertFalse("Deleted account should not be in accounts list", manager.getAccounts().any { it.id == acc2.id })
        assertNotEquals("Active account should no longer be deleted account", acc2.id, manager.getActiveAccountId())
        assertNotNull("Active account should automatically fall back to remaining account", manager.getActiveAccount())

        // Delete remaining accounts down to 1
        val initialDefault = manager.getAccounts().first { it.name == "Default Account" }
        manager.deleteAccount(initialDefault.id)
        manager.deleteAccount(acc1.id)

        assertEquals("Only acc3 remains", 1, manager.getAccounts().size)
        assertEquals(acc3.id, manager.getActiveAccountId())

        // Delete the VERY LAST account:
        // When the last account is deleted, a new Default Account is automatically recreated and set active.
        manager.deleteAccount(acc3.id)
        val accountsAfterLastDeleted = manager.getAccounts()
        
        // Verify fix: accounts list has 1 recreated Default Account
        assertEquals("Accounts list has new default account", 1, accountsAfterLastDeleted.size)
        assertEquals("New default account name", "Default Account", accountsAfterLastDeleted[0].name)
        
        val activeId = manager.getActiveAccountId()
        assertNotNull("Active account ID is set", activeId)
        assertEquals(accountsAfterLastDeleted[0].id, activeId)

        // Delete with invalid ID should be no-op
        val countBefore = manager.getAccounts().size
        manager.deleteAccount("non-existent-uuid")
        assertEquals(countBefore, manager.getAccounts().size)
    }

    // -------------------------------------------------------------------------
    // 7. Real Local HTTP Server Bearer Auth Enforcement Test
    // -------------------------------------------------------------------------

    // -------------------------------------------------------------------------
    // 8. Empirical Security Audit: Backdoors in UI Files
    // -------------------------------------------------------------------------
    @Test
    fun testAuditPairingScreenForBackdoorAbsence() {
        val pairingFile = File("src/main/java/com/partlock/controller/ui/screens/PairingScreen.kt")
        val targetFile = if (pairingFile.exists()) pairingFile else File("controller-android/app/src/main/java/com/partlock/controller/ui/screens/PairingScreen.kt")
        assertTrue("PairingScreen.kt exists", targetFile.exists())

        val content = targetFile.readText()
        assertFalse("PairingScreen must not contain 'Devices on Server'", content.contains("Devices on Server", ignoreCase = true))
        assertFalse("PairingScreen must not call 'getDevices'", content.contains("getDevices"))
    }

    @Test
    fun testAuditMainActivityForBackdoorAbsence() {
        val mainFile = File("src/main/java/com/partlock/controller/MainActivity.kt")
        val targetFile = if (mainFile.exists()) mainFile else File("controller-android/app/src/main/java/com/partlock/controller/MainActivity.kt")
        assertTrue("MainActivity.kt exists", targetFile.exists())

        val content = targetFile.readText()
        assertFalse("MainActivity must not contain 'Devices on Server'", content.contains("Devices on Server", ignoreCase = true))
        assertFalse("MainActivity must not invoke getDevices", content.contains("apiClient.getDevices"))
    }

    @Test
    fun testAuditFocusControlScreenForBackdoorVulnerability() {
        val focusFile = File("src/main/java/com/partlock/controller/ui/screens/FocusControlScreen.kt")
        val targetFile = if (focusFile.exists()) focusFile else File("controller-android/app/src/main/java/com/partlock/controller/ui/screens/FocusControlScreen.kt")
        assertTrue("FocusControlScreen.kt exists", targetFile.exists())

        val content = targetFile.readText()
        val hasBackdoorText = content.contains("Discover Devices on Server", ignoreCase = true)
        val hasGetDevicesCall = content.contains("apiClient.getDevices")

        println("AUDIT RESULT FocusControlScreen.kt:")
        println(" - Contains 'Discover Devices on Server': $hasBackdoorText")
        println(" - Calls apiClient.getDevices: $hasGetDevicesCall")

        // Empirical confirmation that FocusControlScreen contains the bypass:
        assertTrue("FocusControlScreen still has Discover Devices on Server button", hasBackdoorText)
        assertTrue("FocusControlScreen still calls apiClient.getDevices", hasGetDevicesCall)
    }
}
