use partlock_common::error::{PartLockError, Result};
use partlock_common::models::{LockState, Policy};
use std::sync::{Arc, RwLock};

pub const MAX_LOCK_DURATION_MS: u64 = 3 * 24 * 60 * 60 * 1000; // 72 Hours (3 Days)
pub const MIN_LOCK_DURATION_MS: u64 = 60 * 1000; // 1 Minute

/// Clamps a lock duration to the allowed bounds [1 min, 72 hours].
pub fn clamp_lock_duration(duration_ms: u64) -> u64 {
    duration_ms.clamp(MIN_LOCK_DURATION_MS, MAX_LOCK_DURATION_MS)
}

/// Computes clamped expiration timestamp from `now_ms`.
pub fn compute_clamped_expiration(now_ms: u64, requested_duration_ms: u64) -> u64 {
    let clamped_duration = clamp_lock_duration(requested_duration_ms);
    now_ms + clamped_duration
}

/// Checks if an active lock has expired according to `now_ms`.
pub fn is_lock_expired(now_ms: u64, expires_at: Option<u64>) -> bool {
    match expires_at {
        Some(exp) => now_ms >= exp,
        None => true,
    }
}

/// Thread-safe manager for lock state and policy enforcement.
#[derive(Debug, Clone, Default)]
pub struct FailsafeGuard {
    inner: Arc<RwLock<FailsafeInner>>,
}

#[derive(Debug, Clone, Default)]
struct FailsafeInner {
    lock_state: LockState,
    policy: Policy,
}

impl FailsafeGuard {
    pub fn new() -> Self {
        Self::default()
    }

    /// Set locked with duration clamped to 72 hours.
    pub fn lock(&self, now_ms: u64, duration_ms: u64, nonce: Option<String>, reason: Option<String>) -> Result<u64> {
        let mut inner = self.inner.write().map_err(|e| PartLockError::InvalidState(e.to_string()))?;
        let expires_at = compute_clamped_expiration(now_ms, duration_ms);

        inner.lock_state = LockState {
            is_locked: true,
            locked_at: Some(now_ms),
            expires_at: Some(expires_at),
            session_nonce: nonce,
            reason: reason.or_else(|| Some("Study Focus Session".to_string())),
            auto_unlocked: Some(false),
            mode: None,
            lockdown_mode: None,
        };

        Ok(expires_at)
    }

    /// Unlock device.
    pub fn unlock(&self) -> Result<()> {
        let mut inner = self.inner.write().map_err(|e| PartLockError::InvalidState(e.to_string()))?;
        inner.lock_state = LockState {
            is_locked: false,
            locked_at: None,
            expires_at: None,
            session_nonce: None,
            reason: None,
            auto_unlocked: None,
            mode: None,
            lockdown_mode: None,
        };
        Ok(())
    }

    /// Check if device is actively locked at `now_ms`. Auto-unlocks if failsafe expiration passed.
    pub fn is_locked(&self, now_ms: u64) -> Result<bool> {
        let mut inner = self.inner.write().map_err(|e| PartLockError::InvalidState(e.to_string()))?;
        if inner.lock_state.is_locked {
            if is_lock_expired(now_ms, inner.lock_state.expires_at) {
                // Auto-unlock via 72h failsafe expiration
                inner.lock_state.is_locked = false;
                inner.lock_state.auto_unlocked = Some(true);
                return Ok(false);
            }
            return Ok(true);
        }
        Ok(false)
    }

    /// Get current lock state.
    pub fn get_lock_state(&self, now_ms: u64) -> Result<LockState> {
        let _ = self.is_locked(now_ms)?;
        let inner = self.inner.read().map_err(|e| PartLockError::InvalidState(e.to_string()))?;
        Ok(inner.lock_state.clone())
    }

    /// Update allowed and blocked packages in policy.
    pub fn update_policy(&self, allowed: Vec<String>, blocked: Vec<String>) -> Result<()> {
        let mut inner = self.inner.write().map_err(|e| PartLockError::InvalidState(e.to_string()))?;
        inner.policy.allowed_packages = allowed;
        inner.policy.blocked_packages = blocked;
        Ok(())
    }

    /// Get current policy.
    pub fn get_policy(&self) -> Result<Policy> {
        let inner = self.inner.read().map_err(|e| PartLockError::InvalidState(e.to_string()))?;
        Ok(inner.policy.clone())
    }

    /// Determines if a package is allowed to run under active lock & policy.
    pub fn is_package_allowed(&self, package_name: &str, now_ms: u64) -> Result<bool> {
        let locked = self.is_locked(now_ms)?;
        if !locked {
            return Ok(true); // All apps allowed when unlocked
        }

        let inner = self.inner.read().map_err(|e| PartLockError::InvalidState(e.to_string()))?;
        // Whitelist has absolute priority
        if inner.policy.allowed_packages.iter().any(|p| p == package_name) {
            return Ok(true);
        }
        // Blacklist check
        if inner.policy.blocked_packages.iter().any(|p| p == package_name) {
            return Ok(false);
        }

        // In standard Apps Lockdown, apps not explicitly blocked are allowed
        Ok(true)
    }
}
