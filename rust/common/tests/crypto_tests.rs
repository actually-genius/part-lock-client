use partlock_common::crypto::*;
use partlock_common::models::*;
use serde_json::json;

#[test]
fn test_canonicalize_json_order_and_exclusion() {
    let payload = json!({
        "signature": "should_be_omitted",
        "timestamp": 1700000000,
        "action": "LOCK_DEVICE",
        "deviceId": "dev_12345",
        "nonce": "nc_test_nonce",
        "params": {
            "reason": "Study Focus Session",
            "blockedPackages": ["com.social.app"],
            "allowedPackages": ["com.android.phone", "com.android.calculator2"]
        }
    });

    let canonical = canonicalize_json(&payload);
    // Keys at each level must be alphabetically sorted and signature excluded
    let expected = r#"{"action":"LOCK_DEVICE","deviceId":"dev_12345","nonce":"nc_test_nonce","params":{"allowedPackages":["com.android.phone","com.android.calculator2"],"blockedPackages":["com.social.app"],"reason":"Study Focus Session"},"timestamp":1700000000}"#;

    assert_eq!(canonical, expected);
}

#[test]
fn test_p256_keypair_generation_and_validation() {
    let keypair = generate_p256_keypair().expect("Failed to generate keypair");
    assert!(!keypair.public_key.is_empty());
    assert!(!keypair.private_key.is_empty());

    assert!(is_valid_p256_public_key(&keypair.public_key));
    assert!(!is_valid_p256_public_key("invalid_base64_string"));
}

#[test]
fn test_p256_signing_and_verification() {
    let keypair = generate_p256_keypair().expect("Failed to generate keypair");
    let payload = json!({
        "action": "LOCK_DEVICE",
        "deviceId": "dev_987",
        "nonce": "nc_lock_12345",
        "timestamp": 1710000000
    });
    let canonical = canonicalize_json(&payload);

    let signature = sign_payload_p256(&canonical, &keypair.private_key)
        .expect("Signing failed");
    assert!(!signature.is_empty());

    let is_valid = verify_signature_p256(&keypair.public_key, &canonical, &signature)
        .expect("Verification failed");
    assert!(is_valid);

    // Tampered payload must fail
    let tampered = canonical.replace("dev_987", "dev_988");
    let is_tampered_valid = verify_signature_p256(&keypair.public_key, &tampered, &signature)
        .expect("Verification check failed");
    assert!(!is_tampered_valid);
}

#[test]
fn test_aes_gcm_encryption_and_decryption_roundtrip() {
    let token = "super_secret_auth_token_partlock_2026";
    let plaintext = r#"[{"packageName":"com.app.test","label":"Test App","isSystemApp":false,"category":"Productivity"}]"#;

    let encrypted = encrypt_gcm(plaintext.as_bytes(), token)
        .expect("Encryption failed");

    assert!(encrypted.e2e);
    assert!(!encrypted.iv.is_empty());
    assert!(!encrypted.ciphertext.is_empty());
    assert!(!encrypted.tag.is_empty());

    let decrypted = decrypt_gcm(&encrypted.iv, &encrypted.ciphertext, &encrypted.tag, token)
        .expect("Decryption failed");
    let decrypted_str = String::from_utf8(decrypted).expect("Invalid UTF-8");

    assert_eq!(plaintext, decrypted_str);

    // Decryption with wrong token must fail
    let wrong_token_result = decrypt_gcm(&encrypted.iv, &encrypted.ciphertext, &encrypted.tag, "wrong_token");
    assert!(wrong_token_result.is_err());
}

#[test]
fn test_constant_time_comparison() {
    assert!(constant_time_eq("token_abc_123", "token_abc_123"));
    assert!(!constant_time_eq("token_abc_123", "token_abc_124"));
    assert!(!constant_time_eq("token_abc_123", "token_abc"));
}

#[test]
fn test_compute_sha256_hex() {
    let input = b"PartLock-E2E-v1";
    let hash = compute_sha256_hex(input);
    assert_eq!(hash.len(), 64);
    // Verified against sha256("PartLock-E2E-v1") in Node.js
    assert_eq!(hash, "4e6cc3a5341208049f7a003bf84def73f7480edb10e497daa1f4175fd1498b0a");
}

#[test]
fn test_device_model_serialization_deserialization() {
    let mut dev = Device {
        device_id: "test_dev_01".to_string(),
        device_name: "Pixel 8".to_string(),
        client_public_key: None,
        client_token: Some("tok_client_123".to_string()),
        auth_token: Some("tok_auth_456".to_string()),
        pairing_code: None,
        pairing_code_expires_at: None,
        is_paired: true,
        controllers: std::collections::HashMap::new(),
        last_seen: Some(1710000000),
        apps: None,
        policy: Policy::default(),
        lock_state: LockState::default(),
        alerts: Vec::new(),
        icons: None,
    };

    dev.controllers.insert(
        "ctrl_pub_key".to_string(),
        ControllerInfo {
            public_key: "ctrl_pub_key".to_string(),
            auth_token: "tok_auth_456".to_string(),
            name: "Main Controller".to_string(),
            permissions: ControllerPermissions::default(),
        },
    );

    let json_str = serde_json::to_string(&dev).expect("Serialize failed");
    let deserialized: Device = serde_json::from_str(&json_str).expect("Deserialize failed");

    assert_eq!(dev, deserialized);
    assert!(deserialized.is_paired);
    assert_eq!(deserialized.controllers.len(), 1);
}

