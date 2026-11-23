use crate::account_store::AccountStore;
use crate::api_client::ControllerApiClient;
use partlock_common::error::Result;
use partlock_common::models::Device;
use std::sync::atomic::{AtomicBool, AtomicU64, Ordering};
use std::sync::Arc;
use std::time::Duration;
use tokio::sync::broadcast;

#[derive(Clone, Debug)]
pub struct ControllerSyncEngine {
    api_client: ControllerApiClient,
    account_store: AccountStore,
    running: Arc<AtomicBool>,
    sync_interval_secs: Arc<AtomicU64>,
    device_update_tx: broadcast::Sender<Device>,
}

pub type DomSyncEngine = ControllerSyncEngine;

impl ControllerSyncEngine {
    pub fn new(api_client: ControllerApiClient, account_store: AccountStore) -> Self {
        let (device_update_tx, _) = broadcast::channel(50);
        Self {
            api_client,
            account_store,
            running: Arc::new(AtomicBool::new(false)),
            sync_interval_secs: Arc::new(AtomicU64::new(15 * 60)), // default 15 mins
            device_update_tx,
        }
    }

    pub fn subscribe_device_updates(&self) -> broadcast::Receiver<Device> {
        self.device_update_tx.subscribe()
    }

    pub fn set_interval_minutes(&self, minutes: u64) {
        self.sync_interval_secs
            .store(minutes.max(1) * 60, Ordering::SeqCst);
    }

    pub fn is_running(&self) -> bool {
        self.running.load(Ordering::SeqCst)
    }

    pub fn stop(&self) {
        self.running.store(false, Ordering::SeqCst);
    }

    /// Perform a single sync pass for the active account.
    pub async fn sync_once(&self) -> Result<Option<Device>> {
        let active_opt = self.account_store.get_active_account()?;
        let active = match active_opt {
            Some(a) => a,
            None => return Ok(None),
        };

        let device_id = match active.paired_device_id {
            Some(ref id) if !id.is_empty() => id,
            _ => return Ok(None),
        };

        let auth_token = match active.auth_token {
            Some(ref tok) if !tok.is_empty() => tok,
            _ => return Ok(None),
        };

        if let Ok(Some(device)) = self
            .api_client
            .fetch_device(&active.server_url, device_id, auth_token)
            .await
        {
            let _ = self.device_update_tx.send(device.clone());
            return Ok(Some(device));
        }

        Ok(None)
    }

    /// Start the background sync loop.
    pub fn start(&self) {
        if self.running.swap(true, Ordering::SeqCst) {
            return; // Already running
        }

        let engine = self.clone();
        tokio::spawn(async move {
            while engine.running.load(Ordering::SeqCst) {
                let _ = engine.sync_once().await;
                let secs = engine.sync_interval_secs.load(Ordering::SeqCst);
                tokio::time::sleep(Duration::from_secs(secs)).await;
            }
        });
    }
}
