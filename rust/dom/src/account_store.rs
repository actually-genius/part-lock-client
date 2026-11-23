use partlock_common::crypto::P256KeyPair;
use partlock_common::error::{PartLockError, Result};
use partlock_common::models::ControllerAccount;
use std::collections::HashMap;
use std::sync::{Arc, RwLock};

/// Thread-safe in-memory store for Controller accounts.
#[derive(Debug, Clone, Default)]
pub struct AccountStore {
    inner: Arc<RwLock<AccountStoreInner>>,
}

#[derive(Debug, Clone, Default)]
struct AccountStoreInner {
    accounts: HashMap<String, ControllerAccount>,
    active_account_id: Option<String>,
}

impl AccountStore {
    pub fn new() -> Self {
        Self::default()
    }

    /// Load accounts from a JSON string.
    pub fn from_json(json_str: &str, active_id: Option<String>) -> Result<Self> {
        let accounts_list: Vec<ControllerAccount> = serde_json::from_str(json_str)?;
        let mut map = HashMap::new();
        for acc in accounts_list {
            map.insert(acc.id.clone(), acc);
        }
        Ok(Self {
            inner: Arc::new(RwLock::new(AccountStoreInner {
                accounts: map,
                active_account_id: active_id,
            })),
        })
    }

    /// Serialize current accounts to JSON.
    pub fn to_json(&self) -> Result<String> {
        let inner = self.inner.read().map_err(|e| PartLockError::InvalidState(e.to_string()))?;
        let list: Vec<ControllerAccount> = inner.accounts.values().cloned().collect();
        serde_json::to_string(&list).map_err(Into::into)
    }

    /// Add or update an account.
    pub fn save_account(&self, account: ControllerAccount) -> Result<()> {
        let mut inner = self.inner.write().map_err(|e| PartLockError::InvalidState(e.to_string()))?;
        if inner.active_account_id.is_none() {
            inner.active_account_id = Some(account.id.clone());
        }
        inner.accounts.insert(account.id.clone(), account);
        Ok(())
    }

    /// Get active account.
    pub fn get_active_account(&self) -> Result<Option<ControllerAccount>> {
        let inner = self.inner.read().map_err(|e| PartLockError::InvalidState(e.to_string()))?;
        if let Some(ref id) = inner.active_account_id {
            Ok(inner.accounts.get(id).cloned())
        } else {
            Ok(None)
        }
    }

    /// Set active account by ID.
    pub fn set_active_account_id(&self, id: &str) -> Result<()> {
        let mut inner = self.inner.write().map_err(|e| PartLockError::InvalidState(e.to_string()))?;
        if !inner.accounts.contains_key(id) {
            return Err(PartLockError::NotFound(format!("Account {} not found", id)));
        }
        inner.active_account_id = Some(id.to_string());
        Ok(())
    }

    /// Get active account ID.
    pub fn get_active_account_id(&self) -> Result<Option<String>> {
        let inner = self.inner.read().map_err(|e| PartLockError::InvalidState(e.to_string()))?;
        Ok(inner.active_account_id.clone())
    }

    /// Get account by ID.
    pub fn get_account(&self, id: &str) -> Result<Option<ControllerAccount>> {
        let inner = self.inner.read().map_err(|e| PartLockError::InvalidState(e.to_string()))?;
        Ok(inner.accounts.get(id).cloned())
    }

    /// List all accounts.
    pub fn list_accounts(&self) -> Result<Vec<ControllerAccount>> {
        let inner = self.inner.read().map_err(|e| PartLockError::InvalidState(e.to_string()))?;
        Ok(inner.accounts.values().cloned().collect())
    }

    /// Remove an account by ID.
    pub fn remove_account(&self, id: &str) -> Result<bool> {
        let mut inner = self.inner.write().map_err(|e| PartLockError::InvalidState(e.to_string()))?;
        let removed = inner.accounts.remove(id).is_some();
        if inner.active_account_id.as_deref() == Some(id) {
            inner.active_account_id = inner.accounts.keys().next().cloned();
        }
        Ok(removed)
    }

    /// Create a new account with a newly generated NIST P-256 keypair.
    pub fn create_account(
        &self,
        name: String,
        server_url: String,
        keypair: P256KeyPair,
    ) -> Result<ControllerAccount> {
        let now = std::time::SystemTime::now()
            .duration_since(std::time::UNIX_EPOCH)
            .map_err(|e| PartLockError::InvalidState(e.to_string()))?
            .as_millis() as u64;

        let id = uuid::Uuid::new_v4().to_string();
        let account = ControllerAccount {
            id,
            name,
            server_url: server_url.trim().trim_end_matches('/').to_string(),
            paired_device_id: None,
            paired_device_name: None,
            client_public_key: None,
            controller_private_key: keypair.private_key,
            controller_public_key: keypair.public_key,
            auth_token: None,
            created_at: now,
        };

        self.save_account(account.clone())?;
        Ok(account)
    }
}
