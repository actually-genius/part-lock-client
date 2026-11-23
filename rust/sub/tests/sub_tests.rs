use partlock_common::models::DeviceApp;
use partlock_sub::failsafe::{clamp_lock_duration, FailsafeGuard, MAX_LOCK_DURATION_MS};
use partlock_sub::SubSyncEngine;
use partlock_sub::token_store::TokenStore;

#[test]
fn test_sub_token_store_lifecycle() {
    let store = TokenStore::new("dev_sub_01".to_string());
    assert_eq!(store.get_device_id().unwrap(), "dev_sub_01");
    assert!(!store.is_paired().unwrap());

    store.set_client_token(Some("tok_sub_123".to_string())).unwrap();
    assert_eq!(store.get_client_token().unwrap(), Some("tok_sub_123".to_string()));

    store.record_controller("dom_pub_key_xyz".to_string(), Some("dom_auth_456".to_string())).unwrap();
    assert!(store.is_paired().unwrap());

    // Primary encryption key should now be the Dom auth token
    assert_eq!(store.get_encryption_key().unwrap(), "dom_auth_456");

    // Clear / wipe
    store.clear().unwrap();
    assert!(!store.is_paired().unwrap());
    assert!(store.get_client_token().unwrap().is_none());
}

#[test]
fn test_sub_failsafe_72h_clamp_and_expiration() {
    let guard = FailsafeGuard::new();
    let now = 1_700_000_000_000u64;

    // Request 10 days
    let ten_days = 10 * 24 * 3600 * 1000;
    let clamped_duration = clamp_lock_duration(ten_days);
    assert_eq!(clamped_duration, MAX_LOCK_DURATION_MS);

    // Apply lock
    let expires_at = guard.lock(now, ten_days, Some("nc_sub_test".to_string()), None).unwrap();
    assert_eq!(expires_at, now + MAX_LOCK_DURATION_MS);

    // Check locked state at now + 1 hour
    assert!(guard.is_locked(now + 3600 * 1000).unwrap());

    // Check locked state past 72 hours -> should auto-unlock
    assert!(!guard.is_locked(now + MAX_LOCK_DURATION_MS + 1000).unwrap());

    let state = guard.get_lock_state(now + MAX_LOCK_DURATION_MS + 1000).unwrap();
    assert!(!state.is_locked);
    assert_eq!(state.auto_unlocked, Some(true));
}

#[test]
fn test_sub_failsafe_policy_rules() {
    let guard = FailsafeGuard::new();
    let now = 1_700_000_000_000u64;

    guard.update_policy(
        vec!["com.android.phone".to_string(), "com.android.calculator2".to_string()],
        vec!["com.distraction.app".to_string()],
    ).unwrap();

    // When unlocked, all apps allowed
    assert!(guard.is_package_allowed("com.distraction.app", now).unwrap());

    // Lock device
    guard.lock(now, 3600 * 1000, None, None).unwrap();

    // Whitelist allowed
    assert!(guard.is_package_allowed("com.android.phone", now).unwrap());
    assert!(guard.is_package_allowed("com.android.calculator2", now).unwrap());

    // Blacklist blocked
    assert!(!guard.is_package_allowed("com.distraction.app", now).unwrap());

    // Manual unlock
    guard.unlock().unwrap();
    assert!(guard.is_package_allowed("com.distraction.app", now).unwrap());
}

#[test]
fn test_sub_sync_engine_inventory_hash_and_change_detection() {
    let sync = SubSyncEngine::new();
    let apps = vec![
        DeviceApp {
            package_name: "com.app.b".to_string(),
            label: "App B".to_string(),
            is_system_app: false,
            category: "General".to_string(),
            is_blocked: false,
        },
        DeviceApp {
            package_name: "com.app.a".to_string(),
            label: "App A".to_string(),
            is_system_app: false,
            category: "General".to_string(),
            is_blocked: false,
        },
    ];

    assert!(sync.has_inventory_changed(&apps).unwrap());

    let hash1 = sync.record_synced_inventory(&apps).unwrap();
    assert!(!hash1.is_empty());

    // Same apps should not be considered changed
    assert!(!sync.has_inventory_changed(&apps).unwrap());

    // Same apps in different order should produce the exact same hash
    let apps_reversed = vec![apps[1].clone(), apps[0].clone()];
    assert!(!sync.has_inventory_changed(&apps_reversed).unwrap());

    // Different apps should detect change
    let mut apps_modified = apps.clone();
    apps_modified.push(DeviceApp {
        package_name: "com.app.c".to_string(),
        label: "App C".to_string(),
        is_system_app: false,
        category: "General".to_string(),
        is_blocked: false,
    });
    assert!(sync.has_inventory_changed(&apps_modified).unwrap());
}
