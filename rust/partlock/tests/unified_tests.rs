use partlock::common::crypto::*;
use partlock::dom::account_store::AccountStore;
use partlock::sub::failsafe::FailsafeGuard;
use partlock::sub::sync_engine::SubSyncEngine;
use partlock::sub::token_store::TokenStore;

#[test]
fn test_parallel_dom_and_sub_engines() {
    // 1. Initialize Dom engine
    let dom_store = AccountStore::new();
    let dom_keypair = generate_p256_keypair().expect("Dom keypair gen");
    let dom_acc = dom_store
        .create_account(
            "Work Dom".to_string(),
            "http://localhost:3001".to_string(),
            dom_keypair,
        )
        .expect("Create Dom account");

    // 2. Concurrently initialize Sub engine on the same device
    let sub_store = TokenStore::new("device_sub_local".to_string());
    sub_store.set_client_token(Some("sub_token_abc".to_string())).unwrap();
    let sub_guard = FailsafeGuard::new();

    // 3. Verify both operate independently without state collision
    assert_eq!(dom_acc.name, "Work Dom");
    assert_eq!(sub_store.get_device_id().unwrap(), "device_sub_local");

    // Sub lock execution
    let now = 1_700_000_000_000u64;
    let expires = sub_guard.lock(now, 3600 * 1000, Some("nc_parallel".to_string()), None).unwrap();
    assert!(sub_guard.is_locked(now + 1000).unwrap());
    assert_eq!(expires, now + 3600 * 1000);

    // Dom can sign lock commands for external devices while Sub is locally locked
    let lock_payload = serde_json::json!({
        "action": "LOCK_DEVICE",
        "deviceId": "remote_target_sub",
        "nonce": "nc_dom_out",
        "timestamp": now
    });
    let canonical = canonicalize_json(&lock_payload);
    let sig = sign_payload_p256(&canonical, &dom_acc.controller_private_key).unwrap();
    assert!(!sig.is_empty());
    assert!(verify_signature_p256(&dom_acc.controller_public_key, &canonical, &sig).unwrap());
}

#[test]
fn test_sub_inventory_hashing_in_unified_crate() {
    let apps = vec![];
    let hash = SubSyncEngine::compute_inventory_hash(&apps);
    assert_eq!(hash.len(), 64);
}
