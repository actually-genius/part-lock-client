use crate::error::{PartLockError, Result};
use crate::models::EncryptedAppInventory;
use aes_gcm::aead::{Aead, KeyInit};
use aes_gcm::{Aes256Gcm, Nonce};
use base64::engine::general_purpose::STANDARD as BASE64;
use base64::Engine;
use p256::ecdsa::signature::{Signer, Verifier};
use p256::ecdsa::{DerSignature, Signature, SigningKey, VerifyingKey};
use p256::pkcs8::{DecodePrivateKey, DecodePublicKey, EncodePrivateKey, EncodePublicKey};
use rand::RngCore;
use serde::{Deserialize, Serialize};
use sha2::{Digest, Sha256};
use subtle::ConstantTimeEq;

pub type EncryptedGcmPayload = EncryptedAppInventory;

#[derive(Debug, Clone, PartialEq, Eq, Serialize, Deserialize)]
#[serde(rename_all = "camelCase")]
pub struct P256KeyPair {
    #[serde(alias = "public_key")]
    pub public_key: String,
    #[serde(alias = "private_key")]
    pub private_key: String,
}

/// Constant-time string comparison to mitigate timing attacks.
pub fn constant_time_eq(a: &str, b: &str) -> bool {
    if a.len() != b.len() {
        return false;
    }
    a.as_bytes().ct_eq(b.as_bytes()).into()
}

/// Computes SHA-256 digest of data, formatted as a lowercase hexadecimal string.
pub fn compute_sha256_hex(data: &[u8]) -> String {
    let mut hasher = Sha256::new();
    hasher.update(data);
    let result = hasher.finalize();
    let mut hex = String::with_capacity(64);
    for byte in result {
        use std::fmt::Write;
        let _ = write!(&mut hex, "{:02x}", byte);
    }
    hex
}

/// Derives a 32-byte AES key from an auth token using SHA-256.
pub fn derive_aes_key(auth_token: &str) -> [u8; 32] {
    let mut hasher = Sha256::new();
    hasher.update(auth_token.as_bytes());
    let result = hasher.finalize();
    let mut key = [0u8; 32];
    key.copy_from_slice(&result);
    key
}

/// Canonicalizes a JSON value following the PartLock specification:
/// - Object keys are sorted alphabetically in ASCII order at every nested level.
/// - The `signature` key is strictly excluded.
/// - Compact formatting without unnecessary whitespace.
pub fn canonicalize_json(val: &serde_json::Value) -> String {
    match val {
        serde_json::Value::Null => "null".to_string(),
        serde_json::Value::Bool(b) => {
            if *b {
                "true".to_string()
            } else {
                "false".to_string()
            }
        }
        serde_json::Value::Number(n) => n.to_string(),
        serde_json::Value::String(s) => serde_json::to_string(s).unwrap_or_default(),
        serde_json::Value::Array(arr) => {
            let inner = arr
                .iter()
                .map(canonicalize_json)
                .collect::<Vec<_>>()
                .join(",");
            format!("[{}]", inner)
        }
        serde_json::Value::Object(map) => {
            let mut keys: Vec<&String> = map.keys().filter(|k| k.as_str() != "signature").collect();
            keys.sort();
            let inner = keys
                .into_iter()
                .map(|k| {
                    let k_str = serde_json::to_string(k).unwrap_or_default();
                    let v_str = canonicalize_json(&map[k]);
                    format!("{}:{}", k_str, v_str)
                })
                .collect::<Vec<_>>()
                .join(",");
            format!("{{{}}}", inner)
        }
    }
}

