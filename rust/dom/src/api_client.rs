use partlock_common::crypto::{canonicalize_json, decrypt_gcm, sign_payload_p256};
use partlock_common::error::{PartLockError, Result};
use partlock_common::models::*;
use serde_json::json;
use std::time::{Duration, Instant, SystemTime, UNIX_EPOCH};

const MAX_LOCK_DURATION_MS: u64 = 3 * 24 * 60 * 60 * 1000; // 72 Hours

#[derive(Clone, Debug)]
pub struct ControllerApiClient {
    client: reqwest::Client,
}

pub type DomApiClient = ControllerApiClient;

fn format_url(base_url: &str, endpoint: &str) -> String {
    let clean = base_url.trim().trim_end_matches('/');
    let ep = endpoint.trim_start_matches('/');
    if !clean.starts_with("http://") && !clean.starts_with("https://") {
        format!("http://{}/{}", clean, ep)
    } else {
        format!("{}/{}", clean, ep)
    }
}

impl Default for ControllerApiClient {
    fn default() -> Self {
        Self::new()
    }
}

impl ControllerApiClient {
    pub fn new() -> Self {
        let client = reqwest::Client::builder()
            .timeout(Duration::from_secs(15))
            .connect_timeout(Duration::from_secs(10))
            .build()
            .unwrap_or_else(|_| reqwest::Client::new());

        Self { client }
    }

    fn now_ms() -> u64 {
        SystemTime::now()
            .duration_since(UNIX_EPOCH)
            .unwrap_or_default()
            .as_millis() as u64
    }

    /// Pings /api/health and returns round-trip latency in milliseconds.
    pub async fn test_connection(&self, base_url: &str) -> Result<u64> {
        let url = format_url(base_url, "api/health");
        let start = Instant::now();
        let resp = self
            .client
            .get(&url)
            .send()
            .await
            .map_err(|e| PartLockError::Network(e.to_string()))?;

        if !resp.status().is_success() {
            return Err(PartLockError::Network(format!(
                "Health check returned HTTP {}",
                resp.status()
            )));
        }

        let latency = start.elapsed().as_millis() as u64;
        Ok(latency)
    }

    /// Confirms pairing with a 6-digit PIN and signs payload with controller private key.
    pub async fn confirm_pairing(
        &self,
        server_url: &str,
        pairing_code: &str,
        controller_public_key: &str,
        controller_private_key: &str,
    ) -> Result<PairConfirmResponse> {
        let url = format_url(server_url, "api/pair/confirm");
        let timestamp = Self::now_ms();
        let nonce = format!("nc_{}", uuid::Uuid::new_v4().simple());

        let mut body_map = json!({
            "pairingCode": pairing_code,
            "controllerPublicKey": controller_public_key,
            "timestamp": timestamp,
            "nonce": nonce
        });

        if !controller_private_key.is_empty() {
            let canonical = canonicalize_json(&body_map);
            if let Ok(sig) = sign_payload_p256(&canonical, controller_private_key) {
                body_map["signature"] = json!(sig);
            }
        }

        let resp = self
            .client
            .post(&url)
            .json(&body_map)
            .send()
            .await
            .map_err(|e| PartLockError::Network(e.to_string()))?;

        if !resp.status().is_success() {
            let err_text = resp.text().await.unwrap_or_default();
            return Err(PartLockError::Network(format!(
                "Pairing failed: {}",
                err_text
            )));
        }

        let result: PairConfirmResponse = resp
            .json()
            .await
            .map_err(|e| PartLockError::Network(e.to_string()))?;
        Ok(result)
    }

    /// Fetches all devices paired with this controller's authToken.
    pub async fn fetch_devices(&self, server_url: &str, auth_token: &str) -> Result<Vec<Device>> {
        let url = format_url(server_url, "api/devices");
        let resp = self
            .client
            .get(&url)
            .bearer_auth(auth_token)
            .send()
            .await
            .map_err(|e| PartLockError::Network(e.to_string()))?;

        if !resp.status().is_success() {
            let status = resp.status();
            return Err(PartLockError::Network(format!(
                "Fetch devices failed: HTTP {}",
                status
            )));
        }

        let data: DevicesListResponse = resp
            .json()
            .await
            .map_err(|e| PartLockError::Network(e.to_string()))?;
        Ok(data.devices)
    }

