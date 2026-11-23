use crate::models::{Device, EncryptedAppInventory, LockState, Policy, TamperAlert};
use serde::{Deserialize, Serialize};

/// Role for WebSocket identification.
#[derive(Debug, Clone, PartialEq, Eq, Serialize, Deserialize)]
#[serde(rename_all = "lowercase")]
pub enum WsRole {
    Controller,
    Client,
}

/// Outgoing message from Client or Controller to Server over WebSocket.
#[derive(Debug, Clone, PartialEq, Eq, Serialize, Deserialize)]
#[serde(tag = "type")]
pub enum OutgoingWsMessage {
    #[serde(rename = "IDENTIFY")]
    Identify {
        role: WsRole,
        #[serde(rename = "deviceId", default, skip_serializing_if = "Option::is_none")]
        device_id: Option<String>,
        #[serde(rename = "authToken", default, skip_serializing_if = "Option::is_none")]
        auth_token: Option<String>,
        #[serde(rename = "clientToken", default, skip_serializing_if = "Option::is_none")]
        client_token: Option<String>,
    },
}

/// Incoming WebSocket message received from the Server.
#[derive(Debug, Clone, PartialEq, Serialize, Deserialize)]
#[serde(tag = "type")]
pub enum IncomingWsMessage {
    #[serde(rename = "PAIRING_SUCCESS")]
    PairingSuccess {
        #[serde(rename = "controllerPublicKey")]
        controller_public_key: String,
        #[serde(rename = "controllerAuthToken", default)]
        controller_auth_token: Option<String>,
        #[serde(rename = "deviceId")]
        device_id: String,
    },

    #[serde(rename = "DEVICE_STATE")]
    DeviceState {
        device: Device,
    },

    #[serde(rename = "APPS_UPDATED")]
    AppsUpdated {
        #[serde(rename = "deviceId")]
        device_id: String,
        apps: EncryptedAppInventory,
    },

    #[serde(rename = "COMMAND_LOCK")]
    CommandLock {
        #[serde(rename = "deviceId")]
        device_id: String,
        #[serde(rename = "lockState")]
        lock_state: Option<LockState>,
        policy: Option<Policy>,
        #[serde(default)]
        signature: Option<String>,
        #[serde(rename = "signedPayload", default)]
        signed_payload: Option<serde_json::Value>,
        params: Option<serde_json::Value>,
        nonce: Option<String>,
    },

    #[serde(rename = "COMMAND_UNLOCK")]
    CommandUnlock {
        #[serde(rename = "deviceId")]
        device_id: String,
        #[serde(rename = "lockState")]
        lock_state: Option<LockState>,
        #[serde(default)]
        signature: Option<String>,
        #[serde(rename = "signedPayload", default)]
        signed_payload: Option<serde_json::Value>,
    },

    #[serde(rename = "POLICY_UPDATED")]
    PolicyUpdated {
        #[serde(rename = "deviceId")]
        device_id: String,
        policy: Option<Policy>,
        #[serde(default)]
        signature: Option<String>,
        #[serde(rename = "signedPayload", default)]
        signed_payload: Option<serde_json::Value>,
    },

    #[serde(rename = "TAMPER_ALERT")]
    TamperAlertMessage {
        #[serde(rename = "deviceId")]
        device_id: String,
        alert: TamperAlert,
    },

    #[serde(rename = "DISCONNECTED")]
    Disconnected {
        #[serde(rename = "deviceId")]
        device_id: String,
        #[serde(default)]
        reason: Option<String>,
    },

    #[serde(rename = "ERROR")]
    Error {
        error: String,
    },
}
