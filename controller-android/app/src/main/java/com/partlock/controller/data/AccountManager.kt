package com.partlock.controller.data

import android.content.Context
import android.content.SharedPreferences
import com.google.gson.Gson
import com.google.gson.reflect.TypeToken
import com.partlock.controller.data.model.ControllerAccount
import java.security.KeyPairGenerator
import java.security.SecureRandom
import java.security.spec.ECGenParameterSpec
import java.util.Base64
import java.util.UUID

/**
 * Interface abstracting legacy SharedPreferences data for migration into AccountManager.
 */
interface LegacyMigrationSource {
    fun getLegacyEccKeys(): Pair<String, String>?
    fun getLegacyServerUrl(): String?
    fun getLegacyPairedDeviceId(): String?
}

/**
 * Default Android implementation extracting legacy preferences from previous single-account files.
 */
class AndroidLegacyMigrationSource(private val context: Context) : LegacyMigrationSource {
    override fun getLegacyEccKeys(): Pair<String, String>? {
        val eccPrefs = context.getSharedPreferences("controller_ecc_prefs", Context.MODE_PRIVATE)
        val priv = eccPrefs.getString("ecc_priv_pkcs8", null)
        val pub = eccPrefs.getString("ecc_pub_spki", null)
        return if (!priv.isNullOrBlank() && !pub.isNullOrBlank()) Pair(priv, pub) else null
    }

    override fun getLegacyServerUrl(): String? {
        val netPrefs = context.getSharedPreferences("controller_network_prefs", Context.MODE_PRIVATE)
        return netPrefs.getString("server_url", null)
    }

    override fun getLegacyPairedDeviceId(): String? {
        val mainPrefs = context.getSharedPreferences("partlock_controller_prefs", Context.MODE_PRIVATE)
        return mainPrefs.getString("paired_device_id", null)
    }
}

/**
 * Central storage and lifecycle manager for multi-account support in Controller Android.
 * Persists accounts as JSON via Gson in 'controller_accounts_prefs'.
 */