    /// Fetches a single device by ID.
    pub async fn fetch_device(
        &self,
        server_url: &str,
        device_id: &str,
        auth_token: &str,
    ) -> Result<Option<Device>> {
        let url = format_url(server_url, &format!("api/devices/{}", device_id));
        let resp = self
            .client
            .get(&url)
            .bearer_auth(auth_token)
            .send()
            .await
            .map_err(|e| PartLockError::Network(e.to_string()))?;

        if resp.status().as_u16() == 404 {
            return Ok(None);
        }

        if !resp.status().is_success() {
            return Err(PartLockError::Network(format!(
                "Fetch device failed: HTTP {}",
                resp.status()
            )));
        }

        let data: DeviceDetailsResponse = resp
            .json()
            .await
            .map_err(|e| PartLockError::Network(e.to_string()))?;
        Ok(Some(data.device))
    }

    /// Fetches and decrypts the installed application inventory for a device.
    pub async fn fetch_app_inventory(
        &self,
        server_url: &str,
        device_id: &str,
        auth_token: &str,
    ) -> Result<Vec<DeviceApp>> {
        let url = format_url(server_url, &format!("api/devices/{}/apps", device_id));
        let resp = self
            .client
            .get(&url)
            .bearer_auth(auth_token)
            .send()
            .await
            .map_err(|e| PartLockError::Network(e.to_string()))?;

        if !resp.status().is_success() {
            return Err(PartLockError::Network(format!(
                "Fetch apps failed: HTTP {}",
                resp.status()
            )));
        }

        let encrypted: EncryptedAppInventory = resp
            .json()
            .await
            .map_err(|e| PartLockError::Network(e.to_string()))?;

        let decrypted_bytes = decrypt_gcm(
            &encrypted.iv,
            &encrypted.ciphertext,
            &encrypted.tag,
            auth_token,
        )?;
        let apps: Vec<DeviceApp> = serde_json::from_slice(&decrypted_bytes)?;
        Ok(apps)
    }

    /// Issues cryptographically signed LOCK command.
    pub async fn send_lock_command(
        &self,
        server_url: &str,
        device_id: &str,
        auth_token: &str,
        controller_private_key: &str,
        duration_ms: u64,
        reason: &str,
        allowed_packages: &[String],
        blocked_packages: &[String],
    ) -> Result<LockResponse> {
        self.send_lock_command_with_mode(
            server_url,
            device_id,
            auth_token,
            controller_private_key,
            duration_ms,
            reason,
            "APPS_LOCKDOWN",
            allowed_packages,
            blocked_packages,
        ).await
    }

    pub async fn send_lock_command_with_mode(
        &self,
        server_url: &str,
        device_id: &str,
        auth_token: &str,
        controller_private_key: &str,
        duration_ms: u64,
        reason: &str,
        mode: &str,
        allowed_packages: &[String],
        blocked_packages: &[String],
    ) -> Result<LockResponse> {
        let now = Self::now_ms();
        let clamped_duration = duration_ms.clamp(60_000, MAX_LOCK_DURATION_MS);
        let expires_at = now + clamped_duration;
        let nonce = format!("nc_lock_{}", uuid::Uuid::new_v4().simple());

        let params = json!({
            "allowedPackages": allowed_packages,
            "blockedPackages": blocked_packages,
            "durationMs": clamped_duration,
            "expiresAt": expires_at,
            "reason": reason,
            "mode": mode,
            "lockdownMode": mode
        });

        let payload_map = json!({
            "action": "LOCK_DEVICE",
            "deviceId": device_id,
            "nonce": nonce,
            "timestamp": now,
            "params": params
        });

        let mut request_body = json!({});
        if !controller_private_key.is_empty() {
            let canonical = canonicalize_json(&payload_map);
            if let Ok(sig) = sign_payload_p256(&canonical, controller_private_key) {
                let parsed_canonical: serde_json::Value = serde_json::from_str(&canonical)?;
                request_body["payload"] = parsed_canonical;
                request_body["signature"] = json!(sig);
            } else {
                request_body["params"] = params;
                request_body["nonce"] = json!(nonce);
            }
        } else {
            request_body["params"] = params;
            request_body["nonce"] = json!(nonce);
        }

        let url = format_url(server_url, &format!("api/devices/{}/lock", device_id));
        let resp = self
            .client
            .post(&url)
            .bearer_auth(auth_token)
            .json(&request_body)
            .send()
            .await
            .map_err(|e| PartLockError::Network(e.to_string()))?;

        if !resp.status().is_success() {
            let err = resp.text().await.unwrap_or_default();
            return Err(PartLockError::Network(format!("Lock failed: {}", err)));
        }

        let lock_resp: LockResponse = resp
            .json()
            .await
            .map_err(|e| PartLockError::Network(e.to_string()))?;
        Ok(lock_resp)
    }

