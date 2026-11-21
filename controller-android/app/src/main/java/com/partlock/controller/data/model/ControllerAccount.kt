package com.partlock.controller.data.model

import com.google.gson.annotations.SerializedName
import java.util.UUID

/**
 * Entity representing an isolated Controller Account profile.
 * Each account manages its own independent NIST P-256 ECC keypair, server URL,
 * paired device connection, and session auth token.
 */
data class ControllerAccount(
    @SerializedName("id")
    val id: String = UUID.randomUUID().toString(),

    @SerializedName("name")
    val name: String,

    @SerializedName("serverUrl")
    val serverUrl: String,

    @SerializedName("pairedDeviceId")
    val pairedDeviceId: String? = null,

    @SerializedName("pairedDeviceName")
    val pairedDeviceName: String? = null,

    @SerializedName("clientPublicKey")
    val clientPublicKey: String? = null,

    @SerializedName("controllerPrivateKey")
    val controllerPrivateKey: String,

    @SerializedName("controllerPublicKey")
    val controllerPublicKey: String,

    @SerializedName("authToken")
    val authToken: String? = null,

    @SerializedName("createdAt")
    val createdAt: Long = System.currentTimeMillis()
) {
    /**
     * True if this account has completed pairing with a client device and received an auth token.
     */
    val isPaired: Boolean
        get() = !pairedDeviceId.isNullOrEmpty() && !authToken.isNullOrEmpty()
}