/// Encrypts plaintext bytes using AES-256-GCM with a key derived from `auth_token`.
/// Generates a random 12-byte IV, produces a 16-byte authentication tag,
/// and returns Base64-encoded strings wrapped in `EncryptedGcmPayload`.
pub fn encrypt_gcm(plaintext: &[u8], auth_token: &str) -> Result<EncryptedGcmPayload> {
    let key = derive_aes_key(auth_token);
    let cipher = Aes256Gcm::new_from_slice(&key)
        .map_err(|e| PartLockError::Crypto(format!("Failed to initialize AES-GCM: {}", e)))?;

    let mut iv = [0u8; 12];
    rand::thread_rng().fill_bytes(&mut iv);
    #[allow(deprecated)]
    let nonce = Nonce::from_slice(&iv);

    let ciphertext_with_tag = cipher
        .encrypt(nonce, plaintext)
        .map_err(|e| PartLockError::Crypto(format!("AES-GCM encryption failed: {}", e)))?;

    if ciphertext_with_tag.len() < 16 {
        return Err(PartLockError::Crypto("Invalid ciphertext length".to_string()));
    }

    let tag_offset = ciphertext_with_tag.len() - 16;
    let ciphertext = &ciphertext_with_tag[..tag_offset];
    let tag = &ciphertext_with_tag[tag_offset..];

    Ok(EncryptedGcmPayload {
        e2e: true,
        iv: BASE64.encode(iv),
        ciphertext: BASE64.encode(ciphertext),
        tag: BASE64.encode(tag),
        updated_at: None,
    })
}

/// Decrypts AES-256-GCM ciphertext using a key derived from `auth_token`.
pub fn decrypt_gcm(
    iv_base64: &str,
    ciphertext_base64: &str,
    tag_base64: &str,
    auth_token: &str,
) -> Result<Vec<u8>> {
    let key = derive_aes_key(auth_token);
    let cipher = Aes256Gcm::new_from_slice(&key)
        .map_err(|e| PartLockError::Crypto(format!("Failed to initialize AES-GCM: {}", e)))?;

    let iv = BASE64
        .decode(iv_base64.trim())
        .map_err(|e| PartLockError::Crypto(format!("Invalid IV base64: {}", e)))?;
    if iv.len() != 12 {
        return Err(PartLockError::Crypto(format!(
            "Invalid IV length: expected 12 bytes, got {}",
            iv.len()
        )));
    }

    let ciphertext = BASE64
        .decode(ciphertext_base64.trim())
        .map_err(|e| PartLockError::Crypto(format!("Invalid ciphertext base64: {}", e)))?;

    let tag = BASE64
        .decode(tag_base64.trim())
        .map_err(|e| PartLockError::Crypto(format!("Invalid tag base64: {}", e)))?;
    if tag.len() != 16 {
        return Err(PartLockError::Crypto(format!(
            "Invalid tag length: expected 16 bytes, got {}",
            tag.len()
        )));
    }

    let mut combined = Vec::with_capacity(ciphertext.len() + tag.len());
    combined.extend_from_slice(&ciphertext);
    combined.extend_from_slice(&tag);

    #[allow(deprecated)]
    let nonce = Nonce::from_slice(&iv);
    let plaintext = cipher
        .decrypt(nonce, combined.as_ref())
        .map_err(|e| PartLockError::Crypto(format!("AES-GCM decryption failed: {}", e)))?;

    Ok(plaintext)
}

/// Decrypts an `EncryptedGcmPayload` string into a UTF-8 String.
pub fn decrypt_gcm_payload(payload: &EncryptedGcmPayload, auth_token: &str) -> Result<String> {
    let bytes = decrypt_gcm(&payload.iv, &payload.ciphertext, &payload.tag, auth_token)?;
    String::from_utf8(bytes).map_err(|e| PartLockError::Crypto(format!("UTF-8 decode failed: {}", e)))
}

/// Generates a fresh NIST P-256 ECDSA key pair.
/// Returns Base64-encoded SPKI public key and PKCS#8 private key.
pub fn generate_p256_keypair() -> Result<P256KeyPair> {
    let mut rng = rand::thread_rng();
    let signing_key = SigningKey::random(&mut rng);
    let verifying_key = VerifyingKey::from(&signing_key);

    let priv_der = signing_key
        .to_pkcs8_der()
        .map_err(|e| PartLockError::Crypto(format!("Failed to export PKCS#8 DER: {}", e)))?;
    let pub_der = verifying_key
        .to_public_key_der()
        .map_err(|e| PartLockError::Crypto(format!("Failed to export SPKI DER: {}", e)))?;

    Ok(P256KeyPair {
        public_key: BASE64.encode(pub_der.as_bytes()),
        private_key: BASE64.encode(priv_der.as_bytes()),
    })
}