    /// Issues cryptographically signed UNLOCK command.
    pub async fn send_unlock_command(
        &self,
        server_url: &str,
        device_id: &str,
        auth_token: &str,
        controller_private_key: &str,
    ) -> Result<UnlockResponse> {
        let now = Self::now_ms();
        let nonce = format!("nc_unlock_{}", uuid::Uuid::new_v4().simple());

        let payload_map = json!({
            "action": "UNLOCK_DEVICE",
            "deviceId": device_id,
            "nonce": nonce,
            "timestamp": now
        });

        let mut request_body = json!({});
        if !controller_private_key.is_empty() {
            let canonical = canonicalize_json(&payload_map);
            if let Ok(sig) = sign_payload_p256(&canonical, controller_private_key) {
                let parsed_canonical: serde_json::Value = serde_json::from_str(&canonical)?;
                request_body["payload"] = parsed_canonical;
                request_body["signature"] = json!(sig);
            } else {
                request_body["nonce"] = json!(nonce);
            }
        } else {
            request_body["nonce"] = json!(nonce);
        }

        let url = format_url(server_url, &format!("api/devices/{}/unlock", device_id));
        let resp = self
            .client
            .post(&url)
            .bearer_auth(auth_token)
            .json(&request_body)
            .send()
            .await
            .map_err(|e| PartLockError::Network(e.to_string()))?;

        if !resp.status().is_success() {
            let err = resp.text().await.unwrap_or_default();
            return Err(PartLockError::Network(format!("Unlock failed: {}", err)));
        }

        let unlock_resp: UnlockResponse = resp
            .json()
            .await
            .map_err(|e| PartLockError::Network(e.to_string()))?;
        Ok(unlock_resp)
    }

    /// Issues policy update for allowed/blocked packages.
    pub async fn update_policy(
        &self,
        server_url: &str,
        device_id: &str,
        auth_token: &str,
        controller_private_key: &str,
        allowed_packages: &[String],
        blocked_packages: &[String],
    ) -> Result<PolicyUpdateResponse> {
        let now = Self::now_ms();
        let nonce = format!("nc_pol_{}", uuid::Uuid::new_v4().simple());

        let params = json!({
            "allowedPackages": allowed_packages,
            "blockedPackages": blocked_packages
        });

        let payload_map = json!({
            "action": "UPDATE_POLICY",
            "deviceId": device_id,
            "nonce": nonce,
            "timestamp": now,
            "params": params
        });

        let mut request_body = json!({});
        if !controller_private_key.is_empty() {
            let canonical = canonicalize_json(&payload_map);
            if let Ok(sig) = sign_payload_p256(&canonical, controller_private_key) {
                let parsed: serde_json::Value = serde_json::from_str(&canonical)?;
                request_body["payload"] = parsed;
                request_body["signature"] = json!(sig);
            } else {
                request_body["allowedPackages"] = json!(allowed_packages);
                request_body["blockedPackages"] = json!(blocked_packages);
                request_body["nonce"] = json!(nonce);
            }
        } else {
            request_body["allowedPackages"] = json!(allowed_packages);
            request_body["blockedPackages"] = json!(blocked_packages);
            request_body["nonce"] = json!(nonce);
        }

        let url = format_url(server_url, &format!("api/devices/{}/policy", device_id));
        let resp = self
            .client
            .post(&url)
            .bearer_auth(auth_token)
            .json(&request_body)
            .send()
            .await
            .map_err(|e| PartLockError::Network(e.to_string()))?;

        if !resp.status().is_success() {
            let err = resp.text().await.unwrap_or_default();
            return Err(PartLockError::Network(format!("Policy update failed: {}", err)));
        }

        let pol_resp: PolicyUpdateResponse = resp
            .json()
            .await
            .map_err(|e| PartLockError::Network(e.to_string()))?;
        Ok(pol_resp)
    }

    /// Acknowledges alerts for a device.
    pub async fn acknowledge_alerts(
        &self,
        server_url: &str,
        device_id: &str,
        auth_token: &str,
    ) -> Result<bool> {
        let url = format_url(server_url, &format!("api/devices/{}/alerts/ack", device_id));
        let resp = self
            .client
            .post(&url)
            .bearer_auth(auth_token)
            .json(&json!({}))
            .send()
            .await
            .map_err(|e| PartLockError::Network(e.to_string()))?;

        Ok(resp.status().is_success())
    }

    /// Unpairs device and permanently wipes data on server.
    pub async fn disconnect_device(
        &self,
        server_url: &str,
        device_id: &str,
        auth_token: &str,
    ) -> Result<bool> {
        let url = format_url(server_url, &format!("api/devices/{}/disconnect", device_id));
        let resp = self
            .client
            .post(&url)
            .bearer_auth(auth_token)
            .json(&json!({ "deviceId": device_id, "token": auth_token }))
            .send()
            .await
            .map_err(|e| PartLockError::Network(e.to_string()))?;

        Ok(resp.status().is_success())
    }
}
