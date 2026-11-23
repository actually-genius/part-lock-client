package com.partlock.unified.profile

import java.util.UUID

data class Profile(
    val id: String = UUID.randomUUID().toString(),
    var name: String,
    var role: ProfileRole,
    var serverUrl: String = "",
    var isPaired: Boolean = false,
    var pairedDeviceId: String? = null,
    var pairedDeviceName: String? = null,
    // Cryptographic credentials
    var publicKey: String? = null,
    var privateKey: String? = null,
    var authToken: String? = null,
    var partnerPublicKey: String? = null,
    // Per-profile settings
    var autoSyncEnabled: Boolean = true,
    var autoSyncFrequencyMinutes: Int = 15,
    var uploadAppIcons: Boolean = true,   // Sub setting
    var displayAppIcons: Boolean = true,  // Dom setting
    var lockdownMode: String = "APPS_LOCKDOWN",
    var disableVpnOnLockdown: Boolean = false,
    var selectedTheme: String = "DARK_PURPLE",
    var createdAt: Long = System.currentTimeMillis()
) {
    /**
     * Invariant: A profile's role can only be changed if it is NOT paired.
     */
    fun canChangeRole(): Boolean {
        return !isPaired && pairedDeviceId.isNullOrEmpty()
    }
}
