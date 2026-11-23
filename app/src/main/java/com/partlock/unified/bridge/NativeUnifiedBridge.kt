package com.partlock.unified.bridge

object NativeUnifiedBridge {
    init {
        try {
            NativeLoader.loadLibrary("partlock")
        } catch (e: UnsatisfiedLinkError) {
            System.err.println("NativeUnifiedBridge: Native library failed to load, mock fallback if enabled: ${e.message}")
        }
    }

    // ==========================================
    // Dom (Controller) JNI Declarations
    // ==========================================

    external fun nativeDomInit(storageDir: String): Long

    external fun nativeDomGenerateKeyPair(): String

    external fun nativeDomConfirmPairing(
        serverUrl: String,
        pairingCode: String,
        controllerPubKey: String,
        controllerPrivKey: String
    ): String

    external fun nativeDomFetchDevices(
        serverUrl: String,
        authToken: String
    ): String

    external fun nativeDomFetchDevice(
        serverUrl: String,
        deviceId: String,
        authToken: String
    ): String

    external fun nativeDomFetchAppInventory(
        serverUrl: String,
        deviceId: String,
        authToken: String
    ): String

    external fun nativeDomLockDevice(
        serverUrl: String,
        deviceId: String,
        authToken: String,
        controllerPrivKey: String,
        durationMs: Long,
        allowedPackagesJson: String,
        blockedPackagesJson: String
    ): String

    external fun nativeDomUnlockDevice(
        serverUrl: String,
        deviceId: String,
        authToken: String,
        controllerPrivKey: String
    ): String

    external fun nativeDomUpdatePolicy(
        serverUrl: String,
        deviceId: String,
        authToken: String,
        controllerPrivKey: String,
        allowedPackagesJson: String,
        blockedPackagesJson: String
    ): String

    external fun nativeDomAckAlerts(
        serverUrl: String,
        deviceId: String,
        authToken: String
    ): Boolean

    external fun nativeDomTestConnection(serverUrl: String): Long

    external fun nativeDomCanonicalizeJson(rawJson: String): String

    external fun nativeDomSignPayload(canonicalJson: String, privKeyPkcs8Base64: String): String

    external fun nativeDomDecryptGcm(
        ivBase64: String,
        ciphertextBase64: String,
        tagBase64: String,
        authToken: String
    ): String

    // ==========================================
    // Sub (Client) JNI Declarations
    // ==========================================

    external fun nativeSubInit(storageDir: String, serverUrl: String, deviceId: String): Long

    external fun nativeSubTestConnection(serverUrl: String): Long

    external fun nativeSubInitPairing(
        serverUrl: String,
        deviceId: String,
        deviceName: String
    ): String

    external fun nativeSubInitPairingWithKey(
        serverUrl: String,
        deviceId: String,
        deviceName: String,
        clientPubKey: String
    ): String

    external fun nativeSubComputeInventoryHash(appsJson: String): String

    external fun nativeSubEncryptAppInventory(authToken: String, appsJson: String): String

    external fun nativeSubUploadAppInventory(
        serverUrl: String,
        deviceId: String,
        clientToken: String,
        payloadJson: String
    ): Boolean

    external fun nativeSubSyncDeviceState(
        serverUrl: String,
        deviceId: String,
        clientToken: String
    ): String

    external fun nativeSubReportAlert(
        serverUrl: String,
        deviceId: String,
        clientToken: String,
        alertType: String,
        details: String
    ): Boolean

    external fun nativeSubDisconnect(
        serverUrl: String,
        deviceId: String,
        token: String
    ): Boolean

    external fun nativeSubClampLockDuration(durationMs: Long): Long
}