class AccountManager(
    private val prefs: SharedPreferences,
    private val legacySource: LegacyMigrationSource? = null
) {
    companion object {
        const val PREFS_NAME = "controller_accounts_prefs"
        const val KEY_ACCOUNTS = "accounts_json"
        const val KEY_ACTIVE_ACCOUNT_ID = "active_account_id"
        const val KEY_MIGRATED = "legacy_migrated"
        const val DEFAULT_SERVER_URL = ""
    }

    private val gson = Gson()
    private val accountsType = object : TypeToken<List<ControllerAccount>>() {}.type

    /**
     * Primary Android constructor accepting Context.
     */
    constructor(context: Context) : this(
        prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE),
        legacySource = AndroidLegacyMigrationSource(context)
    )

    init {
        migrateOrInitialize()
    }

    /**
     * Checks if accounts exist. If not, checks for legacy preferences to migrate,
     * or initializes a default account with fresh isolated NIST P-256 keypair.
     */
    private fun migrateOrInitialize() {
        val isMigrated = prefs.getBoolean(KEY_MIGRATED, false)
        if (isMigrated && getAccounts().isNotEmpty()) {
            return
        }

        val existing = getAccounts()
        if (existing.isNotEmpty()) {
            if (getActiveAccountId() == null) {
                setActiveAccountId(existing.first().id)
            }
            prefs.edit().putBoolean(KEY_MIGRATED, true).apply()
            return
        }

        // Check if legacy credentials exist to migrate
        val legacyKeys = legacySource?.getLegacyEccKeys()
        if (legacyKeys != null) {
            val serverUrl = legacySource.getLegacyServerUrl()?.trimEnd('/') ?: DEFAULT_SERVER_URL
            val pairedDeviceId = legacySource.getLegacyPairedDeviceId()

            val migratedAccount = ControllerAccount(
                id = UUID.randomUUID().toString(),
                name = "Default Account",
                serverUrl = serverUrl,
                pairedDeviceId = pairedDeviceId,
                pairedDeviceName = if (pairedDeviceId != null) "Paired Device" else null,
                clientPublicKey = null,
                controllerPrivateKey = legacyKeys.first,
                controllerPublicKey = legacyKeys.second,
                authToken = null,
                createdAt = System.currentTimeMillis()
            )
            saveAccounts(listOf(migratedAccount))
            setActiveAccountId(migratedAccount.id)
        } else {
            // Fresh installation: create initial default account
            createAccount("Default Account", DEFAULT_SERVER_URL)
        }

        prefs.edit().putBoolean(KEY_MIGRATED, true).apply()
    }

    /**
     * Returns list of all configured accounts.
     */
    @Synchronized
    fun getAccounts(): List<ControllerAccount> {
        val json = prefs.getString(KEY_ACCOUNTS, null) ?: return emptyList()
        return try {
            gson.fromJson(json, accountsType) ?: emptyList()
        } catch (e: Exception) {
            emptyList()
        }
    }

    /**
     * Returns the currently active account ID, or the first account's ID if not explicitly set.
     */
    @Synchronized
    fun getActiveAccountId(): String? {
        val id = prefs.getString(KEY_ACTIVE_ACCOUNT_ID, null)
        val accounts = getAccounts()
        if (accounts.isEmpty()) return null
        return if (accounts.any { it.id == id }) id else accounts.first().id
    }

    /**
     * Returns the currently active ControllerAccount.
     */
    @Synchronized
    fun getActiveAccount(): ControllerAccount? {
        val activeId = getActiveAccountId() ?: return null
        return getAccounts().find { it.id == activeId } ?: getAccounts().firstOrNull()
    }

    /**
     * Creates a new account with an isolated NIST P-256 ECC keypair.
     */
    @Synchronized
    fun createAccount(name: String, serverUrl: String): ControllerAccount {
        val normalizedUrl = serverUrl.trim().trimEnd('/')
        val (privKeyBase64, pubKeyBase64) = generateEccKeyPair()

        val account = ControllerAccount(
            id = UUID.randomUUID().toString(),
            name = name.ifBlank { "Account ${getAccounts().size + 1}" },
            serverUrl = normalizedUrl,
            controllerPrivateKey = privKeyBase64,
            controllerPublicKey = pubKeyBase64,
            createdAt = System.currentTimeMillis()
        )

        val updatedList = getAccounts() + account
        saveAccounts(updatedList)

        if (getActiveAccountId() == null || getAccounts().size == 1) {
            setActiveAccountId(account.id)
        }

        return account
    }

    /**
     * Updates an existing account's credentials, device info, or tokens.
     */
    @Synchronized
    fun updateAccount(account: ControllerAccount) {
        val accounts = getAccounts()
        val index = accounts.indexOfFirst { it.id == account.id }
        if (index >= 0) {
            val updated = accounts.toMutableList()
            updated[index] = account
            saveAccounts(updated)
        }
    }

    /**
     * Deletes an account. If active account is deleted, switches active to another account.
     */
    @Synchronized
    fun deleteAccount(accountId: String) {
        val currentAccounts = getAccounts()
        val activeAccountId = getActiveAccountId() // Capture active before deletion
        val remaining = currentAccounts.filter { it.id != accountId }

        saveAccounts(remaining)

        if (activeAccountId == accountId) {
            if (remaining.isNotEmpty()) {
                setActiveAccountId(remaining.first().id)
            } else {
                // Ensure there is always at least one valid account
                createAccount("Default Account", DEFAULT_SERVER_URL)
            }
        }
    }

    /**
     * Switches the active account.
     */
    @Synchronized
    fun switchAccount(accountId: String): Boolean {
        val accounts = getAccounts()
        if (accounts.any { it.id == accountId }) {
            setActiveAccountId(accountId)
            return true
        }
        return false
    }

    private fun setActiveAccountId(id: String) {
        prefs.edit().putString(KEY_ACTIVE_ACCOUNT_ID, id).apply()
    }

    private fun saveAccounts(accounts: List<ControllerAccount>) {
        val json = gson.toJson(accounts, accountsType)
        prefs.edit().putString(KEY_ACCOUNTS, json).apply()
    }

    /**
     * Generates an isolated NIST P-256 (secp256r1) ECC keypair.
     * Returns Pair(privKeyPKCS8Base64, pubKeySPKIBase64).
     */
    private fun generateEccKeyPair(): Pair<String, String> {
        val keyGen = KeyPairGenerator.getInstance("EC")
        val ecSpec = ECGenParameterSpec("secp256r1")
        keyGen.initialize(ecSpec, SecureRandom())
        val pair = keyGen.generateKeyPair()

        val privBase64 = Base64.getEncoder().encodeToString(pair.private.encoded)
        val pubBase64 = Base64.getEncoder().encodeToString(pair.public.encoded)

        return Pair(privBase64, pubBase64)
    }
}