#[test]
fn test_aes_gcm_empty_plaintext() {
    let token = "test_empty_token";
    let empty = b"";
    let encrypted = encrypt_gcm(empty, token).expect("Empty encrypt failed");
    let decrypted = decrypt_gcm(&encrypted.iv, &encrypted.ciphertext, &encrypted.tag, token)
        .expect("Empty decrypt failed");
    assert_eq!(decrypted, empty);
}

#[test]
fn test_aes_gcm_large_payload() {
    let token = "large_payload_token";
    // Generate ~200KB JSON array of apps
    let mut apps = Vec::new();
    for i in 0..1000 {
        apps.push(json!({
            "packageName": format!("com.test.app{}", i),
            "label": format!("Application Number {}", i),
            "isSystemApp": i % 2 == 0,
            "category": "Testing"
        }));
    }
    let payload_str = serde_json::to_string(&apps).unwrap();
    assert!(payload_str.len() > 100_000);

    let encrypted = encrypt_gcm(payload_str.as_bytes(), token).expect("Large encrypt failed");
    let decrypted = decrypt_gcm(&encrypted.iv, &encrypted.ciphertext, &encrypted.tag, token)
        .expect("Large decrypt failed");
    assert_eq!(String::from_utf8(decrypted).unwrap(), payload_str);
}

#[test]
fn test_aes_gcm_unicode_and_emojis() {
    let token = "unicode_token";
    let unicode_text = r#"{"label":"🔒 PartLock 锁定系统 (Special čšž 🚀)","desc":"Arabic: قفل, Japanese: ロック"}"#;

    let encrypted = encrypt_gcm(unicode_text.as_bytes(), token).expect("Unicode encrypt failed");
    let decrypted = decrypt_gcm(&encrypted.iv, &encrypted.ciphertext, &encrypted.tag, token)
        .expect("Unicode decrypt failed");
    assert_eq!(String::from_utf8(decrypted).unwrap(), unicode_text);
}

#[test]
fn test_aes_gcm_tampered_ciphertext_fails() {
    use base64::engine::general_purpose::STANDARD as BASE64;
    use base64::Engine;

    let token = "tamper_token";
    let plaintext = b"Sensitive Payload";
    let encrypted = encrypt_gcm(plaintext, token).unwrap();

    let mut cipher_bytes = BASE64.decode(&encrypted.ciphertext).unwrap();
    // Flip 1 bit in ciphertext
    cipher_bytes[0] ^= 0x01;
    let tampered_cipher = BASE64.encode(cipher_bytes);

    let res = decrypt_gcm(&encrypted.iv, &tampered_cipher, &encrypted.tag, token);
    assert!(res.is_err(), "Tampered ciphertext must fail decryption");
}

#[test]
fn test_aes_gcm_tampered_tag_fails() {
    use base64::engine::general_purpose::STANDARD as BASE64;
    use base64::Engine;

    let token = "tamper_tag_token";
    let plaintext = b"Sensitive Payload 2";
    let encrypted = encrypt_gcm(plaintext, token).unwrap();

    let mut tag_bytes = BASE64.decode(&encrypted.tag).unwrap();
    tag_bytes[0] ^= 0x01;
    let tampered_tag = BASE64.encode(tag_bytes);

    let res = decrypt_gcm(&encrypted.iv, &encrypted.ciphertext, &tampered_tag, token);
    assert!(res.is_err(), "Tampered tag must fail decryption");
}

#[test]
fn test_aes_gcm_invalid_lengths() {
    let token = "invalid_len_token";
    // IV too short (e.g. 8 bytes instead of 12)
    let res = decrypt_gcm("AQIDBAUGBwg=", "AAAA", "AAAAAAAAAAAAAAAAAAAAAA==", token);
    assert!(res.is_err());
}

#[test]
fn test_canonicalize_json_special_characters_and_nested() {
    let payload = json!({
        "z_field": "ends with \n newline and \t tab",
        "a_field": "\"escaped quotes\"",
        "m_field": [
            {"b": 2, "a": 1, "signature": "remove_me"},
            {"nested": true, "null_val": null}
        ]
    });
    let canonical = canonicalize_json(&payload);
    let expected = r#"{"a_field":"\"escaped quotes\"","m_field":[{"a":1,"b":2},{"nested":true,"null_val":null}],"z_field":"ends with \n newline and \t tab"}"#;
    assert_eq!(canonical, expected);
}

#[test]
fn test_p256_tampered_signature_fails() {
    use base64::engine::general_purpose::STANDARD as BASE64;
    use base64::Engine;

    let keypair = generate_p256_keypair().unwrap();
    let data = r#"{"action":"UNLOCK_DEVICE","deviceId":"dev_1"}"#;
    let sig = sign_payload_p256(data, &keypair.private_key).unwrap();

    let mut sig_bytes = BASE64.decode(&sig).unwrap();
    let last_idx = sig_bytes.len() - 1;
    sig_bytes[last_idx] ^= 0x01;
    let tampered_sig = BASE64.encode(sig_bytes);

    let is_valid = verify_signature_p256(&keypair.public_key, data, &tampered_sig);
    assert!(is_valid.is_err() || !is_valid.unwrap());
}

