use partlock_common::crypto::compute_sha256_hex;
use partlock_common::error::{PartLockError, Result};
use partlock_common::models::DeviceApp;
use std::sync::{Arc, RwLock};

#[derive(Debug, Clone, Default)]
pub struct ClientSyncEngine {
    last_synced_hash: Arc<RwLock<Option<String>>>,
}

pub type SubSyncEngine = ClientSyncEngine;

impl ClientSyncEngine {
    pub fn new() -> Self {
        Self::default()
    }

    /// Computes deterministic SHA-256 hash of app inventory.
    /// Matches Kotlin AutoSyncManager hashing algorithm:
    /// Sorts apps by packageName, appends "packageName:label:isSystemApp:category;", hashes with SHA-256.
    pub fn compute_inventory_hash(apps: &[DeviceApp]) -> String {
        let mut sorted: Vec<&DeviceApp> = apps.iter().collect();
        sorted.sort_by(|a, b| a.package_name.cmp(&b.package_name));
        let mut payload = String::new();
        for app in sorted {
            payload.push_str(&format!(
                "{}:{}:{}:{};",
                app.package_name, app.label, app.is_system_app, app.category
            ));
        }
        compute_sha256_hex(payload.as_bytes())
    }

    /// Computes hash directly from JSON string of apps.
    pub fn compute_hash_from_json(apps_json: &str) -> Result<String> {
        let apps: Vec<DeviceApp> = serde_json::from_str(apps_json)?;
        Ok(Self::compute_inventory_hash(&apps))
    }

    /// Checks if inventory has changed since the last recorded sync.
    pub fn has_inventory_changed(&self, apps: &[DeviceApp]) -> Result<bool> {
        let current_hash = Self::compute_inventory_hash(apps);
        let last = self.last_synced_hash.read().map_err(|e| PartLockError::InvalidState(e.to_string()))?;
        match *last {
            Some(ref h) => Ok(h != &current_hash),
            None => Ok(true), // Never synced before
        }
    }

    /// Records successful sync of the given app inventory.
    pub fn record_synced_inventory(&self, apps: &[DeviceApp]) -> Result<String> {
        let hash = Self::compute_inventory_hash(apps);
        let mut last = self.last_synced_hash.write().map_err(|e| PartLockError::InvalidState(e.to_string()))?;
        *last = Some(hash.clone());
        Ok(hash)
    }

    /// Clear last synced hash.
    pub fn reset(&self) -> Result<()> {
        let mut last = self.last_synced_hash.write().map_err(|e| PartLockError::InvalidState(e.to_string()))?;
        *last = None;
        Ok(())
    }
}