fn clean_pem_or_base64(raw: &str) -> String {
    raw.replace("-----BEGIN PUBLIC KEY-----", "")
        .replace("-----END PUBLIC KEY-----", "")
        .replace("-----BEGIN PRIVATE KEY-----", "")
        .replace("-----END PRIVATE KEY-----", "")
        .replace("-----BEGIN EC PRIVATE KEY-----", "")
        .replace("-----END EC PRIVATE KEY-----", "")
        .split_whitespace()
        .collect()
}

/// Parses a NIST P-256 private key from PKCS#8 Base64 or PEM.
pub fn parse_p256_private_key(raw: &str) -> Result<SigningKey> {
    let clean = clean_pem_or_base64(raw);
    let der_bytes = BASE64
        .decode(&clean)
        .map_err(|e| PartLockError::InvalidKey(format!("Base64 decode failed for private key: {}", e)))?;

    SigningKey::from_pkcs8_der(&der_bytes)
        .map_err(|e| PartLockError::InvalidKey(format!("Invalid PKCS#8 P-256 private key: {}", e)))
}

/// Parses a NIST P-256 public key from SPKI Base64 or PEM.
pub fn parse_p256_public_key(raw: &str) -> Result<VerifyingKey> {
    let clean = clean_pem_or_base64(raw);
    let der_bytes = BASE64
        .decode(&clean)
        .map_err(|e| PartLockError::InvalidKey(format!("Base64 decode failed for public key: {}", e)))?;

    VerifyingKey::from_public_key_der(&der_bytes)
        .map_err(|e| PartLockError::InvalidKey(format!("Invalid SPKI P-256 public key: {}", e)))
}

/// Validates whether a given string is a valid NIST P-256 SPKI public key.
pub fn is_valid_p256_public_key(raw: &str) -> bool {
    parse_p256_public_key(raw).is_ok()
}

/// Signs a canonical JSON string using SHA256withECDSA on curve NIST P-256.
/// Returns ASN.1 DER encoded signature in Base64 (standard for Java and Node.js).
pub fn sign_payload_p256(canonical_json: &str, private_key_pkcs8: &str) -> Result<String> {
    let signing_key = parse_p256_private_key(private_key_pkcs8)?;
    let signature: Signature = signing_key.sign(canonical_json.as_bytes());
    let der = signature.to_der();
    Ok(BASE64.encode(der.as_bytes()))
}

/// Verifies a SHA256withECDSA signature against a NIST P-256 public key.
/// Accepts either ASN.1 DER or raw 64-byte IEEE P1363 signatures in Base64.
pub fn verify_signature_p256(
    public_key_spki: &str,
    canonical_json: &str,
    signature_base64: &str,
) -> Result<bool> {
    let verifying_key = parse_p256_public_key(public_key_spki)?;
    let sig_bytes = BASE64
        .decode(signature_base64.trim())
        .map_err(|e| PartLockError::Base64(e))?;

    // Try ASN.1 DER first
    if let Ok(der_sig) = DerSignature::from_bytes(&sig_bytes) {
        if verifying_key.verify(canonical_json.as_bytes(), &der_sig).is_ok() {
            return Ok(true);
        }
    }

    // Try raw 64-byte IEEE P1363 (r || s)
    if sig_bytes.len() == 64 {
        if let Ok(fixed_sig) = Signature::from_slice(&sig_bytes) {
            if verifying_key.verify(canonical_json.as_bytes(), &fixed_sig).is_ok() {
                return Ok(true);
            }
        }
    }

    Ok(false)
}
