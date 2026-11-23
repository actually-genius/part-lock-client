use partlock_common::crypto::generate_p256_keypair;
use partlock_dom::account_store::AccountStore;

#[test]
fn test_dom_account_store_lifecycle() {
    let store = AccountStore::new();
    let keypair = generate_p256_keypair().expect("Failed keypair gen");

    let account = store
        .create_account(
            "Primary Dom".to_string(),
            "http://localhost:3001".to_string(),
            keypair,
        )
        .expect("Failed to create account");

    assert_eq!(account.name, "Primary Dom");
    assert_eq!(account.server_url, "http://localhost:3001");
    assert!(!account.is_paired());

    let active = store.get_active_account().expect("Failed get active");
    assert!(active.is_some());
    assert_eq!(active.unwrap().id, account.id);

    // Test serialization and deserialization
    let json_str = store.to_json().expect("Failed to_json");
    let restored = AccountStore::from_json(&json_str, Some(account.id.clone()))
        .expect("Failed from_json");

    let restored_active = restored.get_active_account().expect("Failed get active");
    assert!(restored_active.is_some());
    assert_eq!(restored_active.unwrap().name, "Primary Dom");
}
