use partlock_common::crypto::encrypt_gcm;
use partlock_common::error::{PartLockError, Result};
use partlock_common::models::*;
use serde_json::json;
use std::collections::HashMap;
use std::time::{Duration, Instant};

#[derive(Clone, Debug)]
pub struct ClientApiClient {
    client: reqwest::Client,
}

pub type SubApiClient = ClientApiClient;

fn format_url(base_url: &str, endpoint: &str) -> String {
    let clean = base_url.trim().trim_end_matches('/');
    let ep = endpoint.trim_start_matches('/');
    if !clean.starts_with("http://") && !clean.starts_with("https://") {
        format!("http://{}/{}", clean, ep)
    } else {
        format!("{}/{}", clean, ep)
    }
}

impl Default for ClientApiClient {
    fn default() -> Self {
        Self::new()
    }
}

impl ClientApiClient {
    pub fn new() -> Self {
        let client = reqwest::Client::builder()
            .timeout(Duration::from_secs(15))
            .connect_timeout(Duration::from_secs(10))
            .build()
            .unwrap_or_else(|_| reqwest::Client::new());

        Self { client }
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

    /// Requests a 6-digit pairing code from server (/api/pair/init).
    pub async fn init_pairing(
        &self,
        server_url: &str,
        device_id: &str,
        device_name: &str,
        client_public_key: Option<&str>,
    ) -> Result<PairInitResponse> {
        let url = format_url(server_url, "api/pair/init");
        let req = PairInitRequest {
            device_id: device_id.to_string(),
            device_name: Some(device_name.to_string()),
            client_public_key: client_public_key.map(String::from),
        };

        let resp = self
            .client
            .post(&url)
            .json(&req)
            .send()
            .await
            .map_err(|e| PartLockError::Network(e.to_string()))?;

        if !resp.status().is_success() {
            let err = resp.text().await.unwrap_or_default();
            return Err(PartLockError::Network(format!("init_pairing failed: {}", err)));
        }

        let result: PairInitResponse = resp
            .json()
            .await
            .map_err(|e| PartLockError::Network(e.to_string()))?;
        Ok(result)
    }

    /// Uploads app inventory encrypted with AES-256-GCM.
    pub async fn upload_app_inventory(
        &self,
        server_url: &str,
        device_id: &str,
        client_token: &str,
        enc_key: &str,
        apps: &[DeviceApp],
    ) -> Result<bool> {
        let url = format_url(server_url, &format!("api/devices/{}/apps", device_id));
        let raw_json = serde_json::to_string(apps)?;
        let encrypted_payload = encrypt_gcm(raw_json.as_bytes(), enc_key)?;

        let resp = self
            .client
            .post(&url)
            .bearer_auth(client_token)
            .header("X-Client-Token", client_token)
            .json(&encrypted_payload)
            .send()
            .await
            .map_err(|e| PartLockError::Network(e.to_string()))?;

        Ok(resp.status().is_success())
    }

    /// Uploads app icons map.
    pub async fn upload_icons(
        &self,
        server_url: &str,
        device_id: &str,
        client_token: &str,
        icons: &HashMap<String, String>,
    ) -> Result<usize> {
        let url = format_url(server_url, &format!("api/devices/{}/icons", device_id));
        let body = json!({ "icons": icons });

        let resp = self
            .client
            .post(&url)
            .bearer_auth(client_token)
            .header("X-Client-Token", client_token)
            .json(&body)
            .send()
            .await
            .map_err(|e| PartLockError::Network(e.to_string()))?;

        if !resp.status().is_success() {
            let err = resp.text().await.unwrap_or_default();
            return Err(PartLockError::Network(format!("Upload icons failed: {}", err)));
        }

        let res: IconsUploadResponse = resp
            .json()
            .await
            .map_err(|e| PartLockError::Network(e.to_string()))?;
        Ok(res.count)
    }

    /// Reports a security / tamper alert to server.
    pub async fn report_tamper_alert(
        &self,
        server_url: &str,
        device_id: &str,
        token: &str,
        alert_type: &str,
        details: &str,
    ) -> Result<TamperAlert> {
        let url = format_url(server_url, &format!("api/devices/{}/alerts", device_id));
        let body = TamperAlertRequest {
            alert_type: alert_type.to_string(),
            details: details.to_string(),
        };

        let resp = self
            .client
            .post(&url)
            .bearer_auth(token)
            .header("X-Client-Token", token)
            .json(&body)
            .send()
            .await
            .map_err(|e| PartLockError::Network(e.to_string()))?;

        if !resp.status().is_success() {
            let err = resp.text().await.unwrap_or_default();
            return Err(PartLockError::Network(format!("Report alert failed: {}", err)));
        }

        let alert_resp: TamperAlertResponse = resp
            .json()
            .await
            .map_err(|e| PartLockError::Network(e.to_string()))?;
        Ok(alert_resp.alert)
    }

    /// Syncs device state via GET /api/devices/:id.
    pub async fn sync_device_state(
        &self,
        server_url: &str,
        device_id: &str,
        token: &str,
    ) -> Result<Option<Device>> {
        let url = format_url(server_url, &format!("api/devices/{}", device_id));
        let resp = self
            .client
            .get(&url)
            .bearer_auth(token)
            .header("X-Client-Token", token)
            .send()
            .await
            .map_err(|e| PartLockError::Network(e.to_string()))?;

        if resp.status().as_u16() == 404 {
            return Ok(None);
        }

        if !resp.status().is_success() {
            return Err(PartLockError::Network(format!(
                "Sync state failed: HTTP {}",
                resp.status()
            )));
        }

        let dev_resp: DeviceDetailsResponse = resp
            .json()
            .await
            .map_err(|e| PartLockError::Network(e.to_string()))?;
        Ok(Some(dev_resp.device))
    }

    /// Disconnects from server and wipes device data.
    pub async fn disconnect_and_wipe(
        &self,
        server_url: &str,
        device_id: &str,
        token: &str,
    ) -> Result<bool> {
        let url = format_url(server_url, &format!("api/devices/{}/disconnect", device_id));
        let resp = self
            .client
            .post(&url)
            .bearer_auth(token)
            .header("X-Client-Token", token)
            .json(&json!({ "deviceId": device_id, "token": token }))
            .send()
            .await
            .map_err(|e| PartLockError::Network(e.to_string()))?;

        Ok(resp.status().is_success())
    }
}
