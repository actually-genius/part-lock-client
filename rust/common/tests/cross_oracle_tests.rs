use partlock_common::crypto::*;
use serde_json::json;
use std::process::Command;

#[test]
fn test_cross_oracle_rust_sign_node_verify() {
    let keypair = generate_p256_keypair().expect("Keypair gen failed");
    let payload = json!({
        "action": "LOCK_DEVICE",
        "deviceId": "dev_cross_test_1",
        "nonce": "nc_cross_12345",
        "timestamp": 1720000000,
        "params": {
            "allowedPackages": ["com.android.calculator2", "com.android.phone"],
            "blockedPackages": ["com.distraction.app"],
            "reason": "Focus Session"
        }
    });

    let canonical = canonicalize_json(&payload);
    let signature = sign_payload_p256(&canonical, &keypair.private_key).expect("Rust sign failed");

    // Invoke Node.js to verify signature using server/crypto/ecc.js
    let script = format!(
        r#"
        import('./server/crypto/ecc.js').then(({{ verifySignature }}) => {{
            const pubKey = "{}";
            const payload = {};
            const sig = "{}";
            const isValid = verifySignature(pubKey, payload, sig);
            if (!isValid) {{
                console.error("Node failed to verify signature");
                process.exit(1);
            }}
            console.log("NODE_VERIFY_SUCCESS");
            process.exit(0);
        }}).catch(err => {{
            console.error(err);
            process.exit(1);
        }});
        "#,
        keypair.public_key,
        canonical,
        signature
    );

    let output = Command::new("node")
        .arg("--input-type=module")
        .arg("-e")
        .arg(&script)
        .current_dir("/home/genie/github/part-lock")
        .output()
        .expect("Failed to execute node command");

    let stdout = String::from_utf8_lossy(&output.stdout);
    let stderr = String::from_utf8_lossy(&output.stderr);

    assert!(
        output.status.success() && stdout.contains("NODE_VERIFY_SUCCESS"),
        "Node verification failed: stdout={}, stderr={}",
        stdout,
        stderr
    );
}

#[test]
fn test_cross_oracle_node_sign_rust_verify() {
    // Generate key and signature in Node.js
    let script = r#"
        import crypto from 'crypto';
        import { canonicalizePayload } from './server/crypto/ecc.js';

        const { publicKey, privateKey } = crypto.generateKeyPairSync('ec', {
            namedCurve: 'prime256v1',
            publicKeyEncoding: { type: 'spki', format: 'der' },
            privateKeyEncoding: { type: 'pkcs8', format: 'pem' }
        });

        const pubKey = publicKey.toString('base64');
        const payload = {
            action: 'UNLOCK_DEVICE',
            deviceId: 'dev_node_to_rust',
            nonce: 'nc_node_999',
            timestamp: 1720000000
        };

        const canonical = canonicalizePayload(payload);
        const signer = crypto.createSign('SHA256');
        signer.update(canonical);
        signer.end();
        const signature = signer.sign(privateKey, 'base64');

        console.log(JSON.stringify({
            pubKey,
            canonical,
            signature
        }));
    "#;

    let output = Command::new("node")
        .arg("--input-type=module")
        .arg("-e")
        .arg(script)
        .current_dir("/home/genie/github/part-lock")
        .output()
        .expect("Failed to execute node command");

    let stdout = String::from_utf8_lossy(&output.stdout);
    let stderr = String::from_utf8_lossy(&output.stderr);
    assert!(output.status.success(), "Node sign script failed: stderr={}", stderr);
    let data: serde_json::Value = serde_json::from_str(stdout.trim()).expect("Parse JSON");

    let pub_key = data["pubKey"].as_str().unwrap();
    let canonical = data["canonical"].as_str().unwrap();
    let signature = data["signature"].as_str().unwrap();

    let is_valid = verify_signature_p256(pub_key, canonical, signature)
        .expect("Rust verify failed");
    assert!(is_valid, "Rust failed to verify Node signature");
}

#[test]
fn test_cross_oracle_rust_encrypt_node_decrypt() {
    let token = "test_shared_auth_token_456";
    let plaintext = r#"[{"packageName":"com.app.foo","label":"Foo","isSystemApp":false,"category":"Productivity","isBlocked":false}]"#;

    let encrypted = encrypt_gcm(plaintext.as_bytes(), token).expect("Rust encrypt failed");

    let script = format!(
        r#"
        import crypto from 'crypto';
        const token = "{}";
        const iv = Buffer.from("{}", 'base64');
        const ciphertext = Buffer.from("{}", 'base64');
        const tag = Buffer.from("{}", 'base64');

        const key = crypto.createHash('sha256').update(token).digest();
        const decipher = crypto.createDecipheriv('aes-256-gcm', key, iv);
        decipher.setAuthTag(tag);
        const pt = Buffer.concat([decipher.update(ciphertext), decipher.final()]).toString('utf-8');

        console.log(JSON.stringify({{ plaintext: pt }}));
        "#,
        token, encrypted.iv, encrypted.ciphertext, encrypted.tag
    );

    let output = Command::new("node")
        .arg("--input-type=module")
        .arg("-e")
        .arg(&script)
        .output()
        .expect("Failed to execute node command");

    assert!(output.status.success());
    let stdout = String::from_utf8_lossy(&output.stdout);
    let result: serde_json::Value = serde_json::from_str(stdout.trim()).expect("Parse JSON");

    assert_eq!(result["plaintext"].as_str().unwrap(), plaintext);
}

#[test]
fn test_cross_oracle_node_encrypt_rust_decrypt() {
    let token = "test_shared_auth_token_789";
    let plaintext = r#"{"hello":"world from node to rust"}"#;

    let script = format!(
        r#"
        import crypto from 'crypto';
        const token = "{}";
        const pt = Buffer.from('{}', 'utf-8');

        const key = crypto.createHash('sha256').update(token).digest();
        const iv = crypto.randomBytes(12);
        const cipher = crypto.createCipheriv('aes-256-gcm', key, iv);
        const ct = Buffer.concat([cipher.update(pt), cipher.final()]);
        const tag = cipher.getAuthTag();

        console.log(JSON.stringify({{
            iv: iv.toString('base64'),
            ciphertext: ct.toString('base64'),
            tag: tag.toString('base64')
        }}));
        "#,
        token, plaintext
    );

    let output = Command::new("node")
        .arg("--input-type=module")
        .arg("-e")
        .arg(&script)
        .output()
        .expect("Failed to execute node command");

    assert!(output.status.success());
    let stdout = String::from_utf8_lossy(&output.stdout);
    let enc: serde_json::Value = serde_json::from_str(stdout.trim()).expect("Parse JSON");

    let iv = enc["iv"].as_str().unwrap();
    let ciphertext = enc["ciphertext"].as_str().unwrap();
    let tag = enc["tag"].as_str().unwrap();

    let decrypted_bytes = decrypt_gcm(iv, ciphertext, tag, token).expect("Rust decrypt failed");
    let decrypted_str = String::from_utf8(decrypted_bytes).expect("UTF-8");

    assert_eq!(decrypted_str, plaintext);
}
