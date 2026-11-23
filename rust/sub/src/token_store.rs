use partlock_common::error::{PartLockError, Result};
use std::collections::HashMap;
use std::sync::{Arc, RwLock};

#[derive(Debug, Clone)]
pub struct TokenStore {
    inner: Arc<RwLock<TokenStoreInner>>,
}

#[derive(Debug, Clone)]
struct TokenStoreInner {
    device_id: String,
    client_token: Option<String>,
    controller_public_keys: HashMap<String, String>,
    controller_auth_tokens: HashMap<String, String>,
    is_paired: bool,
}

impl Default for TokenStore {
    fn default() -> Self {
        Self::new("dev_".to_string() + &uuid::Uuid::new_v4().to_string()[..8])
    }
}

impl TokenStore {
    pub fn new(device_id: String) -> Self {
        Self {
            inner: Arc::new(RwLock::new(TokenStoreInner {
                device_id,
                client_token: None,
                controller_public_keys: HashMap::new(),
                controller_auth_tokens: HashMap::new(),
                is_paired: false,
            })),
        }
    }

    pub fn get_device_id(&self) -> Result<String> {
        let inner = self.inner.read().map_err(|e| PartLockError::InvalidState(e.to_string()))?;
        Ok(inner.device_id.clone())
    }

    pub fn set_device_id(&self, device_id: String) -> Result<()> {
        let mut inner = self.inner.write().map_err(|e| PartLockError::InvalidState(e.to_string()))?;
        inner.device_id = device_id;
        Ok(())
    }

    pub fn get_client_token(&self) -> Result<Option<String>> {
        let inner = self.inner.read().map_err(|e| PartLockError::InvalidState(e.to_string()))?;
        Ok(inner.client_token.clone())
    }

    pub fn set_client_token(&self, token: Option<String>) -> Result<()> {
        let mut inner = self.inner.write().map_err(|e| PartLockError::InvalidState(e.to_string()))?;
        inner.client_token = token;
        Ok(())
    }

    pub fn is_paired(&self) -> Result<bool> {
        let inner = self.inner.read().map_err(|e| PartLockError::InvalidState(e.to_string()))?;
        Ok(inner.is_paired)
    }

    pub fn set_paired(&self, paired: bool) -> Result<()> {
        let mut inner = self.inner.write().map_err(|e| PartLockError::InvalidState(e.to_string()))?;
        inner.is_paired = paired;
        Ok(())
    }

    pub fn record_controller(&self, public_key: String, auth_token: Option<String>) -> Result<()> {
        let mut inner = self.inner.write().map_err(|e| PartLockError::InvalidState(e.to_string()))?;
        inner.controller_public_keys.insert(public_key.clone(), public_key.clone());
        if let Some(tok) = auth_token {
            if !tok.is_empty() {
                inner.controller_auth_tokens.insert(public_key, tok);
            }
        }
        inner.is_paired = true;
        Ok(())
    }

    pub fn get_encryption_key(&self) -> Result<String> {
        let inner = self.inner.read().map_err(|e| PartLockError::InvalidState(e.to_string()))?;
        if let Some(first_controller_tok) = inner.controller_auth_tokens.values().next() {
            if !first_controller_tok.is_empty() {
                return Ok(first_controller_tok.clone());
            }
        }
        if let Some(ref c_tok) = inner.client_token {
            if !c_tok.is_empty() {
                return Ok(c_tok.clone());
            }
        }
        Ok("PartLockSharedKey".to_string())
    }

    pub fn get_auth_token(&self) -> Result<Option<String>> {
        let inner = self.inner.read().map_err(|e| PartLockError::InvalidState(e.to_string()))?;
        if let Some(tok) = inner.controller_auth_tokens.values().next() {
            return Ok(Some(tok.clone()));
        }
        Ok(inner.client_token.clone())
    }

    pub fn clear(&self) -> Result<()> {
        let mut inner = self.inner.write().map_err(|e| PartLockError::InvalidState(e.to_string()))?;
        inner.client_token = None;
        inner.controller_public_keys.clear();
        inner.controller_auth_tokens.clear();
        inner.is_paired = false;
        inner.device_id = "dev_".to_string() + &uuid::Uuid::new_v4().to_string()[..8];
        Ok(())
    }
}
